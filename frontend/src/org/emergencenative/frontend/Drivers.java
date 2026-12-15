// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Which graphics driver the games draw through, one setting for every game.
 *
 *   Recommended   Emergence on Adreno up to 7xx, the device's own driver on Adreno 8xx (our Turnip draws static
 *                 there) and on anything else. See recommended().
 *   Emergence     The driver pack's Turnip, built and tuned for these games. The fixes that live in the driver
 *                 (the Gears 3 stalk fix, the Gears 1 shadow fix) only work with it.
 *   Device        The phone's own Vulkan driver: no driver pack is handed to the game.
 *   Custom        A driver zip the player brought, in the format Android emulators use (a meta.json naming one
 *                 libvulkan .so, the AdrenoTools layout). Only the driver library is taken from it; the loader and
 *                 its hooks still come from the driver pack.
 *
 * One custom driver is kept at a time (files/drivers/custom/): adding another replaces it.
 */
final class Drivers {
    static final String AUTO = "auto", EMERGENCE = "emergence", DEVICE = "device", CUSTOM = "custom";
    private static final String[] ORDER = {AUTO, EMERGENCE, DEVICE, CUSTOM};
    /** The file name the runtime's loader opens in the driver folder (vulkan_instance.cpp). */
    static final String LIBRARY = "libvulkan_freedreno.so";
    private static final long MAX_LIBRARY = 96L << 20;

    private Drivers() {}

    static File customDir(Context c) { return new File(c.getFilesDir(), "drivers/custom"); }

    static boolean hasCustom(Context c) { return new File(customDir(c), LIBRARY).isFile(); }

