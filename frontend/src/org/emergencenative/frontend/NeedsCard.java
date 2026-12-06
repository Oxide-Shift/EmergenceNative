// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * "What you'll need" in the first-launch walkthrough, as something to glance at rather than read: two checked
 * items (your game's files, its title update), then the four games as tiles, each with its emblem and the title
 * update it wants in a badge, and the optional add-on underneath.
 */
final class NeedsCard {
    private NeedsCard() {}

    static View build(Context c) {
        LinearLayout col = Kit.column(c);
        col.setTag("needs");   // the walkthrough's upper screen gives it a card's width
        col.addView(need(c, T.t("Your game's files"), T.t("from your own disc")));
        Kit.add(col, need(c, T.t("Its title update"), T.t("the game's final official patch")), -1, -2, 6);

        TextView head = Ui.eyebrow(c, T.t("The title update each game wants"), Ui.ACCENT_TEXT);
        Kit.add(col, head, -1, -2, 16);
        String[] tu = {"5", "6", "6", "4"};
        String[] name = {"Gears of War", "Gears of War 2", "Gears of War 3", "Judgment"};
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int k = 0; k < 2; k++) {
                int i = r * 2 + k;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                if (k == 1) lp.leftMargin = Ui.dp(8);
                row.addView(tile(c, Games.ALL[i], name[i], tu[i]), lp);
            }
            Kit.add(col, row, -1, -2, r == 0 ? 8 : 8);
        }
        Kit.add(col, optional(c), -1, -2, 10);
        return col;
    }

    /**
     * The optional add-on, with its picture: the add-on's own thumbnail once the player's copy has been seen (see
     * AddonIcon), otherwise the Gears of War 3 emblem.
     */
    private static View optional(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.Bitmap pic = AddonIcon.get(c, "raam");
        View icon;
        if (pic != null) {
            android.widget.ImageView iv = new android.widget.ImageView(c);
            iv.setImageBitmap(pic);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dpf(4)); }
            });
            icon = iv;
        } else {
            Kit.Seal seal = new Kit.Seal(c, Games.ALL[2].kind, Games.ALL[2].tint);
            seal.tile = true;
            icon = seal;
        }
        r.addView(icon, new LinearLayout.LayoutParams(Ui.dp(32), Ui.dp(32)));
        TextView opt = Ui.text(c, T.t("Optional: RAAM's Shadow, the Gears of War 3 add-on."), 13.5f, Ui.MUTED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = Ui.dp(10);
        r.addView(opt, lp);
        return r;
    }

    /** One requirement: a red check box, the thing in white, a few words of what it is. */
    private static View need(Context c, String what, String detail) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(new Check(c), new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        TextView t = Ui.text(c, what, 16f, Ui.TEXT);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(12);
        r.addView(t, lp);
        TextView d = Ui.text(c, "  ·  " + detail, 14.5f, Ui.MUTED);
        d.setSingleLine(true);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(d, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }

    /** A game: its emblem tile, its name, and the title update in a badge at the end. */
    private static View tile(Context c, Games.Game g, String name, String tu) {
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.HORIZONTAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setBackground(new Plate(Plate.ROW));
        t.setPadding(Ui.dp(8), Ui.dp(8), Ui.dp(10), Ui.dp(8));
        Kit.Seal seal = new Kit.Seal(c, g.kind, g.tint);
        seal.tile = true;
        t.addView(seal, new LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)));
        // The name, and under it the title update spelled out (owner, 2026-12-06: "Title Update 5", not "TU5": it
        // tells the player what they need). Each stays on one line, shrinking a little if it must.
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView n = Ui.text(c, name, 14f, Ui.TEXT);
        fit(n, name);
        words.addView(n, new LinearLayout.LayoutParams(-1, -2));
        String label = T.t("Title Update") + " " + tu;
        TextView b = Ui.display(c, label, Ui.locust ? 13.5f : 14f, Ui.TEXT);
        b.setGravity(Gravity.CENTER);
        b.setBackground(new Plate(Plate.PRIMARY));
        b.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(4));
        fit(b, label);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.topMargin = Ui.dp(4);
        words.addView(b, blp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.leftMargin = Ui.dp(10);
        t.addView(words, lp);
        return t;
    }

    /** One line that shrinks to the room it is given rather than breaking or clipping. */
    private static void fit(TextView v, String s) {
        v.setSingleLine(true);
        // Measured against the parent's width (fixed by the tile), never the view's own wrapped width, which would
        // shrink it again on every pass.
        v.addOnLayoutChangeListener((x, l, tp, r, b2, ol, ot, or, ob) -> {
            View parent = (View) v.getParent();
            float room = parent.getWidth() - v.getPaddingLeft() - v.getPaddingRight() - Ui.dpf(2);
            float need = v.getPaint().measureText(s);
            if (room > 0 && need > room + 0.5f) v.post(() -> v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.getTextSize() * room / need * 0.98f));
        });
    }

    /** A cut-corner box in blood red with a check mark. */
    private static final class Check extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path box = new Path(), tick = new Path();
        Check(Context c) { super(c); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            Plate.outline(box, 0, 0, w, h, Ui.dpf(4));
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.BLOOD_DARK);
            cv.drawPath(box, p);
            tick.reset();
            tick.moveTo(w * 0.24f, h * 0.52f); tick.lineTo(w * 0.43f, h * 0.70f); tick.lineTo(w * 0.77f, h * 0.31f);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(Ui.dpf(2.6f)); p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND); p.setColor(Ui.TEXT);
            cv.drawPath(tick, p);
        }
    }
}
