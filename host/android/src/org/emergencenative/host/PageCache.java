// Emergence Native - the game host. GPL-3.0-only.

package org.emergencenative.host;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Keeps an install's file copy from filling the device's memory with cached file data.
 *
 * Copying a game (about 8 GB) streams every byte through Android's page cache: the copy's written data piles up
 * waiting to reach storage, and what was read stays cached behind it. On 2026-12-06 that, with a screen recorder
 * and other apps open, sent the Thor's low-memory killer through every app on the device, the launcher (and with
 * it the install) included, while 6 GB still counted as available. So the copy hands its data to storage every
 * {@link #STEP} and tells the kernel it will not read those pages again.
 *
 * Every call is best effort: without android.system.Os (a desktop test run) or on a file system that refuses,
 * nothing happens and the copy carries on as before.
 */
public final class PageCache {
    private PageCache() {}

    /** How much is copied between hand-overs to storage. */
    public static final long STEP = 32L << 20;

    /** Written data to storage now, then out of memory. */
    public static void written(FileOutputStream o) {
        try { written(o.getFD()); } catch (Throwable ignored) {}
    }

    public static void written(FileDescriptor fd) {
        try { android.system.Os.fdatasync(fd); } catch (Throwable ignored) {}
        drop(fd, 0, 0);
    }

    /** A stretch that was read and will not be read again: out of memory. */
    public static void read(FileDescriptor fd, long offset, long length) {
        drop(fd, offset, length);
    }

    // posix_fadvise is not in the public SDK (Os has it, hidden), so it is looked up once. If this Android refuses
    // it, the hand-over to storage above still keeps written data from piling up; only the dropping is skipped.
    private static volatile java.lang.reflect.Method fadvise;
    private static volatile boolean looked;
    private static final int DONTNEED = 4;   // POSIX_FADV_DONTNEED on Linux

    private static void drop(FileDescriptor fd, long offset, long length) {
        if (!looked) {
            synchronized (PageCache.class) {
                if (!looked) {
                    try { fadvise = Class.forName("android.system.Os").getMethod("posix_fadvise", FileDescriptor.class, long.class, long.class, int.class); }
                    catch (Throwable e) { fadvise = null; }
                    looked = true;
                    try { android.util.Log.i("EmergenceNative", "install page cache: " + (fadvise != null ? "dropping copied data" : "fadvise not available, storage hand-over only")); }
                    catch (Throwable ignored) {}
                }
            }
        }
        java.lang.reflect.Method m = fadvise;
        if (m == null) return;
        try { m.invoke(null, fd, offset, length, DONTNEED); } catch (Throwable ignored) {}
    }

    /** A source file that was read to the end (a plain file stream): out of memory. Other streams are left alone. */
    public static void readAll(InputStream in) {
        if (!(in instanceof FileInputStream)) return;
        try { read(((FileInputStream) in).getFD(), 0, 0); } catch (Throwable ignored) {}
    }
}
