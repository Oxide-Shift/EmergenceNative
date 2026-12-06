// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

/**
 * Where a game's install reports its progress and learns that the player cancelled. The app
 * implements it. Stages: 0 inspect, 1 copy, 2 title update, 3 verify, 4 finish (an install may
 * skip a stage, never add one). Bytes drive the bar, the speed and the time left, so report a
 * few times a second.
 */
public interface InstallSink {
    void report(int stage, long bytesDone, long bytesTotal, int filesDone, int filesTotal, String item);

    boolean cancelled();
}
