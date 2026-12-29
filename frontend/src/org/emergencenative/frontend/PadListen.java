// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.emergencenative.host.QuickBinds;
import org.emergencenative.host.QuickPad;

/**
 * The dialog that takes the next button pressed on the pad (quick keys, and the player's own buttons). MainActivity
 * hands it every pad event of both screens before the launcher reads any of them itself. A press already down when it
 * opened does not count (only a fresh press, or a fresh push, does), and the rest of the press that was taken never
 * reaches the page behind.
 */
abstract class PadListen {
    private static final int WAIT_MS = 8000;

    final MainActivity a;
    private boolean open = true;
    private int takenKey, takenPush = -1;   // the press that was the answer, until it is let go: a key, or a push
    private TextView say;
    private LinearLayout panel;
    private final Runnable tooLong = new Runnable() { @Override public void run() { if (isOpen()) a.closeDialog(); } };

    PadListen(MainActivity a) { this.a = a; }

    /** The dialog's heading, and the line under "Press the button you want" that says what may be pressed. */
    abstract String title();
    abstract String hint();
    /** The player pressed this. True when it was taken (the dialog is closed by then); false after say() told why not. */
    abstract boolean answer(int id);

    void say(String why) { say.setText(why); }

    boolean isOpen() { return open; }

    void open() {
        panel = Screens.panel(a, title(), T.t("Press the button you want"), hint());
        say = Ui.medium(a.ui, "", 14.5f, Ui.EMBER);
        say.setMinHeight(Ui.dp(22));
        Kit.add(panel, say, -1, -2, 10);
        View left = new View(a.ui);   // the time left
        left.setBackgroundColor(Ui.BLOOD_HOT);
        Kit.add(panel, left, -1, Ui.dp(3), 10);
        // For a finger: on the pad every button is an answer.
        View cancel = Kit.button(a.ui, T.t("Cancel"), Plate.SECONDARY, v -> a.closeDialog());
        cancel.setFocusable(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Ui.dp(16); lp.gravity = Gravity.END;
        panel.addView(cancel, lp);
        a.dialog(panel, null, 460);
        panel.postDelayed(tooLong, WAIT_MS);
        if (Ui.still()) left.setVisibility(View.INVISIBLE);
        else {
            left.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.setPivotX(0));
            left.animate().scaleX(0f).setDuration(WAIT_MS).setInterpolator(new android.view.animation.LinearInterpolator()).start();
        }
    }

    /** The dialog has gone, by an answer, a touch, Back or time. */
    void closed() {
        open = false;
        if (panel != null) panel.removeCallbacks(tooLong);
    }

    /** True: the launcher must not see this key. */
    boolean key(KeyEvent e) {
        int code = e.getKeyCode(), id = QuickPad.id(e);
        boolean fresh = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        if (!open) {
            if (takenKey == 0 || id != takenKey) return false;
            if (fresh || e.getAction() == KeyEvent.ACTION_UP) takenKey = 0;
            return !fresh;
        }
        // Back closes the dialog the usual way; the device's volume keys keep working.
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_VOLUME_UP
                || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE) return false;
        if (fresh && answer(id)) takenKey = id;
        return true;
    }

    /** The same for the sticks, the D-pad and the triggers: what was pushed before this event, and what is now. */
    boolean motion(int was, int now) {
        if (!open) {
            if (takenPush < 0 || (was & 1 << takenPush) == 0) return false;
            if ((now & 1 << takenPush) == 0) takenPush = -1;
            return true;
        }
        int pushed = now & ~was;
        int bit = Integer.numberOfTrailingZeros(pushed);
        if (pushed != 0 && answer(QuickBinds.fromBit(bit))) takenPush = bit;
        return true;
    }
}
