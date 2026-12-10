// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * What the lower screen of a dual-screen handheld (AYN Thor, Retroid Pocket Duo) shows while a game runs
 * on the upper one.
 *
 * Asleep, which is how it spends nearly all its time: the emblem, the wordmark, the handheld's own status line
 * (time, Wi-Fi, Bluetooth, battery) and the player's achievement count, all faded well down and completely
 * still. A touch wakes it: everything comes up to full strength and a small tray appears with Achievements
 * (and Session controls when a game host is attached). Left alone for twelve seconds it sinks back, whatever
 * is open, and the next touch only wakes it; it is not passed to what is underneath.
 *
 * It is a plain view so the game host can put it in a {@link LowerPresentation} on the second display
 * (a Presentation does not take input focus away from the game the way a second activity can).
 */
final class LowerScreenView extends FrameLayout {
    private static final long STAY = 12000;
    private static final float ASLEEP = 0.42f;

    private final Games.Game game;
    private final SessionPanel.Host host;
    private final String state;
    private final int stateColor;
    private final BreachView mark;
    private View layer, tray;
    private StatusStrip strip;
    private SessionPanel panel;
    private boolean awake, wall;
    /** How far the open layer fades when the screen rests. The collectible finder stays readable: it is looked at while playing. */
    private float rest = ASLEEP;
    private final UnlockCard unlock;
    /** The unlocked count under the mark, or null when it is not shown. */
    private TextView score;

    // The omen glows while an unlock card is up: a crimson light added over the mark that swells with the card,
    // breathes while it holds and dies away with it (owner, 2026-12-03: "SUPER COOL if the lower screen crimson omen
    // glowed just a little on achievement unlocks"). Not with reduced motion.
    private View glow;
    private android.animation.ValueAnimator glowing;

    /** For the Settings preview of this screen: a sample unlock, exactly as a real one arrives. */
    void sampleUnlock() {
        if (!isAttachedToWindow()) return;
        Achievements.Set s = Achievements.orPlaceholder(getContext(), game);
        if (s == null || s.items.isEmpty()) unlock.show(T.t("Brothers to the End"), T.t("Finish what was started"), game.title, 50, null);
        else unlock.show(s.items.get(0), game);
    }

