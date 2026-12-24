// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** Run with -Xint to measure application allocations; Android dispatch/rendering needs device profiling. */
public final class TouchAllocationTest {
    private static final class Sink implements TouchInput.Sink {
        volatile float value;
        public void button(int b, boolean down) { value = down ? b : 0; }
        public void stick(int s, float x, float y) { value = x + y + s; }
        public void control(int c, boolean down) { value = c; }
        public void panel() { value = -1; }
    }
    private static volatile float seen;
    private static void exercise(TouchInput input, TouchLayout layout, int count) {
        for (int i = 0; i < count; i++) {
            long now = i * 10000L;
            // the stick (dragged past its ring), Fire with a drag, Aim, Cover, a weapon flick, the fade
            float sx = layout.cx[TouchLayout.STICK], sy = layout.cy[TouchLayout.STICK];
            int fire = TouchLayout.FIRE, weapons = TouchLayout.WEAPONS;
            input.press(0, sx, sy, now);
            input.press(7, layout.cx[fire], layout.cy[fire], now);
            input.move(0, sx + 400, sy - 20, now + 16);
            input.move(7, layout.cx[fire] - 40, layout.cy[fire] + 20, now + 16);
            input.move(7, layout.cx[fire] - 80, layout.cy[fire] + 40, now + 32);
            input.press(3, layout.cx[TouchLayout.AIM], layout.cy[TouchLayout.AIM], now + 32);
            input.press(4, layout.cx[TouchLayout.COVER], layout.cy[TouchLayout.COVER], now + 32);
            input.press(5, layout.cx[weapons], layout.cy[weapons], now + 32);
            input.move(5, layout.cx[weapons] + 60, layout.cy[weapons], now + 40);
            input.lift(5, now + 50); input.lift(3, now + 50);
            input.lift(7, now + 60); input.tick(now + 80); input.tick(now + 300); input.fade();
            input.lift(4, now + 320); input.lift(0, now + 330); input.tick(now + 5000); input.tick(now + 5200); input.cancel();
            // the look side in both styles: the stick under the thumb (dragged past its ring and back, held, with
            // Aim going on under it) and the swipe; what a frame reads to draw the stick
            float lx = 30 + 1200 * .58f, ly = 20 + 600 * .5f;
            input.lookStyle = i % 2 == 0 ? TouchInput.LOOK_STICK : TouchInput.LOOK_SWIPE;
            input.press(8, lx, ly, now + 6000);
            input.move(8, lx + 30, ly - 12, now + 6016); input.move(8, lx + 300, ly + 40, now + 6032); input.move(8, lx + 180, ly, now + 6048);
            input.press(3, layout.cx[TouchLayout.AIM], layout.cy[TouchLayout.AIM], now + 6050); input.lift(3, now + 6060);
            if (input.looking()) seen = input.lookOriginX + input.lookOriginY + input.lookKnobX + input.lookKnobY + input.lookRadius();
            input.tick(now + 6100); input.lift(8, now + 6200); input.tick(now + 6400);
            // the set changes under held fingers, and back
            input.press(7, layout.cx[fire], layout.cy[fire], now + 7000); input.press(0, sx, sy, now + 7000);
            layout.state = 1 + i % 2; layout.fit(30, 20, 1200, 600, 1, 1, false);
            input.switched(layout.state == TouchPolicy.CUTSCENE, now + 7016);
            input.move(7, layout.cx[fire] - 90, layout.cy[fire], now + 7032); input.move(0, sx + 90, sy, now + 7032);
            input.press(4, layout.cx[TouchLayout.COVER], layout.cy[TouchLayout.COVER], now + 7040); input.lift(4, now + 7100);
            // in a menu: a corner tag and B; the glass swiped a long way down and then across, with the steps
            // that wait their turn; a tap; two fingers dragged for the right stick; what a frame reads of the trail
            input.press(5, layout.cx[TouchLayout.RT], layout.cy[TouchLayout.RT], now + 7040); input.lift(5, now + 7100);
            input.press(5, layout.cx[TouchLayout.MELEE], layout.cy[TouchLayout.MELEE], now + 7110); input.lift(5, now + 7150);
            input.press(6, 630, 200, now + 7200); input.move(6, 632, 260, now + 7216); input.move(6, 628, 420, now + 7232);
            for (int k = 0; k < 12; k++) input.tick(now + 7240 + k * 60);
            input.move(6, 900, 430, now + 7980); input.move(6, 620, 425, now + 7996); input.lift(6, now + 8010);
            for (int k = 0; k < 12; k++) input.tick(now + 8020 + k * 60);
            for (int k = 0; k < TouchInput.TRAILS; k++) seen = input.trailX[k] + input.trailY[k] + input.trailDir[k] + input.trailAt[k];
            input.press(9, 500, 300, now + 9000); input.lift(9, now + 9060); input.tick(now + 9200);
            input.press(10, 500, 300, now + 9300); input.press(11, 640, 310, now + 9310);
            input.move(10, 505, 420, now + 9326); input.move(11, 640, 430, now + 9326); input.move(10, 500, 200, now + 9342);
            input.lift(11, now + 9400); input.move(10, 700, 500, now + 9410); input.lift(10, now + 9420);
            seen = input.menuFirst() + input.menuNext() + input.menuSteps + input.menuTaps;
            input.lift(7, now + 9440); input.lift(0, now + 9440); input.tick(now + 9460); input.tick(now + 9480);
            layout.state = TouchPolicy.FULL; layout.fit(30, 20, 1200, 600, 1, 1, false);
            input.switched(false, now + 9500); input.tick(now + 9700); input.cancel();
        }
    }
    public static void main(String[] args) {
        java.lang.management.ThreadMXBean basic = java.lang.management.ManagementFactory.getThreadMXBean();
        if (!(basic instanceof com.sun.management.ThreadMXBean)) {
            System.out.println("TouchAllocationTest: skipped (JDK has no allocation counter)"); return;
        }
        com.sun.management.ThreadMXBean meter = (com.sun.management.ThreadMXBean) basic;
        if (!meter.isThreadAllocatedMemorySupported()) {
            System.out.println("TouchAllocationTest: skipped (allocation counter unsupported)"); return;
        }
        meter.setThreadAllocatedMemoryEnabled(true);
        TouchLayout layout = new TouchLayout(); layout.fit(30, 20, 1200, 600, 1, 1, false);
        TouchInput input = new TouchInput(layout, new Sink()); input.started = true;
        long thread = Thread.currentThread().getId();
        // Warm the management counter too; its first use can initialize JDK support classes.
        meter.getThreadAllocatedBytes(thread);
        exercise(input, layout, 100000);
        long before = meter.getThreadAllocatedBytes(thread);
        exercise(input, layout, 250000);
        long bytes = meter.getThreadAllocatedBytes(thread) - before;
        if (bytes != 0) throw new AssertionError("Pure input allocated " + bytes + " bytes");
        System.out.println("TouchAllocationTest: 0 bytes across 250000 move/fire/drag/look/switch/release cycles after warmup");
    }
}
