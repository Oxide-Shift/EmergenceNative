// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The Android side of the Gears of War: Judgment install: reads the folder the player picked (a
 * document tree from the system's folder picker, or a file: address) and hands it to
 * {@link GowjInstallCore}, which does the work and documents it.
 *
 * source: the folder with the extracted disc and the Title Update 4 package file.
 * root:   the game's folder in the app's storage; game/ and update/ are made in it.
 * The title update is also looked for in root/../import/gowj/ (where the app may have put a
 * file the player picked on its own).
 */
public final class GowjInstall {
    private GowjInstall() {}

    public static void run(Context app, Uri source, File root, InstallSink sink) throws Exception {
        GowjInstallCore.Tree tree;
        if ("file".equals(source.getScheme())) {
            File folder = new File(source.getPath());
            if (!folder.isDirectory())
                throw new InstallProblem("need_folder", "Choose a folder, not a single file: the folder that contains default.xex.");
            tree = new GowjInstallCore.FolderTree(folder);
        } else {
            tree = new DocumentTree(app.getContentResolver(), source);
        }
        File parent = root.getParentFile();
        File imports = parent == null ? null : new File(parent, "import/" + root.getName());
        GowjInstallCore.run(tree, imports != null && imports.isDirectory() ? new GowjInstallCore.FolderTree(imports) : null,
                root, sink);
    }

    /** A folder picked with the system's folder picker. */
    private static final class DocumentTree implements GowjInstallCore.Tree {
        private final ContentResolver resolver;
        private final Uri tree;

        DocumentTree(ContentResolver resolver, Uri tree) {
            this.resolver = resolver;
            this.tree = tree;
        }

        @Override public List<GowjInstallCore.Entry> list() throws IOException {
            List<GowjInstallCore.Entry> out = new ArrayList<>();
            String top;
            try {
                // The picker gives "tree/<id>"; an address of a folder inside a tree reads
                // "tree/<id>/document/<id>". (DocumentsContract.isDocumentUri would tell them apart
                // but needs a Context on Android 13: with null it threw on the Thor, 2026-11-29.)
                List<String> parts = tree.getPathSegments();
                top = parts.size() >= 4 && "document".equals(parts.get(2)) ? DocumentsContract.getDocumentId(tree)
                        : DocumentsContract.getTreeDocumentId(tree);
            } catch (IllegalArgumentException e) {
                throw new IOException("not a folder address: " + tree, e);
            }
            walk(top, "", out, 0);
            return out;
        }

        private void walk(String documentId, String prefix, List<GowjInstallCore.Entry> out, int depth) throws IOException {
            if (depth > 12) return;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId);
            List<String[]> folders = new ArrayList<>();
            try (Cursor c = resolver.query(children, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
                if (c == null) throw new IOException("the folder could not be read");
                while (c.moveToNext()) {
                    String id = c.getString(0), name = c.getString(1);
                    if (id == null || name == null || name.indexOf('/') >= 0) continue;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(3))) folders.add(new String[]{id, name});
                    else out.add(new GowjInstallCore.Entry(prefix + name, c.isNull(2) ? -1 : c.getLong(2), id));
                }
            } catch (SecurityException e) {
                throw new IOException("the folder may no longer be read", e);
            }
            for (String[] f : folders) walk(f[0], prefix + f[1] + "/", out, depth + 1);
        }

        @Override public InputStream open(GowjInstallCore.Entry entry) throws IOException {
            InputStream in;
            try {
                in = resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, (String) entry.handle));
            } catch (SecurityException e) {
                throw new FileNotFoundException(entry.path);
            }
            if (in == null) throw new FileNotFoundException(entry.path);
            return in;
        }
    }
}
