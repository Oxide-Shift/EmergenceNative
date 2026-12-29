// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared components. Touch targets are at least 48 dp; the primary action is 56 dp. */
final class Kit {

    /** Controls sink slightly under a press and come back with weight. */
    static void pressable(View v) {
        v.setFocusable(true);
        v.setClickable(true);
        v.setDefaultFocusHighlightEnabled(false); // the focus ring is the highlight
        if (Ui.still()) return;
        StateListAnimator s = new StateListAnimator();
        s.addState(new int[]{android.R.attr.state_pressed}, scale(v, 0.965f, 70));
        s.addState(new int[]{}, scale(v, 1f, 260));
        v.setStateListAnimator(s);
    }

    private static AnimatorSet scale(View v, float to, long ms) {
        AnimatorSet set = new AnimatorSet();
        set.playTogether(ObjectAnimator.ofFloat(v, View.SCALE_X, to), ObjectAnimator.ofFloat(v, View.SCALE_Y, to));
        set.setDuration(ms);
        set.setInterpolator(Ui.OUT);
        return set;
    }

    /**
     * Buttons side by side never run past the edge of a narrow screen: a row whose labels need more than the room gets
     * tighter buttons first and then smaller letters (release check, 2026-12-28: a 720 x 720 handheld).
     */
    static void fitRow(LinearLayout row, int room) {
        for (int pass = 0; pass < 6; pass++) {
            int need = 0;
            for (int i = 0; i < row.getChildCount(); i++) {
                View k = row.getChildAt(i);
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) k.getLayoutParams();
                if (k.getVisibility() == View.GONE) continue;
                need += lp.leftMargin + lp.rightMargin;
                if (lp.width > 0) need += lp.width;
                else if (lp.width == -2) { k.measure(0, 0); need += k.getMeasuredWidth(); }
            }
            if (need <= room) return;
            for (int i = 0; i < row.getChildCount(); i++) {
                if (!(row.getChildAt(i) instanceof TextView) || row.getChildAt(i).getLayoutParams().width != -2) continue;
                TextView t = (TextView) row.getChildAt(i);
                t.setMinWidth(0); t.setMinimumWidth(0);
                if (pass == 0) t.setPadding(Math.min(t.getPaddingLeft(), Ui.dp(13)), t.getPaddingTop(), Math.min(t.getPaddingRight(), Ui.dp(13)), t.getPaddingBottom());
                else t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.getTextSize() * Math.max(0.88f, room / (float) need));
            }
        }
    }

    /** {@link #fitRow} for every row of buttons in a dialog. */
    static void fitRows(View v, int room) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        int buttons = 0;
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i) instanceof TextView && g.getChildAt(i).isClickable()) buttons++;
        if (g instanceof LinearLayout && ((LinearLayout) g).getOrientation() == LinearLayout.HORIZONTAL && buttons > 1) { fitRow((LinearLayout) g, room); return; }
        for (int i = 0; i < g.getChildCount(); i++) fitRows(g.getChildAt(i), room);
    }

    static TextView button(Context c, String label, int style, View.OnClickListener click) {
        // A heading-face label: accents painted on, other alphabets in the plain heavy face (Ui.DisplayText),
        // and it stays right when the label is changed later ("Next" becoming "Start").
        TextView v = Ui.display(c, label, 14, style == Plate.DANGER ? Ui.ACCENT_TEXT : Ui.TEXT);
        boolean own = !Ui.locust || Ui.locustCan(label);
        v.setTextSize(!Ui.locust ? 17 : own ? 13.5f : 16);
        v.setLetterSpacing(!Ui.locust ? 0.06f : own ? 0.03f : 0.05f);
        v.setLineSpacing(0, 1.18f);
        v.setGravity(Gravity.CENTER);
        v.setBackground(new Plate(style));
        v.setMinHeight(Ui.dp(style == Plate.PRIMARY ? 56 : 52));
        v.setMinWidth(Ui.dp(style == Plate.PRIMARY ? 168 : 112));
        v.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), Ui.dp(12));
        pressable(v);
        // A choice that cannot be undone has its own sound (UiFeedback).
        v.setOnClickListener(style == Plate.DANGER && click != null ? x -> { UiFeedback.danger(c); click.onClick(x); } : click);
        return v;
    }

    /** Title, supporting line and a trailing value or chevron. */
    static LinearLayout row(Context c, String glyph, String title, String sub, String value, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(new Plate(Plate.ROW));
        r.setMinimumHeight(Ui.dp(58));
        r.setPadding(Ui.dp(16), Ui.dp(9), Ui.dp(14), Ui.dp(9));
        if (glyph != null) {
            Glyph g = new Glyph(c, glyph, Ui.MUTED);
            r.addView(g, new LinearLayout.LayoutParams(Ui.dp(22), Ui.dp(22)));
            Ui.margins(g, 0, 0, 14, 0);
        }
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.medium(c, title, 16, Ui.TEXT));
        if (sub != null) {
            TextView s = Ui.text(c, sub, 13.5f, Ui.MUTED);
            s.setPadding(0, Ui.dp(3), 0, 0);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (value != null) {
            TextView v = Ui.text(c, value, 14, Ui.SECOND);
            v.setPadding(Ui.dp(12), 0, Ui.dp(4), 0);
            r.addView(v);
        }
        if (click != null) {
            Glyph g = new Glyph(c, Art.CHEVRON, Ui.MUTED);
            r.addView(g, new LinearLayout.LayoutParams(Ui.dp(16), Ui.dp(16)));
            pressable(r);
            r.setOnClickListener(click);
        }
        return r;
    }

    static LinearLayout toggle(Context c, String title, String sub, String pref, boolean def, Runnable changed) {
        LinearLayout r = row(c, null, title, sub, null, null);
        Toggle t = new Toggle(c);
        t.set(Prefs.get(c).getBoolean(pref, def), false);
        // A gap before the switch: long lines under the title ran right up to it.
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(Ui.dp(52), Ui.dp(30));
        tp.leftMargin = Ui.dp(14);
        r.addView(t, tp);
        pressable(r);
        r.setOnClickListener(v -> {
            boolean on = !t.on;
            Prefs.get(c).edit().putBoolean(pref, on).apply();
            t.set(on, true);
            UiFeedback.switched(c, on);
            r.setContentDescription(title + (on ? T.t(", on") : T.t(", off")));
            if (changed != null) changed.run();
        });
        r.setContentDescription(title + (t.on ? T.t(", on") : T.t(", off")));
        return r;
    }

    /**
     * A setting with a handful of answers, all of them on the row: the one in use is the red one. No list to open
     * and step through (owner, 2026-12-08: settings should be "EASY").
     */
    static LinearLayout choice(Context c, String title, String sub, String[] labels, int selected, final java.util.function.IntConsumer pick) {
        LinearLayout r = column(c);
        r.setBackground(new Plate(Plate.ROW));
        r.setPadding(Ui.dp(16), Ui.dp(11), Ui.dp(14), Ui.dp(12));
        r.setClipChildren(false);
        r.addView(Ui.medium(c, title, 16, Ui.TEXT));
        if (sub != null) {
            TextView s = Ui.text(c, sub, 13.5f, Ui.MUTED);
            s.setPadding(0, Ui.dp(3), 0, 0);
            r.addView(s);
        }
        LinearLayout chips = new LinearLayout(c);
        chips.setClipChildren(false);
        for (int i = 0; i < labels.length; i++) {
            final int at = i;
            final boolean on = i == selected;
            TextView t = Ui.medium(c, labels[i], 14.5f, on ? 0xFFFFFFFF : Ui.TEXT);
            t.setGravity(Gravity.CENTER);
            SessionPanel.shrinkToFit(t);   // one line, smaller before it is cut (Spanish, 2026-12-27)
            t.setBackground(new Plate(on ? Plate.PRIMARY : Plate.SECONDARY).cut(6));
            t.setMinHeight(Ui.dp(44));
            t.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12), Ui.dp(7));
            t.setContentDescription(title + ", " + labels[i] + (on ? T.t(", in use") : ""));
            pressable(t);
            t.setOnClickListener(v -> { if (!on) { UiFeedback.switched(c, true); pick.accept(at); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) lp.leftMargin = Ui.dp(8);
            chips.addView(t, lp);
        }
        add(r, chips, -1, -2, 10);
        // The row itself takes no cursor: the answers do, starting on the one in use.
        r.setFocusable(false);
        r.setTag(chips.getChildAt(Math.max(0, Math.min(labels.length - 1, selected))));
        return r;
    }

    private static android.graphics.Bitmap markBitmap;

    /**
     * Emergence Native's own seal, small, for the head of every section (owner, 2026-12-08: "don't lose the
     * icons/logo for Emergence Native"). Cut from the project's logo, which ships with the app; null if unreadable.
     */
    static View mark(Context c, int dp) {
        if (markBitmap == null) {
            try (java.io.InputStream in = c.getAssets().open("brand/logo.png")) {
                android.graphics.Bitmap logo = android.graphics.BitmapFactory.decodeStream(in);
                if (logo != null) {
                    int side = Math.min(logo.getHeight(), logo.getWidth());
                    android.graphics.Bitmap seal = android.graphics.Bitmap.createBitmap(logo, 0, 0, side, side);
                    markBitmap = android.graphics.Bitmap.createScaledBitmap(seal, 160, 160, true);
                    if (seal != markBitmap) seal.recycle();
                    if (logo != seal) logo.recycle();
                }
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) { markBitmap = null; }
        }
        if (markBitmap == null) return null;
        android.widget.ImageView v = new android.widget.ImageView(c);
        v.setImageBitmap(markBitmap);
        v.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        v.setContentDescription("Emergence Native");
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(dp), Ui.dp(dp)));
        return v;
    }

    static View gap(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(dp), Ui.dp(dp)));
        return v;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    /** A state with its own dot; the dot breathes while something is happening. */
    static final String INSTALL_PCT = "status:install";

    static LinearLayout status(Context c, String label, int color, boolean busy) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        Dot d = new Dot(c, color, busy);
        l.addView(d, new LinearLayout.LayoutParams(Ui.dp(14), Ui.dp(14)));
        TextView t = Ui.medium(c, label, 15, Ui.TEXT);
        t.setPadding(Ui.dp(8), 0, 0, 0);
        // An install's percentage, kept current on both screens by MainActivity's install tick (one install runs at
        // a time, so every such label is that install's).
        // The same for the game being got ready before its install ("Unzipping · 42%"): one at a time as well.
        if (label.equals(T.t("Installing")) || label.startsWith(T.t("Installing · ")) || AutoSetup.isPrepLabel(label)) t.setTag(INSTALL_PCT);
        l.addView(t);
        return l;
    }

    static TextView chip(Context c, String label, int color) {
        TextView t = Ui.display(c, label, Ui.locust ? 9f : 11.5f, color);
        t.setLetterSpacing(Ui.locust ? 0.06f : 0.14f);
        boolean words = Ui.locustCan(label);
        for (int i = 0; i < label.length() && words; i++) words = Character.isLetter(label.charAt(i)) || label.charAt(i) == ' ';
        if (Ui.locust && !words) { // the display face has no punctuation, and no other alphabets
            t.setTypeface(Ui.MEDIUM); t.setTextSize(11); t.setLetterSpacing(0.1f);
        }
        t.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
        // A tag is one line, never broken mid-word ("EXPERIM / ENTAL" on a narrow screen, 2026-12-08).
        t.setSingleLine(true);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(Ui.alpha(color, 0.1f));
        g.setStroke(Ui.dp(1), Ui.alpha(color, 0.55f));
        g.setCornerRadius(Ui.dp(2));
        t.setBackground(g);
        return t;
    }

    /** Controller prompt: a small key cap and what it does. */
    /** A button with the controller key that does the same thing marked on its left edge. Touch still presses it. */
    static View keyed(View button, String key) {
        Context c = button.getContext();
        android.widget.FrameLayout f = new android.widget.FrameLayout(c);
        f.setClipChildren(false);
        button.setPadding(button.getPaddingLeft() + Ui.dp(26), button.getPaddingTop(), button.getPaddingRight(), button.getPaddingBottom());
        f.addView(button, new android.widget.FrameLayout.LayoutParams(-1, -1));
        TextView k = Ui.display(c, key, Ui.locust ? 10.5f : 13, Ui.TEXT);
        k.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(0x66000000); g.setStroke(Ui.dp(1), 0x66FFFFFF); g.setCornerRadius(Ui.dp(13));
        k.setBackground(g);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(Ui.dp(26), Ui.dp(26), Gravity.START | Gravity.CENTER_VERTICAL);
        lp.leftMargin = Ui.dp(14);
        f.addView(k, lp);
        return f;
    }

    static LinearLayout hint(Context c, String key, String label) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        int h = Ui.dp(26);
        l.addView(new PadButton(c, key), new LinearLayout.LayoutParams(PadButton.widthFor(key, h), h));
        TextView t = Ui.text(c, label, 13.5f, Ui.SECOND);
        t.setPadding(Ui.dp(label.isEmpty() ? 4 : 8), 0, Ui.dp(label.isEmpty() ? 0 : 18), 0);
        l.addView(t);
        return l;
    }

    /**
     * The large prompt on a handheld's upper screen: the button jewel and what it does, in the heading face.
     * The pair sits on a dark cut plate so it reads over any artwork.
     */
    static LinearLayout prompt(Context c, String key, String label, boolean main) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        int h = Ui.dp(main ? 44 : 38);
        l.addView(new PadButton(c, key), new LinearLayout.LayoutParams(PadButton.widthFor(key, h), h));
        TextView t = Ui.display(c, label, Ui.locust ? (main ? 15 : 13.5f) : (main ? 18 : 16), main ? Ui.TEXT : Ui.SECOND);
        t.setLetterSpacing(0.08f);
        t.setShadowLayer(Ui.dp(6), 0, Ui.dp(1), 0xE6000000);
        t.setPadding(Ui.dp(12), 0, 0, 0);
        l.addView(t);
        return l;
    }

    static final class Dot extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private final boolean busy;
        Dot(Context c, int color, boolean busy) { super(c); this.color = color; this.busy = busy && !Ui.still(); }
        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Ui.dpf(3.5f);
            if (busy) {
                float t = (SystemClock.uptimeMillis() % 1600) / 1600f;
                p.setColor(Ui.alpha(color, 0.5f * (1f - t)));
                c.drawCircle(cx, cy, r + Ui.dpf(4) * Ui.OUT.getInterpolation(t), p);
                postInvalidateOnAnimation();
            }
            p.setColor(color);
            c.drawCircle(cx, cy, r, p);
        }
    }

    static final class Glyph extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String d;
        private Path path;
        Glyph(Context c, String d, int color) {
            super(c);
            this.d = d;
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.SQUARE); p.setStrokeJoin(Paint.Join.MITER);
            p.setColor(color);
        }
        void color(int color) { p.setColor(color); invalidate(); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            path = Art.glyph(d, Math.min(w, h));
            p.setStrokeWidth(Math.min(w, h) / 12f);
        }
        @Override protected void onDraw(Canvas c) { if (path != null) c.drawPath(path, p); }
    }

    /** A title's seal as a small emblem. */
    static final class Seal extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int kind, rim = Ui.TEXT, core;
        /** bare: a tile without its dark plate, the omen and numeral straight on what is behind (the library cards). */
        boolean tile, dim, bare;
        Seal(Context c, int kind, int core) { super(c); this.kind = kind; this.core = core; }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (tile && !bare) {
                p.setColor(0xFF0B0909); c.drawRect(0, 0, w, h, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1)); p.setColor(0xFF3B312E);
                c.drawRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, p);
                p.setStyle(Paint.Style.FILL);
            }
            Art.omen(c, p, w / 2f, h / 2f, Math.min(w, h) * (tile ? (bare ? 0.42f : 0.37f) : 0.46f), dim ? Ui.CLOT : Ui.mix(Ui.BLOOD, Ui.BLOOD_HOT, 0.3f), 0, 0);
            if (tile && Ui.locust && kind >= Art.I) {
                String n = kind == Art.I ? "1" : kind == Art.II ? "2" : kind == Art.III ? "3" : "j";
                p.setTypeface(Ui.DISPLAY); p.setTextSize(h * 0.42f); p.setTextAlign(Paint.Align.RIGHT);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(h * 0.09f); p.setColor(0xFF0B0909);
                c.drawText(n, w - h * 0.06f, h - h * 0.08f, p);
                p.setStyle(Paint.Style.FILL); p.setColor(core);
                c.drawText(n, w - h * 0.06f, h - h * 0.08f, p);
                p.setTextAlign(Paint.Align.LEFT); p.setTypeface(null);
            }
        }
    }

    static final class Toggle extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path();
        boolean on;
        private float f;
        Toggle(Context c) { super(c); }
        void set(boolean on, boolean animate) {
            this.on = on;
            if (!animate) { f = on ? 1 : 0; invalidate(); return; }
            ValueAnimator a = Ui.animator(f, on ? 1 : 0, 160, Ui.OUT);
            a.addUpdateListener(v -> { f = (float) v.getAnimatedValue(); invalidate(); });
            a.start();
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), pad = Ui.dpf(3), cut = Ui.dpf(5);
            Plate.outline(shape, 0, 0, w, h, cut);
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.mix(0xFF171312, Ui.BLOOD_DARK, f));
            c.drawPath(shape, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(1)); p.setColor(Ui.mix(Ui.DIVIDER, Ui.BLOOD_HOT, f));
            c.drawPath(shape, p);
            float kw = h - pad * 2, x = pad + (w - pad * 2 - kw) * f;
            Plate.outline(shape, x, pad, x + kw, h - pad, Ui.dpf(4));
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.mix(Ui.MUTED, Ui.TEXT, f));
            c.drawPath(shape, p);
        }
    }

    /**
     * The controller and keyboard cursor: a bone outline that slides from control to control instead of
     * blinking between them. Hidden while the player is using touch.
     */
    static final class FocusRing extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path();
        private final Rect r = new Rect();
        private final int[] me = new int[2], it = new int[2];
        private float l, t, rr, b, cut, show;
        private boolean placed;
        private long last;
        FocusRing(Context c) {
            super(c);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            p.setStyle(Paint.Style.STROKE); p.setStrokeJoin(Paint.Join.MITER);
        }
        private View seen;
        private int seenX, seenY, seenW, seenH;
        private boolean seenWant;

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            // Asking for a frame on every pre-draw kept the whole window redrawing for ever. The ring is only
            // told to draw when what it should surround has changed; it keeps itself going while it moves.
            getViewTreeObserver().addOnPreDrawListener(() -> { if (changed()) invalidate(); return true; });
        }

        private View target() {
            View f = getRootView().findFocus();
            boolean want = f != null && !f.isInTouchMode() && (f.getBackground() instanceof Plate || f instanceof BrightnessBar)
                    && f.isShown() && f.getAlpha() > 0.5f;
            // A cursor on something that has faded out with its parent (the deck when the lights go down) is no cursor.
            for (android.view.ViewParent up = want ? f.getParent() : null; up instanceof View; up = up.getParent())
                if (((View) up).getAlpha() < 0.5f) { want = false; break; }
            return want ? f : null;
        }

        private boolean changed() {
            View f = target();
            if ((f != null) != seenWant || f != seen) return true;
            if (f == null) return false;
            f.getLocationInWindow(it);
            return it[0] != seenX || it[1] != seenY || Math.round(f.getWidth() * f.getScaleX()) != seenW || Math.round(f.getHeight() * f.getScaleY()) != seenH;
        }

        @Override protected void onDraw(Canvas c) {
            View f = target();
            boolean want = f != null;
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.05f, (now - last) / 1000f);
            last = now;
            float k = Ui.still() ? 1f : 1f - (float) Math.exp(-dt * 26f);
            boolean moving = false;
            if (want) {
                getLocationInWindow(me); f.getLocationInWindow(it);
                float o = Ui.dpf(4.5f), sx = f.getScaleX(), sy = f.getScaleY();
                float fl = it[0] - me[0] - o, ft = it[1] - me[1] - o;
                float fr = fl + f.getWidth() * sx + o * 2, fb = ft + f.getHeight() * sy + o * 2;
                // Not every target wears a Plate (the overlay's brightness and volume bars draw their own): those get a small cut.
                float fc = (f.getBackground() instanceof Plate ? ((Plate) f.getBackground()).cutPx() : Ui.dpf(6)) + o * 0.6f;
                if (!placed || show < 0.05f) { l = fl; t = ft; rr = fr; b = fb; cut = fc; placed = true; }
                else { l += (fl - l) * k; t += (ft - t) * k; rr += (fr - rr) * k; b += (fb - b) * k; cut += (fc - cut) * k; }
                moving = Math.abs(fl - l) + Math.abs(ft - t) + Math.abs(fr - rr) + Math.abs(fb - b) > 1f;
                seenX = it[0]; seenY = it[1]; seenW = Math.round(f.getWidth() * sx); seenH = Math.round(f.getHeight() * sy);
            }
            seen = f; seenWant = want;
            float goal = want ? 1f : 0f;
            show += (goal - show) * (Ui.still() ? 1f : 1f - (float) Math.exp(-dt * 18f));
            if (Math.abs(goal - show) > 0.01f) moving = true; else show = goal;
            if (show >= 0.01f && placed) {
                if (f != null && f.getBackground() instanceof Plate) ((Plate) f.getBackground()).outlineOf(shape, l, t, rr, b, cut);
                else Plate.outline(shape, l, t, rr, b, cut);
                float breathe = Ui.still() ? 1f : 0.82f + 0.18f * (float) Math.sin(now / 420.0);
                p.setStrokeWidth(Ui.dpf(9)); p.setColor(Ui.alpha(Ui.BLOOD_HOT, 0.2f * show * breathe));
                c.drawPath(shape, p);
                p.setStrokeWidth(Ui.dpf(3)); p.setColor(Ui.alpha(Ui.TEXT, show));
                c.drawPath(shape, p);
            }
            if (Ui.still()) return;
            // Full rate while it travels or fades; the slow breath afterwards steps at the ambient rate.
            if (moving) postInvalidateOnAnimation();
            else if (want && Ui.ambient() > 0) postInvalidateDelayed(80);   // the breath is slow; twelve steps a second carry it
        }
    }
    /** Lays children side by side on wide windows and stacks them on narrow ones. */
    static LinearLayout split(Context c, boolean wide, View a, float wa, View b, float wb, int gapDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        l.addView(a, wide ? new LinearLayout.LayoutParams(0, -2, wa) : new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams lp = wide ? new LinearLayout.LayoutParams(0, -2, wb) : new LinearLayout.LayoutParams(-1, -2);
        if (wide) lp.leftMargin = Ui.dp(gapDp); else lp.topMargin = Ui.dp(gapDp);
        l.addView(b, lp);
        return l;
    }

    static FrameLayout.LayoutParams fill() { return new FrameLayout.LayoutParams(-1, -1); }

    static void add(ViewGroup g, View v, int w, int h, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = Ui.dp(topDp);
        g.addView(v, lp);
    }

    private Kit() {}
}
