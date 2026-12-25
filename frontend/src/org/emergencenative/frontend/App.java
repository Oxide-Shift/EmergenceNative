// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.Application;

/**
 * Runs before any screen: reads the table for the player's language, so that text held in constants is
 * already in that language when its class first loads. The game's own process (":game") shows no launcher
 * text and skips it.
 */
public final class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        String process = getProcessName();
        if (process == null || !process.endsWith(":game")) {
            CrashTrail.keep(this);   // first, so a crash in anything below says where
            Prefs.firstRunAgainIfAsked(this);   // before anything reads a setting (developer reset, adb only)
            T.load(this);
            // What this device is (chip, GPU, memory), found out off the interface thread before a screen asks.
            new Thread(() -> Device.info(this), "device").start();
        }
    }
}
