// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Holds one row and shrinks it, evenly, when it is wider than the room it is given; centred, never enlarged. A larger
 * Android display size or font size makes the same screen fewer dp wide, and rows sized for the Thor's lower screen
 * were cut off and pushed to the left (player on a Thor Max, 2026-12-09). Presses still land: Android maps touches
 * through a view's scale.
 */
final class Fit extends FrameLayout {
    private float k = 1f;

    private Fit(Context c) { super(c); setClipChildren(false); setClipToPadding(false); }

    /** The row, inside a Fit. A row whose width is match_parent fills the room when it fits. */
    static Fit of(View row) {
        Fit f = new Fit(row.getContext());
        ViewGroup.LayoutParams lp = row.getLayoutParams();
        int w = lp != null ? lp.width : ViewGroup.LayoutParams.WRAP_CONTENT;
        int h = lp != null && lp.height > 0 ? lp.height : ViewGroup.LayoutParams.WRAP_CONTENT;
        f.addView(row, new LayoutParams(w == ViewGroup.LayoutParams.MATCH_PARENT || w > 0 ? w : ViewGroup.LayoutParams.WRAP_CONTENT, h));
        return f;
    }

    @Override protected void onMeasure(int ws, int hs) {
        View c = getChildAt(0);
        int room = MeasureSpec.getMode(ws) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight();
        int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        ViewGroup.LayoutParams lp = c.getLayoutParams();
        int cws = lp.width > 0 ? MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY) : free;
        int chs = lp.height > 0 ? MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY) : free;
        c.measure(cws, chs);
        int natural = c.getMeasuredWidth();
        boolean fill = lp.width == ViewGroup.LayoutParams.MATCH_PARENT;
        if (natural <= room) {
            k = 1f;
            if (fill && room != Integer.MAX_VALUE) c.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.EXACTLY), chs);
        } else k = room / (float) natural;
        int w = MeasureSpec.getMode(ws) == MeasureSpec.EXACTLY || fill ? MeasureSpec.getSize(ws)
                : Math.round(Math.min(room, c.getMeasuredWidth() * k)) + getPaddingLeft() + getPaddingRight();
        int h = Math.round(c.getMeasuredHeight() * k) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(w, ws), resolveSize(h, hs));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        View c = getChildAt(0);
        int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
        int x = (r - l - cw) / 2, y = (b - t - ch) / 2;
        c.layout(x, y, x + cw, y + ch);
        c.setPivotX(cw / 2f); c.setPivotY(ch / 2f);
        c.setScaleX(k); c.setScaleY(k);
    }
}
