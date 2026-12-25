// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The launcher telling the player a new version of itself is out. Shown once the update list names a newer
 * launcher than this one (the APK on the public release page), at a quiet moment: no game running, nothing else
 * open, not during the opening or the first-launch walkthrough. "Later" waits a few days for that version; the
 * update stays one press away under Settings, Updates. The install itself is {@link SelfUpdate}: same app, same
 * signing key, checked download, and Android's own one-time question.
 */
final class UpdatePrompt {
    private static final long LATER_MS = 3L * 24 * 60 * 60 * 1000;
    /** Shown already in this run of the app: once is enough. */
    private static boolean shown;
    /** The prompt is what is on screen now (the first-start walkthrough waits for it). */
    static boolean open;

    private UpdatePrompt() {}

    /** True when a newer launcher is offered and the player has not put this version off recently. */
    static boolean due(Context c, Packs.Index ix) {
        if (shown || !SelfUpdate.newer(c, ix) || ix.launcherQuiet) return false;
        android.content.SharedPreferences p = Prefs.get(c);
        if (p.getBoolean(Prefs.UPDATE_NEVER_ASK, false)) return false;   // the badge on Settings still shows it
        return p.getInt(Prefs.UPDATE_LATER_CODE, 0) != ix.launcherCode
                || System.currentTimeMillis() - p.getLong(Prefs.UPDATE_LATER_AT, 0) > LATER_MS;
    }

