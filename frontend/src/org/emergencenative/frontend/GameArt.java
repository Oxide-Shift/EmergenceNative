// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.HashMap;

/**
 * Artwork taken from the player's own game files, on the device. Nothing here ships with the app.
 *
 * Every Xbox 360 disc carries a small file called nxeart in its root: an STFS package holding the picture the
 * console's dashboard showed for the game (nxebg.jpg, 1920x1080) and a small cover (nxeslot.jpg, 420x320).
 * {@link #harvest} reads those two pictures out and keeps them in this app's private storage, per game.
 *
 * Who calls it: a game's install worker, with the nxeart from the folder the player chose, as early as it can
 * (the install screen then shows the game's own picture while it copies). Until the workers exist, a file placed
 * at &lt;external files&gt;/import/&lt;id&gt;/nxeart is picked up when the app starts.
 */
final class GameArt {
    private static final HashMap<String, Bitmap> BG = new HashMap<>(), SLOT = new HashMap<>();
    private static boolean loaded;

    private static File dir(Context c, Games.Game g) { return new File(c.getFilesDir(), "art/" + g.id); }

    /**
     * Screenshot mode, for the project's public pictures: no picture from the games or from online art is shown,
     * so every screen falls back to the launcher's own drawn art and seal. Only set by an explicit start extra
     * ("press"), never by anything a player does; nothing is deleted, the pictures come back on the next start.
     */
    static boolean press;

    /** The game's own backdrop, or null. */
    static Bitmap bg(Games.Game g) { return press ? null : BG.get(g.id); }
    private static final java.util.ArrayList<Bitmap> TOUR = new java.util.ArrayList<>();
    private static boolean tourRead;
    /**
     * Key art for the walkthrough's lower screen: the pinned walkthrough pieces first ({@link OnlineArt#TOUR}),
     * then each game's own backdrop. Empty when there is none (offline on first run, online art turned off).
     */
    static java.util.List<Bitmap> tour(Context c) {
        if (press) return new java.util.ArrayList<>();
        if (!tourRead) {
            tourRead = true;
            TOUR.clear();
            if (OnlineArt.enabled(c)) for (String id : OnlineArt.TOUR) {
                Bitmap b = decode(new File(OnlineArt.tourDir(c), id + ".jpg"), 1920);
                if (b != null) TOUR.add(gpu(b));
            }
        }
        java.util.ArrayList<Bitmap> all = new java.util.ArrayList<>(TOUR);
        for (Games.Game g : Games.ALL) { Bitmap b = BG.get(g.id); if (b != null) all.add(b); }
        return all;
    }
    /** The game's own cover, or null. */
    static Bitmap slot(Games.Game g) { return press ? null : SLOT.get(g.id); }
    // Pictures from inside the game's packages (the main menu's own art). One game's set serves the whole app.
    private static final String[] EXTRA = {"omen.png", "omen_big.png", "menu.png"};
    private static final HashMap<String, Bitmap> MORE = new HashMap<>();

    private static Bitmap first(String name) {
        for (Games.Game g : Games.ALL) { Bitmap b = MORE.get(g.id + "/" + name); if (b != null) return b; }
        return null;
    }
    // The omen fetched online (OnlineOmen): from the wiki, or from SteamGridDB when that was the only way.
    private static Bitmap wikiOmen, wikiOmenBig, sgOmen, sgOmenBig;

    /**
     * The crimson omen (square, transparent), or null for the launcher's own seal. In the owner's order: the
     * wiki's picture, then the one in the player's game files, then SteamGridDB's.
     */
    static Bitmap omen() {
        if (press) return null;
        if (wikiOmen != null) return wikiOmen;
        Bitmap disc = first("omen.png");
        return disc != null ? disc : sgOmen;
    }
    /** A larger omen with its own shadow, about 60% of the square, from the same source as {@link #omen}, or null. */
    static Bitmap omenBig() {
        if (press) return null;
        if (wikiOmen != null) return wikiOmenBig;
        if (first("omen.png") != null) return first("omen_big.png");
        return sgOmenBig;
    }
    /**
     * A game's own menu backdrop (no characters, no logo), or null. Only ever its own: one game's picture
     * behind another game's title reads as a mistake, so a game without one gets the launcher's drawn scene.
     */
    static Bitmap menu(Games.Game g) { return press ? null : MORE.get(g.id + "/menu.png"); }

    /**
     * Whether the backdrop inside a game's dashboard package is that game's picture. Judgment's disc carries
     * Gears of War 3's backdrop, logo included, beside its own cover (checked on the owner's disc: the file
     * table names it nxebg.jpg all the same), so for Judgment only the cover is taken.
     */
    private static boolean ownsBackdrop(Games.Game g) { return !g.id.equals("gowj") && !g.id.equals("gow1"); }

