// Emergence Native host: the game's achievement list, read from its executable at Set up.
//
// The launcher shows a game's achievements from <game folder>/achievements/<TITLEID>/: catalog.json
// (an array of {id, label, description, unachieved_description, gamerscore, flags, image_id}), every
// icon as <image_id>.png and the title's icon as title.png. The engine writes the same folder when
// the game first runs (SDK patch 0031); the install worker calls this so the wall is filled before
// the first start. The names, texts and pictures are the publisher's and come from the player's own
// default.xex: nothing of them is shipped.
// A catalogue that is there but was cut short (its game killed while writing it) counts as missing.
//
// Read: the XEX2 header (file format and resource headers, the security info's AES key), the image
// decrypted (AES-128-CBC, zero IV, with the key decrypted by the retail key) and, for basic
// compression, laid out block by block; then the title's XDBF resource (named after the title id):
// the XACH table, the XSTR string table of the chosen language (the database's default language when
// it has none) and the images. LZX ("normal") compression, which Gears of War 1 uses,
// is unpacked by XexLzx.
package org.emergencenative.host;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class AchievementCatalog {
    private static final int OPT_RESOURCE_INFO = 0x000002FF;
    private static final int OPT_FILE_FORMAT_INFO = 0x000003FF;
    // The retail XEX2 key (the same as the SDK's filesystem/xex.cpp).
    private static final byte[] RETAIL_KEY = {
        (byte) 0x20, (byte) 0xB1, (byte) 0x85, (byte) 0xA5, (byte) 0x9D, (byte) 0x28, (byte) 0xFD, (byte) 0xC3,
        (byte) 0x40, (byte) 0x58, (byte) 0x3F, (byte) 0xBB, (byte) 0x08, (byte) 0x96, (byte) 0xBF, (byte) 0x91};
    private static final int LANGUAGE_ENGLISH = 1;

    private AchievementCatalog() {}

    /**
     * Writes the catalogue of the title in xex to outRoot/<TITLEID>/ unless a whole catalog.json is
     * there already. language: the Xbox language id of the texts (1 English). Returns the number of
     * achievements written, 0 when there was nothing to write; throws when the file cannot be read.
     */
    public static int write(File xex, String titleId, File outRoot, int language) throws IOException {
        File folder = new File(outRoot, titleId.toUpperCase(java.util.Locale.ROOT));
        if (whole(new File(folder, "catalog.json"))) {
            return 0;
        }
        byte[] xdbf = readResource(Files.readAllBytes(xex.toPath()), titleId);
        if (xdbf == null) {
            return 0;
        }
        return writeFrom(ByteBuffer.wrap(xdbf).order(ByteOrder.BIG_ENDIAN), folder, language);
    }

    /** A catalogue with at least one entry, written to its end. */
    static boolean whole(File catalog) {
        if (!catalog.isFile() || catalog.length() < 20 || catalog.length() > (4 << 20)) {
            return false;
        }
        try {
            String text = new String(Files.readAllBytes(catalog.toPath()), StandardCharsets.UTF_8).trim();
            return text.startsWith("[") && text.endsWith("]") && text.contains("\"id\":");
        } catch (IOException e) {
            return false;
        }
    }

    // ---- XEX ----

    /** One named resource of an XEX2 file (the achievements are the one named after the title id); null when it has none. */
    static byte[] readResource(byte[] file, String titleId) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.BIG_ENDIAN);
        if (file.length < 24 || b.getInt(0) != 0x58455832) {  // "XEX2"
            throw new IOException("not an XEX2 file");
        }
        int headerSize = b.getInt(8);
        int securityOffset = b.getInt(16);
        int optCount = b.getInt(20);
        int format = -1;
        int resources = -1;
        for (int i = 0; i < optCount; ++i) {
            int key = b.getInt(24 + i * 8);
            int value = b.getInt(28 + i * 8);
            if (key == OPT_FILE_FORMAT_INFO) {
                format = value;
            } else if (key == OPT_RESOURCE_INFO) {
                resources = value;
            }
        }
        if (format < 0 || resources < 0 || headerSize > file.length) {
            return null;
        }
        int imageSize = b.getInt(securityOffset + 0x004);
        int loadAddress = b.getInt(securityOffset + 0x110);
        byte[] fileKey = new byte[16];
        System.arraycopy(file, securityOffset + 0x150, fileKey, 0, 16);

        // The resource: name (8 bytes), virtual address, size.
        int resourceBytes = b.getInt(resources);
        int address = 0;
        int size = 0;
        boolean found = false;
        for (int pos = resources + 4; pos + 16 <= resources + resourceBytes; pos += 16) {
            String name = new String(file, pos, 8, StandardCharsets.US_ASCII).replace("\0", "").trim();
            if (name.equalsIgnoreCase(titleId)) {
                address = b.getInt(pos + 8);
                size = b.getInt(pos + 12);
                found = true;
            }
        }
        if (!found || size <= 0) {
            return null;
        }
        long start = (address & 0xFFFFFFFFL) - (loadAddress & 0xFFFFFFFFL);
        if (start < 0 || start + size > (imageSize & 0xFFFFFFFFL)) {
            throw new IOException("the achievement resource is outside the image");
        }

        int infoSize = b.getInt(format);
        int encryption = b.getShort(format + 4) & 0xFFFF;
        int compression = b.getShort(format + 6) & 0xFFFF;
        if (encryption > 1 || compression > 2) {
            return null;  // an unknown kind: the engine writes the list at the first start
        }
        Cipher cipher = null;
        if (encryption == 1) {
            try {
                Cipher ecb = Cipher.getInstance("AES/ECB/NoPadding");
                ecb.init(Cipher.DECRYPT_MODE, new SecretKeySpec(RETAIL_KEY, "AES"));
                byte[] session = ecb.doFinal(fileKey);
                cipher = Cipher.getInstance("AES/CBC/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(session, "AES"), new IvParameterSpec(new byte[16]));
            } catch (java.security.GeneralSecurityException e) {
                throw new IOException("AES is not available: " + e);
            }
        }
        // Only the image up to the end of the resource is laid out.
        long need = start + size;
        byte[] image = new byte[(int) need];
        int in = headerSize;
        long out = 0;
        if (compression == 0) {
            int length = (int) Math.min(file.length - headerSize, need) & ~15;
            run(cipher, file, in, length, image, 0);
        } else if (compression == 2) {
            // "Normal" (LZX, Gears of War 1): the whole stream decrypted, then a chain of blocks, each starting
            // with the next block's size and hash, its data in chunks with a 16-bit size, a zero size ending it.
            int window = b.getInt(format + 8);
            int blockSize = b.getInt(format + 12);
            byte[] data = new byte[(file.length - headerSize) & ~15];
            run(cipher, file, headerSize, data.length, data, 0);
            java.io.ByteArrayOutputStream packed = new java.io.ByteArrayOutputStream(data.length);
            int p = 0;
            for (int guard = 0; blockSize != 0 && guard < 100000; guard++) {
                if (blockSize < 24 || p + (long) blockSize > data.length) throw new IOException("a compressed block is outside the file");
                int next = ByteBuffer.wrap(data, p, 4).order(ByteOrder.BIG_ENDIAN).getInt();
                int q = p + 24, blockEnd = p + blockSize;
                while (q + 2 <= blockEnd) {
                    int chunk = (data[q] & 0xFF) << 8 | (data[q + 1] & 0xFF);
                    q += 2;
                    if (chunk == 0) break;
                    if (q + chunk > blockEnd) throw new IOException("a compressed chunk is outside its block");
                    packed.write(data, q, chunk);
                    q += chunk;
                }
                p = blockEnd;
                blockSize = next;
            }
            image = XexLzx.decompress(packed.toByteArray(), (int) need, imageSize & 0xFFFFFFFFL, window);
        } else {
            int blocks = (infoSize - 8) / 8;
            for (int n = 0; n < blocks && out < need; ++n) {
                int dataSize = b.getInt(format + 8 + n * 8);
                int zeroSize = b.getInt(format + 12 + n * 8);
                if (in + (long) dataSize > file.length) {
                    throw new IOException("a compression block is outside the file");
                }
                // Decrypt the whole block (CBC runs on across blocks), keep what fits.
                byte[] plain = new byte[dataSize];
                run(cipher, file, in, dataSize, plain, 0);
                int keep = (int) Math.min(dataSize, need - out);
                System.arraycopy(plain, 0, image, (int) out, Math.max(0, keep));
                in += dataSize;
                out += (long) dataSize + zeroSize;
            }
        }
        if (image.length < 2 || image[0] != 'M' || image[1] != 'Z') {
            throw new IOException("the image did not decrypt (not a retail XEX?)");
        }
        byte[] xdbf = new byte[size];
        System.arraycopy(image, (int) start, xdbf, 0, size);
        return xdbf;
    }

    private static void run(Cipher cipher, byte[] in, int offset, int length, byte[] out, int at) throws IOException {
        if (cipher == null) {
            System.arraycopy(in, offset, out, at, length);
            return;
        }
        int whole = length & ~15;
        if (whole > 0) {
            byte[] plain = cipher.update(in, offset, whole);
            if (plain != null) {
                System.arraycopy(plain, 0, out, at, plain.length);
            }
        }
    }

    // ---- XDBF ----

    private static final class Db {
        final ByteBuffer b;
        final int entries;
        final int used;
        final int content;

        Db(ByteBuffer b) throws IOException {
            this.b = b;
            if (b.capacity() < 24 || b.getInt(0) != 0x58444246) {  // "XDBF"
                throw new IOException("the achievement resource is not an XDBF database");
            }
            int capacity = b.getInt(8);
            used = b.getInt(12);
            int free = b.getInt(16);
            entries = 24;
            content = 24 + capacity * 18 + free * 8;
            if (used > capacity || content > b.capacity()) {
                throw new IOException("the XDBF tables are out of range");
            }
        }

        /** {offset, size} of an entry in the buffer, or null. */
        int[] find(int section, long id) {
            for (int i = 0; i < used; ++i) {
                int row = entries + i * 18;
                if ((b.getShort(row) & 0xFFFF) == section && b.getLong(row + 2) == id) {
                    int offset = content + b.getInt(row + 10);
                    int size = b.getInt(row + 14);
                    if (offset < content || (long) offset + size > b.capacity()) {
                        return null;
                    }
                    return new int[] {offset, size};
                }
            }
            return null;
        }

        String string(int language, int id) {
            int[] table = find(3, language);
            if (table == null || b.getInt(table[0]) != 0x58535452) {  // "XSTR"
                return null;
            }
            int count = b.getShort(table[0] + 12) & 0xFFFF;
            int pos = table[0] + 14;
            int end = table[0] + table[1];
            for (int i = 0; i < count && pos + 4 <= end; ++i) {
                int sid = b.getShort(pos) & 0xFFFF;
                int length = b.getShort(pos + 2) & 0xFFFF;
                pos += 4;
                if (pos + length > end) {
                    return null;
                }
                if (sid == id) {
                    return new String(b.array(), pos, length, StandardCharsets.UTF_8);
                }
                pos += length;
            }
            return null;
        }

        int defaultLanguage() {
            int[] xstc = find(1, 0x58535443L);
            if (xstc == null || xstc[1] < 16 || b.getInt(xstc[0]) != 0x58535443) {
                return LANGUAGE_ENGLISH;
            }
            return b.getInt(xstc[0] + 12);
        }
    }

    private static int writeFrom(ByteBuffer buffer, File folder, int language) throws IOException {
        Db db = new Db(buffer);
        ByteBuffer b = db.b;
        int[] xach = db.find(1, 0x58414348L);
        if (xach == null || b.getInt(xach[0]) != 0x58414348) {
            return 0;
        }
        // The language the title has texts in (its title string, id 0x8000), as the engine picks it.
        if (db.string(language, 0x8000) == null || db.string(language, 0x8000).isEmpty()) {
            language = db.defaultLanguage();
        }
        int count = b.getShort(xach[0] + 12) & 0xFFFF;
        StringBuilder json = new StringBuilder("[\n");
        LinkedHashSet<Integer> images = new LinkedHashSet<Integer>();
        ArrayList<String> rows = new ArrayList<String>();
        for (int i = 0; i < count; ++i) {
            int row = xach[0] + 14 + i * 0x24;
            if (row + 0x24 > xach[0] + xach[1]) {
                break;
            }
            int id = b.getShort(row) & 0xFFFF;
            int label = b.getShort(row + 2) & 0xFFFF;
            int description = b.getShort(row + 4) & 0xFFFF;
            int unachieved = b.getShort(row + 6) & 0xFFFF;
            long image = b.getInt(row + 8) & 0xFFFFFFFFL;
            int gamerscore = b.getShort(row + 12) & 0xFFFF;
            long flags = b.getInt(row + 16) & 0xFFFFFFFFL;
            rows.add("  {\"id\": " + id + ", \"label\": " + quote(db.string(language, label))
                + ", \"description\": " + quote(db.string(language, description))
                + ", \"unachieved_description\": " + quote(db.string(language, unachieved))
                + ", \"gamerscore\": " + gamerscore + ", \"flags\": " + flags + ", \"image_id\": " + image + "}");
            images.add((int) image);
        }
        if (rows.isEmpty()) {
            return 0;
        }
        for (int i = 0; i < rows.size(); ++i) {
            json.append(rows.get(i)).append(i + 1 < rows.size() ? ",\n" : "\n");
        }
        json.append("]\n");
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("cannot make " + folder);
        }
        for (int image : images) {
            writeEntry(db, image & 0xFFFFFFFFL, new File(folder, (image & 0xFFFFFFFFL) + ".png"));
        }
        writeEntry(db, 0x8000, new File(folder, "title.png"));
        // The list last: a reader that finds it can rely on the pictures being there.
        File temp = new File(folder, "catalog.json.part");
        Files.write(temp.toPath(), json.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(temp.toPath(), new File(folder, "catalog.json").toPath(), StandardCopyOption.REPLACE_EXISTING);
        return rows.size();
    }

    private static void writeEntry(Db db, long id, File to) throws IOException {
        int[] entry = db.find(2, id);
        if (entry == null || entry[1] <= 0) {
            return;
        }
        try (RandomAccessFile f = new RandomAccessFile(to, "rw")) {
            f.setLength(0);
            f.write(db.b.array(), entry[0], entry[1]);
        }
    }

    // A JSON string as the engine writes it (quotes, backslashes and control characters escaped).
    private static String quote(String s) {
        if (s == null) {
            s = "";
        }
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < s.length(); ++i) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c < 0x20) {
                out.append(String.format("\\u%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append('"').toString();
    }
}
