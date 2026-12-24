// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

/**
 * Preview of the lower screen from Settings, with no game running. During play the game host shows the same
 * {@link LowerScreenView} through {@link LowerPresentation} instead, so the game keeps input focus.
 */
public final class LowerScreenActivity extends Activity {
    private LowerScreenView view;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        getWindow().setDecorFitsSystemWindows(false);
        // Truthful state: "Paused" may only appear after a running game acknowledges a pause. This is a preview.
        view = new LowerScreenView(this, Games.byId(getIntent().getStringExtra("game")), T.t("Preview"), Ui.INFO,
                new SessionPanel.Host() {
                    @Override public void resume() {}
                    @Override public void end() { finish(); }
                });
        if (getIntent().getBooleanExtra("panel", false)) view.controls(false);
        if (getIntent().hasExtra("soft")) view.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setContentView(view);
        // The preview also shows what an unlock looks like here: the card, and the omen's glow with it.
        view.postDelayed(view::sampleUnlock, 1600);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_BUTTON_A)
            // With its repeat count: a held A is one long press (unticking a collectible), not a row of fresh presses.
            return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), KeyEvent.KEYCODE_DPAD_CENTER,
                    e.getRepeatCount(), e.getMetaState(), e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource()));
        if (code == KeyEvent.KEYCODE_BUTTON_B) {
            if (e.getAction() == KeyEvent.ACTION_UP) onBackPressed();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has) Ui.immersive(getWindow());
    }

    @Override public void onBackPressed() { if (!view.back()) super.onBackPressed(); }
}
