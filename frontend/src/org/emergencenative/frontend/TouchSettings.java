// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import org.emergencenative.host.TouchConfig;

/** The same controls in Settings and in the session panel. Values travel back with the activity result. */
final class TouchSettings {
    static void launchExtras(Context c, Intent in) {
        TouchConfig.load(c).write(in);
        in.putExtra(TouchConfig.PREFIX + "done", T.t("Done"));
        in.putExtra(TouchConfig.PREFIX + "reset", T.t("Reset"));
        in.putExtra(TouchConfig.PREFIX + "reset_ask", T.t("Reset?"));
        in.putExtra(TouchConfig.PREFIX + "menu_hint", T.t("Swipe to move  ·  Tap to choose"));
        in.putExtra(TouchConfig.PREFIX + "help", T.t("Drag a control; use - / + to resize it."));
    }
    /** Settings > In game > Touch controls: a page like the other settings pages (scrolls, works with a controller). */
    static void show(MainActivity a) { a.go(new Page(a)); }

    static final class Page extends Screens.Screen {
        Page(MainActivity a) { super(a); }
        @Override Screens.Screen fresh() { return new Page(a); }
        @Override void scene(BreachView b) { b.scene(0.97f, 1.1f, 130, 0.5f, 0f, Art.TALONS, Ui.BLOOD); }
        @Override View build() {
            ScrollView[] s = new ScrollView[1];
            LinearLayout col = page(s);
            col.addView(header(T.t("Settings"), T.t("Touch controls")));
            int before = col.getChildCount();
            fill(a.ui, col, () -> {}, null, true);
            if (col.getChildCount() > before) {
                View first = col.getChildAt(before);
                if (first instanceof LinearLayout) {
                    LinearLayout row = (LinearLayout) first;
                    View chips = row.getChildAt(row.getChildCount() - 1);
                    if (chips instanceof LinearLayout && ((LinearLayout) chips).getChildCount() > 0) focus = ((LinearLayout) chips).getChildAt(0);
                }
            }
            Ui.stagger(col, 30);
            return s[0];
        }
    }

    /** The session panel's copy: the same rows in their own scrolling column. */
    static View content(Context c, Runnable changed, Runnable edit, boolean allowed) {
        LinearLayout p = Kit.column(c);
        ScrollView scroll = new ScrollView(c); scroll.setFillViewport(true); scroll.addView(p);
        fill(c, p, changed, edit, allowed);
        return scroll;
    }

