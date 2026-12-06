// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * An add-on's own picture, taken from the player's copy of it. Every Xbox 360 content package carries a small
 * thumbnail in its header (an STFS package: the image's length at 0x1712, the PNG itself at 0x171A). Nothing is
 * shipped: once the player's file has been seen (found on the device, or chosen to install), the picture is kept in
 * the app's own files so it can be shown without the package.
 */
final class AddonIcon {
    private AddonIcon() {}

    private static final int SIZE_AT = 0x1712, IMAGE_AT = 0x171A, MAX = 0x4000;
    private static Bitmap cached;

    private static File file(Context c, String id) { return new File(c.getFilesDir(), "addon_" + id + ".png"); }

    /** The picture if we have it, else null (the caller draws its own). Cheap after the first call. */
    static Bitmap get(Context c, String id) {
        if (cached != null) return cached;
        File f = file(c, id);
        if (!f.isFile() && "raam".equals(id)) {
            for (Finder.Found x : Finder.found(Games.ALL[2], Finder.RAAM)) { if (keep(c, id, x.uri())) break; }
        }
        if (f.isFile()) cached = BitmapFactory.decodeFile(f.getPath());
        return cached;
    }

    /** Reads the thumbnail out of a package's header and keeps it. False if the file has none. */
    static boolean keep(Context c, String id, Uri source) {
        try (InputStream raw = c.getContentResolver().openInputStream(source)) {
            if (raw == null) return false;
            DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(raw, 1 << 15));
            byte[] head = new byte[IMAGE_AT];
            in.readFully(head);
            String magic = new String(head, 0, 4, "ISO-8859-1");
            if (!magic.equals("CON ") && !magic.equals("LIVE") && !magic.equals("PIRS")) return false;
            int n = ((head[SIZE_AT] & 0xFF) << 24) | ((head[SIZE_AT + 1] & 0xFF) << 16) | ((head[SIZE_AT + 2] & 0xFF) << 8) | (head[SIZE_AT + 3] & 0xFF);
            if (n <= 8 || n > MAX) return false;
            byte[] png = new byte[n];
            in.readFully(png);
            Bitmap b = BitmapFactory.decodeByteArray(png, 0, n);
            if (b == null) return false;
            File out = file(c, id), tmp = new File(out.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(png); }
            if (!tmp.renameTo(out)) { tmp.delete(); return false; }
            cached = b;
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
