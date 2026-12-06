// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * The project's own artwork, three pieces a launcher assembles (hero.png, icon.png, logo.png), put where another launcher can be
 * pointed at it: Pictures/Emergence Native on the device, which is also what the gallery shows. It happens
 * once, on the first start, and again only when the player asks for it in Settings. No permission is needed
 * to add pictures to that folder, and nothing else in it is read or touched.
 *
 * The pictures are assets/brand, written by tools/brand/Make-Brand.ps1. None of it is game artwork.
 */
final class BrandKit {
    static final String FOLDER = "Emergence Native";
    private static final String DONE = "brand_saved_2";
    private static final String[] FILES = {"hero.png", "icon.png", "logo.png"};

    /** First start only; off the interface thread. */
    static void firstStart(Context c) {
        final Context app = c.getApplicationContext();
        if (Prefs.get(app).getBoolean(DONE, false)) return;
        new Thread(() -> save(app), "brand-kit").start();
    }

    /** Writes every picture that is not already there under this install's name. Returns how many it wrote, or -1. */
    static int save(Context app) {
        ContentResolver cr = app.getContentResolver();
        Uri images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String path = Environment.DIRECTORY_PICTURES + "/" + FOLDER;
        int wrote = 0;
        try {
            String[] names = app.getAssets().list("brand");
            if (names == null || names.length == 0) return -1;
            tidy(cr, images);
            for (String name : FILES) {
                if (!java.util.Arrays.asList(names).contains(name)) continue;
                String shown = name;
                if (exists(cr, images, shown)) continue;
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, shown);
                v.put(MediaStore.MediaColumns.MIME_TYPE, name.endsWith(".png") ? "image/png" : "image/jpeg");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, path);
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri item = cr.insert(images, v);
                if (item == null) continue;
                boolean ok = false;
                try (InputStream in = app.getAssets().open("brand/" + name); OutputStream out = cr.openOutputStream(item)) {
                    if (out != null) {
                        byte[] buf = new byte[1 << 16];
                        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                        ok = true;
                    }
                } catch (IOException e) { ok = false; }
                if (ok) {
                    v.clear();
                    v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    cr.update(item, v, null, null);
                    wrote++;
                } else cr.delete(item, null, null);
            }
            Prefs.get(app).edit().putBoolean(DONE, true).apply();
            return wrote;
        } catch (IOException | RuntimeException e) {
            return -1;   // no shared storage right now, or the system refused: try again on the next start
        }
    }

    /** Earlier versions saved more pieces under longer names. Removes those; only this install's own are visible to it. */
    private static void tidy(ContentResolver cr, Uri images) {
        java.util.ArrayList<Long> old = new java.util.ArrayList<>();
        try (android.database.Cursor q = cr.query(images, new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME},
                MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                new String[]{"%" + FOLDER + "%", "emergence-native-%"}, null)) {
            while (q != null && q.moveToNext()) old.add(q.getLong(0));
        }
        for (long id : old) cr.delete(android.content.ContentUris.withAppendedId(images, id), null, null);
    }

    /** Only this install's own pictures are visible without a permission; that is all this needs to know. */
    private static boolean exists(ContentResolver cr, Uri images, String name) {
        try (android.database.Cursor q = cr.query(images, new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                new String[]{name, "%" + FOLDER + "%"}, null)) {
            return q != null && q.getCount() > 0;
        }
    }

    private BrandKit() {}
}
