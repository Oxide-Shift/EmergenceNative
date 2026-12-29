// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.app.Activity;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

/**
 * Testing only: "--en.env=EN_SCREEN_RATE=60|120|log" in one start's test options. 60 and 120 make the game's own window ask
 * for that screen rate; "log" asks for nothing. All three write to Android's log which rate the screen really has, at the
 * start and at every change. Any other value, or none, does nothing at all. No device setting is touched: the request is
 * the window's and ends with it.
 *
 * Why (Thor, 2026-12-28): the panel fell from 120 to 60 Hz in some runs and not in others, up to 46 s after the start,
 * so runs of the frame generation could not be compared.
 */
final class ScreenRate implements DisplayManager.DisplayListener {
    static final String SWITCH = "EN_SCREEN_RATE";
    private static final String TAG = "EmergenceHost";
    private final Activity activity;
    private final int want;     // 0: only log
    private float lastRate;
    private int lastMode;

    /** The rate a value asks for: 60 or 120, 0 for "log", -1 for everything else (off). */
    static int parse(String value) {
        return "60".equals(value) ? 60 : "120".equals(value) ? 120 : "log".equals(value) ? 0 : -1;
    }

    /** Null when the switch is off. */
    static ScreenRate start(Activity activity, String value) {
        int want = parse(value);
        if (want < 0) return null;
        ScreenRate r = new ScreenRate(activity, want);
        r.begin();
        return r;
    }

    private ScreenRate(Activity activity, int want) {
        this.activity = activity;
        this.want = want;
    }

    private Display display() {
        Display d = android.os.Build.VERSION.SDK_INT >= 30 ? activity.getDisplay() : null;
        return d != null ? d : activity.getWindowManager().getDefaultDisplay();
    }

    private void begin() {
        Display d = display();
        Display.Mode now = d.getMode();
        StringBuilder modes = new StringBuilder();
        int id = 0;
        for (Display.Mode m : d.getSupportedModes()) {
            modes.append(' ').append(m.getModeId()).append(':').append(m.getPhysicalWidth()).append('x').append(m.getPhysicalHeight())
                 .append('@').append(m.getRefreshRate());
            if (m.getPhysicalWidth() == now.getPhysicalWidth() && m.getPhysicalHeight() == now.getPhysicalHeight()
                    && Math.abs(m.getRefreshRate() - want) < 1f) id = m.getModeId();
        }
        if (want != 0 && id != 0) {
            WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
            lp.preferredDisplayModeId = id;
            activity.getWindow().setAttributes(lp);
        }
        Log.i(TAG, "EN screen rate: test, asked " + (want == 0 ? "nothing (log only)" : want + " Hz, mode " + (id == 0 ? "none fits" : id))
                + ", display " + d.getDisplayId() + ", modes" + modes);
        given("at the start");
        DisplayManager dm = (DisplayManager) activity.getSystemService(Activity.DISPLAY_SERVICE);
        dm.registerDisplayListener(this, new Handler(Looper.getMainLooper()));
    }

    /** The same request on the game's surface; a new surface needs it again. */
    void surface(Surface surface) {
        if (want != 0 && android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                surface.setFrameRate(want, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
                Log.i(TAG, "EN screen rate: surface asked for " + want + " Hz");
            } catch (IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "EN screen rate: the surface took no request: " + e.getMessage());
            }
        }
        given("with a new surface");
    }

    private void given(String when) {
        Display d = display();
        lastRate = d.getRefreshRate();
        lastMode = d.getMode().getModeId();
        Log.i(TAG, "EN screen rate: given " + lastRate + " Hz, mode " + lastMode + " (" + d.getMode().getRefreshRate() + " Hz), " + when
                + (want != 0 && Math.abs(d.getMode().getRefreshRate() - want) >= 1f ? ", NOT the rate asked for" : ""));
    }

    @Override public void onDisplayChanged(int displayId) {
        Display d = display();
        if (displayId != d.getDisplayId()) return;
        if (d.getRefreshRate() != lastRate || d.getMode().getModeId() != lastMode) given("changed");
    }

    @Override public void onDisplayAdded(int displayId) {}

    @Override public void onDisplayRemoved(int displayId) {}

    void stop() {
        ((DisplayManager) activity.getSystemService(Activity.DISPLAY_SERVICE)).unregisterDisplayListener(this);
    }
}
