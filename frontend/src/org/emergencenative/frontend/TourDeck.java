// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The walkthrough's lower screen on a two-screen device (owner, 2026-12-06: "Reimagine the bottom screen for all of
 * this... If nothing, do a really amazing animation/splash screen"). The upper screen tells each step; this one is the
 * control deck for it, a screen of its own rather than a dim card over the library:
 *
 * - a progress strip of slanted notches, like a magazine filling round by round, with the step's count and name;
 * - the centrepiece: on the welcome, the controller's own A and B buttons (moved down from the upper screen); on a
 *   step that asks for something (a name, file access, a backup folder), that one thing as a big button that turns
 *   into a stamped check mark once done; otherwise the Crimson Omen, slammed in with a shockwave and breathing in a
 *   slow sonar pulse;
 * - the controls along the bottom as pad buttons, which are also what a finger presses: A next, B back, X for the
 *   step's action, and Skip.
 *
 * Nothing here takes the controller's focus: A always means Next, B Back and X the step's action (MainActivity routes
 * them), so a stray press can never land on the wrong thing.
 */
final class TourDeck extends FrameLayout {
    private final Backdrop bg;
    private final Notches notches;
    private final TextView count, name, act, hintNext;
    private final FrameLayout hero;
    private final LinearLayout actHint, barBack, barNext;
    private final Runnable onNext, onBack, onSkip, onAct;
    private int shown = -1;

    /** One screen: the stage underneath. The strip, the centrepiece (on the right) and the buttons lie over it. */
    private final TourStage under;
    /** One screen played on the glass: buttons for a finger instead of the pad's. */
    private final boolean glass;
    private final LinearLayout col;
    /** Where the step's own button is now: the centrepiece, or under the stage's words. */
    private FrameLayout holder;

    TourDeck(Context c, Runnable onNext, Runnable onBack, Runnable onSkip, Runnable onAct) { this(c, onNext, onBack, onSkip, onAct, null); }