    /**
     * A game is running and needs the memory: drop every decoded picture except the small emblem the dimmed
     * lower screen shows. {@link #load} reads them back from storage when the launcher returns.
     */
    static void trim() {
        BG.clear(); SLOT.clear(); TOUR.clear(); tourRead = false;
        java.util.Iterator<String> it = MORE.keySet().iterator();
        while (it.hasNext()) if (!it.next().endsWith("/omen.png")) it.remove();
        wikiOmenBig = null; sgOmenBig = null;   // the small ones stay for the dimmed lower screen
        loaded = false;
    }

    /** Games whose pictures were already looked for in their installed files this run: once is enough. */
    private static final java.util.HashSet<String> healing = new java.util.HashSet<>();

    private static final java.util.HashSet<String> ONLINE = new java.util.HashSet<>();

    /**
     * Where the fires are in a game's key art (x, y as fractions of the picture, then a weight; three numbers
     * each), for sparks and firelight. Known for the pinned online pictures only; null for any other picture.
     */
    static float[] fires(Games.Game g) {
        if (!ONLINE.contains(g.id)) return null;
        switch (g.id) {
            // Placed by eye on what burns in each pinned picture (as it is kept: cropped to 16:9), and only
            // where sparks can climb through open background: never from the middle, where the figures stand.
            case "gow1": return new float[]{0.295f, 0.26f, 1f, 0.80f, 0.50f, 1f, 0.75f, 0.19f, 0.5f};      // the burning street either side of Marcus
            case "gow2": return new float[]{0.10f, 0.50f, 1f, 0.04f, 0.48f, 0.6f, 0.65f, 0.42f, 0.3f};      // the smoking horizon on the left; a little off the Centaur, between Marcus and the squad
            case "gow3": return new float[]{0.918f, 0.522f, 1f, 0.975f, 0.553f, 0.8f, 0.878f, 0.527f, 0.6f, 0.015f, 0.665f, 0.6f};   // the wreck burning on the right; the car on the left
            case "gowj": return new float[]{0.04f, 0.40f, 0.8f, 0.21f, 0.33f, 0.6f, 0.72f, 0.24f, 0.7f, 0.90f, 0.38f, 0.8f};          // the tower, the flag's burning edges, the dome
            default: return null;
        }
    }

    /**
     * Where the people stand in the same pictures: boxes (left, top, right, bottom as fractions of the picture,
     * four numbers each). A spark that drifts over one goes out, so none crosses a face.
     */
    static float[] figures(Games.Game g) {
        if (!ONLINE.contains(g.id)) return null;
        switch (g.id) {
            case "gow1": return new float[]{0.43f, 0.10f, 0.555f, 0.44f, 0.33f, 0.28f, 0.775f, 0.5f, 0.17f, 0.5f, 0.775f, 1f, 0f, 0.19f, 0.255f, 1f, 0.83f, 0.12f, 1f, 1f};
            case "gow2": return new float[]{0.37f, 0.02f, 0.60f, 1f, 0.25f, 0.32f, 0.40f, 0.48f, 0.09f, 0.53f, 0.23f, 1f, 0.56f, 0.49f, 0.76f, 1f, 0.74f, 0.37f, 0.89f, 1f, 0.88f, 0.17f, 1f, 1f};
            case "gow3": return new float[]{0.363f, 0.014f, 0.638f, 1f, 0.18f, 0.25f, 0.37f, 1f, 0f, 0.45f, 0.175f, 1f, 0.632f, 0.39f, 0.763f, 1f,
                    0.74f, 0.25f, 0.80f, 0.5f, 0.83f, 0.585f, 0.975f, 1f};
            case "gowj": return new float[]{0.36f, 0f, 0.47f, 0.27f, 0.26f, 0.27f, 0.65f, 1f, 0.11f, 0.42f, 0.225f, 1f, 0f, 0.5f, 0.14f, 1f,
                    0.625f, 0.33f, 0.82f, 1f, 0.81f, 0.52f, 0.95f, 1f};
            default: return null;
        }
    }

    private static Context appContext;
    /** Told when pictures arrived after start (fetched online, harvested late): the open screens redraw. */
    static Runnable changed;

