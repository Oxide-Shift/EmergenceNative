// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/** Plain Java, no Android test runner or dependencies. */
public final class PadMapTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }

    private static final class Game implements PadRemap.Out {
        final boolean[] down = new boolean[PadMap.SIZE];
        final StringBuilder log = new StringBuilder();
        int triggers;
        public void button(int b, boolean d) { check(down[b] != d, "no button is sent down twice or up twice: " + b); down[b] = d; log.append(d ? '+' : '-').append(b).append(' '); }
        public void triggers() { triggers++; }
        String took() { String s = log.toString().trim(); log.setLength(0); return s; }
    }

    private static final int KA = 96, KB = 97, KX = 99, KY = 100, KLB = 102, KRB = 103, KLT = 104, KRT = 105, KSTART = 108,
            PADDLE = 188, PADDLE2 = QuickBinds.SCAN + 704, DPAD_UP = 19;

    public static void main(String[] args) {
        // ---- the map ----
        PadMap m = PadMap.standard();
        check(m.isStandard() && m.changed() == 0 && !m.touchesTriggers(), "standard");
        check(m.toString().equals("1:0,1,2,3,4,5,6,7,8,9,10,11"), "standard as text: " + m);
        for (int b = 0; b < PadMap.SIZE; b++) check(m.target(PadMap.key(b)) == b && PadMap.index(PadMap.key(b)) == b, "each presses itself");
        check(m.target(PADDLE) == -1 && m.target(DPAD_UP) == -1, "anything else is not the map's");

        // one of the twelve changes places
        PadMap ab = m.with(PadMap.A, KB);
        check(ab.target(KB) == PadMap.A && ab.target(KA) == PadMap.B, "B presses A, so A presses B");
        check(ab.changed() == 2 && !ab.isStandard() && !ab.touchesTriggers(), "two changed");
        check(ab.with(PadMap.A, KA).isStandard(), "and back");
        check(ab.with(PadMap.A, KB) == ab, "the same again changes nothing");
        // three in a ring: X presses A while B already does
        PadMap ring = ab.with(PadMap.A, KX);
        check(ring.target(KX) == PadMap.A && ring.target(KB) == PadMap.X && ring.target(KA) == PadMap.B, "the one that had the job takes the newcomer's old one");
        boolean[] seen = new boolean[PadMap.SIZE];
        for (int b = 0; b < PadMap.SIZE; b++) { check(!seen[ring.to(b)], "never two of the twelve on one game button"); seen[ring.to(b)] = true; }
        for (int b = 0; b < PadMap.SIZE; b++) check(ring.sources(b).length == 1, "and none without one");

        // an added button
        PadMap pad = m.with(PadMap.A, PADDLE);
        check(pad.target(PADDLE) == PadMap.A && pad.target(KA) == PadMap.A, "a paddle presses A as well");
        check(pad.sources(PadMap.A).length == 2 && pad.sources(PadMap.A)[0] == KA && pad.sources(PadMap.A)[1] == PADDLE, "both listed, the pad's own first");
        check(pad.changed() == 1, "one changed");
        PadMap moved = pad.with(PadMap.RB, PADDLE);
        check(moved.target(PADDLE) == PadMap.RB && moved.sources(PadMap.A).length == 1, "choosing it again moves it");
        PadMap full = m;
        for (int i = 0; i < PadMap.MAX_EXTRA; i++) full = full.with(PadMap.A, 188 + i);
        check(full != null && full.with(PadMap.A, 188 + PadMap.MAX_EXTRA) == null, "so many and no more");
        check(full.with(PadMap.B, 188) != null, "one already there can still move");

        // what may be chosen
        check(m.with(PadMap.A, DPAD_UP) == null && m.with(PadMap.A, QuickBinds.LS_UP) == null, "not the D-pad, not a stick");
        check(m.with(PadMap.A, 4) == null && m.with(PadMap.A, 3) == null && m.with(PadMap.A, 0) == null, "not Back, not Home");
        check(m.with(PadMap.A, KLT) != null && m.with(PadMap.LT, KA) != null, "a trigger may");
        check(m.with(PadMap.A, KLT).touchesTriggers() && m.with(PadMap.LT, PADDLE).touchesTriggers() && m.with(PadMap.LT, KRT).touchesTriggers(), "and the host is told");

        // the other layout
        PadMap swapped = m.facesSwapped();
        check(swapped.target(KA) == PadMap.B && swapped.target(KB) == PadMap.A && swapped.target(KX) == PadMap.Y && swapped.target(KY) == PadMap.X, "faces swapped");
        check(swapped.facesSwapped().isStandard(), "twice is standard");
        check(pad.facesSwapped().target(PADDLE) == PadMap.A, "an added button keeps its job");

        // as text
        for (PadMap each : new PadMap[]{m, ab, ring, pad, moved, full, swapped, m.with(PadMap.LT, PADDLE2).with(PadMap.A, KLT)}) {
            PadMap back = PadMap.parse(each.toString());
            check(back.toString().equals(each.toString()), "there and back: " + each);
            for (int id : new int[]{KA, KB, KX, KY, KLT, KRT, PADDLE, PADDLE2, 188 + 3}) check(back.target(id) == each.target(id), "the same map");
        }
        check(m.with(PadMap.LT, PADDLE2).toString().endsWith(";s704>6"), "a scan code as text");
        for (String bad : new String[]{null, "", "2:0,1,2,3,4,5,6,7,8,9,10,11", "1:0,1,2", "1:0,0,2,3,4,5,6,7,8,9,10,11", "1:0,1,2,3,4,5,6,7,8,9,10,12",
                "1:0,1,2,3,4,5,6,7,8,9,10,x", "1:0,1,2,3,4,5,6,7,8,9,10,11;k96>1", "1:0,1,2,3,4,5,6,7,8,9,10,11;k188>12", "1:0,1,2,3,4,5,6,7,8,9,10,11;k19>1",
                "1:0,1,2,3,4,5,6,7,8,9,10,11;k188>1;k188>2", "1:0,1,2,3,4,5,6,7,8,9,10,11;q188>1", "1:0,1,2,3,4,5,6,7,8,9,10,11;k188", "1:0,1,2,3,4,5,6,7,8,9,10,11;k4>1"})
            check(PadMap.parse(bad).isStandard(), "unreadable is standard: " + bad);

        // ---- at work ----
        Game g = new Game();
        PadRemap r = new PadRemap(ab);
        check(r.key(KB, true, true, g) && g.took().equals("+0"), "B down is A down");
        check(r.key(KB, false, true, g) && g.took().equals("-0"), "and up");
        check(r.key(KSTART, true, true, g) && g.took().equals("+10") && r.key(KSTART, false, true, g) && g.took().equals("-10"), "an unchanged one goes through the same door");
        check(!r.key(DPAD_UP, true, true, g) && !r.key(PADDLE, true, true, g) && g.took().isEmpty(), "what the map does not know is the game's as it is");
        check(r.key(KB, false, true, g) && g.took().isEmpty(), "an up without a down sends nothing");

        // two inputs on one game button: down with the first, up with the last
        r = new PadRemap(pad);
        r.key(KA, true, true, g); r.key(PADDLE, true, true, g);
        check(g.took().equals("+0"), "one down");
        r.key(KA, false, true, g);
        check(g.took().isEmpty() && g.down[PadMap.A], "still held by the paddle");
        r.key(PADDLE, false, true, g);
        check(g.took().equals("-0"), "up with the last");

        // a pad whose triggers are axes also sends them as keys: the axis speaks
        float[] t = new float[2];
        r = new PadRemap(ab);
        check(r.key(KLT, true, true, g) && g.took().isEmpty(), "the trigger's key is dropped");
        r.triggers(0.4f, 1f, t, g);
        check(t[0] == 0.4f && t[1] == 1f && g.took().isEmpty(), "unchanged triggers keep their values");
        // a pad whose triggers are keys only
        check(r.key(KLT, true, false, g) && g.took().equals("+6") && r.key(KLT, false, false, g) && g.took().equals("-6"), "keys only: a key it stays");

        // triggers swapped: analogue both ways
        r = new PadRemap(m.with(PadMap.LT, KRT));
        r.triggers(0.3f, 0.8f, t, g);
        check(t[0] == 0.8f && t[1] == 0.3f && g.took().isEmpty(), "left and right changed places");

        // a trigger that presses a button, and that button pressing the trigger
        r = new PadRemap(m.with(PadMap.RB, KRT));
        r.triggers(0f, 0.4f, t, g);
        check(g.took().isEmpty() && t[1] == 0f, "not yet half-way");
        r.triggers(0f, 0.6f, t, g);
        check(g.took().equals("+5") && t[0] == 0f && t[1] == 0f, "past half-way: RB down, and the game's trigger stays at rest");
        r.triggers(0f, 0.3f, t, g);
        check(g.took().isEmpty(), "held until near rest");
        r.triggers(0f, 0.05f, t, g);
        check(g.took().equals("-5"), "let go");
        check(r.key(KRB, true, true, g) && g.triggers == 1 && g.took().isEmpty(), "RB asks for the triggers to be sent");
        r.triggers(0f, 0f, t, g);
        check(t[1] == 1f && t[0] == 0f, "and pulls the right one all the way");
        check(r.holding(), "held");
        r.key(KRB, false, true, g);
        r.triggers(0f, 0f, t, g);
        check(g.triggers == 2 && t[1] == 0f && !r.holding(), "and lets it go");
        // the same on a pad whose triggers are keys
        check(r.key(KRB, true, false, g) && g.took().equals("+7") && r.key(KRB, false, false, g) && g.took().equals("-7"), "keys only: RB is the trigger's key");

        // a paddle on a trigger, together with the trigger itself
        r = new PadRemap(m.with(PadMap.LT, PADDLE));
        g.triggers = 0;
        r.key(PADDLE, true, true, g);
        r.triggers(0.2f, 0f, t, g);
        check(g.triggers == 1 && t[0] == 1f, "the paddle pulls it");
        r.key(PADDLE, false, true, g);
        r.triggers(0.2f, 0f, t, g);
        check(t[0] == 0.2f, "and the trigger's own pull is what is left");

        // the window lost the pad
        r = new PadRemap(m.with(PadMap.RB, KRT));
        r.key(KRB, true, true, g); r.triggers(0f, 1f, t, g);
        g.took(); java.util.Arrays.fill(g.down, false);
        r.reset();
        r.triggers(0f, 0f, t, g);
        check(t[0] == 0f && t[1] == 0f && g.took().isEmpty() && !r.holding(), "after a reset nothing is held and nothing more is sent");

        // a long random run: the game never sees a button down twice, and all is up at the end
        java.util.Random random = new java.util.Random(7);
        PadMap wild = m.with(PadMap.A, KLT).with(PadMap.RT, PADDLE).with(PadMap.B, PADDLE2).with(PadMap.X, KY);
        r = new PadRemap(wild);
        g = new Game();
        int[] ids = {KA, KB, KX, KY, KLB, KRB, PADDLE, PADDLE2, KSTART};
        boolean[] held = new boolean[ids.length];
        float lt = 0, rt = 0;
        for (int n = 0; n < 200000; n++) {
            int i = random.nextInt(ids.length + 2);
            if (i < ids.length) { held[i] = !held[i]; r.key(ids[i], held[i], true, g); }
            else if (i == ids.length) lt = random.nextFloat();
            else rt = random.nextFloat();
            r.triggers(lt, rt, t, g);
            check(t[0] >= 0f && t[0] <= 1f && t[1] >= 0f && t[1] <= 1f, "a trigger stays in its range");
        }
        for (int i = 0; i < ids.length; i++) if (held[i]) r.key(ids[i], false, true, g);
        r.triggers(0f, 0f, t, g);
        for (boolean d : g.down) check(!d, "everything let go");
        check(t[0] == 0f && t[1] == 0f && !r.holding(), "triggers at rest");

        System.out.println("PadMapTest: " + checks + " checks passed");
    }
}