    private static void fill(Context c, LinearLayout p, Runnable changed, Runnable edit, boolean allowed) {
        TouchConfig cfg = TouchConfig.load(c);
        if (!allowed) {
            p.addView(Ui.text(c, T.t("To use touch controls, turn off split-screen and restart the game."), 15, Ui.SECOND));
            return;
        }
        p.addView(choice(c, T.t("Touch controls"), T.t("Auto hides them on devices with their own controls. A controller hides them; a touch brings them back."),
                new String[]{T.t("Auto"), T.t("On"), T.t("Off")}, cfg.mode,
                i -> { cfg.mode = i; cfg.save(c); changed.run(); }));
        Kit.add(p, Ui.text(c, T.t("Touch plays as player 1. For split-screen, turn touch controls off before you start."), 13, Ui.MUTED), -1, -2, 8);
        slider(c, p, T.t("Touch opacity"), T.t("How solid the controls look over the game"), 20, 100, cfg.opacity, value -> { cfg.opacity = value; cfg.save(c); changed.run(); });
        slider(c, p, T.t("Control size"), T.t("Bigger is easier to hit; smaller shows more of the game"), 70, 140, cfg.size, value -> { cfg.size = value; cfg.save(c); changed.run(); });
        // The right thumb: a stick that appears under it (the default), or the camera following the swipe.
        Kit.add(p, choice(c, T.t("Look style"), T.t("Stick: push your right thumb the way you want to turn, and hold to keep turning. Swipe: the view follows your thumb as it moves"),
                new String[]{T.t("Stick"), T.t("Swipe")}, cfg.lookStyle == 1 ? 1 : 0,
                i -> { cfg.lookStyle = i; cfg.save(c); changed.run(); }), -1, -2, 10);
        slider(c, p, T.t("Look sensitivity"), T.t("Higher turns faster for the same thumb movement"), 25, 250, cfg.sensitivity, value -> { cfg.sensitivity = value; cfg.save(c); changed.run(); });
        Kit.add(p, choice(c, T.t("Left-handed layout"), T.t("Swap the two sides"), new String[]{T.t("Off"), T.t("On")}, cfg.leftHanded ? 1 : 0,
                i -> { cfg.leftHanded = i == 1; cfg.save(c); changed.run(); }), -1, -2, 10);
        // Aim is a tap by default: on glass one thumb cannot hold Aim and Fire together (the design, 2026-12-22).
        Kit.add(p, choice(c, T.t("Aim"), T.t("Tap to turn aim on and off, or hold it"), new String[]{T.t("Tap"), T.t("Hold")}, cfg.aimHold ? 1 : 0,
                i -> { cfg.aimHold = i == 1; cfg.save(c); changed.run(); }), -1, -2, 10);
        Kit.add(p, choice(c, T.t("Run"), T.t("Hold to run, or tap twice to keep running"), new String[]{T.t("Hold"), T.t("Double tap")}, cfg.runDouble ? 1 : 0,
                i -> { cfg.runDouble = i == 1; cfg.save(c); changed.run(); }), -1, -2, 10);
        Kit.add(p, choice(c, T.t("Fade when idle"), T.t("The controls fade after four seconds without a touch"), new String[]{T.t("On"), T.t("Off")}, cfg.fade ? 0 : 1,
                i -> { cfg.fade = i == 0; cfg.save(c); changed.run(); }), -1, -2, 10);
        Kit.add(p, choice(c, T.t("Vibrate on press"), T.t("A short tick when you press a button"), new String[]{T.t("On"), T.t("Off")}, cfg.vibrate ? 0 : 1,
                i -> { cfg.vibrate = i == 0; cfg.save(c); changed.run(); }), -1, -2, 10);
        LinearLayout tips = Kit.column(c);
        tips.setBackground(new Plate(Plate.ROW));
        tips.setPadding(Ui.dp(16), Ui.dp(11), Ui.dp(14), Ui.dp(12));
        tips.addView(Ui.medium(c, T.t("How it plays"), 16, Ui.TEXT));
        Kit.add(tips, Ui.text(c, T.t("A stick appears under each thumb: left to move, right to look. Flick the weapons button to change weapon. Tap the left stick twice to click it."), 13.5f, Ui.MUTED), -1, -2, 4);
        Kit.add(tips, Ui.text(c, T.t("In menus the whole screen is the control: swipe to move, tap to choose. B, X and Y sit on the right edge, the bumpers and triggers along the top. The tags on the top edge are the session panel, Pause and Scores."), 13.5f, Ui.MUTED), -1, -2, 6);
        Kit.add(p, tips, -1, -2, 10);
        if (edit != null) Kit.add(p, Kit.button(c, T.t("Edit touch layout"), Plate.SECONDARY, v -> {
            cfg.mode = 1; cfg.save(c); changed.run(); edit.run();
        }), -1, -2, 12);
        else Kit.add(p, Ui.text(c, T.t("To move or resize the controls, open the session panel while playing."), 14, Ui.SECOND), -1, -2, 12);
    }
    interface Value { void set(int value); }
    private static View choice(Context c, String title, String note, String[] labels, int selected, java.util.function.IntConsumer change) {
        LinearLayout row = Kit.choice(c, title, note, labels, selected, i -> {});
        LinearLayout chips = (LinearLayout) row.getChildAt(row.getChildCount() - 1);
        for (int i = 0; i < labels.length; i++) {
            final int at = i;
            chips.getChildAt(i).setOnClickListener(v -> {
                change.accept(at);
                for (int j = 0; j < chips.getChildCount(); j++) {
                    View chip = chips.getChildAt(j);
                    chip.setBackground(new Plate(j == at ? Plate.PRIMARY : Plate.SECONDARY).cut(6));
                    chip.setContentDescription(title + ", " + labels[j] + (j == at ? T.t(", in use") : ""));
                }
            });
        }
        return row;
    }
    /** A slider in a plate like the other rows: its name, the value on the right, a line on what it does. */
    private static void slider(Context c, LinearLayout p, String name, String note, int min, int max, int value, Value change) {
        LinearLayout row = Kit.column(c);
        row.setBackground(new Plate(Plate.ROW));
        row.setPadding(Ui.dp(16), Ui.dp(11), Ui.dp(14), Ui.dp(6));
        LinearLayout head = new LinearLayout(c);
        head.addView(Ui.medium(c, name, 16, Ui.TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        TextView amount = Ui.medium(c, value + "%", 16, Ui.BLOOD_HOT);
        head.addView(amount);
        row.addView(head);
        TextView sub = Ui.text(c, note, 13.5f, Ui.MUTED);
        sub.setPadding(0, Ui.dp(3), 0, 0);
        row.addView(sub);
        SeekBar bar = new SeekBar(c); bar.setMax(max - min); bar.setProgress(value - min);
        bar.setContentDescription(name);
        bar.setKeyProgressIncrement(5);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.BLOOD_HOT));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.TEXT));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int n, boolean user) {
                amount.setText((n + min) + "%");
                if (user) change.set(n + min);
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        Kit.add(row, bar, -1, Ui.dp(44), 2);
        Kit.add(p, row, -1, -2, 10);
    }
    private TouchSettings() {}
}
