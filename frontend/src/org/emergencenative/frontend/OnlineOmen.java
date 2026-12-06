// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * The Crimson Omen, from wherever it can be had. The launcher looks in three places, in this order:
 *
 * 1. Online, no key: the Gears of War wiki's own picture of the emblem (File:Crimson_Omen.png, 1280 square,
 *    transparent), asked for by name through the wiki's public API, so a new upload of it is picked up.
 * 2. The player's own game files: Gears of War 3 and Judgment carry it in their start-up package
 *    (GameArt.harvestPackage reads it).
 * 3. SteamGridDB, with the player's own key (the same key the key art falls back to): a pinned official icon.
 *
 * Fetched once per device into the app's private storage and never shipped: like the key art, it is the
 * series' artwork, so it only ever comes from these sources onto the player's own device. Settings' "Game
 * artwork from IGDB" switch turns the online sources off; then only the game files can supply it.
 */
final class OnlineOmen {
    private OnlineOmen() {}

    static final String WIKI = "omen_wiki.png", WIKI_BIG = "omen_wiki_big.png", SGDB = "omen_sgdb.png", SGDB_BIG = "omen_sgdb_big.png";
    private static final String WIKI_API = "https://gearsofwar.fandom.com/api.php?action=query&titles=File:Crimson_Omen.png&prop=imageinfo&iiprop=url&format=json";
    /** SteamGridDB pictures that are the omen alone on a clear ground: game id, picture id, and 1 for a logo (else an icon). */
    private static final int[][] STEAMGRID = {
            {35747, 25386, 0},     // Gears of War 4: the red omen, official, 1024 square
            {5173425, 111312, 0},  // Gears 5: the red omen, official, 512 square
            {35747, 31294, 1},     // Gears of War 4: the omen as a logo, official, 997x1071
    };

    private static volatile boolean busy;

    static File dir(Context c) { return new File(c.getFilesDir(), "art/omen"); }

