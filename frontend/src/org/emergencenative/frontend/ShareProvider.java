// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The door between the launcher and a game that still lives in its own app. Only an app signed with the same
 * key as the launcher can open it (the signature-level permission in the manifest). Everything goes through
 * content://org.emergencenative.frontend.share/&lt;game id&gt;/...
 *
 * The game hands over (openOutputStream, whole file, close):
 *   achievements/&lt;TITLEID&gt;/catalog.json, &lt;image id&gt;.png, title.png     the catalogue and its pictures
 *   achievements/&lt;TITLEID&gt;.toml                                        the player's unlock times
 *   saves/&lt;TITLEID&gt;/00000001/&lt;save&gt;/&lt;file...&gt;                           every save file, as it is written
 *   saves/&lt;TITLEID&gt;/Headers/00000001/&lt;save&gt;.header
 * and may delete(saves/&lt;TITLEID&gt;/...) when the player deletes a save in the game.
 *
 * The game collects, at its start, what the player brought in from elsewhere:
 *   query(saves-in)                  rows of {path, size}; path is relative, e.g. 4D5308AB/00000001/Save1/data
 *   openInputStream(saves-in/&lt;path&gt;) each file
 *   delete(saves-in)                 "I have them": the inbox is emptied
 *
 * Written files land under a temporary name and take the real one when the stream is closed, so nothing is
 * ever read half-written. A save that arrives sets off a backup a few seconds later ({@link Saves#changed}).
 */
public final class ShareProvider extends ContentProvider {
    private static final Pattern TITLE = Pattern.compile("[0-9A-Fa-f]{8}");
    private static final Pattern PICTURE = Pattern.compile("(catalog\\.json|title\\.png|-?\\d{1,12}\\.png)");
    private static final Pattern PART = Pattern.compile("[^/\\\\:*?\"<>|\\x00-\\x1f]{1,120}");
    private static final long SMALL = 4 << 20, SAVE = 64L << 20;

    @Override public boolean onCreate() { return true; }

    private static Games.Game game(List<String> p) throws FileNotFoundException {
        Games.Game g = p.isEmpty() ? null : Games.byId(p.get(0));
        if (g == null || !g.id.equals(p.get(0))) throw new FileNotFoundException("not a game");
        return g;
    }

    /** The rest of the path, checked piece by piece: no way up, no odd characters, not too deep. */
    private static File under(File root, List<String> p, int from) throws FileNotFoundException {
        if (root == null || p.size() - from < 1 || p.size() - from > 7) throw new FileNotFoundException("unknown place");
        File f = root;
        for (int i = from; i < p.size(); i++) {
            String s = p.get(i);
            if (!PART.matcher(s).matches() || s.equals(".") || s.equals("..") || s.endsWith(".part")) throw new FileNotFoundException("unknown name");
            f = new File(f, s);
        }
        return f;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        List<String> p = uri.getPathSegments();
        final Games.Game g = game(p);
        File ext = Games.base(getContext());
        if (ext == null || p.size() < 3) throw new FileNotFoundException("storage is away");
        String kind = p.get(1);
        if ("saves-in".equals(kind)) {
            if (mode != null && !mode.equals("r")) throw new FileNotFoundException("read only");
            File f = under(Saves.dir(getContext(), g, "inbox"), p, 2);
            if (!f.isFile()) throw new FileNotFoundException("gone");
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (mode == null || !mode.startsWith("w")) throw new FileNotFoundException("write only");
        final File target;
        final long most;
        final boolean save = "saves".equals(kind);
        if (save) {
            if (p.size() < 5 || !TITLE.matcher(p.get(2)).matches() || !(p.get(3).equals("00000001") || p.get(3).equals("Headers")))
                throw new FileNotFoundException("not a save path");
            target = under(new File(Saves.dir(getContext(), g, "current"), p.get(2).toUpperCase(java.util.Locale.ROOT)), p, 3);
            most = SAVE;
        } else if ("achievements".equals(kind)) {
            File dir = new File(ext, "import/" + g.id + "/achievements");
            if (p.size() == 3) {
                String n = p.get(2);
                if (!n.endsWith(".toml") || !TITLE.matcher(n.substring(0, n.length() - 5)).matches()) throw new FileNotFoundException("unknown file");
                target = new File(dir, n.substring(0, n.length() - 5).toUpperCase(java.util.Locale.ROOT) + ".toml");
            } else {
                if (p.size() != 4 || !TITLE.matcher(p.get(2)).matches() || !PICTURE.matcher(p.get(3)).matches()) throw new FileNotFoundException("unknown file");
                target = new File(new File(dir, p.get(2).toUpperCase(java.util.Locale.ROOT)), p.get(3));
            }
            most = SMALL;
        } else throw new FileNotFoundException("not a place games write to");

        File parent = target.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new FileNotFoundException("no room");
        final File part = new File(parent, target.getName() + ".part");
        final android.content.Context app = getContext().getApplicationContext();
        try {
            return ParcelFileDescriptor.open(part, ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE,
                    new Handler(Looper.getMainLooper()), e -> {
                        // Whole and of a sane size: it takes its place. Anything else is thrown away.
                        if (e != null || part.length() > most || (part.length() == 0 && !save) || !part.renameTo(target)) { part.delete(); return; }
                        if (save) Saves.changed(app, g);
                        else if (target.getName().endsWith(".toml")) { UnlockCard.arrived(app, g); Saves.profileChanged(app); }   // shown at once, backed up shortly
                    });
        } catch (java.io.IOException e) { throw new FileNotFoundException(e.getMessage()); }
    }

    /** Only the inbox can be listed: what the player brought in and the game has not collected yet. */
    @Override public Cursor query(Uri u, String[] a, String b, String[] c, String d) {
        MatrixCursor rows = new MatrixCursor(new String[]{"path", "size"});
        try {
            List<String> p = u.getPathSegments();
            Games.Game g = game(p);
            if (p.size() != 2 || !"saves-in".equals(p.get(1))) return rows;
            File inbox = Saves.dir(getContext(), g, "inbox");
            if (inbox != null) walk(inbox, "", rows, 0);
        } catch (FileNotFoundException ignored) { /* empty */ }
        return rows;
    }

    private static void walk(File dir, String prefix, MatrixCursor rows, int depth) {
        File[] kids = dir.listFiles();
        if (kids == null || depth > 7) return;
        for (File k : kids) {
            if (k.isDirectory()) walk(k, prefix + k.getName() + "/", rows, depth + 1);
            else if (rows.getCount() < 4000) rows.addRow(new Object[]{prefix + k.getName(), k.length()});
        }
    }

    @Override public int delete(Uri u, String s, String[] a) {
        try {
            List<String> p = u.getPathSegments();
            Games.Game g = game(p);
            if (p.size() == 2 && "saves-in".equals(p.get(1))) {
                File inbox = Saves.dir(getContext(), g, "inbox");
                if (inbox == null || !inbox.exists()) return 0;
                Saves.wipe(inbox);
                Journal.note("saves collected", g.id + " took what was brought in");
                return 1;
            }
            if (p.size() >= 5 && "saves".equals(p.get(1)) && TITLE.matcher(p.get(2)).matches()) {
                File f = under(new File(Saves.dir(getContext(), g, "current"), p.get(2).toUpperCase(java.util.Locale.ROOT)), p, 3);
                if (!f.exists()) return 0;
                Saves.wipe(f);   // the backup folder keeps its copies: a deleted save can still be brought back
                return 1;
            }
        } catch (FileNotFoundException ignored) { /* nothing to delete */ }
        return 0;
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
