// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * The launcher updating itself from the public release. The new APK is downloaded to the cache, its SHA-256
 * is compared with the signed list, and it is only handed to Android if it is this same app signed with this
 * same key. Android then asks the player once ("Update this app?") and restarts the app: that part belongs to
 * the system and cannot be skipped. Game packs never go through here.
 */
public final class SelfUpdate extends BroadcastReceiver {
    static boolean newer(Context c, Packs.Index ix) {
        try { return ix != null && ix.launcherUrl != null && !ix.launcherUrl.isEmpty() && ix.launcherCode > c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode(); }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    /**
     * One file per version: a download left from an earlier update (same size, other contents) was taken for a
     * finished one and failed its check (2026-12-08, emulator).
     */
    static File file(Context c, int code) { return new File(c.getCacheDir(), "emergence-update-" + code + ".apk"); }

    /** Earlier versions' downloads go; this one stays. */
    private static void tidy(Context c, int keep) {
        File[] all = c.getCacheDir().listFiles((d, n) -> n.startsWith("emergence-update") && n.endsWith(".apk") && !n.equals("emergence-update-" + keep + ".apk"));
        if (all != null) for (File f : all) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    /**
     * Off the main thread: the new launcher downloaded (resuming a part already there) and checked against the list
     * and this app's own signature. Returns null when it is ready to install, or what went wrong.
     */
    static String fetch(Context c, Packs.Index ix, Packs.Bytes progress) {
        File apk = file(c, ix.launcherCode);
        tidy(c, ix.launcherCode);
        try {
            Packs.download(ix.launcherUrl, apk, ix.launcherSize, progress);
            if (!Packs.hash(apk).equalsIgnoreCase(ix.launcherSha)) { apk.delete(); return T.t("The download was damaged. Try again."); }
            PackageManager pm = c.getPackageManager();
            PackageInfo next = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo mine = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            if (next == null || !c.getPackageName().equals(next.packageName) || next.signingInfo == null || mine.signingInfo == null
                    || !same(next.signingInfo.getApkContentsSigners(), mine.signingInfo.getApkContentsSigners())) {
                apk.delete();
                return T.t("That file is not Emergence Native from the same maker. Nothing was installed.");
            }
            return null;
        } catch (IOException | PackageManager.NameNotFoundException | RuntimeException e) {
            return e.getMessage() == null ? T.t("The update could not be downloaded.") : e.getMessage();
        }
    }

    /**
     * True when Android will let this app replace itself without asking: Android 12 or later, the copy on the device was
     * installed by this app (its own earlier update), and the player has allowed it to install apps. The first update
     * after a manual install always asks once; after that they go through on their own.
     */
    static boolean silent(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 31) return false;
        try {
            String by = c.getPackageManager().getInstallSourceInfo(c.getPackageName()).getInstallingPackageName();
            return c.getPackageName().equals(by) && c.getPackageManager().canRequestPackageInstalls();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) { return false; }
    }

    /** Off the main thread. Returns null when Android has taken over, or what went wrong. */
    static String run(Context c, Packs.Index ix, Packs.Bytes progress) {
        String err = fetch(c, ix, progress);
        return err != null ? err : install(c, ix.launcherVersion, ix.launcherCode);
    }

    /** Hands the checked download to Android. Returns null when Android has taken over, or what went wrong. */
    static String install(Context c, String version, int code) {
        File apk = file(c, code);
        try {
            PackageManager pm = c.getPackageManager();
            PackageInstaller pi = pm.getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            if (android.os.Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                    byte[] buf = new byte[256 << 10];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    s.fsync(out);
                }
                Intent back = new Intent(c, SelfUpdate.class);
                s.commit(PendingIntent.getBroadcast(c, id, back, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE).getIntentSender());
            }
            Journal.note("launcher update", "handed to Android: " + version + (silent(c) ? " (no question)" : ""));
            return null;
        } catch (IOException | RuntimeException e) {
            return e.getMessage() == null ? T.t("The update could not be started.") : e.getMessage();
        }
    }

    private static boolean same(Signature[] a, Signature[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) if (!Arrays.equals(a[i].toByteArray(), b[i].toByteArray())) return false;
        return true;
    }

    /** Android's answer: usually "the player has to confirm", which opens the system's own question. */
    @Override public void onReceive(Context c, Intent in) {
        int status = in.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = in.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask != null) try { c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException ignored) {}
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            Journal.note("launcher update", "not installed: " + in.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    }
}
