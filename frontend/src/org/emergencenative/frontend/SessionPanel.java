// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Session controls for a running game: Return to game, Controller settings, More settings, End session
 * (with Keep playing as the safe default). One component, three homes: the lower screen of a dual-screen
 * handheld, the overlay over the game on the main screen, and the previews in this app.
 *
 * It owns no game state. The host says what is true ("Paused" only after the game acknowledged a pause)
 * and performs the real resume and shutdown.
 */
final class SessionPanel extends FrameLayout {
    interface Host {
        void resume();
        /** Player confirmed End session. The host waits for the save and the engine to stop. */
        void end();
        /** Test builds: close the panel and show an unlock card over the game, as a real unlock would. */
        default void testUnlock() { resume(); }
        /** "Report a problem" for this game, or null where the panel cannot open it (then Settings shows instead). */
        default Runnable report() { return null; }
        /** Gyro aim changed in the panel (already saved): hand it to the running game. Null-safe default: nothing to tell. */
        default void gyro(String mode, float gain) {}
        /** Whether the panel offers the gyro row (a running game on a device with a gyroscope). */
        default boolean gyroRow() { return false; }
        /** Whether the panel offers the collectible finder (the overlay over a game: one screen has no lower screen to show it). */
        default boolean collectiblesRow() { return false; }
        default boolean touchRow() { return false; }
        default boolean touchAllowed() { return true; }
        default void touch(boolean edit) {}
        /** Whether the panel offers the performance overlay's button (a running game). */
        default boolean perfRow() { return false; }
        /** The performance overlay was changed in the panel (already saved): hand it to the running game. */
        default void perf(int mode) {}
    }

    /** Test tools in the panel (the "Test achievement card" row). Off for public releases. */
    static final boolean TEST_TOOLS = false;   // off (owner, 2026-12-04: done testing)

    private final Games.Game game;
    private final Host host;
    private final String state;
    private final int stateColor;
    private View current;

    SessionPanel(Context c, Games.Game game, String state, int stateColor, Host host) {
        super(c);
        this.game = game; this.host = host; this.state = state; this.stateColor = stateColor;
        setClipChildren(false);
        main(false);
    }

    private LinearLayout column() {
        LinearLayout p = Kit.column(getContext());
        p.setClipChildren(false); p.setClipToPadding(false);
        p.setGravity(Gravity.CENTER_VERTICAL);
        return p;
    }