    /** The custom driver's name as its zip gave it, or "". */
    static String customName(Context c) {
        try {
            return new String(java.nio.file.Files.readAllBytes(new File(customDir(c), "name.txt").toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    static String recommended(Context c) {
        Device.Info i = Device.info(c);
        boolean adreno = i.adreno > 0 || i.gpu.toLowerCase(java.util.Locale.ROOT).contains("adreno");
        if (!adreno && !i.gpu.isEmpty()) return DEVICE;
        // Adreno 8xx: our Turnip draws static on the Odin 3 (830) and players on the Poco F7 (825) never got a minute
        // in, so these start on the device's own driver. That is safe since the runtime's stock-driver mode (own cache,
        // 256 stored pipelines on 2 threads): Thor, Judgment, 2026-12-07, picture, 6 min of play, 4.5 GB left free.
        if (i.adreno >= 800) return DEVICE;
        return EMERGENCE;
    }

    static String chosen(Context c) {
        String v = Prefs.get(c).getString(Prefs.DRIVER, AUTO);
        for (String o : ORDER) if (o.equals(v)) return CUSTOM.equals(o) && !hasCustom(c) ? AUTO : o;
        return AUTO;
    }

    /** The driver games start with: never "auto", and "custom" only when one is there. */
    static String effective(Context c) {
        String v = chosen(c);
        return AUTO.equals(v) ? recommended(c) : v;
    }

    /** Steps the setting on: Recommended, Emergence, Device's own, Custom (when one was added), and round again. */
    static void next(Context c) {
        String v = chosen(c);
        int i = 0;
        while (i < ORDER.length && !ORDER[i].equals(v)) i++;
        String n = ORDER[(i + 1) % ORDER.length];
        if (CUSTOM.equals(n) && !hasCustom(c)) n = AUTO;
        Prefs.get(c).edit().putString(Prefs.DRIVER, n).apply();
    }

    static String name(Context c, String driver) {
        switch (driver) {
            case DEVICE: return T.t("This device's own");
            case CUSTOM: { String n = customName(c); return n.isEmpty() ? T.t("Custom") : n; }
            default: return "Nexus";   // our own Turnip build, named by the owner 2026-12-15 (internal id stays "emergence")
        }
    }

    static String label(Context c) {
        String v = chosen(c);
        return AUTO.equals(v) ? T.t("Recommended: ") + name(c, recommended(c)) : name(c, v);
    }

    /** A short sign for reports: emergence, device or custom. */
    static String sign(Context c) { return effective(c); }

    /**
     * Takes the driver library out of a zip the player picked and keeps it as the custom driver.
     * Returns null when done, or what was wrong, for the player.
     */
    static String add(final Context c, final Uri zip) {
        return add(c, () -> c.getContentResolver().openInputStream(zip), null);
    }

    /** A zip that can be opened more than once. */
    interface Source { InputStream open() throws IOException; }

    /**
     * A driver someone else publishes, named in the signed update list ("drivers" in index.json):
     *
     *   {"id": "...", "name": "...", "author": "...", "version": "...", "url": "https://...zip", "size": 0,
     *    "sha256": "...", "adreno_min": 700, "adreno_max": 799, "notes": "..."}
     *
     * The zip is fetched from its author's own release and used only when its SHA-256 is the one in the list.
     */
    static final class Offer {
        String id, name, author = "", version = "", url, sha256, notes = "";
        long size;
        int adrenoMin, adrenoMax = 9999;

        static Offer from(JSONObject j) {
            Offer f = new Offer();
            f.id = j.optString("id"); f.name = j.optString("name").replaceAll("[^A-Za-z0-9 ._+()-]", "").trim();
            f.url = j.optString("url"); f.sha256 = j.optString("sha256"); f.size = j.optLong("size");
            f.author = j.optString("author"); f.version = j.optString("version"); f.notes = j.optString("notes");
            f.adrenoMin = j.optInt("adreno_min", 0); f.adrenoMax = j.optInt("adreno_max", 9999);
            boolean ok = f.id.matches("[a-z0-9][a-z0-9._-]{0,40}") && !f.name.isEmpty() && f.url.matches("https?://.+")   // Packs.open refuses plain http except to the test host
                    && f.sha256.matches("[0-9a-fA-F]{64}") && f.size > 0 && f.size <= MAX_ZIP;
            return ok ? f : null;
        }

        /** Made for this device's graphics chip. */
        boolean fits(Context c) {
            int a = Device.info(c).adreno;
            return a > 0 && a >= adrenoMin && a <= adrenoMax;
        }
    }

    private static final long MAX_ZIP = 128L << 20;

    /** The offers in the last update list: the ones for this device's chip first. */
    static java.util.List<Offer> offers(Context c) {
        java.util.ArrayList<Offer> out = new java.util.ArrayList<>();
        Packs.Index ix = Packs.index;
        if (ix == null) return out;
        for (Offer f : ix.drivers) if (f.fits(c)) out.add(f);
        for (Offer f : ix.drivers) if (!f.fits(c)) out.add(f);
        return out;
    }

    /** The id of the offer the custom driver came from, or "". */
    static String customOffer(Context c) {
        try {
            return new String(java.nio.file.Files.readAllBytes(new File(customDir(c), "offer.txt").toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Downloads an offered driver, checks it against the list and keeps it as the custom driver.
     * Returns null when done, or what was wrong, for the player.
     */
    static String download(Context c, Offer f, Packs.Bytes progress) {
        final File zip = new File(c.getCacheDir(), "driver-download.zip");
        //noinspection ResultOfMethodCallIgnored
        zip.delete();
        try {
            Packs.download(f.url, zip, f.size, progress);
            if (zip.length() != f.size || !Packs.hash(zip).equalsIgnoreCase(f.sha256)) {
                Journal.note("driver download refused", f.id + ": not the file the list names");
                return T.t("That download is not the driver we checked, so it was not used. Try again later.");
            }
            String err = add(c, () -> new java.io.FileInputStream(zip), f);
            if (err == null) Journal.note("driver downloaded", f.id + " " + f.version);
            return err;
        } catch (IOException e) {
            Journal.note("driver download failed", f.id + ": " + e);
            return T.t("The driver could not be downloaded. Check the connection and try again.");
        } finally {
            //noinspection ResultOfMethodCallIgnored
            zip.delete();
        }
    }

    private static String add(Context c, Source zip, Offer from) {
        File dir = customDir(c), tmp = new File(dir.getParentFile(), "custom.new");
        deleteTree(tmp);
        if (!tmp.mkdirs()) return T.t("There is no room for the driver.");
        try {
            // First pass: meta.json, which names the library; second pass: the library itself.
            String wanted = null, title = "";
            try (InputStream in = zip.open(); ZipInputStream z = new ZipInputStream(in)) {
                for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                    if (e.isDirectory()) continue;
                    String n = leaf(e.getName());
                    if (n.equalsIgnoreCase("meta.json")) {
                        JSONObject m = new JSONObject(new String(read(z, 1 << 16), StandardCharsets.UTF_8));
                        wanted = m.optString("libraryName", "");
                        title = (m.optString("name", "") + " " + m.optString("driverVersion", "")).trim();
                    } else if (wanted == null && n.endsWith(".so") && n.toLowerCase(java.util.Locale.ROOT).contains("vulkan")) {
                        title = title.isEmpty() ? n : title;
                    }
                }
            }
            File lib = new File(tmp, LIBRARY);
            boolean found = false;
            try (InputStream in = zip.open(); ZipInputStream z = new ZipInputStream(in)) {
                for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                    if (e.isDirectory()) continue;
                    String n = leaf(e.getName());
                    boolean match = wanted != null && !wanted.isEmpty() ? n.equals(leaf(wanted))
                            : n.endsWith(".so") && n.toLowerCase(java.util.Locale.ROOT).contains("vulkan");
                    if (!match) continue;
                    long size = 0;
                    try (FileOutputStream out = new FileOutputStream(lib)) {
                        byte[] buf = new byte[1 << 16];
                        for (int r; (r = z.read(buf)) > 0; ) {
                            size += r;
                            if (size > MAX_LIBRARY) return T.t("That driver is too large to be a driver.");
                            out.write(buf, 0, r);
                        }
                    }
                    found = true;
                    break;
                }
            }
            if (!found) return T.t("No driver was found in that zip. Pick a driver zip made for Android emulators (it holds a meta.json and a .so file).");
            if (!arm64Library(lib)) return T.t("That file is not a driver this device can load.");
            if (from != null) {
                title = from.name;
                try (FileOutputStream out = new FileOutputStream(new File(tmp, "offer.txt"))) {
                    out.write(from.id.getBytes(StandardCharsets.UTF_8));
                }
            }
            title = title.replaceAll("[^A-Za-z0-9 ._+()-]", "").trim();
            if (title.length() > 40) title = title.substring(0, 40).trim();
            try (FileOutputStream out = new FileOutputStream(new File(tmp, "name.txt"))) {
                out.write((title.isEmpty() ? "Custom" : title).getBytes(StandardCharsets.UTF_8));
            }
            deleteTree(dir);
            if (!tmp.renameTo(dir)) return T.t("The driver could not be kept.");
            Prefs.get(c).edit().putString(Prefs.DRIVER, CUSTOM).apply();
            Journal.note("custom driver", customName(c));
            return null;
        } catch (IOException | org.json.JSONException | SecurityException e) {
            return T.t("That zip could not be read.");
        } finally {
            deleteTree(tmp);
        }
    }

    static void removeCustom(Context c) {
        deleteTree(customDir(c));
        if (CUSTOM.equals(Prefs.get(c).getString(Prefs.DRIVER, AUTO))) Prefs.get(c).edit().putString(Prefs.DRIVER, AUTO).apply();
    }

    /** A 64-bit ARM shared library (ELF, class 64, little-endian, type DYN, machine AArch64). */
    private static boolean arm64Library(File f) {
        byte[] h = new byte[20];
        try (InputStream in = new java.io.FileInputStream(f)) {
            if (in.read(h) != h.length) return false;
        } catch (IOException e) {
            return false;
        }
        return h[0] == 0x7f && h[1] == 'E' && h[2] == 'L' && h[3] == 'F' && h[4] == 2 && h[5] == 1
                && h[16] == 3 && h[17] == 0 && (h[18] & 0xff) == 0xB7 && h[19] == 0;
    }

    private static String leaf(String path) {
        int i = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return i < 0 ? path : path.substring(i + 1);
    }

    private static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int r; (r = in.read(buf)) > 0; ) {
            out.write(buf, 0, r);
            if (out.size() > limit) throw new IOException("too large");
        }
        return out.toByteArray();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
