// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.host;

/**
 * Which of the player's buttons presses which of the game's (owner, 2026-12-27). Twelve game buttons: the four
 * face buttons, the bumpers, the triggers, the stick clicks, Start and Select. The sticks and the D-pad stay as
 * they are.
 *
 * Two kinds of input. The pad's own twelve always press something: giving one of them another job makes it change
 * places with the button that had the job, so no button is ever left doing nothing. Any other button (a back
 * paddle, a button Android has no name for) can be added on top: it presses a game button as well as the pad's own.
 *
 * Shared by the launcher, which lets the player choose, and the game, which translates. No Android classes, so it is
 * tested on a PC (tests/quickkeys). Inputs are QuickBinds numbers: a key code, or SCAN + a scan code.
 */
public final class PadMap {
    /** The launch extra, and the launcher's setting. Missing or unreadable: every button as the game expects it. */
    public static final String EXTRA = "en.pad_map";

    public static final int A = 0, B = 1, X = 2, Y = 3, LB = 4, RB = 5, LT = 6, RT = 7, L3 = 8, R3 = 9, START = 10, SELECT = 11, SIZE = 12;
    /** Android's key codes for the twelve, in that order. */
    private static final int[] KEYS = {96, 97, 99, 100, 102, 103, 104, 105, 106, 107, 108, 109};
    /** How many added buttons there can be. */
    public static final int MAX_EXTRA = 8;

    private final int[] to;                 // to[one of the pad's twelve] = the game button it presses
    private final int[] extraId, extraTo;   // added buttons, and the game button each presses

    private PadMap(int[] to, int[] extraId, int[] extraTo) { this.to = to; this.extraId = extraId; this.extraTo = extraTo; }

    public static PadMap standard() {
        int[] to = new int[SIZE];
        for (int i = 0; i < SIZE; i++) to[i] = i;
        return new PadMap(to, new int[0], new int[0]);
    }

    public boolean isStandard() {
        for (int i = 0; i < SIZE; i++) if (to[i] != i) return false;
        return extraId.length == 0;
    }

    /** The key code of a game button. */
    public static int key(int button) { return KEYS[button]; }

    /** Which of the pad's twelve this input is, or -1. */
    public static int index(int id) {
        for (int i = 0; i < SIZE; i++) if (KEYS[i] == id) return i;
        return -1;
    }

    /** The game button one of the pad's twelve presses. */
    public int to(int button) { return to[button]; }

    /** The game button this input presses, or -1 when it is not one this map knows (the game gets it as it is). */
    public int target(int id) {
        int i = index(id);
        if (i >= 0) return to[i];
        for (int k = 0; k < extraId.length; k++) if (extraId[k] == id) return extraTo[k];
        return -1;
    }

    /** Every input that presses this game button: the pad's own first, then the added ones. */
    public int[] sources(int button) {
        int n = 0;
        int[] all = new int[1 + extraId.length];
        for (int i = 0; i < SIZE; i++) if (to[i] == button) all[n++] = KEYS[i];
        for (int k = 0; k < extraId.length; k++) if (extraTo[k] == button) all[n++] = extraId[k];
        return java.util.Arrays.copyOf(all, n);
    }

    /** How many game buttons are not pressed by their own button alone. */
    public int changed() {
        int n = 0;
        for (int b = 0; b < SIZE; b++) {
            int[] s = sources(b);
            if (s.length != 1 || s[0] != KEYS[b]) n++;
        }
        return n;
    }

    /** True when a trigger is in play: the game's triggers are analogue, so the host has to rewrite them. */
    public boolean touchesTriggers() {
        if (to[LT] != LT || to[RT] != RT) return true;
        for (int t : extraTo) if (t == LT || t == RT) return true;
        return false;
    }

    // ---- choosing ----

