// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Holds one view as wide as itself and, when that comes out taller than the room there is, draws the whole of it
 * evenly smaller (laid out for the wider width that leaves, so the room is still filled). Never enlarged. For the
 * walkthrough's one-screen stage, on screens as low as a phone's on its side. Presses still land (see Fit).
 */
final class Shrink extends FrameLayout {
    private final boolean fill;
    private float k = 1f;
    /** The most height it may take, when it does not fill its parent. */
    int most = Integer.MAX_VALUE;

    /** {@code fill}: as tall as its parent lets it be, the view inside too. */
    Shrink(Context c, View v, boolean fill) {
        super(c);
        this.fill = fill;
        setClipChildren(false); setClipToPadding(false);
        addView(v, new LayoutParams(-1, fill ? -1 : -2));
    }

    @Override protected void onMeasure(int ws, int hs) {
        View v = getChildAt(0);
        int w = MeasureSpec.getSize(ws), room = MeasureSpec.getMode(hs) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(hs);
        int max = fill ? room : Math.min(most, room), free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        k = 1f;
        for (int i = 0; i < 5; i++) {
            v.measure(MeasureSpec.makeMeasureSpec(Math.round(w / k), MeasureSpec.EXACTLY), free);
            float need = v.getMeasuredHeight() * k;
            if (need <= max + 1f || k <= 0.5f) break;
            k = Math.max(0.5f, k * max / need);
        }
        if (fill && max != Integer.MAX_VALUE) {
            v.measure(MeasureSpec.makeMeasureSpec(Math.round(w / k), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.round(max / k), MeasureSpec.EXACTLY));
            setMeasuredDimension(w, max);
        } else setMeasuredDimension(w, Math.min(max, Math.round(v.getMeasuredHeight() * k)));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        View v = getChildAt(0);
        int cw = v.getMeasuredWidth(), ch = v.getMeasuredHeight(), x = (r - l - cw) / 2, y = (b - t - ch) / 2;
        v.layout(x, y, x + cw, y + ch);
        v.setPivotX(cw / 2f); v.setPivotY(ch / 2f);
        v.setScaleX(k); v.setScaleY(k);
    }
}
