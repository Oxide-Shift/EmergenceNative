// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * The Emergence Native overlay over a running game: a translucent window whose panel slides in from the left
 * or the right edge, while the game stays visible, dimmed, behind it.
 * Return to game, Achievements, Controller settings, More settings, End session.
 *
 * How a game opens it (the contract, also in frontend/README.md):
 *   startActivityForResult(new Intent("org.emergencenative.frontend.SESSION_OVERLAY")
 *           .setPackage("org.emergencenative.frontend").putExtra("game", "gow3"), request)
 *   optional extra "side": "left" or "right" (otherwise the player's choice in Settings).
 *   result RESULT_OK: the player returned to the game. RESULT_END (2): the player confirmed End session and
 *   the game must save and close itself. This window never stops a game on its own.
 *
 * The key: Android hands the system Home button to no app, so the game opens this on the controller's
 * Home/Guide button where the device delivers it as a key (KEYCODE_BUTTON_MODE), and on Back otherwise.
 * Which of those the Thor's Home button is has to be read on the device before anything is promised.
 *
 * Nothing here moves once the panel has landed: it costs the game one translucent layer and no frames of its own.
 */
public final class OverlayActivity extends Activity {
    static final String ACTION = "org.emergencenative.frontend.SESSION_OVERLAY";
    static final int RESULT_END = RESULT_FIRST_USER + 1;
    /** Test builds: the player chose "Test achievement card"; the game shows one over itself (result 3). */
    static final int RESULT_TEST_UNLOCK = RESULT_FIRST_USER + 2;

    private SessionPanel panel;
    private View side, scrim, omen;
    private boolean leaving, right;
    private final Intent changes = new Intent();

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        getWindow().setDecorFitsSystemWindows(false);
        Intent in = getIntent();
        Games.Game game = Games.byId(in.getStringExtra("game"));
        boolean preview = in.getBooleanExtra("preview", !ACTION.equals(in.getAction()));
        String want = in.getStringExtra("side");
        right = want != null ? "right".equals(want) : Prefs.get(this).getBoolean(Prefs.OVERLAY_RIGHT, false);
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        FrameLayout root = new FrameLayout(this);

        scrim = new View(this);
        scrim.setBackground(new GradientDrawable(right ? GradientDrawable.Orientation.RIGHT_LEFT : GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xF2080606, 0xD9100808, 0x99140606}));
        scrim.setOnClickListener(v -> leave());
        scrim.setFocusable(false);   // a tap outside closes it; the controller's cursor must never land on it
        root.addView(scrim, Kit.fill());

        LinearLayout col = Kit.column(this);
        col.setBackground(new Plate(Plate.PANEL).accent(Ui.BLOOD));
        col.setPadding(Ui.dp(26), Ui.dp(22), Ui.dp(26), Ui.dp(16));
        col.setClipChildren(false); col.setClipToPadding(false);
        col.setClickable(true);
        col.setFocusable(false);
        // The handheld's own state, as the lower screen shows it: on a one-screen device this panel is the only
        // place it can be seen while a game is up.
        StatusStrip strip = new StatusStrip(this, false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.gravity = Gravity.END;
        sp.bottomMargin = Ui.dp(10);
        col.addView(strip, sp);
        panel = new SessionPanel(this, game, preview ? T.t("Preview") : T.t("Running"), preview ? Ui.INFO : Ui.OK, new SessionPanel.Host() {
            @Override public void resume() { leave(); }
            @Override public void end() {
                // Remembered so that whatever way the game's process goes down in the next seconds is not taken for a crash.
                Prefs.get(OverlayActivity.this).edit().putLong(Prefs.SESSION_ENDED, System.currentTimeMillis()).apply();
                setResult(RESULT_END); leave();
            }
            @Override public void testUnlock() { setResult(RESULT_TEST_UNLOCK); leave(); }
            // Gyro aim tuned here goes back to the game with the result: the game applies it as it resumes.
            @Override public boolean gyroRow() { return true; }   // in the preview too, so it shows what a game shows
            @Override public void gyro(String mode, float gain) {
                changes.putExtra("en.gyro_aim", mode).putExtra("en.gyro_gain", String.valueOf(gain));
                setResult(RESULT_OK, changes);
            }
            // One screen only: with two, the finder is on the lower one all the while (LowerScreenView).
            @Override public boolean collectiblesRow() { return Displays.lower(OverlayActivity.this) == null; }
            @Override public boolean touchRow() { return org.emergencenative.host.TouchConfig.screen(OverlayActivity.this); }
            // The performance overlay stepped here goes back with the result, and is there as the game resumes.
            @Override public boolean perfRow() { return true; }   // in the preview too: the level is the player's setting either way
            @Override public void perf(int mode) {
                if (preview) return;
                changes.putExtra(org.emergencenative.host.PerfHud.EXTRA, String.valueOf(mode));
                setResult(RESULT_OK, changes);
            }
            @Override public boolean touchAllowed() { return in.getBooleanExtra("en.touch.allowed", true); }
            @Override public void touch(boolean edit) {
                TouchSettings.launchExtras(OverlayActivity.this, changes);
                changes.putExtra("en.touch.edit", edit);
                setResult(RESULT_OK, changes);
                if (edit) leave();
            }
            // The launcher comes forward with the report form for this game; the game keeps running behind it
            // and Return to game picks it up where it was.
            @Override public Runnable report() {
                if (preview) return null;
                return () -> {
                    startActivity(new android.content.Intent(OverlayActivity.this, MainActivity.class)
                            .putExtra("screen", "report").putExtra("game", game.id)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                    leave();
                };
            }
        });
        col.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout hints = new LinearLayout(this);
        hints.setGravity(Gravity.CENTER_VERTICAL);
        hints.addView(Kit.hint(this, "A", T.t("Select")));
        hints.addView(Kit.hint(this, "B", T.t("Return to game")));
        Kit.add(col, hints, -2, -2, 8);
        int edge = Ui.dp(wide ? 28 : 12);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(wide ? Ui.dp(430) : -1, -1, right ? Gravity.END : Gravity.START);
        lp.setMargins(right && wide ? 0 : edge, Ui.dp(wide ? 24 : 12), !right && wide ? 0 : edge, Ui.dp(wide ? 24 : 12));
        root.addView(col, lp);
        side = col;

        // The omen, large and low on the far side, bleeding off the edge.
        if (wide) {
            Kit.Seal seal = new Kit.Seal(this, Art.TALONS, Ui.BLOOD);
            seal.dim = true;
            FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(Ui.dp(300), Ui.dp(300), (right ? Gravity.START : Gravity.END) | Gravity.BOTTOM);
            op.setMargins(right ? -Ui.dp(40) : 0, 0, right ? 0 : -Ui.dp(40), -Ui.dp(60));
            seal.setAlpha(0.55f);
            root.addView(seal, 1, op);
            omen = seal;
        }
        root.addView(new Kit.FocusRing(this), Kit.fill());
        if (in.hasExtra("soft")) root.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setContentView(root);
        setResult(RESULT_OK);
        UiFeedback.init(this);
        UiFeedback.opened(this);

        // (Software drawing, used only for emulator previews, cannot show moving view properties: it gets the end state.)
        if (!Ui.still() && !in.hasExtra("soft")) {
            // The panel slides in from its edge and settles, the game dims behind it, and its contents rise into
            // place once it has landed. Smooth on a handheld with a game still running underneath: while it moves
            // the panel is one picture on the graphics side (a hardware layer), so a frame is a single texture
            // moved, never the whole panel drawn again; no 3D turn, which costs more and judders at the edges.
            side.setAlpha(0f);
            scrim.setAlpha(0f);
            side.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    side.getViewTreeObserver().removeOnPreDrawListener(this);
                    float travel = Math.min(side.getWidth() * 0.42f, Ui.dpf(190));
                    side.setTranslationX(right ? travel : -travel);
                    side.setPivotX(right ? side.getWidth() : 0); side.setPivotY(side.getHeight() / 2f);
                    side.setScaleX(0.985f); side.setScaleY(0.985f);
                    side.animate().translationX(0f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(380)
                            .setInterpolator(EASE_IN_PLACE).withLayer()
                            .withEndAction(() -> panel.arrive()).start();
                    scrim.animate().alpha(1f).setDuration(300).setInterpolator(Ui.OUT).withLayer().start();
                    return true;
                }
            });
            if (omen != null) {
                omen.setAlpha(0f); omen.setScaleX(0.92f); omen.setScaleY(0.92f);
                omen.animate().alpha(0.55f).scaleX(1f).scaleY(1f).setStartDelay(180).setDuration(560).setInterpolator(Ui.OUT).withLayer().start();
            }
        }
    }

    /** Fast off the mark and a long, soft landing: the curve Material calls emphasized deceleration. */
    private static final android.view.animation.Interpolator EASE_IN_PLACE = new android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    private static final android.view.animation.Interpolator EASE_AWAY = new android.view.animation.PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    private void leave() {
        if (leaving) return;
        leaving = true;
        UiFeedback.closed(this);
        if (Ui.still()) { finish(); overridePendingTransition(0, 0); return; }
        scrim.animate().alpha(0).setDuration(220).withLayer().start();
        if (omen != null) omen.animate().alpha(0f).setStartDelay(0).setDuration(160).withLayer().start();
        float travel = Math.min(side.getWidth() * 0.42f, Ui.dpf(190));
        side.animate().translationX(right ? travel : -travel).alpha(0f).setDuration(220).setInterpolator(EASE_AWAY).withLayer()
                .withEndAction(() -> { finish(); overridePendingTransition(0, 0); }).start();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && !leaving) {
            if (code == KeyEvent.KEYCODE_BUTTON_A) UiFeedback.selected(this, e.getDeviceId());
            else if (code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT) UiFeedback.moved(this, e.getDeviceId());
        }
        if (code == KeyEvent.KEYCODE_BUTTON_A)
            return super.dispatchKeyEvent(new KeyEvent(e.getAction(), KeyEvent.KEYCODE_DPAD_CENTER));
        // The button that opened it closes it again.
        if (code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (e.getAction() == KeyEvent.ACTION_UP) leave();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BUTTON_START) {
            if (e.getAction() == KeyEvent.ACTION_UP) onBackPressed();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) Ui.immersive(getWindow());
    }

    @Override public void onBackPressed() { if (!panel.back()) leave(); }
}
