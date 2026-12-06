// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Key art for the four games, fetched once per device from IGDB's public image server and kept in this app's
 * private storage. Nothing is bundled and the player types nothing: each game's picture is pinned here by its
 * IGDB image id, so a device asks for exactly one known picture per game, one time.
 *
 * If IGDB cannot deliver (its server refuses or the picture is gone; not merely offline), the player is asked
 * once, with a short walkthrough, for their own SteamGridDB key, and that service's hero banner is used instead.
 * Until either works the game keeps the art read from its own disc. Turned off in Settings, nothing is fetched.
 */
final class OnlineArt {
    private OnlineArt() {}

    static final String FILE = "bg_online.jpg";
    private static final String HOST = "https://images.igdb.com/igdb/image/upload/t_1080p/";

    /** IGDB image id of each game's key art, and how much of its top to cut away (a logo painted into it). */
    private static String image(Games.Game g) {
        switch (g.id) {
            case "gow1": return "ar844";     // Marcus with the Lancer before the fire (1680x1050)
            case "gow2": return "ar845";     // Marcus and the squad (1920x1080)
            case "gow3": return "ar1017";    // the squad on the rubble; its logo across the top is cropped away
            case "gowj": return "ar848";     // Baird and Kilo squad (1920x856)
            default: return null;
        }
    }
    private static float cropTop(Games.Game g) { return g.id.equals("gow3") ? 0.15f : 0f; }
    /** Bumped when a picture's treatment changes, so a device that kept the old cut fetches it once more. */
    private static int cut(Games.Game g) { return g.id.equals("gow3") ? 6 : 1; }

    /** SteamGridDB game ids, for the fallback. */
    private static int sgdb(Games.Game g) {
        switch (g.id) {
            case "gow1": return 4572;
            case "gow2": return 37163;
            case "gow3": return 36635;
            case "gowj": return 5257339;
            default: return 0;
        }
    }

    static boolean enabled(Context c) { return Prefs.get(c).getBoolean(Prefs.ONLINE_ART, true); }

