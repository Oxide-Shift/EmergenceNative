// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;

/**
 * Whether this device can run the games, said before the player copies anything.
 *
 * On Qualcomm's Adreno GPUs (Snapdragon chips) the games draw through the Turnip driver of the driver pack, or the
 * device's own. On ARM's Mali GPUs they draw through ARM's own driver, which the engine supports since 2026-12;
 * that is new and slower. Other GPUs have no way of their own. The games also hold several gigabytes of memory.
 * We test on one chip (Adreno 740). Players' reports show others in real play (PLAYED); the rest is expectation,
 * and the wording says so.
 */
final class Device {
    private Device() {}

    enum Verdict {
        /** The chip the games have been run on. */
        TESTED,
        /** A chip many players run the games on, going by the report inbox (not tested by us). */
        PLAYED,
        /** Same driver family (Adreno 7xx and 8xx): expected to work, nobody has tried. */
        UNTESTED,
        /** An older or smaller Adreno: may start, expected slow. */
        WEAK,
        /** A current Mali: it starts since the engine learned ARM's driver (2026-12), and it is new and slower. */
        EARLY,
        /** A graphics chip the engine has no way for, or too little memory. */
        UNSUPPORTED
    }

    static final class Info {
        /** Chip maker and model as the system names them ("QTI SM8550"), or "" when it does not say. */
        String soc = "";
        /** The GPU's own name ("Adreno (TM) 740"), or "" when it could not be read. */
        String gpu = "";
        /** The number in an Adreno's name, or 0. */
        int adreno;
        /** The number in a Mali's or Immortalis's name (720 for "Mali-G720-Immortalis MC12", 1 for a G1), or 0. */
        int mali;
        long ramMb;
        Verdict verdict = Verdict.UNTESTED;
        /** True when memory is what rules the device out. */
        boolean shortOfMemory;
        /** True when it is an Adreno the driver pack does not know (a chip newer than the pack, for one). */
        boolean unknownToDriver;
    }

    /**
     * The Adreno numbers the driver pack's Turnip (Mesa 26.3.1) has in its device table. A chip that is not
     * here is not drawn by it, however new. Changes when the driver pack is rebuilt from a newer Mesa.
     */
    private static final int[] DRIVER_KNOWS = {605, 608, 610, 612, 613, 615, 616, 618, 619, 620, 621, 623, 630, 640, 643, 644,
            650, 660, 663, 680, 690, 702, 704, 710, 720, 722, 725, 730, 735, 740, 750, 753, 810, 829, 830, 840};
    /** Of those, the ones in the class of the chip the games were run on, or above it. A judgement, not a measurement. */
    private static final int[] STRONG = {730, 735, 740, 750, 753, 829, 830, 840};
    /**
     * Of the strong ones, those that players' reports show in real play (2026-12-21: Adreno 830 on 81 devices,
     * 840 on 26, 750 on 25, 735 on 13, 825 on 13). The 825 is not in the pack's Turnip: it plays on the device's
     * own driver, which is what every Adreno 8xx gets by itself (Drivers.recommended). Owner, 2026-12-21: the old "nobody has tried it" was wrong for these.
     */
    private static final int[] PLAYED = {735, 750, 825, 830, 840};
    /** The chip our own driver, Hollow, is built for (the Odin 3's Adreno 830). It is offered as an experimental choice. */
    private static final int OWN_DRIVER = 830;

    private static boolean in(int[] list, int n) { for (int v : list) if (v == n) return true; return false; }

    /**
     * Chips on which particular games are known to stop, going by the report inbox (2026-12-25): the Adreno 722,
     * 725 and 730, one hardware group in the driver. Gears of War 3 and Judgment lose the graphics device within a
     * few seconds of their first heavy scene. Seven device models have reported it; it happens with the pack's
     * driver and with other builds of it; nobody has reported a run on the device's own driver. There is no fix
     * yet, so the launcher says so (owner, 2026-12-25) instead of leaving the player with a crash and no reason.
     * Take the chips or the games out of these lists when it is fixed.
     */
    private static final int[] STOPS_ON = {722, 725, 730};
    private static final String[] STOPPING_GAMES = {"gow3", "gowj"};

    /** This game is known to stop on this device's graphics chip. */
    static boolean knownFault(Info i, Games.Game g) {
        if (i == null || g == null || !in(STOPS_ON, i.adreno)) return false;
        for (String id : STOPPING_GAMES) if (id.equals(g.id)) return true;
        return false;
    }