    static void show(final MainActivity a, final Packs.Index ix) {
        shown = true;
        open = true;
        final LinearLayout p = Kit.column(a.ui);
        p.setBackground(new Plate(Plate.PANEL));
        p.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), Ui.dp(20));
        p.setClipChildren(false); p.setClipToPadding(false);

        final Breach art = new Breach(a.ui);
        Kit.add(p, art, -1, Ui.dp(118), 0);
        TextView eyebrow = Ui.eyebrow(a.ui, T.t("Reinforcements have arrived"), Ui.ACCENT_TEXT);
        eyebrow.setGravity(Gravity.CENTER_HORIZONTAL);
        Kit.add(p, eyebrow, -1, -2, 4);
        TextView title = Ui.display(a.ui, T.t("A new Emergence Native is ready"), Ui.locust ? 22 : 24, Ui.TEXT);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        Kit.add(p, title, -1, -2, 6);
        TextView ver = Ui.text(a.ui, T.t("Version ") + ix.launcherVersion + "  ·  " + Games.size(ix.launcherSize)
                + "  ·  " + T.t("you have ") + a.version(), 13.5f, Ui.MUTED);
        ver.setGravity(Gravity.CENTER_HORIZONTAL);
        Kit.add(p, ver, -1, -2, 6);
        if (ix.launcherNotes != null && !ix.launcherNotes.isEmpty()) {
            TextView notes = Ui.text(a.ui, ix.launcherNotes, 15f, Ui.TEXT);
            notes.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
            notes.setBackgroundColor(0x33000000);
            Kit.add(p, notes, -1, -2, 14);
        }
        Kit.add(p, Ui.text(a.ui, T.t("Your games, saves and settings stay exactly where they are. Android asks you to confirm once, then Emergence Native reopens by itself."),
                14.5f, Ui.SECOND), -1, -2, 12);

        final TextView status = Ui.text(a.ui, "", 13.5f, Ui.MUTED);
        status.setVisibility(View.GONE);
        Kit.add(p, status, -1, -2, 14);
        final Line meter = new Line(a.ui);
        meter.setVisibility(View.GONE);
        Kit.add(p, meter, -1, Ui.dp(6), 8);

        final LinearLayout buttons = new LinearLayout(a.ui);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        View later = Kit.button(a.ui, T.t("Not now"), Plate.SECONDARY, v -> {
            Prefs.get(a).edit().putInt(Prefs.UPDATE_LATER_CODE, ix.launcherCode).putLong(Prefs.UPDATE_LATER_AT, System.currentTimeMillis()).apply();
            a.closeDialog();
        });
        final View go = Kit.button(a.ui, T.t("Update now"), Plate.PRIMARY, null);
        go.setOnClickListener(v -> {
            buttons.setVisibility(View.GONE);
            status.setVisibility(View.VISIBLE);
            meter.setVisibility(View.VISIBLE);
            status.setText(T.t("Downloading Emergence Native"));
            art.charge();
            final Context app = a.getApplicationContext();
            final boolean have = LauncherUpdate.ready(ix);
            if (have) status.setText(T.t("Handing the update to Android"));
            new Thread(() -> {
                final String err = have ? SelfUpdate.install(app, ix.launcherVersion, ix.launcherCode) : SelfUpdate.run(app, ix, (d, t) -> a.runOnUiThread(() -> {
                    status.setText(T.t("Downloading Emergence Native  ") + Games.size(d) + T.t(" of ") + Games.size(t));
                    meter.set(t <= 0 ? 0 : d / (float) t);
                }));
                a.runOnUiThread(() -> {
                    if (a.isFinishing()) return;
                    if (err == null) { status.setText(T.t("Android is finishing the update. The app reopens by itself.")); meter.set(1); return; }
                    a.closeDialog();
                    Screens.info(a, T.t("Emergence Native was not updated"), err + T.t(" Nothing changed. You can try again from Settings, Updates."));
                });
            }, "self-update").start();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(56), 1);
        buttons.addView(later, lp);
        lp = new LinearLayout.LayoutParams(0, Ui.dp(56), 1.4f);
        lp.leftMargin = Ui.dp(10);
        buttons.addView(go, lp);
        Kit.add(p, buttons, -1, -2, 18);
        // Quietly under the buttons: never ask again. Updates stay one press away under Settings, and the badge shows them.
        TextView never = Ui.medium(a.ui, T.t("Don't ask again"), 14, Ui.MUTED);
        never.setGravity(Gravity.CENTER);
        never.setBackground(new Plate(Plate.GHOST));
        never.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(6));
        never.setMinHeight(Ui.dp(40));
        Kit.pressable(never);
        never.setOnClickListener(v -> {
            Prefs.get(a).edit().putBoolean(Prefs.UPDATE_NEVER_ASK, true).apply();
            a.closeDialog();
            android.widget.Toast.makeText(a, T.t("You won't be asked again. Updates stay under Settings > Help > Updates."), android.widget.Toast.LENGTH_LONG).show();
        });
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
        np.gravity = Gravity.CENTER_HORIZONTAL; np.topMargin = Ui.dp(8);
        p.addView(never, np);
        // However it closes (Later, Back, an error), the walkthrough may go on once it is gone.
        p.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) { open = false; }
        });
        a.dialog(p, go);
        art.start();
    }

    /**
     * The emblem with the breach behind it: a red glow that breathes, a crack of light under the omen. "Update now"
     * makes it flare. Reduce motion keeps one still frame. A notice from the project wears it too (Notice).
     */
    static final class Breach extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path crack = new Path();
        private float t, heat;
        private ValueAnimator loop;
        Breach(Context c) { super(c); }

        void start() {
            if (Ui.still()) { t = 0.5f; invalidate(); return; }
            loop = ValueAnimator.ofFloat(0, 1);
            loop.setDuration(2600);
            loop.setRepeatCount(ValueAnimator.INFINITE);
            loop.addUpdateListener(v -> { t = (float) v.getAnimatedValue(); invalidate(); });
            loop.start();
        }

        void charge() {
            if (Ui.still()) { heat = 1; invalidate(); return; }
            ValueAnimator a = Ui.animator(heat, 1, 600, Ui.OUT);
            a.addUpdateListener(v -> { heat = (float) v.getAnimatedValue(); invalidate(); });
            a.start();
        }

        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); if (loop != null) loop.cancel(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h * 0.5f;
            float breath = 0.5f - 0.5f * (float) Math.cos(t * 2 * Math.PI);
            float glow = 0.35f + 0.35f * breath + 0.3f * heat;
            float r = h * (0.62f + 0.06f * breath + 0.1f * heat);
            int hot = Ui.mix(Ui.BLOOD, Ui.BLOOD_HOT, 0.4f + 0.6f * heat);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(cx, cy, r, (Math.round(glow * 150) << 24) | (hot & 0xFFFFFF), 0, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, p);
            p.setShader(null);
            // The crack: a jagged line of light across the panel, brightest at the centre.
            crack.reset();
            float y = h * 0.86f, span = w * (0.3f + 0.12f * heat);
            crack.moveTo(cx - span, y);
            float[] jag = {0.12f, -3, 0.24f, 2, 0.38f, -2, 0.5f, 3, 0.62f, -1, 0.76f, 2, 0.88f, -3, 1f, 0};
            for (int i = 0; i < jag.length; i += 2) crack.lineTo(cx - span + 2 * span * jag[i], y + Ui.dpf(jag[i + 1]));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1.6f + heat));
            p.setShader(new android.graphics.LinearGradient(cx - span, 0, cx + span, 0,
                    new int[]{0, (Math.round((0.5f + 0.5f * glow) * 255) << 24) | (Ui.EMBER & 0xFFFFFF), 0}, null, Shader.TileMode.CLAMP));
            c.drawPath(crack, p);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            Art.omen(c, p, cx, cy, h * 0.36f, Ui.mix(Ui.BLOOD, Ui.BLOOD_HOT, 0.25f + 0.35f * breath + 0.4f * heat), 0, 0);
        }
    }

    /** A thin progress line. */
    private static final class Line extends View {
        private final Paint p = new Paint();
        private float at;
        Line(Context c) { super(c); }
        void set(float f) { if (Math.abs(f - at) < 0.004f && f < 1) return; at = f; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            p.setColor(0xFF2A2322); c.drawRect(0, 0, getWidth(), getHeight(), p);
            p.setColor(Ui.BLOOD_HOT); c.drawRect(0, 0, getWidth() * Math.max(0, Math.min(1, at)), getHeight(), p);
        }
    }
}
