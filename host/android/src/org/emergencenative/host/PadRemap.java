// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/**
 * A PadMap at work in a running game: what the player presses in, what the game is given out. Keeps count, so a game
 * button two inputs press (its own and a back paddle) stays down until both are let go, and turns a trigger into a
 * button or a button into a trigger where the map says so. No Android classes (tests/quickkeys).
 *
 * Triggers: on most pads they are analogue axes. A trigger that presses the other trigger keeps its analogue value.
 * A trigger that presses a button counts as pressed from half-way and as let go near rest; a button that presses a
 * trigger pulls it all the way.
 */
public final class PadRemap {
    /** Where the results go. */
    public interface Out {
        /** A game button goes down or up as a key. */
        void button(int button, boolean down);
        /** A button that presses a trigger changed on a pad with analogue triggers: send the triggers again. */
        void triggers();
    }

    private final PadMap map;
    private final int[] count = new int[PadMap.SIZE];
    private int pushed;   // the pad's own triggers, while they press a button: bit 0 left, bit 1 right

    public PadRemap(PadMap map) { this.map = map; }

    /**
     * A key went down (not a repeat) or up. axisTriggers: the pad this goes to has analogue triggers.
     * False when the input is not one the map knows: the game gets the event as it is.
     */
    public boolean key(int id, boolean down, boolean axisTriggers, Out out) {
        int own = PadMap.index(id);
        // Many pads send a trigger as a key as well as an axis. On those the axis speaks for it.
        if (axisTriggers && (own == PadMap.LT || own == PadMap.RT)) return true;
        int t = map.target(id);
        if (t < 0) return false;
        press(t, down, axisTriggers, out);
        return true;
    }

    private void press(int t, boolean down, boolean axisTriggers, Out out) {
        if (down) { if (count[t]++ > 0) return; }
        else { if (count[t] == 0 || --count[t] > 0) return; }
        if (axisTriggers && (t == PadMap.LT || t == PadMap.RT)) out.triggers();
        else out.button(t, down);
    }

    /**
     * The pad's own triggers as they are now (0 to 1); game[0] and game[1] get the game's left and right trigger.
     * A trigger that presses a button sends that button through out as it crosses the line.
     */
    public void triggers(float lt, float rt, float[] game, Out out) {
        game[0] = game[1] = 0f;
        for (int i = 0; i < 2; i++) {
            float v = i == 0 ? lt : rt;
            int t = map.to(PadMap.LT + i);
            if (t == PadMap.LT || t == PadMap.RT) { game[t - PadMap.LT] = Math.max(game[t - PadMap.LT], v); continue; }
            boolean was = (pushed & 1 << i) != 0, now = v > (was ? 0.1f : 0.5f);
            if (now == was) continue;
            pushed ^= 1 << i;
            press(t, now, true, out);
        }
        for (int i = 0; i < 2; i++) if (count[PadMap.LT + i] > 0) game[i] = 1f;
    }

    /** Whether anything is held through the map (for a log line). */
    public boolean holding() {
        for (int c : count) if (c > 0) return true;
        return false;
    }

    /** The game's window lost the pad and everything was let go there: nothing is held here either. */
    public void reset() {
        java.util.Arrays.fill(count, 0);
        pushed = 0;
    }
}
