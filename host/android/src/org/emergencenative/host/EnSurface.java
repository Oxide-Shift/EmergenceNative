// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.content.Context;
import android.util.Log;
import android.view.SurfaceHolder;

import org.libsdl.app.SDLSurface;

import java.io.File;

/**
 * The game's surface view. Android takes the surface away whenever the game leaves the screen
 * (Home, another app, Settings, sleep) and hands out a new one when it comes back. The runtime's
 * presenter must let go of the old window before it is released and be given the new one, or it
 * paints into an abandoned window and the game dies (2026-11-30, Judgment on the Thor).
 *
 * The two native functions live in the runtime's graphics library (SDK patch 0054). That library
 * is opened by the runtime itself after the game starts, so it is bound here on first use; with
 * a runtime that does not have them the calls are skipped and nothing else changes.
 */
final class EnSurface extends SDLSurface {
    private static final String TAG = "EmergenceHost";
    private final File graphicsLibrary;
    private final int frameRate;
    private final ScreenRate screenRate;
    private boolean bound, unavailable;

    EnSurface(Context context, File graphicsLibrary, int frameRate, ScreenRate screenRate) {
        super(context);
        this.graphicsLibrary = graphicsLibrary;
        this.frameRate = frameRate;
        this.screenRate = screenRate;
    }

    private static native void nativeSurfaceLost();

    private static native void nativeSurfaceReady(Object surface);

    // In the runtime's XAM library (loaded by the host at start; SDK patch 0055): tells the game
    // the system UI covers it, which is what console games pause on, and that it is gone again.
    private static native void nativeGameHidden(boolean hidden);

    private static boolean pauseUnavailable;

    private static void gameHidden(boolean hidden) {
        if (pauseUnavailable) return;
        try {
            nativeGameHidden(hidden);
        } catch (UnsatisfiedLinkError e) {
            pauseUnavailable = true;
            Log.w(TAG, "this runtime cannot tell the game it is hidden: " + e.getMessage());
        }
    }

    // The session panel (Home/Mode or Back) is a translucent screen over the game: the surface stays, so nothing
    // above ever told the game it was covered and it played on under the panel (owner, 2026-12-02: "overlay isn't
    // pausing the game"). The host says so here; while the panel is open a returning surface does not un-pause.
    private static volatile boolean panelOpen;

    static void panel(boolean open) {
        panelOpen = open;
        gameHidden(open);
    }

    // SDK patch 0065: the driver's pipeline cache to its file, now.
    private static native void nativeSaveCaches();

    /**
     * Before the host ends the process without the engine's shutdown (End session): has the
     * runtime write what the driver compiled in this session, so the next start does not
     * compile it again. Waits at most maxMillis; a save still running then is cut off by the
     * end of the process, which leaves the previous file (it is written beside it and renamed).
     */
    void saveCaches(long maxMillis) {
        if (!bind()) return;
        Thread saver = new Thread(() -> {
            try {
                nativeSaveCaches();
            } catch (UnsatisfiedLinkError e) {
                Log.w(TAG, "this runtime cannot save its caches on request: " + e.getMessage());
            }
        }, "en-save-caches");
        long start = System.currentTimeMillis();
        saver.start();
        try {
            saver.join(maxMillis);
        } catch (InterruptedException ignored) {
        }
        Log.i(TAG, "caches saved before the end of the session: " + (saver.isAlive() ? "not finished after " : "")
                + (System.currentTimeMillis() - start) + " ms");
    }

    // SDK patch 0338: the newest frame times in microseconds, newest last; the answer is the count of all frames so far.
    // nativeFrameTimes: every picture the game finished. nativeShownTimes: every new one handed to the screen.
    private static native long nativeFrameTimes(int[] out);
    private static native long nativeShownTimes(int[] out);

    private static volatile boolean opened, timesUnavailable, shownUnavailable;

    /** Fills out and gives the count of frames so far; -1 when this runtime cannot tell (or not yet). */
    static long frameTimes(int[] out) {
        if (!opened || timesUnavailable) return -1;
        try {
            return nativeFrameTimes(out);
        } catch (UnsatisfiedLinkError e) {
            timesUnavailable = true;
            Log.i(TAG, "this runtime has no live frame times");
            return -1;
        }
    }

    /** The same for the pictures that went to the screen. */
    static long shownTimes(int[] out) {
        if (!opened || shownUnavailable) return -1;
        try {
            return nativeShownTimes(out);
        } catch (UnsatisfiedLinkError e) {
            shownUnavailable = true;
            return -1;
        }
    }

    private boolean bind() {
        if (bound || unavailable) return bound;
        if (graphicsLibrary == null || !graphicsLibrary.isFile()) {
            unavailable = true;
            return false;
        }
        try {
            // Already open in this process (the runtime opened it): this only makes its
            // functions visible to this class.
            System.load(graphicsLibrary.getAbsolutePath());
            bound = true;
            opened = true;
        } catch (UnsatisfiedLinkError e) {
            unavailable = true;
            Log.w(TAG, "surface hand-over not available: " + e.getMessage());
        }
        return bound;
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        gameHidden(true);
        // First, while the window still exists: the presenter finishes its frame and lets go.
        if (bind()) {
            try {
                nativeSurfaceLost();
            } catch (UnsatisfiedLinkError e) {
                unavailable = true;
                bound = false;
                Log.w(TAG, "this runtime has no surface hand-over: " + e.getMessage());
            }
        }
        super.surfaceDestroyed(holder);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        super.surfaceChanged(holder, format, width, height);
        // Reapply the hint to replacement surfaces. The default keeps Android's existing choice.
        if (frameRate != 30 && android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                holder.getSurface().setFrameRate(frameRate, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
            } catch (IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "frame rate hint unavailable: " + e.getMessage());
            }
        }
        if (screenRate != null) screenRate.surface(holder.getSurface());
        if (bind()) {
            try {
                nativeSurfaceReady(holder.getSurface());
            } catch (UnsatisfiedLinkError e) {
                unavailable = true;
                bound = false;
                Log.w(TAG, "this runtime has no surface hand-over: " + e.getMessage());
            }
        }
        if (!panelOpen) gameHidden(false);
    }
}
