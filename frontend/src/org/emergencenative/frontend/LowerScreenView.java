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
import android.view.ViewGroup;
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
        if (tray != null) lift(on, true);
    }

    /**
     * The tray coming up, or going down (owner, 2026-12-10: the touch "needs to feel more smooth, animated, Gears"):
     * the emblem and the lines under it rise to make room, a crimson rule draws out from the middle, and the tray's
     * plates rise into place one after another; going to sleep, the plates sink first and the rest settles after.
     */
    private void lift(boolean on, boolean animate) {
        final View t = tray;
        if (t == null) return;
        float up = on ? -liftBy() : 0f;
        ViewGroup plates = (ViewGroup) t;
        if (!animate || Ui.still()) {
            if (rise != null) rise.setTranslationY(up);
            mark.setTranslationY(up * 0.6f);
            if (rule != null) { rule.setScaleX(on ? 1f : 0f); rule.setAlpha(on ? 1f : 0f); }
            t.setVisibility(on ? VISIBLE : INVISIBLE);
            for (int i = 0; i < plates.getChildCount(); i++) { View p = plates.getChildAt(i); p.setAlpha(on ? 1f : 0f); p.setTranslationY(0); }
            if (card != null && stats != null) { stats.setAlpha(on ? 0f : 1f); stats.setTranslationY(0); }
            return;
        }
        if (card != null && stats != null) {
            // The lines under the logo sink into the card as it comes, and come back as it goes.
            stats.animate().cancel();
            if (on) stats.animate().alpha(0f).translationY(Ui.dpf(14)).setStartDelay(0).setDuration(Ui.ms(220)).setInterpolator(Ui.IN).start();
            else stats.animate().alpha(1f).translationY(0).setStartDelay(Ui.ms(320)).setDuration(Ui.ms(500)).setInterpolator(Ui.OUT).start();
        }
        if (on) {
            if (card != null) card.play(140);
            t.setVisibility(VISIBLE);
            if (rise != null) rise.animate().translationY(up).setStartDelay(0).setDuration(Ui.ms(460)).setInterpolator(Ui.OUT).start();
            mark.animate().translationY(up * 0.6f).setStartDelay(0).setDuration(Ui.ms(520)).setInterpolator(Ui.OUT).start();
            if (rule != null) {
                rule.animate().cancel();
                rule.setScaleX(0f); rule.setAlpha(1f);
                rule.animate().scaleX(1f).setStartDelay(Ui.ms(90)).setDuration(Ui.ms(520)).setInterpolator(Ui.OUT).start();
            }
            for (int i = 0; i < plates.getChildCount(); i++) {
                View p = plates.getChildAt(i);
                p.animate().cancel();
                p.setAlpha(0f); p.setTranslationY(Ui.dpf(30)); p.setScaleX(0.96f); p.setScaleY(0.96f);
                p.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setStartDelay(Ui.ms(140 + 70L * i))
                        .setDuration(Ui.ms(440)).setInterpolator(Ui.OUT).withLayer().start();
            }
        } else {
            for (int i = 0; i < plates.getChildCount(); i++) {
                View p = plates.getChildAt(i);
                p.animate().cancel();
                p.animate().alpha(0f).translationY(Ui.dpf(18)).setStartDelay(Ui.ms(40L * i)).setDuration(Ui.ms(300)).setInterpolator(Ui.IN).withLayer().start();
            }
            if (rule != null) rule.animate().scaleX(0f).alpha(0f).setStartDelay(Ui.ms(60)).setDuration(Ui.ms(320)).setInterpolator(Ui.IN).start();
            if (rise != null) rise.animate().translationY(0).setStartDelay(Ui.ms(200)).setDuration(Ui.ms(760)).setInterpolator(Ui.OUT).start();
            mark.animate().translationY(0).setStartDelay(Ui.ms(200)).setDuration(Ui.ms(820)).setInterpolator(Ui.OUT)
                    .withEndAction(() -> { if (!awake && tray == t) t.setVisibility(INVISIBLE); }).start();
        }
    }

    /**
     * How far the logo and its lines rise while the tray is up: enough for the last line to clear the rule over the
     * tray with room to spare, whatever the screen's shape (the Thor's lower screen is wider than tall). Before the
     * first layout, an estimate.
     */
    private float liftBy() {
        // With the card up, the lines under the logo give way to it (the card says the same, and more): only the logo
        // has to clear the rule. With small plates only, the lines stay and clear it too.
        View last = card != null ? logoView : stats;
        if (last == null || rule == null || last.getHeight() == 0 || rule.getTop() == 0) return Ui.dpf(card != null ? 150 : 80);
        int bottom = last.getBottom();
        if (last == stats) {
            for (int i = stats.getChildCount() - 1; i >= 0; i--) {   // the last line that is showing
                View v = stats.getChildAt(i);
                if (v.getVisibility() == VISIBLE) { bottom = stats.getTop() + v.getBottom(); break; }
            }
        }
        return Math.max(Ui.dpf(24), bottom + Ui.dpf(18) - rule.getTop());
    }

    /** The tray's collectibles card, when this game has a list; the logo under the mark. */
    private CollectibleCard card;
    private View logoView;
    /** Height of the tray when it holds the collectibles card (dp). */
    private static final int TRAY_CARD = 136;

    /** Runs once, just before the next frame is drawn: after layout, so sizes and positions are real. */
    private void whenLaidOut(Runnable r) {
        final android.view.ViewTreeObserver o = getViewTreeObserver();
        o.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                getViewTreeObserver().removeOnPreDrawListener(this);
                r.run();
                return true;
            }
        });
        invalidate();
    }

    /** The logo and the lines under the mark, which rise together; the rule over the tray. */
    private View rise, rule;
    /** The lines under the logo (counts and where the player is). */
    private LinearLayout stats;

    /** The first touch on a sleeping screen only wakes it. Every touch keeps it awake a little longer. */
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (panel != null) return false;
        if (!awake) { if (e.getActionMasked() == MotionEvent.ACTION_DOWN) wake(true); return true; }
        removeCallbacks(sleep);
        postDelayed(sleep, STAY);
        return false;
    }
    @Override public boolean onTouchEvent(MotionEvent e) { return panel == null || super.onTouchEvent(e); }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); UnlockCard.listen(unlock); watchGame(); }
    @Override protected void onDetachedFromWindow() {
        removeCallbacks(sleep); removeCallbacks(restat);
        if (watch != null) { watch.stopWatching(); watch = null; }
        super.onDetachedFromWindow();
    }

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
        // The logo and the lines under the mark, in one layer that rises with the emblem when the tray comes up.
        FrameLayout r = new FrameLayout(c);
        r.setClipChildren(false);
        q.addView(r, Kit.fill());
        rise = r;
        logoView = null;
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
                r.addView(lv, lp);
                logoView = lv;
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
                r.addView(words, wp);
                logoView = words;
            }
        }
        // The handheld's own state across the top: it fades with everything else and comes back with a touch.
        strip = new StatusStrip(c, !awake);
        LayoutParams sp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        sp.topMargin = Ui.dp(16); sp.rightMargin = Ui.dp(18);
        q.addView(strip, sp);

        // Under the logo, all in the achievement count's own style (owner, 2026-12-10: "'you are here' and the
        // collectible count on the bottom screen when it's dimmed, in the exact same style/size as achievements"):
        // the count and the collectibles found on one line, where the player is on the next.
        final Achievements.Set won = Achievements.load(c, game);
        final Collectibles.Set cs = black ? null : Collectibles.load(c, game);
        score = null; tags = null; here = null; stats = null; card = null;
        if (!black) {
            stats = Kit.column(c);
            stats.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER);
            if (won != null && !won.items.isEmpty()) {
                score = stat(c, row, Art.TROPHY, line(won));
            }
            if (cs != null && !cs.items.isEmpty()) {
                tags = stat(c, row, Art.TAG, cs.found + " / " + cs.items.size());
                if (row.getChildCount() > 1) Ui.margins(row.getChildAt(row.getChildCount() - 1), 30, 0, 0, 0);
            }
            if (row.getChildCount() > 0) stats.addView(row);
            LinearLayout at = new LinearLayout(c);
            at.setGravity(Gravity.CENTER);
            here = stat(c, at, Art.PIN, "");
            stats.addView(at);
            Ui.margins(at, 0, 12, 0, 0);
            herePlace(cs);
            if (cs != null) {
                // The lines open the finder too, once the screen is awake (the first touch only wakes it).
                stats.setOnClickListener(v -> collectibles());
                stats.setContentDescription(T.t("Collectibles"));
            }
            LayoutParams ap = new LayoutParams(-1, -2, Gravity.TOP);
            ap.topMargin = below + Ui.dp(196);
            r.addView(stats, ap);
        }

        // Tucked away until the screen is touched: what can be opened from here, on plates that rise into place.
        // Achievements are opened from the overlay over the game now, not from down here.
        LinearLayout t = new LinearLayout(c);
        t.setGravity(Gravity.CENTER);
        t.setClipChildren(false);
        t.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        int trayTall = 60;
        // The collectible finder (owner, 2026-12-09: "some sort of streamlined collectible finder/helper on the lower
        // screen"): what is still missing in this game, with a hint to each, a touch away while playing.
        card = null;
        if (cs != null && !cs.items.isEmpty()) {
            // The readout spans the screen; with a session plate too, that goes under it.
            card = new CollectibleCard(c, cs, v -> collectibles());
            t.setOrientation(LinearLayout.VERTICAL);
            t.addView(card, new LinearLayout.LayoutParams(-1, Ui.dp(TRAY_CARD)));
            trayTall = TRAY_CARD;
        }
        if (host != null) {
            View session = plate(c, Art.SETTINGS, T.t("Session"), T.t("Return or end"), v -> controls(true));
            if (card != null) {
                LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, Ui.dp(52));
                sl.topMargin = Ui.dp(8);
                t.addView(session, sl);
                trayTall += 60;
            } else t.addView(session);
        }
        rule = null;
        if (t.getChildCount() > 0) {
            LayoutParams tp = new LayoutParams(-1, Ui.dp(trayTall), Gravity.BOTTOM);
            tp.bottomMargin = Ui.dp(18);
            q.addView(t, tp);
            tray = t;
            // A thin crimson rule over the plates, drawn out from the middle as they arrive.
            View line = new View(c);
            line.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0x00E0353F, 0xFFE0353F, 0x00E0353F}));
            LayoutParams rp = new LayoutParams(Math.round(c.getResources().getDisplayMetrics().widthPixels * 0.72f), Ui.dp(2), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            rp.bottomMargin = Ui.dp(18 + trayTall + 12);
            q.addView(line, rp);
            rule = line;
        } else tray = null;
        mark.setTranslationY(0);
        if (tray != null) {
            lift(awake, false);
            // Built awake: placed again once laid out, when the real lift is known.
            if (awake) whenLaidOut(() -> { if (awake && tray == t) lift(true, false); });
        }

        mark.setAlpha(awake ? 1f : 0.75f);
        swap(q, animate, awake ? 1f : ASLEEP);
        panel = null;
        if (awake) { removeCallbacks(sleep); postDelayed(sleep, STAY); }
    }

    /** The collectibles found and where the player is, under the mark; null when not shown. */
    private TextView tags, here;

    /** One line in the achievement count's style: a 16 dp mark and the words beside it. Returns the words. */
    private static TextView stat(Context c, LinearLayout into, String glyph, String text) {
        LinearLayout line = new LinearLayout(c);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(new Kit.Glyph(c, glyph, Ui.SECOND), new LinearLayout.LayoutParams(Ui.dp(16), Ui.dp(16)));
        TextView words = Ui.medium(c, text, 14, Ui.SECOND);
        words.setLetterSpacing(0.06f); words.setPadding(Ui.dp(10), 0, 0, 0);
        line.addView(words);
        into.addView(line);
        return words;
    }

    /**
     * "Act 2 · Hornets' Nest      1 / 3": the act, the chapter's name from the list, and what is found there of what
     * it holds. Hidden while the game has not said where the player is (menus, other modes, a game without it).
     */
    private void herePlace(Collectibles.Set cs) {
        if (here == null) return;
        View line = (View) here.getParent().getParent();   // the whole line, with its gap above
        if (cs == null || cs.hereChapter <= 0) { line.setVisibility(GONE); return; }
        String name = "";
        int have = 0, all = 0;
        for (Collectibles.Item it : cs.items) {
            if (!cs.here(it)) continue;
            if (name.isEmpty()) name = it.chapterName;
            all++;
            if (it.found) have++;
        }
        String where = (cs.hereAct > 0 ? T.t("Act ") + cs.hereAct + "  ·  " : "")
                + (name.isEmpty() ? T.t("Chapter ") + cs.hereChapter : name);
        here.setText(all > 0 ? where + "      " + have + " / " + all : where);
        line.setVisibility(VISIBLE);
    }

    /** The game wrote what is found or where the player is: the lines under the mark catch up. */
    private final Runnable restat = this::restat;

    private void restat() {
        if (tags == null && here == null) return;
        Collectibles.Set cs = Collectibles.load(getContext(), game);
        if (cs == null) return;
        if (tags != null) tags.setText(cs.found + " / " + cs.items.size());
        herePlace(cs);
        // The readout in the tray says the same things in more detail: the resting screen is built again around the
        // new facts (rare: a pickup, or a new chapter).
        if (card != null && !wall && panel == null) dim(false);
    }

    /**
     * The game's two files, watched rather than polled: the system says when one is written (the games write a
     * temporary file and rename it over the old one), so the resting screen does no work of its own.
     */
    private android.os.FileObserver watch;

    private void watchGame() {
        java.io.File ext = Games.base(getContext());
        if (ext == null || game == null || watch != null) return;
        watch = new android.os.FileObserver(new java.io.File(ext, game.id).getPath(),
                android.os.FileObserver.CLOSE_WRITE | android.os.FileObserver.MOVED_TO) {
            @Override public void onEvent(int event, String path) {
                if ("collectibles.json".equals(path) || "status.json".equals(path)) {
                    removeCallbacks(restat);
                    postDelayed(restat, 250);
                }
            }
        };
        watch.startWatching();
    }

    /**
     * One of the tray's plates: the angled plate with a crimson edge, the mark, the name and a short line under it.
     * Pressed, it sinks a little, like the launcher's own buttons.
     */
    private View plate(Context c, String glyph, String name, String sub, OnClickListener click) {
        LinearLayout p = new LinearLayout(c);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setBackground(new Plate(Plate.SECONDARY).accent(Ui.BLOOD));
        p.setPadding(Ui.dp(18), 0, Ui.dp(24), 0);
        p.addView(new Kit.Glyph(c, glyph, Ui.ACCENT_TEXT), new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        LinearLayout words = Kit.column(c);
        words.setPadding(Ui.dp(14), 0, 0, 0);
        words.addView(Ui.eyebrow(c, name, Ui.TEXT));
        TextView under = Ui.text(c, sub, 13, Ui.SECOND);
        under.setPadding(0, Ui.dp(5), 0, 0);
        words.addView(under);
        p.addView(words);
        Kit.pressable(p);
        p.setOnClickListener(click);
        p.setContentDescription(name + ", " + sub);
        p.setLayoutParams(new LinearLayout.LayoutParams(-2, -1));
        p.setMinimumWidth(Ui.dp(220));
        return p;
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
        // A slim bar that stays put while the dossier scrolls under it, so the way back is always there: the back
        // plate, the game, and the word.
        LinearLayout shell = Kit.column(c);
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(18), Ui.dp(8));
        FrameLayout back = new FrameLayout(c);
        back.setBackground(new Plate(Plate.SECONDARY).cut(6));
        back.addView(new Kit.Glyph(c, Art.BACK, Ui.TEXT), new LayoutParams(Ui.dp(18), Ui.dp(18), Gravity.CENTER));
        back.setContentDescription(T.t("Back"));
        Kit.pressable(back);
        back.setOnClickListener(v -> leaveWall());
        head.addView(back, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(40)));
        TextView title = Ui.display(c, T.t("Collectibles"), Ui.locust ? 14 : 17, Ui.TEXT);
        title.setPadding(Ui.dp(14), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(Ui.eyebrow(c, game.title.replace(":", ""), Ui.ACCENT_TEXT));
        shell.addView(head);

        LinearLayout col = Kit.column(c);
        col.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(14), Ui.dp(24));
        col.setClipChildren(false); col.setClipToPadding(false);
        final CollectiblesView list = new CollectiblesView(c, game, true);
        col.addView(list);
        final ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        wrap.addView(shell, Kit.fill());
        // It opens on the count, the rail and the chapter the player is in; the rail runs in as the dossier lands.
        list.play(Ui.still() ? 0 : 300);
        // Its leading edge: a crimson line across the top that burns bright as the finder rises and cools once it lands.
        View edge = new View(c);
        edge.setBackgroundColor(Ui.BLOOD_HOT);
        wrap.addView(edge, new LayoutParams(-1, Ui.dp(3), Gravity.TOP));
        tray = null; strip = null; rise = null; rule = null;
        swap(wrap, false, 1f);
        mark.animate().translationY(0).setStartDelay(0).setDuration(Ui.ms(420)).setInterpolator(Ui.OUT).start();
        if (!Ui.still()) {
            // It rises from below the screen's edge like a shutter going up, and its rows follow it in.
            wrap.setTranslationY(getHeight() > 0 ? getHeight() : Ui.dp(600));
            wrap.animate().translationY(0).setDuration(Ui.ms(480)).setInterpolator(Ui.OUT).withLayer().start();
            edge.animate().alpha(0.35f).setStartDelay(Ui.ms(520)).setDuration(Ui.ms(600)).start();
        } else edge.setAlpha(0.35f);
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
        mark.setTranslationY(0);
        rise = null; rule = null;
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
    /** Out of the finder or the medals: it sinks back below the edge, and the resting screen is there under it. */
    private void leaveWall() {
        final View w = layer;
        if (!wall || w == null || Ui.still() || getHeight() == 0) { dim(true); return; }
        wall = false;
        mark.animate().alpha(1f).setStartDelay(0).setDuration(Ui.ms(300)).start();
        w.animate().translationY(getHeight()).setDuration(Ui.ms(340)).setInterpolator(Ui.IN).withLayer()
                .withEndAction(() -> {
                    if (layer != w) return;
                    dim(false);
                    // Back to the awake rest: the tray's plates come up again rather than simply being there.
                    if (awake && tray != null) {
                        lift(false, false);
                        final View t = tray;
                        whenLaidOut(() -> { if (awake && tray == t) lift(true, true); });
                    }
                }).start();
    }

    boolean back() {
        if (wall) { leaveWall(); return true; }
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