    TourDeck(Context c, Runnable onNext, Runnable onBack, Runnable onSkip, Runnable onAct, TourStage under) {
        super(c);
        this.under = under;
        glass = under != null && TouchCard.wanted(c);
        this.onNext = onNext; this.onBack = onBack; this.onSkip = onSkip; this.onAct = onAct;
        if (under == null) setClickable(true);   // over the stage, presses go through to the button under its words
        setFocusable(false);
        setClipChildren(false);
        bg = new Backdrop(c);
        addView(bg, Kit.fill());

        col = Kit.column(c);
        col.setPadding(Ui.dp(28), Ui.dp(20), Ui.dp(28), Ui.dp(14));
        col.setClipChildren(false); col.setClipToPadding(false);
        // top: count, the step's name, and the notches
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        count = Ui.eyebrow(c, "", Ui.ACCENT_TEXT);
        head.addView(count, new LinearLayout.LayoutParams(-2, -2));
        name = Ui.display(c, "", Ui.locust ? 14 : 16, Ui.SECOND);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setGravity(Gravity.END);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));
        notches = new Notches(c);
        if (under == null) Kit.add(col, notches, -1, Ui.dp(16), 10);
        else {   // one slim line: the count, then the notches
            bg.setVisibility(GONE);
            name.setVisibility(GONE);
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, Ui.dp(9), 1);
            np.leftMargin = Ui.dp(16);
            head.addView(notches, np);
        }

        hero = new FrameLayout(c);
        hero.setClipChildren(false);
        holder = hero;
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, 0, 1);
        hp.gravity = Gravity.END;
        if (under != null) { hp.topMargin = Ui.dp(8); hp.bottomMargin = Ui.dp(22); }   // clear of the fissure
        col.addView(hero, hp);

        // bottom: the controls, as the pad's own buttons
        LinearLayout bar = new LinearLayout(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        TextView skip = Ui.medium(c, T.t("Skip"), 15, Ui.MUTED);
        skip.setPadding(Ui.dp(6), Ui.dp(12), Ui.dp(18), Ui.dp(12));
        skip.setOnClickListener(v -> onSkip.run());
        bar.addView(skip);
        bar.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1));
        actHint = press(c, "X", T.t("Later"), v -> onNext.run());   // shown while a step asks for something: X moves on without it
        act = (TextView) actHint.getChildAt(1);
        barBack = press(c, "B", T.t("Back"), v -> onBack.run());
        // Back, then the way on (Later or Next) in the corner, on every step. Later used to stand left of Back, so the
        // corner turned into Back on a step that asks for something: a thumb tapping on went backwards (2026-12-27).
        bar.addView(barBack);
        bar.addView(actHint);
        barNext = press(c, "A", T.t("Next"), v -> onNext.run());
        hintNext = (TextView) barNext.getChildAt(1);
        bar.addView(barNext);
        if (glass) for (View v : new View[]{actHint, barNext}) ((LinearLayout.LayoutParams) v.getLayoutParams()).leftMargin = Ui.dp(12);
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        Kit.add(col, Fit.of(bar), -1, -2, under == null ? 6 : 0);
        clear(0, 0, 0, 0);
        addView(col, Kit.fill());
    }

    /** One screen: clear of system bars and a camera cutout. */
    void clear(int l, int t, int r, int b) {
        if (under != null) col.setPadding(l + Ui.dp(48), t + Ui.dp(14), r + Ui.dp(TourStage.SIDE), b + Ui.dp(4));
    }

    /** A pad button and its word, pressable by finger. */
    private LinearLayout press(Context c, String key, String label, View.OnClickListener l) {
        LinearLayout h = new LinearLayout(c);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8));
        int s = Ui.dp(38);
        // The word is child 1 in both forms.
        h.addView(glass ? new View(c) : new PadButton(c, key), new LinearLayout.LayoutParams(glass ? 0 : PadButton.widthFor(key, s), s));
        TextView t = Ui.display(c, label, Ui.locust ? 15 : 17, Ui.TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(glass ? 0 : 10);
        if (glass) {
            h.setBackground(new Plate("A".equals(key) ? Plate.PRIMARY : Plate.SECONDARY));
            h.setPadding(Ui.dp(26), Ui.dp(4), Ui.dp(26), Ui.dp(4));
            h.setGravity(Gravity.CENTER);
        }
        h.addView(t, lp);
        h.setOnClickListener(l);
        h.setFocusable(false);
        return h;
    }

    /**
     * The bar: B Back always; then either A Next, or (a step still asking for its one thing, which A now does from
     * the big button) X Later.
     */
    private void bar(int index, boolean asking) {
        if (index == 0) return;
        barBack.setVisibility(VISIBLE);
        actHint.setVisibility(asking ? VISIBLE : GONE);
        barNext.setVisibility(asking ? GONE : VISIBLE);
    }

    /** Shows one step. {@code done}: its action has been done already. */
    void show(int index, int total, Tour.Step s, boolean done) {
        boolean moved = index != shown, forward = index > shown;
        shown = index;
        count.setText((index + 1) + T.t(" of ") + total);
        name.setText(s.title);
        notches.set(index, total);
        hintNext.setText(index == total - 1 ? T.t("Move out") : T.t("Next"));
        boolean hasAct = s.action != null && index > 0;
        bar(index, hasAct && !done);
        if (!moved) { refreshAction(s, done); return; }
        // The welcome shows A and B once, large; on Next they fly down into the bar and shrink to their place there.
        boolean leavingWelcome = index > 0 && hero.getChildCount() > 0 && hero.getChildAt(0).findViewWithTag("deck:bigA") != null;
        if (index == 0) { barBack.setVisibility(INVISIBLE); barNext.setVisibility(glass ? VISIBLE : INVISIBLE); actHint.setVisibility(GONE); }
        else if (leavingWelcome && !Ui.still()) fly(hero.getChildAt(0), hasAct && !done);
        else bar(index, hasAct && !done);

        if (under != null) {
            boolean pic = s.top != null;
            holder = pic ? under.foot : hero;
            final int mine = index;
            Runnable foot = () -> {   // with the stage's words, which change once the old ones have gone
                if (shown != mine) return;
                under.foot.removeAllViews();
                if (pic && hasAct) under.foot.addView(compact(s, s.done != null && s.done.getAsBoolean()), new LayoutParams(-1, -2));
                under.fitWords();
            };
            if (Ui.still() || index == 0) foot.run(); else postDelayed(foot, 130);
            if (pic) {
                final View gone = hero.getChildCount() > 0 ? hero.getChildAt(0) : null;
                if (gone != null && Ui.still()) hero.removeAllViews();
                else if (gone != null) gone.animate().alpha(0f).setDuration(150).withEndAction(() -> hero.removeView(gone)).start();
                return;
            }
            float share = TourStage.share(s);
            if (getWidth() > 0) { hero.getLayoutParams().width = Math.round(getWidth() * share); hero.requestLayout(); }
            else post(() -> { hero.getLayoutParams().width = Math.round(getWidth() * share); hero.requestLayout(); });
        }
        java.util.List<android.graphics.Bitmap> art = GameArt.tour(getContext());
        boolean last = index == total - 1;
        boolean big = index != 0 && !hasAct && (last || art.isEmpty());
        View piece = index == 0 ? welcome(s) : hasAct ? action(s, done) : !big ? panel(art.get(index % art.size()), forward) : omen();
        final View next = under != null && (hasAct || index == 0) ? new Shrink(getContext(), piece, true) : piece;
        if (big) hero.post(() -> {
            int[] a = new int[2], b = new int[2];
            hero.getLocationOnScreen(a); bg.getLocationOnScreen(b);
            bg.bigOmen(a[1] - b[1] + hero.getHeight() / 2f);
        });
        else bg.smallOmen();
        final View old = hero.getChildCount() > 0 ? hero.getChildAt(0) : null;
        hero.addView(next, new LayoutParams(-1, -1));
        if (Ui.still()) { if (old != null) hero.removeView(old); return; }
        if (old != null) old.animate().alpha(0f).translationX(forward ? -Ui.dpf(40) : Ui.dpf(40)).setDuration(170)
                .withEndAction(() -> hero.removeView(old)).start();
        next.setAlpha(0f);
        next.setTranslationX(forward ? Ui.dpf(48) : -Ui.dpf(48));
        next.animate().alpha(1f).translationX(0).setStartDelay(90).setDuration(360).setInterpolator(Ui.OUT).start();
        bg.shock(index == 0 ? 1.6f : 1f);
        // behind: the welcome gets the walkthrough's own piece, full and strong; later steps another piece than the panel's
        bg.art(art, index == 0 ? 0 : index + 1, index == 0 ? 0.62f : 0.36f);
    }

    /** The action came back done (a name saved, access granted): the button turns into its stamp. */
    private void refreshAction(Tour.Step s, boolean done) {
        bar(shown, s.action != null && shown > 0 && !done);
        if (holder.getChildCount() == 0) return;
        final View page = holder.getChildAt(holder.getChildCount() - 1);   // the newest: an older one may still be fading
        View v = page.findViewWithTag("deck:act");
        if (v instanceof TextView) stamp((TextView) v, s, done, true);
        View x = page.findViewWithTag("deck:a");
        if (x != null) x.setVisibility(done ? INVISIBLE : VISIBLE);
        View hint = page.findViewWithTag("deck:later");
        if (hint != null) hint.setVisibility(done || s.picked() != null ? GONE : VISIBLE);
        picked(page, s, done);
    }

    /** Pick again, on a step that has picked already (Tour sets it). */
    Runnable onChange;

    /** What was picked, under the button, and the way to pick another; hidden while nothing is picked. */
    private static void picked(View page, Tour.Step s, boolean done) {
        TextView where = page.findViewWithTag("deck:picked");
        View other = page.findViewWithTag("deck:other");
        String p = s.picked();
        if (where != null) { where.setText(p == null ? "" : T.t("Backups go to:") + " " + p); where.setVisibility(p == null ? GONE : VISIBLE); }
        if (other != null) other.setVisibility(p != null && !done ? VISIBLE : GONE);
    }

    private static void stamp(TextView b, Tour.Step s, boolean done, boolean animate) {
        b.setText(s.label(done));
        b.setBackground(new Plate(done ? Plate.GHOST : Plate.PRIMARY));
        b.setEnabled(!done);
        if (done && animate && !Ui.still()) {
            b.setScaleX(1.25f); b.setScaleY(1.25f);
            b.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
        }
    }

    // ------------------------------------------------------------------ Centrepieces

    /** The welcome: the omen slams in, and under it the pad's A and B, large. */
    private View welcome(Tour.Step s) {
        Context c = getContext();
        LinearLayout v = Kit.column(c);
        v.setGravity(Gravity.CENTER);
        v.setClipChildren(false);
        Kit.Seal seal = new Kit.Seal(c, Art.TALONS, Ui.BLOOD);
        int size = Ui.dp(under == null ? 118 : glass ? 150 : 96);
        v.addView(seal, new LinearLayout.LayoutParams(size, size));
        slam(seal);
        clearOfArt(v, seal);
        LinearLayout keys = new LinearLayout(c);
        keys.setGravity(Gravity.CENTER);
        keys.setClipChildren(false);
        LinearLayout a = big(c, "A", T.t("Next"), x -> onNext.run());
        if (!glass) a.setTag("deck:bigA");
        keys.addView(a);
        LinearLayout b = big(c, "B", T.t("Back"), x -> onBack.run());
        b.setTag("deck:bigB");
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.leftMargin = Ui.dp(36);
        keys.addView(b, bp);
        if (!glass) Kit.add(v, Fit.of(keys), -1, -2, 18);
        TextView t = Ui.text(c, T.t("Skip whenever you like."), 15, Ui.MUTED);
        Kit.add(v, t, -2, -2, 10);
        if (s.action != null) {   // Language, on the welcome
            TextView lang = Kit.button(c, s.action, Plate.SECONDARY, x -> onAct.run());
            lang.setFocusable(false);
            Kit.add(v, lang, Ui.dp(220), Ui.dp(44), 12);
        }
        return v;
    }

    /** One screen with key art behind: no omen (it lay on the faces), and the buttons low, under them. */
    private void clearOfArt(LinearLayout v, View seal) {
        if (under == null || GameArt.tour(getContext()).isEmpty()) return;
        seal.setVisibility(GONE);
        v.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        v.setPadding(0, 0, 0, Ui.dp(14));
    }

    private static LinearLayout big(Context c, String key, String label, View.OnClickListener l) {
        LinearLayout h = new LinearLayout(c);
        h.setGravity(Gravity.CENTER_VERTICAL);
        int s = Ui.dp(64);
        h.addView(new PadButton(c, key), new LinearLayout.LayoutParams(s, s));
        TextView t = Ui.display(c, label, Ui.locust ? 24 : 28, Ui.TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(14);
        h.addView(t, lp);
        if (l != null) h.setOnClickListener(l);
        h.setFocusable(false);   // clickable views take the cursor by default, and A would land on them
        return h;
    }

    /** Small pad button size over large: what the welcome's keys shrink by on their way into the bar. */
    private static final float SHRINK = 38f / 64f;

    /** The welcome's large A and B fly down into the bar, shrinking as they go; the bar's own appear as they land. */
    private void fly(View welcome, boolean asking) {
        View[][] pairs = {{welcome.findViewWithTag("deck:bigA"), barNext}, {welcome.findViewWithTag("deck:bigB"), barBack}};
        int[] me = new int[2], at = new int[2];
        getLocationInWindow(me);
        for (int i = 0; i < pairs.length; i++) {
            final View from = pairs[i][0];
            final LinearLayout to = (LinearLayout) pairs[i][1];
            final boolean toBig = i == 0 && asking;   // A lands on the big button's own A
            if (i == 0) { actHint.setVisibility(asking ? VISIBLE : GONE); barNext.setVisibility(asking ? GONE : INVISIBLE); }
            if (from == null || from.getWidth() == 0) { if (!toBig) to.setVisibility(VISIBLE); continue; }
            from.getLocationInWindow(at);
            float x0 = at[0] - me[0], y0 = at[1] - me[1];
            boolean isA = i == 0;
            final LinearLayout copy = big(getContext(), isA ? "A" : "B", isA ? T.t("Next") : T.t("Back"), null);
            copy.setClickable(false);
            addView(copy, new LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
            copy.setPivotX(0); copy.setPivotY(0);
            copy.setTranslationX(x0); copy.setTranslationY(y0);
            copy.setElevation(Ui.dpf(20));
            from.setVisibility(INVISIBLE);
            if (!toBig) to.setVisibility(INVISIBLE);
            // where it lands is read once the bar has settled (the step's change can move it)
            // after the new step has been laid out (a short wait), and where it will rest, not where its slide-in starts
            postDelayed(() -> {
            int[] m2 = new int[2], t2 = new int[2];
            getLocationInWindow(m2);
            View target = toBig && hero.getChildCount() > 0 ? hero.getChildAt(hero.getChildCount() - 1).findViewWithTag("deck:a") : to.getChildAt(0);
            if (target == null) { removeView(copy); if (!toBig) to.setVisibility(VISIBLE); return; }
            target.getLocationInWindow(t2);
            float x1 = t2[0] - m2[0], y1 = t2[1] - m2[1];
            if (toBig) { View page = hero.getChildAt(hero.getChildCount() - 1); x1 -= page.getTranslationX(); y1 -= page.getTranslationY(); }
            float k = target.getHeight() > 0 ? target.getHeight() / (float) Ui.dp(64) : SHRINK;
            if (toBig) copy.getChildAt(1).animate().alpha(0f).setDuration(220).start();   // the word goes; the button lands on its twin
            copy.animate().translationX(x1).translationY(y1).scaleX(k).scaleY(k)
                    .setStartDelay(isA ? 0 : 70).setDuration(560).setInterpolator(new android.view.animation.OvershootInterpolator(0.9f))
                    .withEndAction(() -> {
                        removeView(copy);
                        View kick = toBig ? target : to;
                        if (!toBig) to.setVisibility(VISIBLE);
                        // a small kick as it locks in
                        kick.setScaleX(1.15f); kick.setScaleY(1.15f);
                        kick.animate().scaleX(1f).scaleY(1f).setDuration(200).start();
                    }).start();
            }, 60);
        }
    }

    /** One screen, under the words: the step's one thing, with the pad's A beside it. */
    private View compact(Tour.Step s, boolean done) {
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        if (!glass && !done) {
            PadButton x = new PadButton(c, "A");
            x.setTag("deck:a");
            LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(Ui.dp(38), Ui.dp(38));
            xp.rightMargin = Ui.dp(12);
            row.addView(x, xp);
        }
        TextView b = Kit.button(c, s.action, Plate.PRIMARY, v -> onAct.run());
        b.setTag("deck:act");
        b.setFocusable(false);
        b.setMaxLines(1);   // a long label gets smaller instead of losing its second line
        b.setPadding(Ui.dp(14), 0, Ui.dp(14), 0);
        b.setAutoSizeTextTypeUniformWithConfiguration(9, Ui.locust ? 14 : 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        row.addView(b, new LinearLayout.LayoutParams(0, Ui.dp(50), 1));
        stamp(b, s, done, false);
        return row;
    }

    /** A step that asks for one thing: that thing, big, and what X does. */
    private View action(Tour.Step s, boolean done) {
        Context c = getContext();
        LinearLayout v = Kit.column(c);
        v.setGravity(Gravity.CENTER);
        v.setClipChildren(false);
        Kit.Seal seal = new Kit.Seal(c, Art.TALONS, Ui.BLOOD);
        seal.setAlpha(0.9f);
        v.addView(seal, new LinearLayout.LayoutParams(Ui.dp(72), Ui.dp(72)));
        clearOfArt(v, seal);
        TextView b = Kit.button(c, s.action, Plate.PRIMARY, x -> onAct.run());
        b.setTag("deck:act");
        b.setFocusable(false);
        b.setTextSize(Ui.locust ? 19 : 21);
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        PadButton x = new PadButton(c, "A");   // A does it: the thumb is on A while reading
        x.setTag("deck:a");
        if (!glass) row.addView(x, new LinearLayout.LayoutParams(Ui.dp(50), Ui.dp(50)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(Ui.dp(380), Ui.dp(72));
        bp.leftMargin = Ui.dp(16);
        row.addView(b, bp);
        x.setVisibility(done ? INVISIBLE : VISIBLE);
        Kit.add(v, Fit.of(row), -1, -2, 22);
        stamp(b, s, done, false);
        // How to leave it for now, said with the pad's own X
        LinearLayout later = new LinearLayout(c);
        later.setGravity(Gravity.CENTER_VERTICAL);
        later.setTag("deck:later");
        TextView l1 = Ui.text(c, T.t("Not now? Press"), 15, Ui.MUTED);
        later.addView(l1);
        LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(Ui.dp(28), Ui.dp(28));
        xp.leftMargin = Ui.dp(8); xp.rightMargin = Ui.dp(8);
        later.addView(new PadButton(c, "X"), xp);
        later.addView(Ui.text(c, T.t("to do it later."), 15, Ui.MUTED));
        later.setVisibility(done || s.picked() != null ? GONE : VISIBLE);
        if (!glass) Kit.add(v, Fit.of(later), -1, -2, 14);   // on the glass, Later is a button of its own
        if (s.chosen != null) {
            TextView where = Ui.text(c, "", 16, Ui.TEXT);
            where.setTag("deck:picked");
            where.setGravity(Gravity.CENTER);
            Kit.add(v, where, -2, -2, 12);
            TextView other = Kit.button(c, T.t("Choose another folder"), Plate.GHOST, z -> { if (onChange != null) onChange.run(); });
            other.setTag("deck:other");
            other.setFocusable(false);
            other.setSingleLine(true);   // in the display face it wrapped and was cut in half (Thor, 2026-12-06)
            other.setPadding(Ui.dp(22), 0, Ui.dp(22), 0);
            other.setLayoutParams(new LinearLayout.LayoutParams(-2, Ui.dp(44)));
            Kit.add(v, Fit.of(other), -1, -2, 8);
            picked(v, s, done);
        }
        return v;
    }

    /** Nothing to do here but read above: the omen, large, slammed in, breathing in the sonar's pulse. */
    private View omen() {
        Context c = getContext();
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        Kit.Seal seal = new Kit.Seal(c, Art.TALONS, Ui.BLOOD);
        f.addView(seal, new LayoutParams(Ui.dp(170), Ui.dp(170), Gravity.CENTER));
        slam(seal);
        // No swelling: it sits still once slammed in, while the iron behind it cracks open slowly (Backdrop).
        // Owner, 2026-12-06: "the pulse heartbeat thing on the lower screen I don't love... a better sort of slow creep".
        return f;
    }

    /**
     * A step to read above: a piece of the games' key art in a wide steel frame, sliding in from the side the step
     * came from, then drifting slowly (Ken Burns), a glint running across its face as it lands.
     */
    private View panel(android.graphics.Bitmap b, boolean forward) {
        Context c = getContext();
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        ArtPanel p = new ArtPanel(c, b);
        p.setElevation(Ui.dpf(14));
        f.addView(p, new LayoutParams(-1, -1, Gravity.CENTER));
        f.setPadding(Ui.dp(4), Ui.dp(14), Ui.dp(4), Ui.dp(10));
        if (!Ui.still()) {
            p.setRotation(forward ? 4f : -4f); p.setScaleX(0.86f); p.setScaleY(0.86f);
            p.animate().rotation(0f).scaleX(1f).scaleY(1f).setStartDelay(80).setDuration(520)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f)).start();
        }
        return f;
    }

    private static final class ArtPanel extends View {
        private final android.graphics.Bitmap b;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path frame = new Path();
        private final android.graphics.Matrix m = new android.graphics.Matrix();
        private final long t0 = SystemClock.uptimeMillis();
        ArtPanel(Context c, android.graphics.Bitmap b) { super(c); this.b = b; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cut = Ui.dpf(26);
            long age = SystemClock.uptimeMillis() - t0;
            // a frame with two cut corners, like a plate of armour
            frame.reset();
            frame.moveTo(cut, 0); frame.lineTo(w, 0); frame.lineTo(w, h - cut); frame.lineTo(w - cut, h); frame.lineTo(0, h); frame.lineTo(0, cut); frame.close();
            c.save();
            c.clipPath(frame);
            float drift = Ui.still() ? 0.5f : (age % 24000) / 24000f;
            float zoom = 1.04f + 0.12f * (0.5f - 0.5f * (float) Math.cos(drift * Math.PI * 2));
            float scale = Math.max(w / b.getWidth(), h / b.getHeight()) * zoom;
            float pan = (float) Math.sin(drift * Math.PI * 2) * (b.getWidth() * scale - w) * 0.45f;
            m.reset(); m.setScale(scale, scale);
            m.postTranslate((w - b.getWidth() * scale) / 2f + pan, (h - b.getHeight() * scale) * 0.4f);
            p.setShader(null); p.setAlpha(255);
            c.drawBitmap(b, m, p);
            // a little shade to the bottom edge, and a blood wash from the corners
            p.setShader(new LinearGradient(0, h * 0.55f, 0, h, 0x00000000, 0xB0050404, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(new RadialGradient(w / 2f, h / 2f, Math.max(w, h) * 0.7f, 0x00000000, 0x668E1712, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            // the glint: one bright band across, as it lands, then every nine seconds
            float g = Ui.still() ? -1f : ((age - 350) % 9000) / 900f;
            if (age > 350 && g >= 0 && g < 1) {
                float x = -w * 0.4f + g * w * 1.8f;
                p.setShader(new LinearGradient(x - Ui.dpf(70), 0, x + Ui.dpf(70), Ui.dpf(60), new int[]{0x00FFFFFF, 0x30FFE6D0, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
            }
            p.setShader(null);
            c.restore();
            // steel edge, red on the cut corners
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2));
            p.setColor(0xFF4A3B38);
            c.drawPath(frame, p);
            p.setColor(0xFFC8321F); p.setStrokeWidth(Ui.dpf(3));
            c.drawLine(0, cut, cut, 0, p);
            c.drawLine(w - cut, h, w, h - cut, p);
            p.setStyle(Paint.Style.FILL);
            if (!Ui.still()) Ui.nextFrame(this);
        }
    }
    /** In from large and faint, landing hard with a little bounce. */
    private static void slam(View v) {
        if (Ui.still()) return;
        v.setScaleX(1.9f); v.setScaleY(1.9f); v.setAlpha(0f);
        v.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(60).setDuration(420)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f)).start();
    }

    // ------------------------------------------------------------------ Drawing

    /** Slanted notches, filled up to the step, the current one burning. */
    private static final class Notches extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int at, total = 1;
        private float shown = -1;
        private long changed;
        Notches(Context c) { super(c); }
        void set(int at, int total) {
            if (shown < 0) shown = at;
            this.at = at; this.total = Math.max(1, total);
            changed = SystemClock.uptimeMillis();
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), gap = Ui.dpf(5), slant = h * 0.55f;
            float cell = (w - slant - gap * (total - 1)) / total;
            // ease the fill towards the step
            if (!Ui.still() && Math.abs(shown - at) > 0.01f) { shown += (at - shown) * 0.22f; postInvalidateOnAnimation(); } else shown = at;
            float pulse = Ui.still() ? 1f : 0.65f + 0.35f * (float) Math.sin((SystemClock.uptimeMillis() - changed) / 260.0);
            for (int i = 0; i < total; i++) {
                float x = i * (cell + gap);
                path.reset();
                path.moveTo(x + slant, 0); path.lineTo(x + slant + cell, 0); path.lineTo(x + cell, h); path.lineTo(x, h); path.close();
                float fill = Math.max(0f, Math.min(1f, shown + 1 - i));
                if (i == at) { p.setStyle(Paint.Style.FILL); p.setColor(Ui.alpha(0xFFFF5A3C, pulse)); }
                else if (fill >= 1f) { p.setStyle(Paint.Style.FILL); p.setColor(0xFFB3261C); }
                else { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1.5f)); p.setColor(0x665A4744); }
                c.drawPath(path, p);
            }
            if (!Ui.still()) Ui.nextFrame(this);
        }
    }

    /**
     * Black iron with a red glow at its heart, a sonar ring going out from the centre every couple of seconds, a
     * shockwave on every step, and embers rising. One frame every 33 ms while it is on screen; still with Reduce motion.
     */
    private static final class Backdrop extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] ex = new float[22], ey = new float[22], es = new float[22];
        private final long t0 = SystemClock.uptimeMillis();
        private long shockAt = -10000;
        private float shockSize = 1f, phase;
        private long lastFrame;
        Backdrop(Context c) {
            super(c);
            java.util.Random r = new java.util.Random(11);
            for (int i = 0; i < ex.length; i++) { ex[i] = r.nextFloat(); ey[i] = r.nextFloat(); es[i] = 0.4f + r.nextFloat(); }
        }
        void shock(float size) { shockAt = SystemClock.uptimeMillis(); shockSize = size; invalidate(); }

        // The games' own key art (from the player's disc or the launcher's artwork), drifting slowly behind the iron,
        // darkened and blood-tinted; a step change cross-fades to the next game.
        private java.util.List<android.graphics.Bitmap> art = new java.util.ArrayList<>();
        private int artNow = -1, artWas = -1;
        private float artAlpha = 0.4f, artAlphaWas = 0.4f;
        private long artAt;
        private final android.graphics.Matrix m = new android.graphics.Matrix();
        private final Paint ap = new Paint(Paint.FILTER_BITMAP_FLAG);
        void art(java.util.List<android.graphics.Bitmap> pieces, int which, float alpha) {
            art = pieces;
            if (art.isEmpty()) { artNow = -1; return; }
            int want = which % art.size();
            if (want == artNow && alpha == artAlpha) return;
            artWas = artNow; artAlphaWas = artAlpha; artNow = want; artAlpha = alpha; artAt = SystemClock.uptimeMillis();
            invalidate();
        }
        private void drawArt(Canvas c, int i, float alpha, long now) {
            if (i < 0 || i >= art.size() || alpha <= 0) return;
            android.graphics.Bitmap b = art.get(i);
            float w = getWidth(), h = getHeight();
            float drift = Ui.still() ? 0f : ((now - t0) % 16000) / 16000f;
            float scale = Math.max(w / b.getWidth(), h / b.getHeight()) * (1.08f + 0.10f * drift);
            m.reset();
            m.setScale(scale, scale);
            m.postTranslate((w - b.getWidth() * scale) / 2f - drift * Ui.dpf(30), (h - b.getHeight() * scale) * 0.35f);
            ap.setAlpha(Math.round(255 * alpha));
            c.drawBitmap(b, m, ap);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h * 0.52f;
            long now = SystemClock.uptimeMillis();
            p.setStyle(Paint.Style.FILL); p.setColor(0xFFFFFFFF);
            p.setShader(new LinearGradient(0, 0, 0, h, 0xFF0C0909, 0xFF050404, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            // key art underneath, then iron over it again so the art reads as a memory, not a picture
            if (artNow >= 0) {
                float fade = Ui.still() ? 1f : Math.min(1f, (now - artAt) / 900f);
                drawArt(c, artWas, artAlphaWas * (1f - fade), now);
                drawArt(c, artNow, artAlpha * fade, now);
                p.setColor(0xFFFFFFFF);
                p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xE00A0707, 0x8C120808, 0xF0050404}, null, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                p.setShader(new RadialGradient(cx, cy, Math.max(w, h) * 0.75f, 0x00000000, 0xD0000000, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, p);
                p.setShader(null);
            }
            // The glow drifts, it does not beat: one slow swell every twenty seconds or so, never quite regular.
            double ts = (now - t0) / 1000.0;
            float drift = Ui.still() ? 0.8f : 0.72f + 0.14f * (float) Math.sin(ts * 0.31) + 0.07f * (float) Math.sin(ts * 0.113 + 1.7);
            p.setShader(new RadialGradient(cx, cy, Math.max(w, h) * 0.55f, Ui.alpha(0xFF8E1712, 0.55f * drift), 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            drawPlates(c, w, h);
            drawCracks(c, cx, cy, w, h, now);
            drawAsh(c, w, h, now);
            if (!Ui.still()) {
                float reach = Math.max(w, h) * 0.6f;
                // the shockwave of a step change: fast, wide and bright
                float s = (now - shockAt) / 700f;
                if (s >= 0 && s < 1) {
                    float e = 1f - (1f - s) * (1f - s);
                    ring(c, cx, cy, Ui.dpf(40) + e * reach * shockSize, (1f - s) * 0.9f, Ui.dpf(3 + 6 * (1 - s)));
                    p.setColor(Ui.alpha(0xFFFF7A3A, (1f - s) * 0.18f));
                    c.drawCircle(cx, cy, Ui.dpf(40) + e * reach * 0.5f, p);
                }
                // embers, a burst of speed after a shockwave
                float sec = (now - t0) / 1000f, boost = s >= 0 && s < 1 ? 1f + 2.5f * (1f - s) : 1f;
                float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1000f);
                lastFrame = now;
                phase += dt * boost;
                for (int i = 0; i < ex.length; i++) {
                    float kk = (phase * 0.06f * es[i] + ey[i]) % 1f;
                    float x = ex[i] * w + (float) Math.sin(sec * es[i] + i) * Ui.dpf(10), y = h * (1f - kk);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Ui.alpha(0xFFFF7A3A, 0.6f * (1f - kk)));
                    c.drawCircle(x, y, Ui.dpf(1.1f + es[i]), p);
                }
                Ui.nextFrame(this);
            }
        }

        // ---- COG plate: two riveted seams, as on a Centaur's hull or a bunker door; barely there ----
        private void drawPlates(Canvas c, float w, float h) {
            float gap = Ui.dpf(46);
            for (float y : new float[]{h * 0.16f, h * 0.84f}) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x66000000); c.drawRect(0, y, w, y + Ui.dpf(2), p);          // the seam's shadow
                p.setColor(0x12FFFFFF); c.drawRect(0, y - Ui.dpf(1), w, y, p);          // its lit upper lip
                for (float x = gap / 2f; x < w; x += gap) {
                    float ry = y + (y < h / 2 ? -Ui.dpf(7) : Ui.dpf(9));
                    p.setColor(0x55000000); c.drawCircle(x + Ui.dpf(0.8f), ry + Ui.dpf(0.8f), Ui.dpf(2.6f), p);
                    p.setColor(0xFF1A1514); c.drawCircle(x, ry, Ui.dpf(2.4f), p);
                    p.setColor(0x1FFFFFFF); c.drawCircle(x - Ui.dpf(0.7f), ry - Ui.dpf(0.7f), Ui.dpf(0.9f), p);
                }
            }
        }

        // ---- Ash, drifting down as after a Hammer of Dawn strike, against the embers going up ----
        private final float[] ax = new float[16], ay = new float[16], as = new float[16];
        { java.util.Random r = new java.util.Random(23); for (int i = 0; i < ax.length; i++) { ax[i] = r.nextFloat(); ay[i] = r.nextFloat(); as[i] = 0.5f + r.nextFloat(); } }
        private void drawAsh(Canvas c, float w, float h, long now) {
            if (Ui.still()) return;
            float sec = (now - t0) / 1000f;
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < ax.length; i++) {
                float k = (sec * 0.018f * as[i] + ay[i]) % 1f;
                float x = (ax[i] + k * 0.12f) % 1f * w + (float) Math.sin(sec * 0.7f * as[i] + i * 1.3f) * Ui.dpf(14);
                float y = h * k;
                float fade = Math.min(1f, Math.min(k, 1f - k) * 6f);
                p.setColor(Ui.alpha(0xFF8A817C, 0.28f * fade));
                float s = Ui.dpf(0.9f + as[i] * 0.9f);
                c.drawRect(x - s, y - s * 0.5f, x + s, y + s * 0.5f, p);   // a flake, not a dot
            }
        }

        // ---- The creep: Emergence Day in the iron, cracks opening from behind the omen ----
        // Each crack starts at the omen's rim and works outward over about forty seconds in short angry zigzags,
        // a wide black gash at its root narrowing to a hairline at its tip, molten inside, splitting once. It holds,
        // cools to a dull ember and fades while a new one opens elsewhere. Staggered, so there is always one moving
        // and never a beat to them; they die away before the button bar. Reduce motion: drawn once, half grown.
        private static final int CRACKS = 5, POINTS = 18, BRANCH = 7;
        private final float[][] crackX = new float[CRACKS][POINTS], crackY = new float[CRACKS][POINTS];
        private final float[][] branchX = new float[CRACKS][BRANCH], branchY = new float[CRACKS][BRANCH];
        private final int[] branchAt = new int[CRACKS], crackRound = new int[CRACKS];
        private final boolean[] shaped = new boolean[CRACKS];
        private static final float GROW = 40f, HOLD = 8f, FADE = 6f, CYCLE = GROW + HOLD + FADE;

        /** Where the omen sits on the deck's own steps: the cracks open from behind it. */
        private float originY() { return getHeight() * 0.335f; }
        /** The large omen of a reading step (the last one): cracks open from behind it, scaled to it, and may run lower. */
        private float omenY = -1f, omenScale = 1f, fadeBottom = 0.47f;
        void bigOmen(float y) { omenY = y; omenScale = 1.6f; fadeBottom = 0.84f; invalidate(); }
        void smallOmen() { omenY = -1f; omenScale = 1f; fadeBottom = 0.47f; invalidate(); }

        private void zig(java.util.Random r, float[] xs, float[] ys, int from, double a, float x, float y, float step0) {
            double dir = a;
            for (int k = from; k < xs.length; k++) {
                xs[k] = x; ys[k] = y;
                // Fractured iron: straight-ish runs of uneven length, a break in direction now and then (sometimes
                // a sharp one), pulled back toward the crack's heading so it keeps going out. No rhythm to it.
                float roll = r.nextFloat();
                if (roll < 0.18f) dir += (r.nextBoolean() ? 1 : -1) * (0.6 + r.nextFloat() * 0.5);        // a sharp break
                else if (roll < 0.7f) dir += (r.nextFloat() - 0.5f) * 0.45f;                            // a slight bend
                dir += (a - dir) * 0.35;
                float step = step0 * (0.4f + r.nextFloat() * 1.6f);
                x += (float) Math.cos(dir) * step; y += (float) Math.sin(dir) * step;
            }
        }

        private void shape(int i, int round) {
            java.util.Random r = new java.util.Random(31L * i + 977L * round + 5);
            // Headings around the omen, but never straight down through the step's words (40 to 140 degrees, y down);
            // they also die away above the buttons (QA 2026-12-06: one ran through A NEXT).
            // (A heading in that band is turned out to the nearer edge. It must not be drawn again until it falls
            // outside: for some cracks and rounds every draw falls inside, and that froze the launcher, 2026-12-06.)
            double a = (i + 0.15f + r.nextFloat() * 0.7f) * (Math.PI * 2 / CRACKS) + round * 0.9;
            a %= Math.PI * 2;
            double lo = Math.toRadians(40), hi = Math.toRadians(140);
            if (a > lo && a < hi) a = a - lo < hi - a ? lo - r.nextFloat() * 0.25 : hi + r.nextFloat() * 0.25;
            float rad = 0.085f;
            zig(r, crackX[i], crackY[i], 0, a, (float) Math.cos(a) * rad, (float) Math.sin(a) * rad, 0.022f);
            branchAt[i] = 6 + r.nextInt(10);
            double b = a + (r.nextBoolean() ? 1 : -1) * (0.7f + r.nextFloat() * 0.5f);
            zig(r, branchX[i], branchY[i], 0, b, crackX[i][branchAt[i]], crackY[i][branchAt[i]], 0.016f);
            crackRound[i] = round;
            shaped[i] = true;
        }

        private void drawCracks(Canvas c, float cx, float cy0, float w, float h, long now) {
            float cy = omenY >= 0 ? omenY : originY();
            float unit = Math.min(w, h) * 1.25f * omenScale;
            float sec = Ui.still() ? 0f : (now - t0) / 1000f;
            for (int i = 0; i < CRACKS; i++) {
                float local = sec + i * (CYCLE / CRACKS) + 4f;
                int round = (int) (local / CYCLE);
                float t = Ui.still() ? GROW * 0.5f : local - round * CYCLE;
                if (!shaped[i] || crackRound[i] != round) shape(i, round);
                float grown = Math.min(1f, t / GROW);
                grown = grown * grown * (3f - 2f * grown);
                float heat = t < GROW ? 1f : t < GROW + HOLD ? 1f - 0.5f * (t - GROW) / HOLD : 0.5f * Math.max(0f, 1f - (t - GROW - HOLD) / FADE);
                if (heat <= 0f) continue;
                float tip = grown * (POINTS - 1);
                line(c, crackX[i], crackY[i], tip, cx, cy, unit, h, heat, 1f);
                float btip = (tip - branchAt[i]) * 0.7f;
                if (btip > 0) line(c, branchX[i], branchY[i], Math.min(BRANCH - 1, btip), cx, cy, unit, h, heat, 0.6f);
            }
        }

        /** One crack up to its growing tip (a fractional point index), segment by segment so it can taper. */
        private void line(Canvas c, float[] xs, float[] ys, float tip, float cx, float cy, float unit, float h, float heat, float weight) {
            int n = xs.length;
            p.setStrokeCap(Paint.Cap.ROUND);
            float tx = 0, ty = 0;
            for (int pass = 0; pass < 3; pass++) {
                p.setStyle(Paint.Style.STROKE);
                for (int k = 0; k < n - 1 && k < tip; k++) {
                    float f = Math.min(1f, tip - k);
                    float x0 = cx + xs[k] * unit, y0 = cy + ys[k] * unit;
                    float x1 = cx + (xs[k] + (xs[k + 1] - xs[k]) * f) * unit, y1 = cy + (ys[k] + (ys[k + 1] - ys[k]) * f) * unit;
                    // dies away before the button bar and off the top
                    float edge = Math.max(0f, Math.min(1f, Math.min((h * fadeBottom - y1) / (h * 0.09f), (y1 - h * 0.15f) / (h * 0.08f))));
                    if (edge <= 0f) continue;
                    float taper = weight * (1.15f - (float) k / n);   // wide at the root, a hairline at the tip
                    if (pass == 0) { p.setStrokeWidth(Ui.dpf(6.5f * taper)); p.setColor(Ui.alpha(0xFF000000, 0.7f * Math.min(1f, heat * 2f) * edge)); }
                    else if (pass == 1) { p.setStrokeWidth(Ui.dpf(3.6f * taper)); p.setColor(Ui.alpha(0xFF7A1410, 0.55f * heat * edge)); }
                    else { p.setStrokeWidth(Ui.dpf(Math.max(0.7f, 1.5f * taper))); p.setColor(Ui.alpha(Ui.mix(0xFF9E2218, 0xFFFF7A3A, heat), 0.85f * heat * edge)); }
                    c.drawLine(x0, y0, x1, y1, p);
                    tx = x1; ty = y1;
                }
            }
            p.setStyle(Paint.Style.FILL);
            if (heat >= 1f && tip > 0.5f && ty < h * (fadeBottom - 0.02f)) {   // the hot point where it is still opening
                p.setColor(Ui.alpha(0xFFFFC46A, 0.85f));
                c.drawCircle(tx, ty, Ui.dpf(1.8f * weight), p);
                p.setColor(Ui.alpha(0xFFFF5A2A, 0.16f));
                c.drawCircle(tx, ty, Ui.dpf(8f * weight), p);
            }
        }
        private void ring(Canvas c, float cx, float cy, float r, float a, float width) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(width);
            p.setColor(Ui.alpha(0xFFE0301E, Math.max(0f, a)));
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.FILL);
        }
    }
}
