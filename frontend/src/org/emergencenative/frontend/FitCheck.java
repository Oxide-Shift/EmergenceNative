// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Release check (tools/release/fit_check.py, "--es fit all" on the launch intent): opens the launcher's boxes, pages
 * and walkthrough one after the other and writes to the journal every word or button that is cut off by the screen's
 * edge and cannot be scrolled into view. The tool runs it over the screen sizes players have, and a launcher that
 * has not passed is not published (owner, 2026-12-28: "ENSURE that these updates are fit for all screen sizes").
 */
final class FitCheck {
    private static final String[] BOXES = {"update-prompt", "whatsnew", "notice", "exit", "crash", "perf", "end", "report",
            "feedback", "feedback-thanks", "tu-step", "tu-later", "addons-ask"};   // not "addons-offer": it needs an add-on on the device
    private static final String[] PAGES = {"library", "game", "setup", "storage", "saves", "updates", "settings", "ingame", "buttons", "hub", "tags", "achievements", "addons"};

    private final MainActivity a;
    private final List<String> todo = new ArrayList<>();
    private int cut, looked;

    private FitCheck(MainActivity a) { this.a = a; }

    static void run(MainActivity a, String what) {
        FitCheck f = new FitCheck(a);
        if (what.equals("all") || what.equals("boxes")) for (String b : BOXES) f.todo.add("box " + b);
        if (what.equals("all") || what.equals("pages")) for (String p : PAGES) f.todo.add("page " + p);
        if (what.equals("tour")) f.todo.add("tour");
        a.root.postDelayed(f::next, what.equals("tour") ? 2600 : 1500);
    }

    private void next() {
        if (a.isFinishing()) return;
        while (a.dialogs.getChildCount() > 0) a.dialogs.removeViewAt(0);
        if (todo.isEmpty()) { Journal.note("fit", "finished: " + looked + " looked at, " + cut + " cut off"); return; }
        final String it = todo.remove(0);
        if (it.equals("tour")) { step(0); return; }
        final boolean box = it.startsWith("box ");
        final String name = it.substring(it.indexOf(' ') + 1);
        if (name.equals("whatsnew")) WhatsNew.show(a);
        else if (name.equals("notice")) Notice.showFile(a);
        else if (name.equals("library")) a.tab(0);
        else a.open(name);
        a.root.postDelayed(() -> {
            if (box && a.dialogs.getChildCount() == 0) Journal.note("fit", "NOT SHOWN " + it);
            else look(it, box ? a.dialogs.getChildAt(a.dialogs.getChildCount() - 1) : a.root);
            next();
        }, 1900);
    }

    private void step(int i) {
        if (a.tour == null) { Journal.note("fit", "NOT SHOWN tour " + i); todo.clear(); next(); return; }
        look("tour " + (i + 1), a.root);
        if (a.tour.last()) { todo.clear(); next(); return; }
        a.tour.advance();
        a.root.postDelayed(() -> step(i + 1), 1700);
    }

    private void look(String where, View top) {
        looked++;
        int before = cut;
        walk(where, top, 1f, false);
        if (cut == before) Journal.note("fit", "ok " + where);
    }

    private void walk(String where, View v, float alpha, boolean scrolls) {
        if (a.tour != null && v == a.nav) return;   // lies under the walkthrough
        alpha *= v.getAlpha();
        if (v.getVisibility() != View.VISIBLE || alpha < 0.05f || v.getWidth() == 0 || v.getHeight() == 0) return;
        if (v instanceof ScrollView || v instanceof HorizontalScrollView || v.canScrollVertically(1) || v.canScrollVertically(-1) || v.canScrollHorizontally(1)) scrolls = true;
        boolean words = v instanceof TextView && ((TextView) v).getText().length() > 0;
        if (!scrolls && (words || v.isClickable() && v.isFocusable())) {
            float sx = v.getScaleX(), sy = v.getScaleY();
            for (android.view.ViewParent p = v.getParent(); p instanceof View; p = p.getParent()) { sx *= ((View) p).getScaleX(); sy *= ((View) p).getScaleY(); }
            Rect seen = new Rect();
            boolean any = v.getGlobalVisibleRect(seen);
            float slack = Ui.dpf(2);
            if (!any || seen.width() < v.getWidth() * sx - slack || seen.height() < v.getHeight() * sy - slack) {
                cut++;
                Journal.note("fit", "CUT " + where + ": " + (words ? "\"" + ((TextView) v).getText() + "\"" : v.getClass().getSimpleName())
                        + " shows " + (any ? seen.width() + "x" + seen.height() : "nothing") + " of " + Math.round(v.getWidth() * sx) + "x" + Math.round(v.getHeight() * sy));
            } else if (words && ((TextView) v).getLayout() != null && ((TextView) v).getEllipsize() == null
                    && ((TextView) v).getLayout().getHeight() > v.getHeight() - v.getPaddingTop() - v.getPaddingBottom() + slack) {
                cut++;
                Journal.note("fit", "CUT " + where + ": \"" + ((TextView) v).getText() + "\" has more lines than room");
            }
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) walk(where, ((ViewGroup) v).getChildAt(i), alpha, scrolls);
    }
}