    static String faultTitle() { return T.t("Known problem on this graphics chip"); }

    /** What is known, what to try, and what would help us: nothing here promises that the other driver cures it. */
    static String faultAbout(Info i, Games.Game g) { return faultAbout(i, g.title.replace(":", "")); }

    /** The names of the games known to stop on this chip, or "". */
    static String faultyGames(Info i) {
        StringBuilder b = new StringBuilder();
        for (Games.Game g : Games.ALL) if (knownFault(i, g)) b.append(b.length() == 0 ? "" : ", ").append(g.title.replace(":", ""));
        return b.toString();
    }

    static String faultAbout(Info i, String games) {
        return T.t("{0} can stop a few seconds after it starts on {1}. We have no fix yet. The device's own graphics driver, under Settings > Graphics driver, may help; that is not confirmed. If the game stops, please send the report.")
                .replace("{0}", games).replace("{1}", i.gpu.isEmpty() ? T.t("an unknown graphics chip") : i.gpu);
    }

    /** Preview aid: pretend the GPU has this name. */
    static String gpuForced;
    /** Preview aid: pretend the device has this much memory, in megabytes. */
    static long ramForced;

    private static Info cached;

    /** Preview aid: look again (after {@link #gpuForced} was set). */
    static synchronized void again() { cached = null; }