    /**
     * Fetches the omen off the interface thread if it is still missing: the wiki first; SteamGridDB only when
     * the wiki fails, the game files have none, and the player has a key. Runs done on the interface thread
     * when a picture arrived.
     */
    static void fetch(Context c, boolean fromDisc, Runnable done) {
        if (!OnlineArt.enabled(c) || busy) return;
        final File d = dir(c);
        if (new File(d, WIKI).isFile()) return;
        final boolean haveSg = new File(d, SGDB).isFile();
        final Context app = c.getApplicationContext();
        final String key = OnlineArt.sgdbKey(app);
        busy = true;
        final File ext = c.getExternalFilesDir(null);
        new Thread(() -> {
            boolean got = false;
            // Developer aid (and a device with no network): a picture placed at import/omen.png stands in for the
            // wiki's and is made into the same two files.
            File given = ext == null ? null : new File(ext, "import/omen.png");
            if (given != null && given.isFile() && given.length() < (12 << 20)) {
                try { got = keep(java.nio.file.Files.readAllBytes(given.toPath()), new File(d, WIKI), new File(d, WIKI_BIG)); }
                catch (IOException | RuntimeException | OutOfMemoryError ignored) {}
            }
            if (!got) try { got = wiki(d); } catch (IOException | RuntimeException | OutOfMemoryError ignored) {}
            if (!got && !fromDisc && !haveSg && !key.isEmpty()) {
                try { got = steamGrid(d, key); } catch (IOException | RuntimeException | OutOfMemoryError ignored) {}
            }
            busy = false;
            android.util.Log.i("EmergenceArt", "omen online: " + (got ? "kept" : "none") + (fromDisc ? " (game files have one)" : ""));
            if (got && done != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
        }, "online-omen").start();
    }

    private static boolean wiki(File d) throws IOException {
        String url;
        try {
            JSONObject pages = new JSONObject(new String(OnlineArt.get(WIKI_API, null), "UTF-8")).getJSONObject("query").getJSONObject("pages");
            JSONObject page = pages.getJSONObject(pages.keys().next());
            url = page.getJSONArray("imageinfo").getJSONObject(0).getString("url");
        } catch (org.json.JSONException | java.util.NoSuchElementException e) { return false; }
        // Only the wiki's own image server; and the file as uploaded (it otherwise serves a WebP copy).
        if (!url.startsWith("https://static.wikia.nocookie.net/")) return false;
        url += (url.indexOf('?') >= 0 ? "&" : "?") + "format=original";
        return keep(OnlineArt.get(url, null), new File(d, WIKI), new File(d, WIKI_BIG));
    }

    private static boolean steamGrid(File d, String key) throws IOException {
        String auth = "Bearer " + key;
        for (int[] s : STEAMGRID) {
            JSONArray list;
            try {
                list = new JSONObject(new String(OnlineArt.get("https://www.steamgriddb.com/api/v2/" + (s[2] == 1 ? "logos" : "icons")
                        + "/game/" + s[0] + "?types=static&mimes=image/png", auth), "UTF-8")).getJSONArray("data");
            } catch (org.json.JSONException e) { continue; }
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null || o.optInt("id") != s[1]) continue;
                String url = o.optString("url");
                if (url.startsWith("https://") && keep(OnlineArt.get(url, null), new File(d, SGDB), new File(d, SGDB_BIG))) return true;
            }
        }
        return false;
    }

    /**
     * Turns a picture of the omen into the launcher's two: the emblem filling a 512 square (as the game files
     * give it), and the same at 60% of the square with a soft shadow under it, for large places.
     */
    static boolean keep(byte[] b, File small, File big) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (o.outWidth < 200 || o.outHeight < 200 || o.outWidth > 6000 || o.outHeight > 6000) return false;
        o.inJustDecodeBounds = false;
        o.inSampleSize = Math.max(o.outWidth, o.outHeight) > 2200 ? 2 : 1;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o.inMutable = true;
        Bitmap src = BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (src == null) return false;
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        if (!src.hasAlpha()) {
            // Drawn on black: the darkness becomes the clear ground.
            for (int i = 0; i < px.length; i++) {
                int p = px[i], m = Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255));
                int a = Math.max(0, Math.min(255, (m - 18) * 255 / 90));
                px[i] = (a << 24) | (p & 0xFFFFFF);
            }
            src.setHasAlpha(true);
            src.setPixels(px, 0, w, 0, 0, w, h);
        }
        // The emblem's own box: rows that are mostly emblem (so a paint drip hanging under it does not count),
        // then the columns within those rows.
        int[] row = new int[h];
        int widest = 0;
        for (int y = 0; y < h; y++) {
            int n = 0;
            for (int x = 0; x < w; x++) if ((px[y * w + x] >>> 24) > 96) n++;
            row[y] = n; widest = Math.max(widest, n);
        }
        if (widest < w / 5) { src.recycle(); return false; }
        int top = 0, bottom = h - 1;
        while (top < h && row[top] < widest * 0.18f) top++;
        while (bottom > top && row[bottom] < widest * 0.18f) bottom--;
        int left = w, right = 0;
        for (int y = top; y <= bottom; y++) for (int x = 0; x < w; x++) if ((px[y * w + x] >>> 24) > 96) { left = Math.min(left, x); right = Math.max(right, x); }
        if (right - left < 100 || bottom - top < 100) { src.recycle(); return false; }
        float cx = (left + right) / 2f, cy = (top + bottom) / 2f, side = Math.max(right - left, bottom - top) * 1.04f;
        Rect from = new Rect(Math.round(cx - side / 2), Math.round(cy - side / 2), Math.round(cx + side / 2), Math.round(cy + side / 2));

        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Bitmap one = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        new Canvas(one).drawBitmap(src, from, new Rect(0, 0, 512, 512), f);
        src.recycle();

        Bitmap two = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(two);
        float s = 512 * 0.6f, l = (512 - s) / 2f, t = (512 - s) / 2f;
        Bitmap shape = one.extractAlpha();
        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        shadow.setColor(0xD0000000);
        shadow.setMaskFilter(new BlurMaskFilter(22, BlurMaskFilter.Blur.NORMAL));
        c.drawBitmap(shape, null, new RectF(l - 6, t + 10, l + s + 6, t + s + 22), shadow);
        shape.recycle();
        c.drawBitmap(one, null, new RectF(l, t, l + s, t + s), f);

        File d = small.getParentFile();
        if (d != null && !d.isDirectory() && !d.mkdirs()) { one.recycle(); two.recycle(); return false; }
        boolean ok = png(one, small) && png(two, big);
        one.recycle(); two.recycle();
        return ok;
    }

    private static boolean png(Bitmap b, File to) throws IOException {
        File tmp = new File(to.getPath() + ".part");
        boolean ok;
        try (FileOutputStream out = new FileOutputStream(tmp)) { ok = b.compress(Bitmap.CompressFormat.PNG, 100, out); }
        return ok && tmp.renameTo(to);
    }

    /** Settings turned online artwork off: the fetched omens go with the rest. */
    static void forget(Context c) {
        File d = dir(c);
        for (String n : new String[]{WIKI, WIKI_BIG, SGDB, SGDB_BIG}) new File(d, n).delete();
    }
}
