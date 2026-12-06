// Emergence Native host: the shader list a game pack brings, added to the device's own.
//
// The engine keeps what it has compiled in <cache>/shaders/shareable/ (<title>.xsh, the game's
// shader code; <title>.fbo.vk.xpso, one record per shader combination) and compiles all of it at
// the next start, before the game runs. A game pack may carry a list recorded on other devices
// (files shaders/<title>.xsh and shaders/<title>.fbo.vk.xpso in the pack folder): before the game
// starts, the records the device does not have yet are appended to its files, so play does not
// stop to compile them. Nothing is removed and the device's own records stay first.
//
// File layout (rexglue SDK, vulkan/pipeline_cache.cpp):
//   .xsh   8 bytes header, then per shader: u64 hash, u32 (low 31 bits = length in 32-bit words),
//          the words; little-endian. Shaders are identified by the hash.
//   .xpso  12 bytes header, then 68-byte records compared byte for byte.
// Files whose headers differ come from another engine version or render path: left alone.
package org.emergencenative.host;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;

final class ShaderSeed {
    private static final String TAG = "EmergenceHost";
    private static final int XSH_HEADER = 8;
    private static final int XPSO_HEADER = 12;
    private static final int XPSO_RECORD = 68;

    private ShaderSeed() {}

    /** Adds the pack's shader list for titleId to the cache folder; returns what it added. */
    static String merge(File gamePack, File cacheRoot, String titleId) {
        if (titleId == null || titleId.isEmpty()) {
            return "no title";
        }
        File from = new File(gamePack, "shaders");
        if (!from.isDirectory()) {
            return "no list in the pack";
        }
        File to = new File(cacheRoot, "shaders/shareable");
        StringBuilder done = new StringBuilder();
        try {
            if (!to.isDirectory() && !to.mkdirs()) {
                return "cannot make " + to;
            }
            done.append(mergeShaders(new File(from, titleId + ".xsh"), new File(to, titleId + ".xsh")));
            done.append(", ");
            String xpso = titleId + ".fbo.vk.xpso";
            done.append(mergePipelines(new File(from, xpso), new File(to, xpso)));
            done.append(", ");
            done.append(copyEarlyList(new File(from, titleId + ".early.list"), new File(to, titleId + ".early.list")));
        } catch (IOException | RuntimeException e) {
            android.util.Log.w(TAG, "Shader list not merged: " + e);
            return "failed: " + e;
        }
        android.util.Log.i(TAG, "Shader list from the pack: " + done);
        return done.toString();
    }

    private static String mergeShaders(File seed, File own) throws IOException {
        if (!seed.isFile()) {
            return "no shaders";
        }
        byte[] add = Files.readAllBytes(seed.toPath());
        if (add.length < XSH_HEADER) {
            return "shaders: empty list";
        }
        if (!own.isFile() || own.length() < XSH_HEADER) {
            Files.write(own.toPath(), add);
            return "shaders: all " + countShaders(add);
        }
        byte[] have = Files.readAllBytes(own.toPath());
        if (!Arrays.equals(Arrays.copyOf(have, XSH_HEADER), Arrays.copyOf(add, XSH_HEADER))) {
            return "shaders: other version, left alone";
        }
        HashSet<Long> known = new HashSet<Long>();
        int end = walkShaders(have, known, null);
        int before = known.size();
        ByteBuffer extra = ByteBuffer.allocate(add.length);
        walkShaders(add, known, extra);
        if (extra.position() == 0) {
            return "shaders: none new";
        }
        appendAt(own, end, extra);
        return "shaders: " + (known.size() - before) + " new";
    }

    // Walks the records after the header: adds each hash to known; with out, copies the records
    // whose hash was not known. Returns where the last complete record ends.
    private static int walkShaders(byte[] data, HashSet<Long> known, ByteBuffer out) {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int pos = XSH_HEADER;
        while (pos + 12 <= data.length) {
            long hash = b.getLong(pos);
            long words = b.getInt(pos + 8) & 0x7FFFFFFFL;
            long size = 12 + words * 4;
            if (pos + size > data.length) {
                break;  // cut off by a kill; the engine drops it too
            }
            if (known.add(hash) && out != null) {
                out.put(data, pos, (int) size);
            }
            pos += (int) size;
        }
        return pos;
    }

    private static int countShaders(byte[] data) {
        HashSet<Long> seen = new HashSet<Long>();
        walkShaders(data, seen, null);
        return seen.size();
    }

    private static String mergePipelines(File seed, File own) throws IOException {
        if (!seed.isFile()) {
            return "no combinations";
        }
        byte[] add = Files.readAllBytes(seed.toPath());
        if (add.length < XPSO_HEADER) {
            return "combinations: empty list";
        }
        if (!own.isFile() || own.length() < XPSO_HEADER) {
            Files.write(own.toPath(), add);
            return "combinations: all " + (add.length - XPSO_HEADER) / XPSO_RECORD;
        }
        byte[] have = Files.readAllBytes(own.toPath());
        if (!Arrays.equals(Arrays.copyOf(have, XPSO_HEADER), Arrays.copyOf(add, XPSO_HEADER))) {
            return "combinations: other version, left alone";
        }
        HashSet<String> known = new HashSet<String>();
        int end = XPSO_HEADER;
        for (; end + XPSO_RECORD <= have.length; end += XPSO_RECORD) {
            known.add(key(have, end));
        }
        ByteBuffer extra = ByteBuffer.allocate(add.length);
        int count = 0;
        for (int pos = XPSO_HEADER; pos + XPSO_RECORD <= add.length; pos += XPSO_RECORD) {
            if (known.add(key(add, pos))) {
                extra.put(add, pos, XPSO_RECORD);
                ++count;
            }
        }
        if (count == 0) {
            return "combinations: none new";
        }
        appendAt(own, end, extra);
        return "combinations: " + count + " new";
    }

    // The whole-game shader list the engine compiles once at start-up (SDK 0081 "bake"; <title>.early.list, Gears 3's
    // format: u32 kind records, no header). Not merged: the pack's list is the whole truth, copied over the device's
    // when the device has none or its size differs, through a temporary name so a kill never leaves half a list.
    // <title>.early.list.baked beside it (the size that was baked) is the engine's and is left alone.
    private static String copyEarlyList(File seed, File own) throws IOException {
        if (!seed.isFile()) {
            return "no early list";
        }
        if (own.isFile() && own.length() == seed.length()) {
            return "early list: same";
        }
        File tmp = new File(own.getParentFile(), own.getName() + ".tmp");
        Files.copy(seed.toPath(), tmp.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        if (!tmp.renameTo(own)) {
            tmp.delete();
            throw new IOException("cannot replace " + own);
        }
        return "early list: " + seed.length() + " bytes";
    }

    private static String key(byte[] data, int pos) {
        return new String(data, pos, XPSO_RECORD, java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    // Writes the new records after the last complete record of the device's file (a record cut
    // off by a kill is overwritten).
    private static void appendAt(File own, int end, ByteBuffer extra) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(own, "rw")) {
            f.setLength(end);
            f.seek(end);
            f.write(extra.array(), 0, extra.position());
        }
    }
}