    static void load(Context c) {
        if (loaded) return;
        loaded = true;
        appContext = c.getApplicationContext();
        File ext = Games.base(c);
        File[] dirs = new File[Games.ALL.length];
        for (int i = 0; i < dirs.length; i++) dirs[i] = dir(c, Games.ALL[i]);
        final Context app0 = appContext;
        OnlineArt.fetchMissing(c, dirs, () -> { trim(); load(app0); if (changed != null) changed.run(); });
        OnlineArt.fetchTour(c, () -> { TOUR.clear(); tourRead = false; });
        for (Games.Game g : Games.ALL) {
            File d = dir(c, g);
            if (!new File(d, ownsBackdrop(g) ? "bg.jpg" : "slot.jpg").isFile() && ext != null) {
                File pending = new File(ext, "import/" + g.id + "/nxeart");
                if (pending.isFile()) harvest(c, g, pending);
            }
            // An installed game whose pictures are missing (installed before this was done at install time, or
            // the pictures were cleared): taken from the installed files, off this thread, then shown.
            final File installed = ext == null ? null : new File(ext, g.id + "/game");
            String[][] want = wanted(g);
            String rel = packagePath(g);
            boolean dash = !new File(d, ownsBackdrop(g) ? "bg.jpg" : "slot.jpg").isFile() && installed != null && new File(installed, "nxeart").isFile();
            boolean pack = want.length > 0 && rel != null && !new File(d, want[0][1]).isFile() && installed != null && new File(installed, rel).isFile();
            if ((dash || pack) && healing.add(g.id)) {
                final Context app = c.getApplicationContext();
                final Games.Game game = g;
                new Thread(() -> {
                    harvestAll(app, game, installed);
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { trim(); load(app); });
                }, "art-" + g.id).start();
            }
            if (ext != null) {
                File given = new File(ext, "import/" + g.id + "/backdrop.jpg"), kept = new File(d, MINE);
                if (given.isFile() && given.length() < (8 << 20) && (!kept.isFile() || given.lastModified() > kept.lastModified())) copy(given, kept);
                else if (!given.isFile() && kept.isFile()) kept.delete();   // taken back out of import/: the picture goes with it
            }
            // A cover kept by an earlier build, before backdrops were made from covers.
            if (!ownsBackdrop(g) && new File(d, "slot.jpg").isFile() && !new File(d, FROM_COVER).isFile() && healing.add(g.id + "/cover")) {
                final Context app = c.getApplicationContext();
                final File at = d;
                new Thread(() -> {
                    if (coverBackdrop(at)) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> { trim(); load(app); });
                }, "cover-" + g.id).start();
            }
            // The omen and the menu backdrop live inside the game's start-up package.
            if (ext != null) {
                File pkg = new File(ext, "import/" + g.id + "/GearStart.xxx"), have = new File(d, "omen.png");
                if (pkg.isFile() && (!have.isFile() || pkg.lastModified() > have.lastModified())) harvestPackage(c, g, pkg);
            }
            for (String name : EXTRA) {
                File have = new File(d, name), pending = ext == null ? null : new File(ext, "import/" + g.id + "/" + name);
                if (!have.isFile() && pending != null && pending.isFile() && pending.length() < (8 << 20)) copy(pending, have);
                Bitmap b = decode(have, 1024);
                if (b != null) MORE.put(g.id + "/" + name, gpu(b));
            }
            read(g, d);
        }
        // The omen from online (only while online artwork is allowed), and a fetch if it is still missing.
        File od = OnlineOmen.dir(c);
        boolean net = OnlineArt.enabled(c);
        wikiOmen = net ? gpuOrNull(decode(new File(od, OnlineOmen.WIKI), 512)) : null;
        wikiOmenBig = net ? gpuOrNull(decode(new File(od, OnlineOmen.WIKI_BIG), 512)) : null;
        sgOmen = net ? gpuOrNull(decode(new File(od, OnlineOmen.SGDB), 512)) : null;
        sgOmenBig = net ? gpuOrNull(decode(new File(od, OnlineOmen.SGDB_BIG), 512)) : null;
        OnlineOmen.fetch(c, first("omen.png") != null, () -> { trim(); load(app0); if (changed != null) changed.run(); });
    }

    private static Bitmap gpuOrNull(Bitmap b) { return b == null ? null : gpu(b); }

    private static void copy(File from, File to) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(from)) {
            byte[] b = new byte[(int) from.length()];
            int n = 0;
            while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
            if (n == b.length && picture(b) && (to.getParentFile().isDirectory() || to.getParentFile().mkdirs())) write(to, b);
        } catch (IOException | RuntimeException ignored) {}
    }

    /**
     * The dashboard picture carries the game's logo; on screen it would sit next to our own title. This paints
     * the sky back over it: each column runs from the pixels just above the patch to the ones just below, with
     * soft edges. Where the logo sits is a fact about that one picture.
     */
    private static void unbrand(Games.Game g, Bitmap b) {
        if (!g.id.equals("gow3") || b.getWidth() != 1920 || b.getHeight() != 1080 || !b.isMutable()) return;
        final int x0 = 1066, y0 = 106, x1 = 1606, y1 = 204, w = x1 - x0, h = y1 - y0, soft = 20;
        int[] top = new int[w], bot = new int[w], px = new int[w * h];
        b.getPixels(top, 0, w, x0, y0 - 1, w, 1);
        b.getPixels(bot, 0, w, x0, y1, w, 1);
        b.getPixels(px, 0, w, x0, y0, w, h);
        smooth(top); smooth(bot);
        java.util.Random r = new java.util.Random(3);
        for (int y = 0; y < h; y++) {
            float t = (y + 0.5f) / h;
            t = t * t * (3 - 2 * t);
            for (int x = 0; x < w; x++) {
                int edge = Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y));
                float k = Math.min(1f, edge / (float) soft);
                int n = r.nextInt(7) - 3, a = top[x], c = bot[x], o = px[y * w + x];
                int rr = mixc((o >> 16) & 255, Math.round(((a >> 16) & 255) * (1 - t) + ((c >> 16) & 255) * t) + n, k);
                int gg = mixc((o >> 8) & 255, Math.round(((a >> 8) & 255) * (1 - t) + ((c >> 8) & 255) * t) + n, k);
                int bb = mixc(o & 255, Math.round((a & 255) * (1 - t) + (c & 255) * t) + n, k);
                px[y * w + x] = 0xFF000000 | rr << 16 | gg << 8 | bb;
            }
        }
        b.setPixels(px, 0, w, x0, y0, w, h);
    }

    private static int mixc(int from, int to, float k) { return Math.max(0, Math.min(255, Math.round(from + (to - from) * k))); }

    private static void smooth(int[] row) {
        int n = row.length, rad = 14;
        int[] out = new int[n];
        for (int x = 0; x < n; x++) {
            int r = 0, g = 0, b = 0, c = 0;
            for (int k = Math.max(0, x - rad); k <= Math.min(n - 1, x + rad); k++) { r += (row[k] >> 16) & 255; g += (row[k] >> 8) & 255; b += row[k] & 255; c++; }
            out[x] = 0xFF000000 | (r / c) << 16 | (g / c) << 8 | (b / c);
        }
        System.arraycopy(out, 0, row, 0, n);
    }

    /** The backdrop made from a game's cover, for a game whose disc has no backdrop of its own. */
    private static final String FROM_COVER = "bg_cover_2.jpg";
    /**
     * A backdrop the player supplied themselves: a picture placed at &lt;external files&gt;/import/&lt;id&gt;/backdrop.jpg
     * (JPEG or PNG, wide, up to 8 MB) is taken in at the next start and used instead of the game's own.
     */
    private static final String MINE = "bg_mine.jpg";

    /**
     * Makes a full-screen backdrop out of the small cover (420x320 on the disc): enlarged in gentle steps,
     * then given back some edge and a little grain so it does not read as a blown-up thumbnail. About half a
     * second of work and some tens of megabytes while it runs; never on the interface thread.
     */
    static boolean coverBackdrop(File d) {
        Bitmap slot = decode(new File(d, "slot.jpg"), 640);
        if (slot == null) return false;
        final int W = 1920, H = 1080;
        try {
            // Enlarge by doubling: each step is a smooth one, which avoids the blocky look of one large jump.
            Bitmap cur = slot;
            while (cur.getWidth() * 2 <= W * 1.05f) {
                Bitmap next = Bitmap.createScaledBitmap(cur, cur.getWidth() * 2, cur.getHeight() * 2, true);
                if (cur != slot) cur.recycle();
                cur = next;
            }
            Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            float s = Math.max(W / (float) cur.getWidth(), H / (float) cur.getHeight());
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setScale(s, s);
            m.postTranslate((W - cur.getWidth() * s) / 2f, (H - cur.getHeight() * s) * 0.06f);   // faces sit at the very top of a cover
            c.drawBitmap(cur, m, p);
            if (cur != slot) cur.recycle();
            slot.recycle();
            int[] px = new int[W * H], wide = blurred(out, 10), fine = blurred(out, 4);
            out.getPixels(px, 0, W, 0, 0, W, H);
            java.util.Random r = new java.util.Random(7);
            for (int i = 0; i < px.length; i++) {
                int o = px[i], a = wide[i], b = fine[i], n = r.nextInt(7) - 3, v = 0xFF000000;
                for (int sh = 16; sh >= 0; sh -= 8) {
                    int x = (o >> sh) & 255;
                    float e = x + 0.4f * (x - ((a >> sh) & 255)) + 0.32f * (x - ((b >> sh) & 255)) + n;
                    v |= Math.max(0, Math.min(255, Math.round(e))) << sh;
                }
                px[i] = v;
            }
            out.setPixels(px, 0, W, 0, 0, W, H);
            File tmp = new File(d, FROM_COVER + ".part");
            boolean ok;
            try (FileOutputStream f = new FileOutputStream(tmp)) { ok = out.compress(Bitmap.CompressFormat.JPEG, 93, f); }
            out.recycle();
            return ok && tmp.renameTo(new File(d, FROM_COVER));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return false;
        }
    }

    /** A soft copy of a picture (down by a factor and back up), as pixels: what sharpening measures against. */
    private static int[] blurred(Bitmap b, int factor) {
        int w = b.getWidth(), h = b.getHeight();
        Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, w / factor), Math.max(1, h / factor), true);
        Bitmap back = Bitmap.createScaledBitmap(small, w, h, true);
        int[] px = new int[w * h];
        back.getPixels(px, 0, w, 0, 0, w, h);
        small.recycle(); back.recycle();
        return px;
    }

    private static void read(Games.Game g, File d) {
        if (!ownsBackdrop(g)) { new File(d, "bg.jpg").delete(); new File(d, "bg_cover.jpg").delete(); }   // kept by earlier builds
        File mine = new File(d, MINE), online = new File(d, OnlineArt.FILE), pkgBg = new File(d, FROM_PACKAGE);
        // The player's own picture first, then the key art fetched online, then what the disc gives.
        boolean net = !mine.isFile() && online.isFile() && OnlineArt.enabled(appContext);
        Bitmap bg = decode(mine.isFile() ? mine : net ? online : pkgBg.isFile() ? pkgBg : new File(d, ownsBackdrop(g) ? "bg.jpg" : FROM_COVER), 1920);
        // The card shows the same key art when there is some: one picture per game, everywhere.
        Bitmap slot = decode(net ? online : new File(d, "slot.jpg"), 640);
        // Kept on the graphics side only: no second copy in ordinary memory, and nothing to upload when drawn.
        if (net) ONLINE.add(g.id); else ONLINE.remove(g.id);
        if (bg != null) { if (!net && !mine.isFile()) unbrand(g, bg); BG.put(g.id, gpu(bg)); }
        if (slot != null) SLOT.put(g.id, gpu(slot));
    }

    /**
     * The card's picture read afresh into ordinary memory, for a home-screen icon (Shortcuts), or null. The same
     * choice as the card: key art fetched online when it is on, else the disc's cover, else the player's own picture.
     */
    static Bitmap coverForIcon(Context c, Games.Game g) {
        File d = dir(c, g), online = new File(d, OnlineArt.FILE);
        Bitmap b = online.isFile() && OnlineArt.enabled(c) ? decode(online, 640) : null;
        if (b == null) b = decode(new File(d, "slot.jpg"), 640);
        if (b == null) b = decode(new File(d, MINE), 640);
        return b;
    }

    /** Preview aid (software drawing on an emulator): a picture kept on the graphics side cannot be drawn there. */
    static boolean soft;

    private static Bitmap gpu(Bitmap b) {
        if (soft) return b;
        try {
            Bitmap h = b.copy(Bitmap.Config.HARDWARE, false);
            if (h != null) { b.recycle(); return h; }
        } catch (RuntimeException ignored) {}
        return b;
    }

    private static Bitmap decode(File f, int maxWidth) {
        if (!f.isFile() || f.length() > (8 << 20)) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        o.inJustDecodeBounds = false;
        o.inSampleSize = 1;
        o.inMutable = true;
        while (o.outWidth / o.inSampleSize > maxWidth * 2) o.inSampleSize *= 2;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    /** Reads the two pictures out of an nxeart package. True when at least the backdrop was kept. */
    static boolean harvest(Context c, Games.Game g, File nxeart) {
        File d = dir(c, g);
        try (RandomAccessFile in = new RandomAccessFile(nxeart, "r")) {
            if (in.length() < 0xC000 || in.length() > (64 << 20)) return false;
            byte[] bg = Stfs.file(in, "nxebg.jpg"), slot = Stfs.file(in, "nxeslot.jpg");
            boolean own = ownsBackdrop(g);
            if (own && (bg == null || !picture(bg))) return false;
            if (!d.isDirectory() && !d.mkdirs()) return false;
            if (own) write(new File(d, "bg.jpg"), bg);
            if (slot != null && picture(slot)) write(new File(d, "slot.jpg"), slot);
            else if (!own) return false;
            if (!own) coverBackdrop(d);
        } catch (IOException | RuntimeException e) {
            return false;
        }
        read(g, d);
        return true;
    }

    /** Which textures of a game's start-up package become which picture. A fact about each game's files. */
    private static String[][] wanted(Games.Game g) {
        if (g.id.equals("gow3")) return new String[][]{{"img_OmenLogo", "omen.png"}, {"img_DingOmen", "omen_big.png"}, {"img_BGlg", "menu.png"}};
        // Judgment carries the same transparent omen and its larger twin under the same names, so a player with
        // only Judgment gets the emblem too; and the painted building behind its main menu (1024x628, no words).
        if (g.id.equals("gowj")) return new String[][]{{"img_OmenLogo", "omen.png"}, {"img_DingOmen", "omen_big.png"}, {"Lady_Justice_BG", "menu.png"}};
        // Gears of War (2006): no dashboard art on its disc. Its main menu's painted background (the omen and
        // fire, letterboxed in a square texture) becomes the backdrop, and the action shot of its difficulty
        // screen the card's cover. Its emblem is not taken: it is drawn on black, and Gears 3's transparent one
        // stays the app's.
        // (Its menu background is the omen again, behind the launcher's own omen: the action shot is used for both.)
        if (g.id.equals("gow1")) return new String[][]{{"UI-difficulty-image", "cover.png"}};
        return new String[0][];
    }

    /** Where that package sits under a game's folder, or null when this game's is not known yet. */
    static String packagePath(Games.Game g) {
        if (g.id.equals("gow1")) return "WarGame/CookedXenon/GOWMenus_FrontEnd.xxx";
        return g.id.equals("gow3") || g.id.equals("gowj") ? "GearGame/CookedXbox360/GearStart.xxx" : null;
    }

    /** The backdrop made from a game's start-up package (Gears of War's menu background, cleaned). */
    private static final String FROM_PACKAGE = "bg_pkg.jpg";

    /**
     * Gears of War's menu background, made into a backdrop: the picture is cut out of its square texture
     * (rows 162 to 881), and the thin white frame the game drew its menu in, and the white arcs, are painted
     * out from the colours around them. The fire and the embers are saturated, so they are left alone.
     */
    static int[] gow1Backdrop(int[] src, int w, int h, int[] outSize) {
        int top = h == 1024 ? 162 : 0, ch = h == 1024 ? 720 : h;
        int[] px = new int[w * ch];
        System.arraycopy(src, top * w, px, 0, w * ch);
        boolean[] mask = new boolean[w * ch];
        for (int i = 0; i < px.length; i++) {
            int p = px[i], r = (p >> 16) & 255, gg = (p >> 8) & 255, b = p & 255;
            int mx = Math.max(r, Math.max(gg, b)), mn = Math.min(r, Math.min(gg, b));
            int x = i % w, y = i / w;
            // Around the frame (where it sits in this picture) fainter grey strokes count too.
            boolean frame = w == 1024 && x >= 436 && x <= 968 && y >= 160 && y <= 590;
            mask[i] = frame ? mn > 52 && mx - mn < 44 : mn > 95 && mx - mn < 48;   // whitish and grey: the strokes
        }
        boolean[] grown = mask.clone();
        for (int y = 1; y < ch - 1; y++) for (int x = 1; x < w - 1; x++) {
            int i = y * w + x;
            if (mask[i]) { grown[i - 1] = grown[i + 1] = grown[i - w] = grown[i + w] = true; }
        }
        int[] out = px.clone();
        for (int y = 0; y < ch; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            if (!grown[i]) continue;
            int rs = 0, gs = 0, bs = 0, n = 0;
            for (int d = 3; d <= 21 && n < 4; d += 3) {
                int[][] at = {{x - d, y}, {x + d, y}, {x, y - d}, {x, y + d}};
                for (int[] q : at) {
                    if (q[0] < 0 || q[1] < 0 || q[0] >= w || q[1] >= ch) continue;
                    int j = q[1] * w + q[0];
                    if (grown[j]) continue;
                    int p = px[j];
                    rs += (p >> 16) & 255; gs += (p >> 8) & 255; bs += p & 255; n++;
                }
            }
            if (n > 0) out[i] = 0xFF000000 | (rs / n) << 16 | (gs / n) << 8 | (bs / n);
        }
        outSize[0] = w; outSize[1] = ch;
        return out;
    }

    /** After Gears of War's package art is read: the cover and the backdrop files the rest of the app uses. */
    private static void gow1Finish(File d, Bitmap menu, Bitmap cover) {
        try {
            if (cover != null) {
                File tmp = new File(d, "slot.jpg.part");
                try (FileOutputStream out = new FileOutputStream(tmp)) { cover.compress(Bitmap.CompressFormat.JPEG, 94, out); }
                tmp.renameTo(new File(d, "slot.jpg"));
            }
            if (menu != null) {
                int w = menu.getWidth(), h = menu.getHeight();
                int[] px = new int[w * h], size = new int[2];
                menu.getPixels(px, 0, w, 0, 0, w, h);
                int[] done = gow1Backdrop(px, w, h, size);
                Bitmap b = Bitmap.createBitmap(done, size[0], size[1], Bitmap.Config.ARGB_8888);
                File tmp = new File(d, FROM_PACKAGE + ".part");
                try (FileOutputStream out = new FileOutputStream(tmp)) { b.compress(Bitmap.CompressFormat.JPEG, 94, out); }
                tmp.renameTo(new File(d, FROM_PACKAGE));
                b.recycle();
            }
        } catch (IOException | RuntimeException | OutOfMemoryError ignored) {}
    }

    /**
     * Reads the emblem and the menu backdrop out of the game's start-up package and keeps them as PNG.
     * Takes a second or two; call it off the interface thread when you can. True when the emblem was kept.
     */
    static boolean harvestPackage(Context c, Games.Game g, File pkg) {
        String[][] want = wanted(g);
        if (want.length == 0) return false;
        String[] names = new String[want.length];
        for (int i = 0; i < want.length; i++) names[i] = want[i][0];
        // Gears of War's packages are an older layout with their own reader.
        Bitmap[] got = Ue3Old.older(pkg) ? Ue3Old.textures(pkg, names) : Ue3.textures(pkg, names);
        File d = dir(c, g);
        if (!d.isDirectory() && !d.mkdirs()) return false;
        if (g.id.equals("gow1")) { new File(d, FROM_PACKAGE).delete(); gow1Finish(d, null, got[0]); coverBackdrop(d); }
        boolean emblem = false;
        for (int i = 0; i < want.length; i++) {
            if (got[i] == null) continue;
            File tmp = new File(d, want[i][1] + ".part");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (got[i].compress(Bitmap.CompressFormat.PNG, 100, out) && tmp.renameTo(new File(d, want[i][1]))) {
                    MORE.put(g.id + "/" + want[i][1], got[i]);
                    emblem |= i == 0;
                }
            } catch (IOException e) { /* this picture is skipped; the others still count */ }
        }
        StringBuilder log = new StringBuilder(g.id + " package art:");
        for (int i = 0; i < want.length; i++) log.append(' ').append(want[i][1]).append(got[i] == null ? "=none" : "=" + got[i].getWidth() + "x" + got[i].getHeight());
        android.util.Log.i("EmergenceArt", log.toString());
        return emblem;
    }

    /** Everything a game folder offers: the dashboard picture and the package art. For install workers. */
    static void harvestAll(Context c, Games.Game g, File gameRoot) {
        File nxe = new File(gameRoot, "nxeart");
        if (nxe.isFile()) harvest(c, g, nxe);
        String rel = packagePath(g);
        if (rel != null && new File(gameRoot, rel).isFile()) harvestPackage(c, g, new File(gameRoot, rel));
    }

    private static boolean picture(byte[] b) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        return o.outWidth >= 64 && o.outHeight >= 64 && o.outWidth <= 4096 && o.outHeight <= 4096;
    }

    private static void write(File f, byte[] b) throws IOException {
        File tmp = new File(f.getPath() + ".part");
        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(b); }
        if (!tmp.renameTo(f)) throw new IOException("rename");
    }

    /**
     * Just enough of the Xbox 360 STFS container to read a named file from a read-only package (the LIVE and
     * PIRS kinds a disc carries, one hash table per group of 170 blocks). Checked against the SDK's own
     * extraction of the same package.
     */
    private static final class Stfs {
        static byte[] file(RandomAccessFile in, String name) throws IOException {
            byte[] head = new byte[0x400];
            in.seek(0); in.readFully(head);
            String magic = new String(head, 0, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if (!magic.equals("PIRS") && !magic.equals("LIVE")) return null;
            int headerSize = (head[0x340] & 0xFF) << 24 | (head[0x341] & 0xFF) << 16 | (head[0x342] & 0xFF) << 8 | (head[0x343] & 0xFF);
            if ((((headerSize + 0xFFF) & 0xF000) >> 12) != 0xB) return null;   // two-table layout: not a disc package
            long first = (headerSize + 0xFFFL) & ~0xFFFL;
            int tableBlocks = (head[0x37C] & 0xFF) | (head[0x37D] & 0xFF) << 8;
            int tableBlock = (head[0x37E] & 0xFF) | (head[0x37F] & 0xFF) << 8 | (head[0x380] & 0xFF) << 16;
            byte[] entry = new byte[0x40];
            for (int t = 0, b = tableBlock; t < tableBlocks && t < 64; t++, b = next(in, first, b)) {
                for (int i = 0; i < 0x40; i++) {
                    in.seek(offset(first, b) + i * 0x40L); in.readFully(entry);
                    if (entry[0] == 0) return null;
                    int len = entry[0x28] & 0x3F;
                    if ((entry[0x28] & 0x80) != 0 || !name.equals(new String(entry, 0, len, java.nio.charset.StandardCharsets.US_ASCII))) continue;
                    int start = (entry[0x2F] & 0xFF) | (entry[0x30] & 0xFF) << 8 | (entry[0x31] & 0xFF) << 16;
                    int size = (entry[0x34] & 0xFF) << 24 | (entry[0x35] & 0xFF) << 16 | (entry[0x36] & 0xFF) << 8 | (entry[0x37] & 0xFF);
                    if (size <= 0 || size > (16 << 20)) return null;
                    byte[] out = new byte[size];
                    for (int done = 0, blk = start; done < size; blk = next(in, first, blk)) {
                        int n = Math.min(0x1000, size - done);
                        in.seek(offset(first, blk)); in.readFully(out, done, n);
                        done += n;
                    }
                    return out;
                }
            }
            return null;
        }

        private static long offset(long first, int block) throws IOException {
            if (block < 0 || block >= 0xFFFFFF) throw new IOException("block");
            long b = (block + 0xAA) / 0xAA + block;
            if (block >= 0xAA) {
                b += (block + 0x70E4) / 0x70E4;
                if (block >= 0x70E4) b += (block + 0x4AF768) / 0x4AF768;
            }
            return first + (b << 12);
        }

        private static int next(RandomAccessFile in, long first, int block) throws IOException {
            byte[] e = new byte[3];
            in.seek(offset(first, block - block % 0xAA) - 0x1000 + 0x18L * (block % 0xAA) + 0x15);
            in.readFully(e);
            return (e[0] & 0xFF) << 16 | (e[1] & 0xFF) << 8 | (e[2] & 0xFF);
        }
    }

    /** A game's cover inside a library card: cut like the slab it sits in, dark where the words are. */
    static final class Cover extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path clip = new Path();
        private final android.graphics.Rect src = new android.graphics.Rect();
        private final android.graphics.RectF dst = new android.graphics.RectF();
        private final Bitmap art;
        private final float cut;
        private Shader veil;
        private float lit;

        Cover(Context c, Bitmap art, float cutPx) { super(c); this.art = art; cut = cutPx; }
        private int slab;
        /** Cut like a broken slab (Plate.slab). */
        Cover slab(int edge) { slab = edge; return this; }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            veil = new LinearGradient(0, 0, 0, h, new int[]{0x26100E0E, 0x8C100E0E, 0xF5100E0E}, new float[]{0f, 0.42f, 0.86f}, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas c) {
            View card = (View) getParent();
            boolean on = isSelected() || card.isSelected();
            lit += ((on ? 1f : 0f) - lit) * (Ui.still() ? 1f : 0.18f);
            float w = getWidth(), h = getHeight(), in = Ui.dpf(1.5f), top = Ui.dpf(4);
            Plate.outline(clip, in, top, w - in, h - in, Math.max(0, cut - in), slab);
            c.save();
            c.clipPath(clip);
            float scale = Math.max(w / art.getWidth(), h / art.getHeight()) * (1.02f + 0.05f * lit);
            float bw = w / scale, bh = h / scale;
            float sx = (art.getWidth() - bw) / 2f, sy = (art.getHeight() - bh) * 0.02f;   // faces live at the top of a cover
            src.set(Math.round(sx), Math.round(sy), Math.round(sx + bw), Math.round(sy + bh));
            dst.set(0, 0, w, h);
            p.setShader(null); p.setAlpha(Math.round(255 * (0.5f + 0.5f * lit)));
            c.drawBitmap(art, src, dst, p);
            p.setAlpha(255); p.setShader(veil);
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
            c.restore();
            if (Math.abs((on ? 1f : 0f) - lit) > 0.01f) postInvalidateOnAnimation();
        }
    }

    private GameArt() {}
}
