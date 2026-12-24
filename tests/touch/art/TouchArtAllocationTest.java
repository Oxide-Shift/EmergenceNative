// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

import android.graphics.Canvas;

/**
 * TouchArt's own frames create nothing. Compiled against the stand-ins in tests/touch/art/android (the calls
 * TouchArt makes, doing nothing), not against Android: what the device's renderer does needs device profiling.
 * Run with -Xint, as TouchAllocationTest is.
 */
public final class TouchArtAllocationTest {
    private static final int[] ICONS = {TouchArt.FIRE_HIP, TouchArt.FIRE_AIMED, TouchArt.AIM_OFF, TouchArt.AIM_ON, TouchArt.COVER,
            TouchArt.ROLL, TouchArt.RUN, TouchArt.USE, TouchArt.MELEE, TouchArt.MELEE_ON, TouchArt.RELOAD, TouchArt.EYE,
            TouchArt.WEAPONS, TouchArt.TACCOM, TouchArt.ZOOM, TouchArt.STICK, TouchArt.GRENADE, TouchArt.PISTOL,
            TouchArt.RIFLE, TouchArt.SHOTGUN, TouchArt.LETTER_A, TouchArt.LETTER_B, TouchArt.LETTER_X, TouchArt.LETTER_Y,
            TouchArt.ARROW_UP, TouchArt.ARROW_DOWN, TouchArt.ARROW_LEFT, TouchArt.ARROW_RIGHT};
    private static final char[] PIP = {0, 'A', 'B', 'X', 'Y'};

    /** Frames as the layer draws them: every icon, pressed and let go, both sticks' rings, the tags, the drops. */
    private static void frames(TouchArt art, Canvas c, int count, long from) {
        for (int n = 0; n < count; n++) {
            long now = from + n * 16L;
            boolean held = n % 40 < 20;
            for (int i = 0; i < ICONS.length; i++) {
                art.press(i, held, 100 + i * 30, 300, 40 + i);
                art.lit(i, n % 64 < 32 && i == 2);
            }
            if (n % 40 == 0) art.snap(5);
            art.frame(now);
            art.animating();
            float alpha = .2f + (n % 9) * .1f;
            art.drops(c, alpha);
            art.ring(c, 300, 500, 180, alpha);
            // the look stick: a second ring of another size in the same frame (its plain cog is a button like the rest)
            art.ring(c, 900, 420, 144, alpha * .8f);
            for (int i = 0; i < ICONS.length; i++) art.button(c, i, 100 + i * 30, 300, 40 + i, 11 + i, ICONS[i], PIP[i % PIP.length], alpha);
            art.tag(c, 400, 20, 60, 36, TouchArt.PANEL, alpha);
            art.tag(c, 800, 20, 60, 36, TouchArt.PAUSE, alpha);
            art.tag(c, 870, 20, 60, 36, TouchArt.SCORES, alpha);
            // the arrows a swipe leaves in a menu, bare
            for (int k = 0; k < 4; k++) art.chevron(c, 500 + k * 40, 600 - n % 30, 48, k, alpha * (1 - (n % 13) / 13f));
            // a menu's corner tags: another size of tag in the same frame, with two letters
            for (int k = 0; k < 4; k++) art.tag(c, 20 + k * 90, 30, 76, 46, TouchArt.TAG_LT + k, alpha);
        }
    }
    public static void main(String[] args) {
        java.lang.management.ThreadMXBean basic = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(basic instanceof com.sun.management.ThreadMXBean)) {
            System.out.println("TouchArtAllocationTest: skipped (JDK has no allocation counter)"); return;
        }
        com.sun.management.ThreadMXBean meter = (com.sun.management.ThreadMXBean) basic;
        if (!meter.isThreadAllocatedMemorySupported()) {
            System.out.println("TouchArtAllocationTest: skipped (allocation counter unsupported)"); return;
        }
        meter.setThreadAllocatedMemoryEnabled(true);
        TouchArt art = new TouchArt(3);
        art.spins(0, true); art.saw(8);
        Canvas c = new Canvas();
        // the pictures are made when the layout is known, before any frame
        for (int i = 0; i < ICONS.length; i++) art.prepare(i, 40 + i, 11 + i);
        int made = Canvas.draws;
        long thread = Thread.currentThread().getId();
        meter.getThreadAllocatedBytes(thread);
        frames(art, c, 2000, 1000);
        long before = meter.getThreadAllocatedBytes(thread);
        int drawn = Canvas.draws;
        frames(art, c, 20000, 100000);
        long bytes = meter.getThreadAllocatedBytes(thread) - before;
        if (made == 0 || Canvas.draws - drawn < 20000 * 100) throw new AssertionError("the frames drew too little to mean anything");
        if (bytes != 0) throw new AssertionError("TouchArt's frames allocated " + bytes + " bytes");
        System.out.println("TouchArtAllocationTest: 0 bytes across 20000 frames of every icon, both rings, tags and drops (stand-in canvas)");
    }
}