    private void glow() {
        if (Ui.still() || getWidth() == 0) return;
        if (glow == null) {
            glow = new View(getContext());
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x8CFF3A30, 0x40C01420, 0x00000000});
            g.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
            g.setGradientCenter(0.5f, 0.44f);   // where the mark's skull sits on this screen
            g.setGradientRadius(Math.min(getWidth(), getHeight()) * 0.46f);
            glow.setBackground(g);
            android.graphics.Paint add = new android.graphics.Paint();
            add.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD));
            glow.setLayerType(LAYER_TYPE_HARDWARE, add);   // light added to the mark, not a red film over it
            glow.setAlpha(0f);
            addView(glow, 1, Kit.fill());
        }
        if (glowing != null) glowing.cancel();
        glowing = android.animation.ValueAnimator.ofFloat(glow.getAlpha(), 1f, 0.5f, 0.85f, 0.5f, 0.8f, 0.45f, 0f);
        glowing.setDuration(6400);
        glowing.setInterpolator(new android.view.animation.LinearInterpolator());
        glowing.addUpdateListener(a -> glow.setAlpha((float) a.getAnimatedValue()));
        glowing.start();
    }

    LowerScreenView(Context c, Games.Game game, String state, int stateColor, SessionPanel.Host host) {
        super(c);
        Ui.init(c);
        this.game = game; this.host = host; this.state = state; this.stateColor = stateColor;
        setBackgroundColor(0xFF000000);
        mark = new BreachView(c);
        mark.quiet(true);
        addView(mark, Kit.fill());
        // Unlocks from the running game land here, over whatever the screen is showing, and wake it.
        // On a dual-screen device the unlock shows here only (the host leaves the game's screen clear when this card
        // confirms it showed), so this one rings, and it is a little larger than the 360's notice: a small screen.
        unlock = new UnlockCard(c, 0.65f);
        unlock.lower = true;
        LayoutParams up = new LayoutParams(-2, -2, Gravity.TOP | Gravity.START);   // from the left: clear of the clock and battery on the right
        up.topMargin = Ui.dp(40);
        addView(unlock, up);
        // An unlock wakes the screen, and the count under the mark catches up with it.
        unlock.onShow = () -> { wake(true); recount(); glow(); };
        addView(new Kit.FocusRing(c), Kit.fill());
        if (host != null && Prefs.get(c).getBoolean(Prefs.LOWER_ALWAYS_CONTROLS, false)) controls(false); else dim(false);
    }

    // ---- Asleep and awake ----

    private final Runnable sleep = () -> wake(false);

    /** Up to full strength (and the tray in), or back down to the dim rest. */
    private void wake(boolean on) {
        removeCallbacks(sleep);
        if (on) postDelayed(sleep, STAY);
        if (awake == on) return;
        awake = on;
        long ms = Ui.ms(on ? 320 : 900);
        if (layer != null) layer.animate().alpha(on ? 1f : rest).setDuration(ms).start();
        mark.animate().alpha(wall ? 0.25f : on ? 1f : 0.75f).setDuration(ms).start();
        if (strip != null) strip.dim(!on);
        final View t = tray;
        if (t != null) {
            t.animate().cancel();
            if (on) { t.setVisibility(VISIBLE); t.animate().alpha(1f).translationY(0).setDuration(Ui.ms(360)).setInterpolator(Ui.OUT).start(); }
            else t.animate().alpha(0f).translationY(Ui.dp(16)).setDuration(Ui.ms(500)).withEndAction(() -> t.setVisibility(INVISIBLE)).start();
        }
    }

    /** The first touch on a sleeping screen only wakes it. Every touch keeps it awake a little longer. */
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (panel != null) return false;
        if (!awake) { if (e.getActionMasked() == MotionEvent.ACTION_DOWN) wake(true); return true; }
        removeCallbacks(sleep);
        postDelayed(sleep, STAY);
        return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e) { return panel == null || super.onTouchEvent(e); }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); UnlockCard.listen(unlock); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(sleep); super.onDetachedFromWindow(); }

    // ---- The resting screen ----

    private static String line(Achievements.Set won) { return won.unlocked + " / " + won.items.size() + "      " + won.score + " G"; }

    /** Reads the game's unlocks again (one has just arrived) and updates the count under the mark. */
    private void recount() {
        if (score == null) return;
        Achievements.Set won = Achievements.load(getContext(), game);
        if (won != null && !won.items.isEmpty()) score.setText(line(won));
    }

    /** The dimmed mark. With "Go black while playing" the emblem and words are left out. */
    void dim(boolean animate) {
        Context c = getContext();
        boolean black = Prefs.get(c).getBoolean(Prefs.LOWER_BLACK, false);
        wall = false; rest = ASLEEP;
        mark.setVisibility(black ? INVISIBLE : VISIBLE);
        mark.scene(0.5f, 0.44f, 96, 0.3f, 0f, Art.TALONS, Ui.CLOT);   // a little below the middle: it sits better under the upper screen
        FrameLayout q = new FrameLayout(c);
        int below = Math.round(c.getResources().getDisplayMetrics().heightPixels * 0.44f);
        if (!black) {
            // Under the mark: the logo of the game being played (its emblem with the numeral, and its name), where the
            // app's own name used to be; that name moves up to a small line in the corner. (owner, 2026-12-04: "a
            // really cool smaller logo on the lower screen ... to show which one we're playing".) The same lockup the
            // start picture carries, so the game keeps one face from Play Now to here.
            Bitmap logo = null;
            try {
                int tall = Ui.dp(66);
                logo = Splash.logo(c, game, Math.round(1080f * tall / 198f));
                int most = Math.round(c.getResources().getDisplayMetrics().widthPixels * 0.78f);
                if (logo.getWidth() > most) {   // a long name on a narrow screen: the whole lockup shrinks to fit
                    Bitmap fit = Bitmap.createScaledBitmap(logo, most, Math.max(1, Math.round(logo.getHeight() * most / (float) logo.getWidth())), true);
                    logo.recycle();
                    logo = fit;
                }
            } catch (RuntimeException | OutOfMemoryError ignored) {}
            if (logo != null) {
                android.widget.ImageView lv = new android.widget.ImageView(c);
                lv.setImageBitmap(logo);
                lv.setContentDescription(game.title);
                LayoutParams lp = new LayoutParams(logo.getWidth(), logo.getHeight(), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                lp.topMargin = below + Ui.dp(116);
                q.addView(lv, lp);
                TextView brand = Ui.display(c, "Emergence Native", 10, 0xFF7A6C5F);
                brand.setLetterSpacing(0.3f);
                LayoutParams bp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
                bp.topMargin = Ui.dp(20); bp.leftMargin = Ui.dp(20);
                q.addView(brand, bp);
            } else {
                LinearLayout words = Kit.column(c);
                TextView e = Ui.display(c, "Emergence", 20, 0xFF9A8B7C);
                e.setLetterSpacing(0.14f); e.setGravity(Gravity.CENTER);
                words.addView(e);
                TextView n = Ui.display(c, "Native", 11, 0xFF7A6C5F);
                n.setLetterSpacing(0.55f); n.setPadding(0, Ui.dp(7), 0, 0); n.setGravity(Gravity.CENTER);
                words.addView(n);
                LayoutParams wp = new LayoutParams(-1, -2, Gravity.TOP);
                wp.topMargin = below + Ui.dp(128);
                q.addView(words, wp);
            }
        }
        // The handheld's own state across the top: it fades with everything else and comes back with a touch.
        strip = new StatusStrip(c, !awake);
        LayoutParams sp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        sp.topMargin = Ui.dp(16); sp.rightMargin = Ui.dp(18);
        q.addView(strip, sp);

        final Achievements.Set won = Achievements.load(c, game);
        score = null;
        if (won != null && !won.items.isEmpty() && !black) {
            LinearLayout line = new LinearLayout(c);
            line.setGravity(Gravity.CENTER);
            line.addView(new Kit.Glyph(c, Art.TROPHY, Ui.SECOND), new LinearLayout.LayoutParams(Ui.dp(16), Ui.dp(16)));
            score = Ui.medium(c, line(won), 14, Ui.SECOND);
            score.setLetterSpacing(0.06f); score.setPadding(Ui.dp(10), 0, 0, 0);
            line.addView(score);
            LayoutParams ap = new LayoutParams(-1, -2, Gravity.TOP);
            ap.topMargin = below + Ui.dp(196);
            q.addView(line, ap);
        }

        // Tucked away until the screen is touched: what can be opened from here.
        LinearLayout t = new LinearLayout(c);
        t.setGravity(Gravity.CENTER);
        t.setClipChildren(false);
        // Achievements are opened from the overlay over the game now, not from down here.
        // The collectible finder (owner, 2026-12-09: "some sort of streamlined collectible finder/helper on the lower
        // screen"): what is still missing in this game, with a hint to each, a touch away while playing.
        View finder = entry(c, Art.CHECK, T.t("Collectibles"), v -> collectibles());
        t.addView(finder);
        if (host != null) {
            View session = entry(c, Art.SETTINGS, T.t("Session controls"), v -> controls(true));
            t.addView(session);
            Ui.margins(session, 12, 0, 0, 0);
        }
        LayoutParams tp = new LayoutParams(-1, Ui.dp(52), Gravity.BOTTOM);
        tp.bottomMargin = Ui.dp(26);
        q.addView(t, tp);
        tray = t;
        t.setAlpha(awake ? 1f : 0f);
        t.setTranslationY(awake ? 0 : Ui.dp(16));
        t.setVisibility(awake ? VISIBLE : INVISIBLE);

        mark.setAlpha(awake ? 1f : 0.75f);
        swap(q, animate, awake ? 1f : ASLEEP);
        panel = null;
        if (awake) { removeCallbacks(sleep); postDelayed(sleep, STAY); }
    }

    private View entry(Context c, String glyph, String name, OnClickListener click) {
        LinearLayout entry = new LinearLayout(c);
        entry.setGravity(Gravity.CENTER);
        entry.setBackground(new Plate(Plate.SECONDARY));
        entry.setPadding(Ui.dp(20), 0, Ui.dp(22), 0);
        entry.addView(new Kit.Glyph(c, glyph, Ui.SECOND), new LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)));
        TextView label = Ui.medium(c, name, 15, Ui.SECOND);
        label.setPadding(Ui.dp(10), 0, 0, 0);
        entry.addView(label);
        Kit.pressable(entry);
        entry.setOnClickListener(click);
        entry.setLayoutParams(new LinearLayout.LayoutParams(-2, Ui.dp(52)));
        return entry;
    }

    // ---- Achievements, opened beside the running game ----

    /** The player's medals for this game, risen from the bottom of the screen. Sinks to the dim with the rest. */
    private void achievements() {
        Context c = getContext();
        wall = true;
        mark.animate().alpha(0.25f).setDuration(Ui.ms(300)).start();
        FrameLayout wrap = new FrameLayout(c);
        wrap.setBackgroundColor(0xE6090707);
        LinearLayout col = Kit.column(c);
        col.setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(18));
        col.setClipChildren(false); col.setClipToPadding(false);

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(c);
        back.setBackground(new Plate(Plate.SECONDARY).cut(6));
        back.addView(new Kit.Glyph(c, Art.BACK, Ui.TEXT), new LayoutParams(Ui.dp(20), Ui.dp(20), Gravity.CENTER));
        back.setContentDescription(T.t("Back"));
        Kit.pressable(back);
        back.setOnClickListener(v -> dim(true));
        head.addView(back, new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
        LinearLayout titles = Kit.column(c);
        titles.setPadding(Ui.dp(16), 0, 0, 0);
        titles.addView(Ui.eyebrow(c, game.title.replace(":", ""), Ui.ACCENT_TEXT));
        TextView title = Ui.display(c, T.t("Achievements"), Ui.locust ? 16 : 20, Ui.TEXT);
        title.setPadding(0, Ui.dp(4), 0, 0);
        titles.addView(title);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(head);

        Achievements.Set set = Achievements.load(c, game);
        if (set == null || set.items.isEmpty()) {
            Kit.add(col, Ui.text(c, T.t("This game's achievements show up here, with their pictures, once it has been played."), 15, Ui.SECOND), -1, -2, 22);
        } else {
            head.addView(Ui.medium(c, set.unlocked + T.t(" of ") + set.items.size() + "      " + set.score + " / " + set.scoreTotal + " G", 16, Ui.SECOND));
            Kit.add(col, new Screens.Bar(c, set.unlocked / (float) set.items.size()), -1, Ui.dp(5), 12);
            ArrayList<Achievements.Item> order = AchievementsScreen.ordered(set);
            Kit.add(col, AchievementsScreen.wall(c, game, order, 3, 158, null), -1, -2, 16);
        }
        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));
        wrap.addView(scroll, Kit.fill());
        tray = null; strip = null;
        swap(wrap, false, 1f);
        if (!Ui.still()) {
            wrap.setAlpha(0f); wrap.setTranslationY(Ui.dp(60));
            wrap.animate().alpha(1f).translationY(0).setDuration(380).setInterpolator(Ui.OUT).start();
        }
        awake = true;
        removeCallbacks(sleep);
        postDelayed(sleep, STAY);
    }

    // ---- Collectibles, opened beside the running game ----

    /** This game's collectible finder. It stays up while it is being used and sinks to the dim with the rest. */
    private void collectibles() {
        Context c = getContext();
        wall = true; rest = 0.8f;
        mark.animate().alpha(0.25f).setDuration(Ui.ms(300)).start();
        FrameLayout wrap = new FrameLayout(c);
        wrap.setBackgroundColor(0xE6090707);
        LinearLayout col = Kit.column(c);
        col.setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(24));
        col.setClipChildren(false); col.setClipToPadding(false);

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(c);
        back.setBackground(new Plate(Plate.SECONDARY).cut(6));
        back.addView(new Kit.Glyph(c, Art.BACK, Ui.TEXT), new LayoutParams(Ui.dp(20), Ui.dp(20), Gravity.CENTER));
        back.setContentDescription(T.t("Back"));
        Kit.pressable(back);
        back.setOnClickListener(v -> dim(true));
        head.addView(back, new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
        LinearLayout titles = Kit.column(c);
        titles.setPadding(Ui.dp(16), 0, 0, 0);
        titles.addView(Ui.eyebrow(c, game.title.replace(":", ""), Ui.ACCENT_TEXT));
        TextView title = Ui.display(c, T.t("Collectibles"), Ui.locust ? 16 : 20, Ui.TEXT);
        title.setPadding(0, Ui.dp(4), 0, 0);
        titles.addView(title);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(head);

        final CollectiblesView list = new CollectiblesView(c, game, true);
        Kit.add(col, list, -1, -2, 14);
        final ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));
        wrap.addView(scroll, Kit.fill());
        // Where the player is comes first, when the game says where that is.
        scroll.post(() -> { if (list.here != null) scroll.scrollTo(0, Math.max(0, list.getTop() + list.here.getTop() - Ui.dp(12))); });
        tray = null; strip = null;
        swap(wrap, false, 1f);
        if (!Ui.still()) {
            wrap.setAlpha(0f); wrap.setTranslationY(Ui.dp(60));
            wrap.animate().alpha(1f).translationY(0).setDuration(380).setInterpolator(Ui.OUT).start();
        }
        awake = true;
        removeCallbacks(sleep);
        postDelayed(sleep, STAY);
    }

    // ---- Session controls ----

    void controls(boolean animate) {
        Context c = getContext();
        removeCallbacks(sleep);
        awake = true; wall = false; rest = ASLEEP;
        mark.setVisibility(VISIBLE);
        mark.setAlpha(1f);
        FrameLayout wrap = new FrameLayout(c);
        wrap.setBackgroundColor(0xF2090707);
        int side = Ui.dp(c.getResources().getConfiguration().screenWidthDp >= 480 ? 44 : 20);
        wrap.setPadding(side, Ui.dp(24), side, Ui.dp(20));
        wrap.setClipChildren(false); wrap.setClipToPadding(false);
        panel = new SessionPanel(c, game, state, stateColor, new SessionPanel.Host() {
            @Override public void resume() {
                if (Prefs.get(c).getBoolean(Prefs.LOWER_ALWAYS_CONTROLS, false)) host.resume(); else { awake = false; dim(true); host.resume(); }
            }
            @Override public void end() { host.end(); }
        });
        wrap.addView(panel, Kit.fill());
        tray = null; strip = null;
        swap(wrap, animate, 1f);
    }

    /** True if Back was used: confirmation to panel, panel or achievements to the dim state. */
    boolean back() {
        if (wall) { dim(true); return true; }
        if (panel == null) return false;
        if (panel.back()) return true;
        if (Prefs.get(getContext()).getBoolean(Prefs.LOWER_ALWAYS_CONTROLS, false)) return false;
        awake = false;
        dim(true);
        return true;
    }

    private void swap(View next, boolean animate, float alpha) {
        final View old = layer;
        addView(next, indexOfChild(unlock), Kit.fill());
        if (old != null) {
            if (animate && !Ui.still()) old.animate().alpha(0).setDuration(140).withEndAction(() -> removeView(old)).start();
            else removeView(old);
        }
        if (animate && !Ui.still()) { next.setAlpha(0); next.animate().alpha(alpha).setDuration(220).start(); }
        else next.setAlpha(alpha);
        layer = next;
    }
}
