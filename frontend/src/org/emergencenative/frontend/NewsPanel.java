// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The one box for news: an update that is out, what an update changed, a notice from the project. Its layout is fixed
 * and never depends on the words (owner, 2026-12-28, after a text ran off an Odin 3: "set a template and don't change
 * it"). Emblem, eyebrow, title and a line under it on top; the words in the middle, which scroll when they are long;
 * the buttons at the bottom, always on screen. The emblem gives way on a low screen, and the box gets wider there.
 * New kinds of news use this class; they do not build a panel of their own.
 */
final class NewsPanel {
    private final MainActivity a;
    /** The whole box: add what stays under the words (status line, buttons) here. */
    final LinearLayout panel;
    /** The words: everything added here scrolls. */
    final LinearLayout words;
    final UpdatePrompt.Breach art;
    private final ScrollView scroll;
    private final boolean low;

    NewsPanel(MainActivity a, String eyebrow, String title, String under) {
        this.a = a;
        int room = a.ui.getResources().getDisplayMetrics().heightPixels;
        low = room < Ui.dp(620);
        panel = Kit.column(a.ui);
        panel.setBackground(new Plate(Plate.PANEL));
        panel.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), Ui.dp(low ? 14 : 20));
        panel.setClipChildren(false); panel.setClipToPadding(false);
        art = new UpdatePrompt.Breach(a.ui);
        Kit.add(panel, art, -1, Math.max(Ui.dp(44), Math.min(Ui.dp(110), Math.round(room * 0.13f))), 0);
        if (eyebrow != null && !eyebrow.isEmpty()) centred(Ui.eyebrow(a.ui, eyebrow, Ui.ACCENT_TEXT), 4);
        centred(Ui.display(a.ui, title, Ui.locust ? 22 : 24, Ui.TEXT), low ? 2 : 6);
        if (under != null) centred(Ui.text(a.ui, under, 13.5f, Ui.MUTED), low ? 2 : 6);

        words = Kit.column(a.ui);
        scroll = new ScrollView(a.ui) {
            @Override protected void onMeasure(int w, int h) {
                android.graphics.Rect seen = new android.graphics.Rect();
                getWindowVisibleDisplayFrame(seen);
                int cap = Math.max(Ui.dp(48), seen.height() - Ui.dp(16) - Screens.around(panel, this, Ui.dp(300)));
                if (MeasureSpec.getMode(h) != MeasureSpec.UNSPECIFIED) cap = Math.min(cap, MeasureSpec.getSize(h));
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
            }
        };
        scroll.setFocusable(false);
        scroll.setVerticalFadingEdgeEnabled(true); scroll.setFadingEdgeLength(Ui.dp(28));
        scroll.setVerticalScrollBarEnabled(true); scroll.setScrollbarFadingEnabled(false);
        scroll.addView(words, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout hold = new FrameLayout(a.ui);   // Screens.around measures round a held scroller
        hold.addView(scroll, new FrameLayout.LayoutParams(-1, -2));
        Kit.add(panel, hold, -1, -2, low ? 8 : 12);
    }

    private void centred(TextView v, int top) {
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        Kit.add(panel, v, -1, -2, top);
    }

    /** The buttons in one row, the main one last and a little wider. */
    LinearLayout buttons(View... all) {
        LinearLayout row = new LinearLayout(a.ui);
        for (int i = 0; i < all.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(low ? 50 : 56), i == all.length - 1 && i > 0 ? 1.4f : 1);
            if (i > 0) lp.leftMargin = Ui.dp(10);
            row.addView(all[i], lp);
        }
        Kit.add(panel, row, -1, -2, low ? 10 : 18);
        return row;
    }

    /** Shows it. The arrows move the words while there is more to read, then the cursor; "stops" are all its buttons. */
    void open(final View main, final View... stops) {
        for (View b : stops) b.setOnKeyListener((v, code, e) -> {
            int way = code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 0;
            if (way == 0 || !scroll.canScrollVertically(way)) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) scroll.smoothScrollBy(0, way * Ui.dp(90));
            return true;
        });
        a.dialog(panel, main, low ? 720 : 560);
        art.start();
        // Something that settles after it opens (the library taking its place at a start) must not keep the cursor.
        for (int ms : new int[]{400, 1200, 2500}) main.postDelayed(() -> {
            if (!main.isAttachedToWindow() || !main.isShown()) return;
            for (View b : stops) if (b.isFocused()) return;
            main.requestFocus();
        }, ms);
    }
}