    void main(boolean animate) {
        Context c = getContext();
        LinearLayout p = column();
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Kit.Seal seal = new Kit.Seal(c, game.kind, game.tint);
        seal.tile = true;
        head.addView(seal, new LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)));
        LinearLayout names = Kit.column(c);
        names.setPadding(Ui.dp(14), 0, Ui.dp(8), 0);
        names.addView(Ui.eyebrow(c, "Emergence Native", Ui.ACCENT_TEXT));
        TextView title = Ui.display(c, game.title.replace(":", ""), 17, Ui.TEXT);
        title.setPadding(0, Ui.dp(4), 0, 0);
        names.addView(title);
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(Kit.status(c, state, stateColor, false));
        p.addView(head);

        final Achievements.Set won = Achievements.load(c, game);
        boolean medals = won != null && !won.items.isEmpty();
        // A short screen (a handheld's upper screen in landscape) cannot hold five full rows: they are all
        // scaled by the same amount so the last one never runs into the button hints under the panel.
        // Rows under the heading: Return, Brightness, Achievements beside Settings, (test card), End session, and
        // the line under them. Everything is scaled by one factor so the last row never reaches the button hints
        // below the panel on a short screen (a handheld's upper screen in landscape). The room left is what the
        // overlay keeps for its own edges, the status line and the hints.
        boolean gyro = host.gyroRow() && org.libsdl.app.GyroAim.available(c);
        // The collectible finder, where this game has a list (owner, 2026-12-24: "add 'collectibles' to the overlay
        // in-game for single screen devices"; two screens have it on the lower one).
        final Collectibles.Set finds = host.collectiblesRow() ? Collectibles.load(c, game) : null;
        boolean finder = finds != null && !finds.items.isEmpty();
        // The smaller buttons share rows, two to a row: Achievements, Collectibles, Touch controls, Report a problem.
        int halves = (medals ? 1 : 0) + (finder ? 1 : 0) + (host.touchRow() ? 1 : 0) + 1;
        int rows = 4 + (halves + 1) / 2 + (gyro ? 1 : 0) + (host.perfRow() ? 1 : 0) + (TEST_TOOLS ? 1 : 0);
        // The height this panel really has once it is laid out (any screen, one or two of them); before that, an
        // estimate from the screen. onSizeChanged builds the rows again when the real height is known.
        float room = builtFor > 0 ? builtFor / getResources().getDisplayMetrics().density
                : c.getResources().getConfiguration().screenHeightDp - 196f;
        float full = 64 + 72 + rows * 66 + 30;
        float k = Math.max(0.5f, Math.min(1f, room / full));
        int row = Math.round(56 * k), gap = Math.round(10 * k);
        View back = fit(Kit.button(c, T.t("Return to game"), Plate.PRIMARY, v -> host.resume()), k);
        Kit.add(p, back, -1, Ui.dp(Math.round(62 * k)), Math.round(16 * k));
        // The handheld's brightness, right here: no trip out of the game to the system's shade.
        Kit.add(p, new BrightnessBar(c), -1, Ui.dp(row), gap);
        // And its volume, the same way (media stream: the game's sound).
        Kit.add(p, new BrightnessBar(c, true), -1, Ui.dp(row), gap);
        // Gyro aim, tuned while playing: mode and sensitivity, live on Return (owner, 2026-12-09).
        if (gyro) Kit.add(p, new GyroBar(c, host::gyro), -1, Ui.dp(row), gap);
        // The performance overlay's level, chosen while the game waits and there on return (owner, 2026-12-27).
        if (host.perfRow()) Kit.add(p, new PerfBar(c, host::perf), -1, Ui.dp(row), gap);
        java.util.ArrayList<TextView> half = new java.util.ArrayList<>();
        // Report a problem takes the place of Settings (still a placeholder) where the host can open it: the player
        // is in the middle of the problem right now, which is when the report says most (owner, 2026-12-06).
        final Runnable report = host.report();
        TextView settings = report != null ? fit(Kit.button(c, T.t("Report a problem"), Plate.SECONDARY, v -> report.run()), k)
                : fit(Kit.button(c, T.t("Settings"), Plate.SECONDARY,
                v -> note(T.t("Controls, display and audio for this game open here in a coming version."))), k);
        if (medals) {
            // One line in a half-width button; the count is on the list it opens.
            // Read again at the press: this panel can stay built through a whole session (the lower screen's), and
            // an unlock earned since then must be on the list ("it currently says 0 achievements", 2026-12-02).
            half.add(fit(Kit.button(c, T.t("Achievements"), Plate.SECONDARY, v -> {
                Achievements.Set now = Achievements.load(c, game);
                achievements(now != null && !now.items.isEmpty() ? now : won);
            }), k));
        }
        if (finder) half.add(fit(Kit.button(c, T.t("Collectibles"), Plate.SECONDARY, v -> collectibles()), k));
        if (host.touchRow()) half.add(fit(Kit.button(c, T.t("Touch controls"), Plate.SECONDARY, v -> touchSettings()), k));
        half.add(settings);
        // Two to a row, in equal halves ("Report a problem" was cut to "REPORT A PRC" at 1.25 : 1, 2026-12-07); an
        // odd one out takes a row to itself. A label too long for its half gets smaller, never cut.
        for (int i = 0; i < half.size(); i += 2) {
            LinearLayout pair = new LinearLayout(c);
            pair.setClipChildren(false);
            pair.addView(half.get(i), new LinearLayout.LayoutParams(0, -1, 1f));
            if (i + 1 < half.size()) {
                shrinkToFit(half.get(i));
                shrinkToFit(half.get(i + 1));
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, -1, 1f);
                sp.leftMargin = Ui.dp(10);
                pair.addView(half.get(i + 1), sp);
            }
            Kit.add(p, pair, -1, Ui.dp(row), gap);
        }
        if (TEST_TOOLS)
            Kit.add(p, fit(Kit.button(c, T.t("Test achievement card"), Plate.SECONDARY, v -> host.testUnlock()), k), -1, Ui.dp(row), gap);
        TextView end = fit(Kit.button(c, T.t("End session"), Plate.DANGER, v -> confirm()), k);
        end.setGravity(Gravity.CENTER_VERTICAL);
        Kit.add(p, end, -1, Ui.dp(row), gap);
        TextView foot = Ui.text(c, T.t("Progress is saved at the game's checkpoints."), 13.5f, Ui.MUTED);
        foot.setTag("foot");
        // On a very short screen the line gives up its place before any control does.
        if (k < 0.62f) foot.setVisibility(View.GONE);
        Kit.add(p, foot, -1, -2, Math.round(10 * k));
        swap(p, animate);
        back.post(back::requestFocus);
    }

    /** Height the rows were last laid out for (pixels), 0 before the first layout. */
    private int builtFor;

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // Rebuild the main rows for the real height, once per real change (never for the confirmation or the list).
        if (h > 0 && Math.abs(h - builtFor) > Ui.dp(12) && current != null && current.findViewWithTag("foot") != null) {
            builtFor = h;
            post(() -> main(false));
        }
    }

    /** A button that takes the row height it is given: no minimum height, no padding above and below its label. */
    /** A one-line label that gets smaller rather than cut off when its half of the row is too narrow (any language). */
    static void shrinkToFit(TextView b) {
        // One line by maxLines (setSingleLine turns on horizontal scrolling, which stops Android's auto-sizing).
        b.setMaxLines(1);
        b.setHorizontallyScrolling(false);
        b.setEllipsize(null);
        // Measured by hand once laid out: Android's auto-size still cut "REPORT A PROBLEM" to "REPORT A" in the shorter
        // rows the gyro bar brings (2026-12-09). The label as drawn (capitals) must fit the button's inside width.
        final float full = b.getTextSize();
        final String plain = b.getText().toString();
        final int cut = plain.trim().lastIndexOf(' ');
        b.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            if (r - l == or - ol) return;
            if (b.getMaxLines() == 2) return;   // already on two lines
            CharSequence s = b.getTransformationMethod() != null ? b.getTransformationMethod().getTransformation(b.getText(), b) : b.getText();
            float room = (r - l) - b.getTotalPaddingLeft() - b.getTotalPaddingRight() - Ui.dpf(4);
            b.getPaint().setTextSize(full);
            float need = android.text.Layout.getDesiredWidth(s, 0, s.length(), b.getPaint());   // with the accents' own spans (French was cut)
            float size = need <= room || room <= 0 ? full : Math.max(Ui.dpf(9), full * room / need);
            // Still too long at a size one can read (French, Spanish and others, "Objets a collectionner"): two lines.
            final boolean two = need > room && full * room / need < Ui.dpf(10) && cut > 0;
            if (two) {   // the longer half decides (its share of the whole); the break is ours, or an accent could split a word
                float half = need * Math.max(cut, plain.length() - cut - 1) / plain.length() * 1.06f;
                size = Math.max(Ui.dpf(8), Math.min(Ui.dpf(11), full * room / half));
            }
            if (b.getMaxLines() != (two ? 2 : 1)) b.post(() -> {
                b.setMaxLines(two ? 2 : 1);
                b.setLineSpacing(0, two ? 0.95f : 1f);
                b.setText(two ? plain.substring(0, cut) + "\n" + plain.substring(cut + 1) : plain);
            });
            final float fitted = size;
            b.post(() -> b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, fitted));
        });
    }

    private static TextView fit(TextView b, float k) {
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(b.getPaddingLeft(), 0, b.getPaddingRight(), 0);
        if (k < 0.75f) b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, b.getTextSize() * Math.max(0.82f, k / 0.75f));
        return b;
    }

    private void touchSettings() {
        Context c = getContext();
        LinearLayout p = Kit.column(c);
        p.addView(Ui.display(c, T.t("Touch controls"), 22, Ui.TEXT));
        p.addView(TouchSettings.content(c, () -> host.touch(false), () -> host.touch(true), host.touchAllowed()), new LinearLayout.LayoutParams(-1, 0, 1));
        Kit.add(p, Kit.button(c, T.t("Done"), Plate.PRIMARY, v -> main(true)), -1, Ui.dp(48), 8);
        swap(p, false);
    }

    private void confirm() {
        Context c = getContext();
        LinearLayout p = column();
        p.addView(Ui.eyebrow(c, game.title.replace(":", ""), Ui.ACCENT_TEXT));
        Kit.add(p, Ui.display(c, T.t("End this session"), 22, Ui.TEXT), -2, -2, 8);
        Kit.add(p, Ui.text(c, T.t("The game closes after it finishes saving. Progress since the last checkpoint is not kept."), 15.5f, Ui.SECOND), -1, -2, 10);
        View keep = Kit.button(c, T.t("Keep playing"), Plate.PRIMARY, v -> main(true));
        Kit.add(p, keep, -1, Ui.dp(62), 22);
        Kit.add(p, Kit.button(c, T.t("End session"), Plate.DANGER, v -> host.end()), -1, Ui.dp(56), 10);
        swap(p, true);
        keep.post(keep::requestFocus);
    }

    /** This game's medals, inside the panel; Back returns to the controls. */
    private void achievements(Achievements.Set set) {
        Context c = getContext();
        LinearLayout p = Kit.column(c);   // clips its children: the list must stay inside its own window
        p.addView(Ui.eyebrow(c, game.title.replace(":", ""), Ui.ACCENT_TEXT));
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.BOTTOM);
        head.addView(Ui.display(c, T.t("Achievements"), 20, Ui.TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(Ui.medium(c, set.unlocked + T.t(" of ") + set.items.size() + "    " + set.score + " G", 14, Ui.SECOND));
        Kit.add(p, head, -1, -2, 6);
        Kit.add(p, new Screens.Bar(c, set.unlocked / (float) set.items.size()), -1, Ui.dp(5), 10);
        View[] first = new View[1];
        android.widget.ScrollView scroll = new android.widget.ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(28));
        scroll.addView(AchievementsScreen.wall(c, game, AchievementsScreen.ordered(set), 2, 158, first));
        Kit.add(p, scroll, -1, 0, 8);
        ((LinearLayout.LayoutParams) scroll.getLayoutParams()).weight = 1;
        swap(p, true);
        if (first[0] != null) first[0].post(first[0]::requestFocus);
    }

    /**
     * This game's collectible finder, inside the panel: the same dossier the lower screen of a two-screen handheld
     * shows beside the game, opened on the chapter being played when the game says where that is. Back returns to
     * the controls.
     */
    private void collectibles() {
        Context c = getContext();
        LinearLayout p = Kit.column(c);   // clips its children: the list must stay inside its own window
        p.addView(Ui.eyebrow(c, game.title.replace(":", ""), Ui.ACCENT_TEXT));
        Kit.add(p, Ui.display(c, T.t("Collectibles"), 20, Ui.TEXT), -2, -2, 6);
        final CollectiblesView list = new CollectiblesView(c, game, true);
        LinearLayout col = Kit.column(c);
        col.setPadding(0, Ui.dp(2), 0, Ui.dp(20));
        col.setClipChildren(false); col.setClipToPadding(false);
        col.addView(list);
        android.widget.ScrollView scroll = new android.widget.ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(Ui.dp(28));
        scroll.setClipToPadding(false);
        scroll.addView(col, new android.widget.ScrollView.LayoutParams(-1, -2));
        Kit.add(p, scroll, -1, 0, 10);
        ((LinearLayout.LayoutParams) scroll.getLayoutParams()).weight = 1;
        swap(p, true);
        list.play(Ui.still() ? 0 : 300);
        // The cursor starts in the chapter being played (its first item), so the page opens at its top with the count
        // in view; without one, on the first thing the list offers.
        final View at = list.here != null ? list.here : list.first;
        if (at != null) at.post(() -> { if (at.isAttachedToWindow() && !at.requestFocus() && list.first != null) list.first.requestFocus(); });
    }

    /**
     * The panel that holds this has finished arriving: the rows rise into place one after another. Run only
     * after the panel stops moving, so the two never animate at once.
     */
    void arrive() {
        if (current == null || Ui.still()) return;
        for (int i = 0; i < ((LinearLayout) current).getChildCount(); i++) {
            View v = ((LinearLayout) current).getChildAt(i);
            v.setAlpha(0f); v.setTranslationY(Ui.dp(10));
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 28L).setDuration(240).setInterpolator(Ui.OUT).withLayer().start();
        }
    }

    /** True if Back was used up by leaving the confirmation or the achievements. */
    boolean back() {
        // A collectible's text over the finder closes first.
        View page = getRootView() == null ? null : getRootView().findViewWithTag(CollectiblePage.OVER);
        if (page != null) { page.performClick(); return true; }
        if (current != null && current.findViewWithTag("foot") == null) { main(true); return true; }
        return false;
    }

    private void note(String text) {
        TextView foot = current == null ? null : (TextView) current.findViewWithTag("foot");
        if (foot == null) return;
        foot.setVisibility(View.VISIBLE);
        foot.setText(text);
        Ui.rise(foot, 0);
    }

    private void swap(LinearLayout next, boolean animate) {
        final View old = current;
        addView(next, new LayoutParams(-1, -1));
        if (old != null) removeView(old);
        current = next;
        if (animate) Ui.stagger(next, 30);
    }
}
