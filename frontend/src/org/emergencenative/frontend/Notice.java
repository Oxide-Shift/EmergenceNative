// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * News from the project, shown once: a few words and one button that opens a page (owner, 2026-12-24: a notice to
 * "come check out the new trailer", opening "the yt app or browser", and later ones "on our own without updates").
 * It travels in the signed update list as "notice", so a new one needs no new launcher:
 *
 *   "notice": {"id": "trailer-0.7", "url": "https://...", "until": "2027-02-01",
 *              "eyebrow": {"en": "...", "es": "..."}, "title": {...}, "text": {...}, "button": {...}}
 *
 * Each text is either one string or a table by language (the launcher's own tags; "en" stands in for a missing one).
 * The address must be https on a site in {@link #HOSTS}: the list is ours and signed, and this keeps a mistake in it
 * from sending players anywhere else. A notice is remembered by its id, so it shows once; "until" (a UTC date) keeps
 * an old one from greeting someone who installs months later.
 *
 * It waits for a quiet moment like the update prompt (MainActivity.maybeNotice): never over a game, the opening, the
 * walkthrough or another dialog, and after the update note and a waiting crash report.
 */
final class Notice {
    private static final String[] HOSTS = {"www.youtube.com", "youtube.com", "youtu.be", "oxideshift.com", "www.oxideshift.com", "github.com"};

    String id, url, until = "", eyebrow = "", title, text = "", button;

    private Notice() {}

    /** Reads a notice; null when there is none or it is not one this launcher will show. */
    static Notice from(JSONObject j) {
        if (j == null) return null;
        Notice n = new Notice();
        n.id = j.optString("id");
        n.url = j.optString("url");
        n.until = j.optString("until");
        n.eyebrow = pick(j, "eyebrow", 48);
        n.title = pick(j, "title", 64);
        n.text = pick(j, "text", 260);
        n.button = pick(j, "button", 32);
        if (!n.id.matches("[a-z0-9][a-z0-9._-]{0,40}") || n.title.isEmpty() || n.button.isEmpty() || !allowed(n.url)) return null;
        if (!n.until.isEmpty() && !n.until.matches("\\d{4}-\\d{2}-\\d{2}")) return null;
        return n;
    }

    private static String pick(JSONObject j, String key, int max) {
        Object v = j.opt(key);
        String s = "";
        if (v instanceof JSONObject) {
            s = ((JSONObject) v).optString(T.tag, "");
            if (s.isEmpty()) s = ((JSONObject) v).optString("en", "");
        } else if (v instanceof String) s = (String) v;
        s = s.trim();
        return s.length() > max ? s.substring(0, max).trim() : s;
    }

    private static boolean allowed(String url) {
        if (url == null || !url.startsWith("https://")) return false;
        String host = Uri.parse(url).getHost();
        if (host == null) return false;
        for (String h : HOSTS) if (h.equals(host)) return true;
        return false;
    }

    /** The list's notice when the player has not seen it and it has not run out; else null. */
    static Notice due(Context c) {
        Packs.Index ix = Packs.index;
        Notice n = ix == null ? null : ix.notice;
        if (n == null || n.id.equals(Prefs.get(c).getString(Prefs.NOTICE_SEEN, ""))) return null;
        if (!n.until.isEmpty()) {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            if (f.format(new java.util.Date()).compareTo(n.until) > 0) return null;
        }
        return n;
    }

    static void show(final MainActivity a, final Notice n) {
        Prefs.get(a).edit().putString(Prefs.NOTICE_SEEN, n.id).apply();
        Journal.note("notice", "shown " + n.id);
        final LinearLayout p = Kit.column(a.ui);
        p.setBackground(new Plate(Plate.PANEL));
        p.setPadding(Ui.dp(24), Ui.dp(10), Ui.dp(24), Ui.dp(20));
        p.setClipChildren(false); p.setClipToPadding(false);
        final UpdatePrompt.Breach art = new UpdatePrompt.Breach(a.ui);
        Kit.add(p, art, -1, Ui.dp(96), 0);
        if (!n.eyebrow.isEmpty()) {
            TextView eyebrow = Ui.eyebrow(a.ui, n.eyebrow, Ui.ACCENT_TEXT);
            eyebrow.setGravity(Gravity.CENTER_HORIZONTAL);
            Kit.add(p, eyebrow, -1, -2, 4);
        }
        TextView title = Ui.display(a.ui, n.title, Ui.locust ? 22 : 24, Ui.TEXT);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        Kit.add(p, title, -1, -2, 6);
        if (!n.text.isEmpty()) {
            TextView body = Ui.text(a.ui, n.text, 15f, Ui.SECOND);
            body.setGravity(Gravity.CENTER_HORIZONTAL);
            Kit.add(p, body, -1, -2, 10);
        }
        LinearLayout buttons = new LinearLayout(a.ui);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        View later = Kit.button(a.ui, T.t("Not now"), Plate.SECONDARY, v -> a.closeDialog());
        final View go = Kit.button(a.ui, n.button, Plate.PRIMARY, v -> { a.closeDialog(); open(a, n); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(56), 1);
        buttons.addView(later, lp);
        lp = new LinearLayout.LayoutParams(0, Ui.dp(56), 1.4f);
        lp.leftMargin = Ui.dp(10);
        buttons.addView(go, lp);
        Kit.add(p, buttons, -1, -2, 18);
        a.dialog(p, go);
        art.start();
        // Something that settles after the notice opens (the library taking its place at a start) must not keep the cursor.
        for (int ms : new int[]{400, 1200}) go.postDelayed(() -> { if (go.isAttachedToWindow() && !go.isFocused() && !later.isFocused()) go.requestFocus(); }, ms);
    }

    /** Opens the notice's page: a video in the YouTube app when the device has it, anything else (and any failure) in the browser. */
    private static void open(MainActivity a, Notice n) {
        Journal.note("notice", "opened " + n.id);
        Uri u = Uri.parse(n.url);
        String host = String.valueOf(u.getHost());
        if (host.endsWith("youtube.com") || host.equals("youtu.be")) {
            try { a.startActivity(new Intent(Intent.ACTION_VIEW, u).setPackage("com.google.android.youtube")); return; }
            catch (RuntimeException noApp) { /* no YouTube app, or it is switched off: the browser */ }
        }
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (RuntimeException e) { Screens.info(a, n.title, n.url); }   // nothing on the device opens pages: the address, to type elsewhere
    }

    /**
     * Design review: "--es notice file" on the launch intent shows the notice written in the app's own files folder
     * (notice-test.json), seen or not, through the same reader as the list's.
     */
    static void showFile(MainActivity a) {
        try {
            File f = new File(a.getExternalFilesDir(null), "notice-test.json");
            Notice n = from(new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
            if (n == null) { Journal.note("notice", "the test file is not a notice this launcher shows"); return; }
            show(a, n);
        } catch (java.io.IOException | JSONException | RuntimeException e) {
            Journal.note("notice", "test file: " + e.getClass().getSimpleName());
        }
    }
}
