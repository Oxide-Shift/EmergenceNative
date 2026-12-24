// ShaderSeed.merge on small made-up files: what the pack brings is added, combinations whose shader code is
// missing are dropped, and a file that is not what the code knows is left byte for byte. No Android, no game data.
// Run by tools/check_shader_seed.py.
package org.emergencenative.host;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;

public final class ShaderSeedTest {
    private static final String TITLE = "4D5307D5";
    private static final byte[] XSH_HEAD = {'X', 'E', 'S', 'H', 0x20, 0x26, 0x10, 0x17};
    private static final byte[] XPSO_HEAD = {'X', 'E', 'P', 'S', 0, 0, 0, 0, 0x20, 0x26, 0x02, 0x28};
    private static int checks;

    public static void main(String[] args) throws IOException {
        File root = Files.createTempDirectory("shaderseed-test").toFile();
        try {
            dropsDead(new File(root, "a"));
            keepsAllWhenNoneDead(new File(root, "b"));
            leavesUnknownAlone(new File(root, "c"));
            leavesTornAlone(new File(root, "d"));
            packShaderRevives(new File(root, "e"));
        } finally {
            wipe(root);
        }
        System.out.println("ShaderSeed: " + checks + " checks passed.");
    }

    /** One live and three dead records (no vertex code, no pixel code, neither): only the live ones stay, in order. */
    private static void dropsDead(File dir) throws IOException {
        byte[] live1 = record(1, 0xA1L, 0xB1L), noPixel = record(2, 0xA1L, 0xDEADL), noVertex = record(3, 0xDEADL, 0xB1L);
        byte[] depthOnly = record(4, 0xA1L, 0), neither = record(5, 0x1111L, 0x2222L), live2 = record(6, 0xA2L, 0xB1L);
        File[] f = setup(dir, shaders(XSH_HEAD, 0xA1L, 0xB1L, 0xA2L), join(XPSO_HEAD, live1, noPixel, noVertex, depthOnly, neither, live2),
                shaders(XSH_HEAD, 0xA1L), join(XPSO_HEAD, live1));
        String said = ShaderSeed.merge(f[0], f[1], TITLE);
        same("dead dropped", Files.readAllBytes(f[3].toPath()), join(XPSO_HEAD, live1, depthOnly, live2));
        check("says how many", said.contains("dead combinations: dropped 3 of 6"), said);
        check("no temporary file left", !new File(f[3].getPath() + ".tmp").exists(), "");
        check("one log line", android.util.Log.LINES.size() == 1 && android.util.Log.LINES.get(0).contains("dropped 3 of 6"), android.util.Log.LINES.toString());
        android.util.Log.LINES.clear();
        // Again: nothing more to drop, and the file is not written.
        long stamp = f[3].lastModified();
        said = ShaderSeed.merge(f[0], f[1], TITLE);
        check("second pass drops none", said.contains("dead combinations: none of 3"), said);
        same("second pass same bytes", Files.readAllBytes(f[3].toPath()), join(XPSO_HEAD, live1, depthOnly, live2));
        check("second pass does not rewrite", f[3].lastModified() == stamp, "");
        android.util.Log.LINES.clear();
    }

    private static void keepsAllWhenNoneDead(File dir) throws IOException {
        byte[] own = join(XPSO_HEAD, record(1, 0xA1L, 0xB1L), record(2, 0xA1L, 0));
        File[] f = setup(dir, shaders(XSH_HEAD, 0xA1L, 0xB1L), own, shaders(XSH_HEAD, 0xA1L), join(XPSO_HEAD, record(1, 0xA1L, 0xB1L)));
        String said = ShaderSeed.merge(f[0], f[1], TITLE);
        same("nothing dead, nothing changed", Files.readAllBytes(f[3].toPath()), own);
        check("says none", said.contains("dead combinations: none of 2"), said);
        android.util.Log.LINES.clear();
    }

    /** Another version in either file: every byte stays, though by this code's reading all records would be dead. */
    private static void leavesUnknownAlone(File dir) throws IOException {
        byte[] otherXpso = XPSO_HEAD.clone();
        otherXpso[11] = 0x29;
        byte[] own = join(otherXpso, record(1, 0x1111L, 0x2222L));
        File[] f = setup(new File(dir, "xpso"), shaders(XSH_HEAD, 0xA1L), own, shaders(XSH_HEAD, 0xA1L), join(otherXpso, record(1, 0x1111L, 0x2222L)));
        String said = ShaderSeed.merge(f[0], f[1], TITLE);
        same("unknown list version left alone", Files.readAllBytes(f[3].toPath()), own);
        check("says left alone (list)", said.contains("list of another version, left alone"), said);

        byte[] otherXsh = XSH_HEAD.clone();
        otherXsh[7] = 0x18;
        own = join(XPSO_HEAD, record(1, 0x1111L, 0x2222L));
        f = setup(new File(dir, "xsh"), shaders(otherXsh, 0xA1L), own, shaders(otherXsh, 0xA1L), join(XPSO_HEAD, record(1, 0x1111L, 0x2222L)));
        said = ShaderSeed.merge(f[0], f[1], TITLE);
        same("unknown shader version left alone", Files.readAllBytes(f[3].toPath()), own);
        check("says left alone (shaders)", said.contains("shaders of another version, left alone"), said);
        android.util.Log.LINES.clear();
    }

