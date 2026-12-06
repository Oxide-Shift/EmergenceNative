// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.view.View;

import java.text.DateFormat;
import java.util.Date;

/**
 * The handheld's own state in one quiet line: the time, mobile signal (only on devices that have a radio and a
 * SIM), Wi-Fi, Bluetooth, and the battery with its percentage. Drawn by hand so it matches the iron and so it
 * can sit dimmed on the lower screen beside a running game.
 *
 * It listens instead of polling: battery, network and Bluetooth changes arrive as events and the clock moves on
 * the system's once-a-minute beat. It redraws only when something you could see changed; the one motion is the
 * light running through the battery while it charges, and that holds still beside a game or when left alone.
 */
final class StatusStrip extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private boolean dim;
    private final DateFormat clock;
    private int battery = -1, wifi = -1, cell = -1;
    private boolean charging, bluetooth, hasCell;

    StatusStrip(Context c, boolean dim) {
        super(c);
        this.dim = dim;
        clock = android.text.format.DateFormat.getTimeFormat(c);
        text.setTypeface(Ui.MEDIUM); text.setTextSize(Ui.dpf(13.5f)); text.setLetterSpacing(0.04f);
        // Whatever ends up behind the line (artwork, a lit panel), a soft dark edge keeps every mark readable.
        text.setShadowLayer(Ui.dpf(3), 0, Ui.dpf(1), 0xE0000000);
        p.setShadowLayer(Ui.dpf(3), 0, Ui.dpf(1), 0xE0000000);
        p.setStrokeCap(Paint.Cap.BUTT); p.setStrokeJoin(Paint.Join.MITER);
        hasCell = c.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private boolean compact, plate;

    /** A page has scrolled under the line: carry the dark plate (the compact line always has it). */
    void plate(boolean on) { if (plate != on) { plate = on; invalidate(); } }

    /** Time and battery only, in a narrower box: for headers that need the rest of the corner. */
    void compact(boolean on) { if (compact != on) { compact = on; requestLayout(); invalidate(); } }

    /** The dimmed palette for sitting beside a game, or the lit one. */
    void dim(boolean on) { if (dim != on) { dim = on; invalidate(); } }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(Ui.dp(compact ? 150 : 260), Ui.dp(26)); }

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent in) {
            int was = battery, bars = cell; boolean plugged = charging, bt = bluetooth;
            String a = in.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(a)) battery(in);
            else if (android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED.equals(a))
                bluetooth = in.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, 0) == android.bluetooth.BluetoothAdapter.STATE_ON;
            else if (hasCell) cell();   // the minute beat: the one thing that has no event of its own
            // The battery reports many times a minute; only a change you could see is worth a redraw.
            if (was != battery || bars != cell || plugged != charging || bt != bluetooth
                    || !shownTime.equals(clock.format(new Date()))) invalidate();
        }
    };
    private final ConnectivityManager.NetworkCallback net = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) { post(() -> { int was = wifi; wifi(caps); if (was != wifi) invalidate(); }); }
        @Override public void onLost(Network n) { post(() -> { wifi = -1; invalidate(); }); }
    };
    private boolean listening;
    private String shownTime = "";

    /**
     * It only listens while it can actually be seen. Hidden (the launcher's own strip while a game is up, a
     * screen that is off) it holds nothing: no receiver, no network callback, no timer.
     */
    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        listen(visible);
    }

    private void listen(boolean on) {
        if (listening == on) return;
        listening = on;
        Context c = getContext();
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (on) {
            // The system's own once-a-minute beat moves the clock: no timer of ours, and it lands on the minute.
            IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            f.addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED);
            f.addAction(Intent.ACTION_TIME_TICK);
            f.addAction(Intent.ACTION_TIME_CHANGED);
            f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            Intent sticky = c.registerReceiver(events, f);
            if (sticky != null) battery(sticky);
            try { if (cm != null) cm.registerDefaultNetworkCallback(net); } catch (RuntimeException ignored) {}
            read();
            invalidate();
        } else {
            try { c.unregisterReceiver(events); } catch (RuntimeException ignored) {}
            try { if (cm != null) cm.unregisterNetworkCallback(net); } catch (RuntimeException ignored) {}
        }
    }

    @Override protected void onDetachedFromWindow() { listen(false); super.onDetachedFromWindow(); }

    private void battery(Intent in) {
        int level = in.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = in.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        battery = level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
        int st = in.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
    }

    /** Wi-Fi bars 0..3 from the signal, or -1 when the device is not on Wi-Fi. */
    private void wifi(NetworkCapabilities caps) {
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) { wifi = -1; return; }
        int dbm = caps.getSignalStrength();
        if (dbm == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) {
            try {
                android.net.wifi.WifiManager wm = getContext().getSystemService(android.net.wifi.WifiManager.class);
                dbm = wm == null ? -60 : wm.getConnectionInfo().getRssi();
            } catch (RuntimeException e) { dbm = -60; }
        }
        wifi = dbm >= -58 ? 3 : dbm >= -70 ? 2 : dbm >= -80 ? 1 : 0;
    }

    private void read() {
        Context c = getContext();
        try {
            android.bluetooth.BluetoothManager bm = c.getSystemService(android.bluetooth.BluetoothManager.class);
            bluetooth = bm != null && bm.getAdapter() != null && bm.getAdapter().isEnabled();
        } catch (RuntimeException e) { bluetooth = false; }
        cell();
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        try { if (cm != null) wifi(cm.getNetworkCapabilities(cm.getActiveNetwork())); } catch (RuntimeException ignored) {}
    }

    private void cell() {
        cell = -1;
        if (hasCell) try {
            android.telephony.TelephonyManager tm = getContext().getSystemService(android.telephony.TelephonyManager.class);
            if (tm != null && tm.getSimState() == android.telephony.TelephonyManager.SIM_STATE_READY && tm.getSignalStrength() != null)
                cell = tm.getSignalStrength().getLevel();
        } catch (RuntimeException ignored) {}
    }

    @Override protected void onDraw(Canvas c) {
        int ink = dim ? 0xFF6E6258 : Ui.SECOND, faint = dim ? 0xFF332C28 : 0xFF4E443F;
        float h = getHeight(), cy = h / 2f, x = getWidth();
        float u = Ui.dpf(1);
        if (compact || plate) {
            p.setStyle(Paint.Style.FILL); p.setColor(0xFF100C0C); p.setShadowLayer(Ui.dpf(6), 0, Ui.dpf(2), 0xC0000000);
            c.drawRoundRect(0, 0, x, h, h / 2f, h / 2f, p);
            p.setShadowLayer(Ui.dpf(3), 0, Ui.dpf(1), 0xE0000000);
        }

        // Battery, right-most: percentage, then a cut slab that empties.
        int level = Math.max(0, battery);
        int bcol = battery >= 0 && battery <= 15 && !charging ? Ui.ERR : battery >= 0 && battery <= 30 && !charging ? Ui.WARN : ink;
        float bw = 26 * u, bh = 12 * u, bl = x - bw - 3 * u, bt = cy - bh / 2;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.4f * u); p.setColor(battery < 0 ? faint : ink);
        path.rewind();
        path.moveTo(bl, bt); path.lineTo(bl + bw - 3 * u, bt); path.lineTo(bl + bw, bt + 3 * u); path.lineTo(bl + bw, bt + bh); path.lineTo(bl, bt + bh); path.close();
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(bl + bw + 1.2f * u, cy - 2.5f * u, bl + bw + 3 * u, cy + 2.5f * u, p);
        if (battery >= 0) {
            p.setColor(charging ? (dim ? 0xFF4F6B55 : Ui.OK) : bcol);
            float inner = (bw - 5 * u) * level / 100f;
            float il = bl + 2.5f * u, it = bt + 2.5f * u, ir = bl + bw - 2.5f * u, ib = bt + bh - 2.5f * u;
            c.drawRect(il, it, il + Math.max(1.5f * u, inner), ib, p);
            if (charging) {
                // Charging: a band of light runs through the cell, left to right, about once a second and a half,
                // and a bolt sits on it. Beside a running game (dim), or when nobody has touched the launcher for a
                // while, it holds still: the bolt alone says it, with nothing redrawing.
                boolean moving = !dim && !Ui.still() && Ui.ambient() > 0 && battery < 100;
                if (moving) {
                    float k = (android.os.SystemClock.uptimeMillis() % 1600L) / 1600f;
                    float band = 7 * u, bx = il - band + (ir - il + band * 2) * k;
                    c.save();
                    c.clipRect(il, it, ir, ib);
                    p.setShadowLayer(0, 0, 0, 0);
                    p.setColor(0x66FFF2D6);
                    c.drawRect(bx - band / 2, it, bx + band / 2, ib, p);
                    p.setColor(0x33FFF2D6);
                    c.drawRect(bx - band, it, bx + band, ib, p);
                    p.setShadowLayer(Ui.dpf(3), 0, Ui.dpf(1), 0xE0000000);
                    c.restore();
                    postInvalidateDelayed(66);   // ~15 frames a second for one small box: nothing else is redrawn
                }
                float ox = bl + bw / 2f, s = bh * 1.05f;
                path.rewind();
                path.moveTo(ox + 0.12f * s, cy - 0.5f * s);
                path.lineTo(ox - 0.30f * s, cy + 0.07f * s);
                path.lineTo(ox - 0.02f * s, cy + 0.07f * s);
                path.lineTo(ox - 0.12f * s, cy + 0.5f * s);
                path.lineTo(ox + 0.30f * s, cy - 0.08f * s);
                path.lineTo(ox + 0.02f * s, cy - 0.08f * s);
                path.close();
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f * u); p.setColor(0xFF0B0909);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL); p.setColor(dim ? 0xFF8A7E70 : 0xFFFFF2D6);
                c.drawPath(path, p);
            }
        }
        x = bl - 7 * u;
        if (battery >= 0) {
            text.setColor(bcol); text.setTextAlign(Paint.Align.RIGHT);
            c.drawText(battery + "%", x, cy + 4.8f * u, text);
            x -= text.measureText(battery + "%") + 14 * u;
        }

        // Compact (beside a deeper screen's header on a narrow screen): the time and the battery, nothing else.
        // Pages scroll beneath it there, so it carries its own dark plate.
        if (compact) {
            text.setColor(ink); text.setTextAlign(Paint.Align.RIGHT);
            shownTime = clock.format(new Date());
            c.drawText(shownTime, x, cy + 4.8f * u, text);
            return;
        }

        // Bluetooth: the rune, only while the radio is on.
        if (bluetooth) {
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f * u); p.setColor(ink);
            float bx = x - 5 * u;
            path.rewind();
            path.moveTo(bx - 4.5f * u, cy - 4 * u); path.lineTo(bx + 4.5f * u, cy + 4 * u); path.lineTo(bx, cy + 8 * u);
            path.lineTo(bx, cy - 8 * u); path.lineTo(bx + 4.5f * u, cy - 4 * u); path.lineTo(bx - 4.5f * u, cy + 4 * u);
            c.drawPath(path, p);
            x -= 24 * u;
        }

        // Wi-Fi: three arcs and a dot; the ones the signal does not reach stay faint. A stroke through it when off.
        {
            float wx = x - 10 * u, wy = cy + 6.5f * u;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.8f * u);
            for (int i = 3; i >= 1; i--) {
                p.setColor(wifi >= i ? ink : faint);
                float r = (3.2f + i * 3.6f) * u;
                c.drawArc(wx - r, wy - r, wx + r, wy + r, 225, 90, false, p);
            }
            p.setStyle(Paint.Style.FILL); p.setColor(wifi >= 0 ? ink : faint);
            c.drawCircle(wx, wy - 0.6f * u, 1.7f * u, p);
            if (wifi < 0) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f * u); p.setColor(dim ? 0xFF6E6258 : Ui.MUTED);
                c.drawLine(wx - 9 * u, cy - 8 * u, wx + 9 * u, cy + 8 * u, p);
            }
            x -= 34 * u;
        }

        // Mobile signal: four rising slabs, only where there is a radio with a SIM in it.
        if (cell >= 0) {
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 4; i++) {
                p.setColor(cell > i ? ink : faint);
                float l = x - (4 - i) * 5 * u, t = cy + 7 * u - (4 + i * 3.4f) * u;
                c.drawRect(l, t, l + 3.4f * u, cy + 7 * u, p);
            }
            x -= 34 * u;
        }

        // The time, left of everything.
        text.setColor(ink); text.setTextAlign(Paint.Align.RIGHT);
        shownTime = clock.format(new Date());
        c.drawText(shownTime, x, cy + 4.8f * u, text);
    }
}