    /** A button, a trigger or a back paddle: never a stick or the D-pad, and never Home, Back or the volume keys. */
    public static boolean allowed(int id) {
        if (id <= 0 || id >= QuickBinds.PUSH || QuickBinds.reserved(id)) return false;
        return QuickBinds.bit(id) < 0 || id == KEYS[LT] || id == KEYS[RT];
    }

    /**
     * The map with this input pressing this game button. One of the pad's twelve changes places with the button that
     * pressed it until now; any other input is added. Null when it cannot be (not allowed, or too many added).
     */
    public PadMap with(int button, int id) {
        if (button < 0 || button >= SIZE || !allowed(id)) return null;
        int[] n = to.clone();
        int own = index(id);
        if (own >= 0) {
            int had = to[own];
            if (had == button) return this;
            for (int i = 0; i < SIZE; i++) if (to[i] == button) n[i] = had;
            n[own] = button;
            return new PadMap(n, extraId, extraTo);
        }
        for (int k = 0; k < extraId.length; k++) {
            if (extraId[k] != id) continue;
            int[] t = extraTo.clone();
            t[k] = button;
            return new PadMap(n, extraId, t);
        }
        if (extraId.length >= MAX_EXTRA) return null;
        int[] ids = java.util.Arrays.copyOf(extraId, extraId.length + 1), ts = java.util.Arrays.copyOf(extraTo, extraTo.length + 1);
        ids[extraId.length] = id;
        ts[extraTo.length] = button;
        return new PadMap(n, ids, ts);
    }

    /** A and B change places, and X and Y: for a pad whose letters are the other way round. */
    public PadMap facesSwapped() {
        int[] n = to.clone();
        for (int i = 0; i < SIZE; i++) n[i] = to[i] == A ? B : to[i] == B ? A : to[i] == X ? Y : to[i] == Y ? X : to[i];
        return new PadMap(n, extraId, extraTo);
    }

    // ---- as text ----

    /** "1:" and the twelve, then ";k188>0" for each added button (k a key code, s a scan code). */
    @Override public String toString() {
        StringBuilder s = new StringBuilder("1:");
        for (int i = 0; i < SIZE; i++) {
            if (i > 0) s.append(',');
            s.append(to[i]);
        }
        for (int k = 0; k < extraId.length; k++) {
            int id = extraId[k];
            s.append(';').append(id >= QuickBinds.SCAN ? 's' : 'k').append(id >= QuickBinds.SCAN ? id - QuickBinds.SCAN : id).append('>').append(extraTo[k]);
        }
        return s.toString();
    }

    public static PadMap parse(String text) {
        if (text == null || !text.startsWith("1:")) return standard();
        try {
            String[] parts = text.substring(2).split(";", -1);
            String[] twelve = parts[0].split(",", -1);
            if (twelve.length != SIZE || parts.length - 1 > MAX_EXTRA) return standard();
            int[] to = new int[SIZE];
            boolean[] seen = new boolean[SIZE];
            for (int i = 0; i < SIZE; i++) {
                to[i] = Integer.parseInt(twelve[i]);
                if (to[i] < 0 || to[i] >= SIZE || seen[to[i]]) return standard();
                seen[to[i]] = true;
            }
            int[] ids = new int[parts.length - 1], ts = new int[parts.length - 1];
            for (int k = 1; k < parts.length; k++) {
                String p = parts[k];
                int at = p.indexOf('>');
                int n = Integer.parseInt(p.substring(1, at));
                int id = p.charAt(0) == 's' ? QuickBinds.SCAN + n : p.charAt(0) == 'k' ? n : 0;
                if (n <= 0 || n >= QuickBinds.SCAN || !allowed(id) || index(id) >= 0) return standard();
                for (int j = 0; j < k - 1; j++) if (ids[j] == id) return standard();
                ids[k - 1] = id;
                ts[k - 1] = Integer.parseInt(p.substring(at + 1));
                if (ts[k - 1] < 0 || ts[k - 1] >= SIZE) return standard();
            }
            return new PadMap(to, ids, ts);
        } catch (RuntimeException e) {
            return standard();
        }
    }
}