    /** A list or a shader file cut off mid-record (a kill): left as it is. */
    private static void leavesTornAlone(File dir) throws IOException {
        byte[] own = join(XPSO_HEAD, record(1, 0x1111L, 0x2222L), new byte[]{1, 2, 3});
        File[] f = setup(new File(dir, "xpso"), shaders(XSH_HEAD, 0xA1L), own, shaders(XSH_HEAD, 0xA1L), join(XPSO_HEAD, record(1, 0x1111L, 0x2222L)));
        String said = ShaderSeed.merge(f[0], f[1], TITLE);
        same("torn list left alone", Files.readAllBytes(f[3].toPath()), own);
        check("says torn list", said.contains("list ends mid-record, left alone"), said);

        own = join(XPSO_HEAD, record(1, 0x1111L, 0x2222L));
        f = setup(new File(dir, "xsh"), join(shaders(XSH_HEAD, 0xA1L), new byte[]{9, 9, 9, 9, 9}), own, shaders(XSH_HEAD, 0xA1L),
                join(XPSO_HEAD, record(1, 0x1111L, 0x2222L)));
        said = ShaderSeed.merge(f[0], f[1], TITLE);
        same("torn shader file: list left alone", Files.readAllBytes(f[3].toPath()), own);
        check("says torn shaders", said.contains("shader file ends mid-record, left alone"), said);
        android.util.Log.LINES.clear();
    }

    /** A record dead on the device alone is live once the pack brings its shader: checked after the pack's are in. */
    private static void packShaderRevives(File dir) throws IOException {
        byte[] waiting = record(1, 0xA1L, 0xB7L), dead = record(2, 0xA1L, 0xDEADL), fromPack = record(3, 0xA1L, 0xB8L);
        File[] f = setup(dir, shaders(XSH_HEAD, 0xA1L), join(XPSO_HEAD, waiting, dead), shaders(XSH_HEAD, 0xB7L, 0xB8L), join(XPSO_HEAD, fromPack));
        String said = ShaderSeed.merge(f[0], f[1], TITLE);
        same("the pack's shader keeps the record", Files.readAllBytes(f[3].toPath()), join(XPSO_HEAD, waiting, fromPack));
        check("says one dropped", said.contains("dead combinations: dropped 1 of 3"), said);
        android.util.Log.LINES.clear();
    }

    // ---- Files ----

    /** Returns {pack folder, cache root, the device's .xsh, the device's .xpso}. */
    private static File[] setup(File dir, byte[] ownXsh, byte[] ownXpso, byte[] packXsh, byte[] packXpso) throws IOException {
        File pack = new File(dir, "pack"), cache = new File(dir, "cache"), to = new File(cache, "shaders/shareable"), from = new File(pack, "shaders");
        if (!to.mkdirs() || !from.mkdirs()) throw new IOException("cannot make " + dir);
        File xsh = new File(to, TITLE + ".xsh"), xpso = new File(to, TITLE + ".fbo.vk.xpso");
        Files.write(xsh.toPath(), ownXsh);
        Files.write(xpso.toPath(), ownXpso);
        Files.write(new File(from, TITLE + ".xsh").toPath(), packXsh);
        Files.write(new File(from, TITLE + ".fbo.vk.xpso").toPath(), packXpso);
        return new File[]{pack, cache, xsh, xpso};
    }

    /** A shader file: per hash, u64 hash, u32 word count (2), two words. */
    private static byte[] shaders(byte[] head, long... hashes) {
        ByteBuffer b = ByteBuffer.allocate(head.length + hashes.length * 20).order(ByteOrder.LITTLE_ENDIAN);
        b.put(head);
        for (long h : hashes) b.putLong(h).putInt(2).putInt(0x11111111).putInt(0x22222222);
        return b.array();
    }

    /** One 68-byte combination: description hash, vertex hash at 8, pixel hash at 24, the rest filled so records differ. */
    private static byte[] record(int n, long vertex, long pixel) {
        ByteBuffer b = ByteBuffer.allocate(68).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(0x7000L + n).putLong(vertex).putLong(0x10L).putLong(pixel).putLong(0x20L);
        while (b.hasRemaining()) b.put((byte) n);
        return b.array();
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    private static void same(String what, byte[] got, byte[] want) {
        check(what, Arrays.equals(got, want), got.length + " bytes, wanted " + want.length);
    }

    private static void check(String what, boolean ok, String detail) {
        if (!ok) throw new AssertionError(what + ": " + detail);
        ++checks;
    }

    private static void wipe(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File x : in) wipe(x);
        f.delete();
    }
}