    /** The player's own SteamGridDB key, or "" (also read from a file a developer may place in import/). */
    static String sgdbKey(Context c) {
        String k = Prefs.get(c).getString(Prefs.SGDB_KEY, "");
        if (k.isEmpty()) {
            File ext = c.getExternalFilesDir(null), f = ext == null ? null : new File(ext, "import/steamgriddb.txt");
            if (f != null && f.isFile() && f.length() < 256) {
                try { k = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8").trim(); } catch (IOException ignored) {}
                if (k.matches("[0-9a-fA-F]{32}")) Prefs.get(c).edit().putString(Prefs.SGDB_KEY, k).apply();
                else k = "";
            }
        }
        return k;
    }

    /** True once IGDB has refused or lost a picture: the one case in which the key is asked for. */
    static boolean needsKey(Context c) { return Prefs.get(c).getBoolean(Prefs.ONLINE_ART_FAILED, false) && sgdbKey(c).isEmpty(); }

    private static final java.util.HashSet<String> busy = new java.util.HashSet<>();

    /**
     * Fetches the picture for any game that has none yet, off the interface thread; then runs done on the
     * interface thread if anything new arrived.
     */
    static void fetchMissing(Context c, File[] dirs, Runnable done) {
        if (!enabled(c)) return;
        final Context app = c.getApplicationContext();
        for (int i = 0; i < Games.ALL.length; i++) {
            final Games.Game g = Games.ALL[i];
            final File d = dirs[i];
            if (image(g) == null) continue;
            File have = new File(d, FILE);
            if (have.isFile() && cut(g) > 1 && Prefs.get(c).getInt("online_art_cut_" + g.id, 1) < cut(g) && !Prefs.get(c).getBoolean(Prefs.ONLINE_ART_FAILED, false)) have.delete();
            if (have.isFile()) continue;
            synchronized (busy) { if (!busy.add(g.id)) continue; }
            new Thread(() -> {
                boolean got = false;
                try { got = igdb(app, g, d); }
                catch (Refused e) { Prefs.get(app).edit().putBoolean(Prefs.ONLINE_ART_FAILED, true).apply(); }
                catch (IOException | RuntimeException | OutOfMemoryError e) { /* offline or a hiccup: next start tries again */ }
                if (!got && !sgdbKey(app).isEmpty()) {
                    try { got = steamGrid(app, g, d); } catch (IOException | RuntimeException | OutOfMemoryError ignored) {}
                }
                synchronized (busy) { busy.remove(g.id); }
                if (got && done != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
            }, "online-art-" + g.id).start();
        }
    }

    /**
     * Extra key art for the two-screen walkthrough's lower screen, pinned like the per-game pictures and fetched once
     * the same way (never bundled). ar849: Delta in black and white before a blood-red sky (Gears of War: Ultimate
     * Edition's key art, 1920x1080), which is the walkthrough's own colours.
     */
    static final String[] TOUR = {"ar849"};
    static File tourDir(Context c) { return new File(c.getFilesDir(), "art/tour"); }

    static void fetchTour(Context c, Runnable done) {
        if (!enabled(c)) return;
        final Context app = c.getApplicationContext();
        for (final String id : TOUR) {
            final File f = new File(tourDir(app), id + ".jpg");
            if (f.isFile()) continue;
            synchronized (busy) { if (!busy.add("tour/" + id)) continue; }
            new Thread(() -> {
                boolean got = false;
                try {
                    byte[] b = get(HOST + id + ".jpg", null);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(b, 0, b.length, o);
                    File d = f.getParentFile();
                    if (o.outWidth >= 640 && o.outHeight >= 300 && (d.isDirectory() || d.mkdirs())) {
                        File tmp = new File(d, id + ".part");
                        try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(b); }
                        got = tmp.renameTo(f);
                    }
                } catch (IOException | RuntimeException | OutOfMemoryError ignored) { /* next start tries again */ }
                synchronized (busy) { busy.remove("tour/" + id); }
                if (got && done != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
            }, "online-art-tour").start();
        }
    }

    /** The server answered, but not with the picture (gone, refused): not worth retrying blindly. */
    private static final class Refused extends IOException { Refused(String m) { super(m); } }

    private static boolean igdb(Context c, Games.Game g, File d) throws IOException {
        byte[] b = get(HOST + image(g) + ".jpg", null);
        boolean ok = keep(d, b, cropTop(g), g.id.equals("gow3"));
        if (ok) Prefs.get(c).edit().putInt("online_art_cut_" + g.id, cut(g)).apply();
        return ok;
    }

    private static boolean steamGrid(Context c, Games.Game g, File d) throws IOException {
        int id = sgdb(g);
        if (id == 0) return false;
        String auth = "Bearer " + sgdbKey(c);
        JSONArray heroes;
        try { heroes = new JSONObject(new String(get("https://www.steamgriddb.com/api/v2/heroes/game/" + id + "?types=static", auth), "UTF-8")).getJSONArray("data"); }
        catch (org.json.JSONException e) { return false; }
        for (int i = 0; i < heroes.length(); i++) {
            JSONObject h = heroes.optJSONObject(i);
            if (h == null || h.optBoolean("nsfw") || h.optBoolean("humor")) continue;
            String url = h.optString("url");
            if (!url.startsWith("https://")) continue;
            if (keep(d, get(url, null), 0f, false)) return true;
        }
        return false;
    }

    private static final int MEND_TOP = 96, MEND_SEAM = 150, MEND_L = 880, MEND_R = 1086;

    /**
     * Gears of War 3's key art has the logo painted across the sky, its foot level with the top of Marcus's
     * head. Cropping below it cut his head off, so instead the logo's lower rows are painted out and the cut is
     * made higher: away from the head the sky just under the logo is reflected up over it, and the patch around
     * the head (where the reflection would bring his face up) is filled in smoothly from its edges, the way a
     * soap film spans a frame. The sky there is featureless haze, so it holds. Works on rows 96 to 150 of the
     * 1920x1080 picture only.
     */
    private static void unpaintGow3Logo(Bitmap bm) {
        final int W = 1920, top = MEND_TOP, seam = MEND_SEAM, H = 2 * seam - top, l = MEND_L, r = MEND_R;
        int[] px = new int[W * (H - top)];
        bm.getPixels(px, 0, W, 0, top, W, H - top);
        for (int x = 0; x < W; x++) {
            if (x >= l && x <= r) continue;
            for (int y = top; y < seam; y++) px[(y - top) * W + x] = px[(2 * seam - 1 - y - top) * W + x];
        }
        int bw = r - l + 3, bh = seam - top + 1;           // the patch, with one known column either side and a row below
        float[][] ch = new float[3][bw * bh];
        boolean[] unknown = new boolean[bw * bh], dark = new boolean[bw * bh];
        for (int y = 0; y < bh; y++) for (int i = 0; i < bw; i++) {
            int x = l - 1 + i, yy = y + top, p = px[y * W + x], k = y * bw + i;
            int cr = (p >> 16) & 255, cg = (p >> 8) & 255, cb = p & 255;
            boolean un = i > 0 && i < bw - 1 && y < bh - 1
                    && (yy < 120 || (yy < 143 && x <= 912) || x >= 1040 || (yy < 123 && x >= 982 && x <= 1000));
            unknown[k] = un;
            dark[k] = !un && cr + cg + cb < 285;            // his bandana: it must not bleed into the sky
            ch[0][k] = un ? 150 : cr; ch[1][k] = un ? 150 : cg; ch[2][k] = un ? 150 : cb;
        }
        for (float[] a : ch) {
            for (int it = 0; it < 1200; it++) {
                for (int y = 0; y < bh - 1; y++) for (int i = 1; i < bw - 1; i++) {
                    int k = y * bw + i;
                    if (!unknown[k]) continue;
                    float s = 0; int n = 0;
                    if (y > 0) { s += a[k - bw]; n++; }
                    if (!dark[k + bw]) { s += a[k + bw]; n++; }
                    if (!dark[k - 1]) { s += a[k - 1]; n++; }
                    if (!dark[k + 1]) { s += a[k + 1]; n++; }
                    if (n > 0) a[k] += 1.85f * (s / n - a[k]);
                }
            }
        }
        java.util.Random rnd = new java.util.Random(3);
        for (int y = 0; y < bh - 1; y++) for (int i = 1; i < bw - 1; i++) {
            int k = y * bw + i;
            if (!unknown[k]) continue;
            float g = (rnd.nextFloat() - 0.5f) * 5f;       // a little grain, so the patch is not smoother than the sky
            int cr = Math.max(0, Math.min(255, Math.round(ch[0][k] + g))), cg = Math.max(0, Math.min(255, Math.round(ch[1][k] + g))),
                    cb = Math.max(0, Math.min(255, Math.round(ch[2][k] + g)));
            px[y * W + l - 1 + i] = 0xFF000000 | cr << 16 | cg << 8 | cb;
        }
        // Soften what could still show as a line. First the crease where the sky was reflected: either side of it
        // the clouds mirror each other, which reads as a fold, so those rows are blurred up and down, most at the
        // crease and fading out over eight rows. Then the rim of the filled patch, blurred a little in both
        // directions, never taking colour from the bandana.
        // The logo sat right on the crown of his bandana, so the crown ended in a flat cut where the patch
        // begins. Give it back its curve: a dome in the bandana's own colour, an ellipse standing on the row where
        // the cloth is 52 pixels wide and rising eight rows to its top, soft at its edge.
        for (int y = 114; y <= 121; y++) {
            float k = (122 - y) / 8.6f, hw = 26f * (float) Math.sqrt(Math.max(0f, 1f - k * k));
            int row = (y - top) * W, under = (123 - top) * W;
            for (int x = 924; x <= 985; x++) {
                float cover = Math.max(0f, Math.min(1f, hw - Math.abs(x - 954.5f) + 0.5f));
                if (cover <= 0f) continue;
                int sky = px[row + x], cloth = px[under + Math.max(934, Math.min(975, x))];
                if (((sky >> 16) & 255) + ((sky >> 8) & 255) + (sky & 255) < 285) continue;   // already cloth
                int cr = Math.round(((sky >> 16) & 255) * (1 - cover) + ((cloth >> 16) & 255) * cover), cg = Math.round(((sky >> 8) & 255) * (1 - cover) + ((cloth >> 8) & 255) * cover),
                        cb = Math.round((sky & 255) * (1 - cover) + (cloth & 255) * cover);
                px[row + x] = 0xFF000000 | cr << 16 | cg << 8 | cb;
            }
        }
        int[] src = px.clone();
        for (int x = 0; x < W; x++) {
            if (x >= l && x <= r) continue;
            for (int y = seam - 8; y <= seam + 8; y++) {
                float mix = 1f - Math.abs(y - seam + 0.5f) / 8.5f;
                int sr = 0, sg = 0, sb = 0, n = 0;
                for (int d = -5; d <= 5; d++) { int p = src[(y + d - top) * W + x], wgt = 6 - Math.abs(d); sr += ((p >> 16) & 255) * wgt; sg += ((p >> 8) & 255) * wgt; sb += (p & 255) * wgt; n += wgt; }
                int p = src[(y - top) * W + x];
                int cr = Math.round(((p >> 16) & 255) * (1 - mix) + sr / (float) n * mix), cg = Math.round(((p >> 8) & 255) * (1 - mix) + sg / (float) n * mix),
                        cb = Math.round((p & 255) * (1 - mix) + sb / (float) n * mix);
                px[(y - top) * W + x] = 0xFF000000 | cr << 16 | cg << 8 | cb;
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            src = px.clone();
            for (int y = 1; y < bh + 5; y++) for (int i = -4; i < bw + 4; i++) {
                int x = l - 1 + i;
                // Only near the patch's rim: a pixel that is filled-in sky next to kept sky, or the other way round.
                boolean in = i > 0 && i < bw - 1 && y < bh - 1 && unknown[y * bw + i], rim = false;
                for (int dy = -4; dy <= 4 && !rim; dy += 4) for (int dx = -4; dx <= 4 && !rim; dx += 4) {
                    int yy = y + dy, ii = i + dx;
                    boolean other = ii > 0 && ii < bw - 1 && yy >= 0 && yy < bh - 1 && unknown[yy * bw + ii];
                    if (other != in) rim = true;
                }
                if (!rim) continue;
                int p0 = src[y * W + x];
                if (((p0 >> 16) & 255) + ((p0 >> 8) & 255) + (p0 & 255) < 285) continue;
                int sr = 0, sg = 0, sb = 0, n = 0;
                for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) {
                    int yy = y + dy; if (yy < 0) continue;
                    int p = src[yy * W + x + dx], cr = (p >> 16) & 255, cg = (p >> 8) & 255, cb = p & 255;
                    if (cr + cg + cb < 285) continue;
                    sr += cr; sg += cg; sb += cb; n++;
                }
                if (n > 0) px[y * W + x] = 0xFF000000 | (sr / n) << 16 | (sg / n) << 8 | (sb / n);
            }
        }
        bm.setPixels(px, 0, W, 0, top, W, H - top);
    }

    /** Decodes, crops the top away if asked, fits to 16:9 at most 1920 wide, and keeps it as a JPEG. */
    private static boolean keep(File d, byte[] b, float top, boolean mend) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (o.outWidth < 640 || o.outHeight < 300 || o.outWidth > 8192 || o.outHeight > 8192) return false;
        o.inJustDecodeBounds = false;
        o.inSampleSize = o.outWidth >= 3840 ? 2 : 1;
        Bitmap src = BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (src == null) return false;
        if (mend && src.getWidth() == 1920 && src.getHeight() == 1080) {
            Bitmap m = src.copy(Bitmap.Config.ARGB_8888, true);
            if (m != null) { src.recycle(); src = m; unpaintGow3Logo(src); top = MEND_TOP / 1080f; }
        }
        int w = src.getWidth(), h = src.getHeight(), y0 = Math.round(h * top);
        // What is left after the crop, cut to 16:9 around its centre (keeping the bottom where the top was cut).
        int ah = h - y0, aw = w;
        if (aw * 9 > ah * 16) aw = ah * 16 / 9; else ah = aw * 9 / 16;
        int x0 = (w - aw) / 2, yy = top > 0 ? h - ah : y0 + (h - y0 - ah) / 2;
        int ow = Math.min(1920, aw), oh = ow * 9 / 16;
        Bitmap out = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(src, new Rect(x0, yy, x0 + aw, yy + ah), new Rect(0, 0, ow, oh), new Paint(Paint.FILTER_BITMAP_FLAG));
        src.recycle();
        if (!d.isDirectory() && !d.mkdirs()) { out.recycle(); return false; }
        File tmp = new File(d, FILE + ".part");
        boolean ok;
        try (FileOutputStream f = new FileOutputStream(tmp)) { ok = out.compress(Bitmap.CompressFormat.JPEG, 92, f); }
        out.recycle();
        return ok && tmp.renameTo(new File(d, FILE));
    }

    static byte[] get(String url, String auth) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(8000); h.setReadTimeout(15000);
        h.setRequestProperty("User-Agent", "EmergenceNative");
        if (auth != null) h.setRequestProperty("Authorization", auth);
        try {
            int code = h.getResponseCode();
            if (code == 404 || code == 403 || code == 410) throw new Refused("http " + code);
            if (code != 200) throw new IOException("http " + code);
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[1 << 15];
                for (int n; (n = in.read(buf)) > 0; ) { o.write(buf, 0, n); if (o.size() > (12 << 20)) throw new IOException("too big"); }
                return o.toByteArray();
            }
        } finally { h.disconnect(); }
    }

    /** Clears the fetched pictures (Settings switch turned off, or a fresh fetch wanted). */
    static void forget(File[] dirs) { for (File d : dirs) new File(d, FILE).delete(); }

    /** For tests and the key dialog: whether a SteamGridDB key answers at all. */
    static boolean keyWorks(String key) {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL("https://www.steamgriddb.com/api/v2/grids/game/4572?limit=1").openConnection();
            h.setConnectTimeout(8000); h.setReadTimeout(8000);
            h.setRequestProperty("Authorization", "Bearer " + key);
            int code = h.getResponseCode(); h.disconnect();
            return code == 200;
        } catch (IOException e) { return false; }
    }
}