    static synchronized Info info(Context c) {
        if (cached != null) return cached;
        Info i = new Info();
        String maker = "", model = "";
        if (Build.VERSION.SDK_INT >= 31) {
            maker = known(Build.SOC_MANUFACTURER);
            model = known(Build.SOC_MODEL);
        }
        if (model.isEmpty()) { maker = known(Build.HARDWARE); model = known(Build.BOARD); }
        i.soc = (maker + " " + model).trim();
        i.gpu = gpuForced != null ? gpuForced : gpu(c);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Adreno[^0-9]*([0-9]{3,4})").matcher(i.gpu);
        if (m.find()) i.adreno = Integer.parseInt(m.group(1));
        java.util.regex.Matcher arm = java.util.regex.Pattern.compile("(?:Mali|Immortalis)-G([0-9]{1,4})").matcher(i.gpu);
        if (i.adreno == 0 && arm.find()) i.mali = Integer.parseInt(arm.group(1));
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mem);
        i.ramMb = ramForced > 0 ? ramForced : mem.totalMem >> 20;
        // A device sold with 8 GB reports a little over 7 GB: the line is drawn under that.
        i.shortOfMemory = i.ramMb > 0 && i.ramMb < 7000;
        boolean qualcomm = i.soc.toLowerCase(java.util.Locale.ROOT).matches(".*(qti|qualcomm|qcom).*");
        // An Adreno whose name carries no number the table uses (the "A32" of some handhelds): the driver has it.
        boolean unnumbered = i.adreno == 0 && i.gpu.toLowerCase(java.util.Locale.ROOT).contains("adreno");
        if (unnumbered) i.verdict = Verdict.UNTESTED;
        else if (i.mali > 0) i.verdict = currentMali(i.mali) ? Verdict.EARLY : Verdict.WEAK;
        else if (i.adreno == 0 && !i.gpu.isEmpty()) i.verdict = Verdict.UNSUPPORTED;          // neither an Adreno nor a Mali
        else if (i.adreno == 0) i.verdict = qualcomm ? Verdict.UNTESTED : Verdict.UNSUPPORTED;   // name unreadable: go by the chip
        else if (!in(DRIVER_KNOWS, i.adreno) && !in(PLAYED, i.adreno)) { i.verdict = Verdict.UNSUPPORTED; i.unknownToDriver = true; }
        else if (i.shortOfMemory) i.verdict = Verdict.UNSUPPORTED;
        else if (i.adreno == 740) i.verdict = Verdict.TESTED;
        else if (in(PLAYED, i.adreno)) i.verdict = Verdict.PLAYED;
        else if (in(STRONG, i.adreno)) i.verdict = Verdict.UNTESTED;
        else i.verdict = Verdict.WEAK;
        if (i.verdict != Verdict.UNSUPPORTED && i.shortOfMemory) i.verdict = Verdict.UNSUPPORTED;
        cached = i;
        return i;
    }

    /**
     * The Mali chips with a chance at a playable speed: the G600s and up, and the G1 line that follows the G900s.
     * One of them has been run by us, the G720 in a Galaxy Tab S10+ (2026-12-25); the rest is expectation. The
     * two-digit ones (G57, G68, G78) and the small G310 and G510 may start and will be too slow.
     */
    private static boolean currentMali(int n) { return n == 1 || n >= 600; }

    private static String known(String s) {
        return s == null || s.equalsIgnoreCase(Build.UNKNOWN) ? "" : s.trim();
    }

    /** One line for the player. */
    static String title(Info i) {
        switch (i.verdict) {
            case TESTED: return T.t("This device is tested");
            case PLAYED: return T.t("Players run the games on this device");
            case UNTESTED: return T.t("This device should work");
            case WEAK: return T.t("This device may be too slow");
            case EARLY: return T.t("Support for this graphics chip is new");
            default: return T.t("This device is not supported");
        }
    }

    /** Why, in a sentence or two. */
    static String about(Info i) {
        String gpu = i.gpu.isEmpty() ? T.t("an unknown graphics chip") : i.gpu;
        switch (i.verdict) {
            case TESTED:
                return T.t("The games have been run on this graphics chip ({0}).").replace("{0}", gpu);
            case PLAYED:
                return T.t("Players are already running the games on {0}. If something goes wrong, tell us.").replace("{0}", gpu)
                        + (i.adreno == OWN_DRIVER ? " " + T.t("Our own driver for this chip, Hollow, is an experimental choice under Settings > Graphics driver.") : "");
            case UNTESTED:
                return T.t("{0} is in the family the games are built for, but we have few reports from it so far. If you play, tell us how it runs.").replace("{0}", gpu);
            case WEAK:
                return T.t("{0} is older or smaller than the chips the games were tried on. They may start, and will probably run slowly.").replace("{0}", gpu);
            case EARLY:
                return T.t("The games can run on {0} now, but slower than on the Snapdragon chips they were built for. Start with Low graphics. Heavy scenes can fall below 30 frames per second, and there can be faults in the picture. If something goes wrong, tell us.").replace("{0}", gpu);
            default:
                if (i.unknownToDriver)
                    return T.t("The graphics driver that comes with the games does not know {0} yet. A newer driver pack may add it.").replace("{0}", gpu);
                if (i.shortOfMemory && (i.adreno > 0 || i.mali > 0 || gpu.toLowerCase(java.util.Locale.ROOT).contains("adreno")))
                    return T.t("The games need about 8 GB of memory. This device has {0} GB.").replace("{0}", String.format(java.util.Locale.US, "%.1f", i.ramMb / 1024f));
                return T.t("The games need a graphics chip from the Adreno or Mali families. This device has {0}; there the picture may stay black, or the game may stop at start.").replace("{0}", gpu);
        }
    }

    /**
     * The GPU's name, asked of the graphics system itself: the one answer that does not depend on how a maker
     * filled in the device's description. Read once per system build and kept; no permission is involved.
     */
    private static String gpu(Context c) {
        final SharedPreferences p = Prefs.get(c);
        String at = Build.FINGERPRINT == null ? "" : Build.FINGERPRINT;
        if (at.equals(p.getString("device.gpuAt", null))) return p.getString("device.gpu", "");
        final String[] out = {""};
        Thread t = new Thread(() -> out[0] = ask(), "gpu-name");
        t.start();
        try { t.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        String name = out[0] == null ? "" : out[0].trim();
        if (name.length() > 64) name = name.substring(0, 64);
        if (!name.isEmpty()) p.edit().putString("device.gpu", name).putString("device.gpuAt", at).apply();
        return name;
    }

    private static String ask() {
        EGLDisplay d = EGL14.EGL_NO_DISPLAY;
        EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        EGLSurface s = EGL14.EGL_NO_SURFACE;
        try {
            d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            if (d == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(d, v, 0, v, 1)) return "";
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            int[] want = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
            if (!EGL14.eglChooseConfig(d, want, 0, cfg, 0, 1, n, 0) || n[0] < 1) return "";
            ctx = EGL14.eglCreateContext(d, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            s = EGL14.eglCreatePbufferSurface(d, cfg[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (ctx == EGL14.EGL_NO_CONTEXT || s == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(d, s, s, ctx)) return "";
            String r = GLES20.glGetString(GLES20.GL_RENDERER);
            return r == null ? "" : r;
        } catch (RuntimeException e) {
            return "";
        } finally {
            try {
                if (d != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (s != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(d, s);
                    if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(d, ctx);
                    // The display is the process's own and stays initialised: the interface draws through it too.
                }
            } catch (RuntimeException ignored) {}
        }
    }
}
