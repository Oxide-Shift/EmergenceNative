// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * Whether the device can reach the internet, and a watch that picks downloads back up the moment it can again
 * (owner, 2026-12-06: error handling for a first start with no connection, or one that drops part-way through).
 * Game code is only fetched once per version, so the rest of the app works offline; what needs a connection says so.
 */
final class Net {
    private Net() {}

    private static ConnectivityManager.NetworkCallback watching;

    /** A network that offers the internet. (Android's own "validated" check can lag behind; this is the honest part.) */
    static boolean online(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (cm == null) return true;   // cannot tell: let the download itself find out
        Network n = cm.getActiveNetwork();
        NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    /**
     * While the launcher is alive: back online, look at the list again and fetch whatever is still missing (a first
     * start made offline, or a download the drop cut off). Going offline only redraws, so cards say so at once.
     */
    static void watch(final MainActivity a) {
        ConnectivityManager cm = a.getSystemService(ConnectivityManager.class);
        if (cm == null || watching != null) return;
        watching = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) {
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.games.demo != null) return;
                    a.refreshSoon();
                    Packs.check(a, true, () -> { if (!a.isFinishing()) { a.updateBadgeNow(); AutoPacks.kick(a); } });
                });
            }
            @Override public void onLost(Network n) { a.runOnUiThread(() -> { if (!a.isFinishing()) a.refreshSoon(); }); }
        };
        try { cm.registerDefaultNetworkCallback(watching); } catch (RuntimeException e) { watching = null; }
    }

    static void unwatch(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (cm != null && watching != null) try { cm.unregisterNetworkCallback(watching); } catch (RuntimeException ignored) {}
        watching = null;
    }

    /** Android's own internet panel (Wi-Fi and mobile data), or its Wi-Fi settings on devices without the panel. */
    static void openSettings(Context c) {
        try { c.startActivity(new android.content.Intent(android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY)); }
        catch (RuntimeException e) {
            try { c.startActivity(new android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); } catch (RuntimeException ignored) {}
        }
    }
}
