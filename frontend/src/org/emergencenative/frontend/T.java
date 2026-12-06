// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

/**
 * The launcher in the player's language. Every sentence is written in English in the code, inside
 * {@code T.t("...")}; a table per language (assets/lang/&lt;tag&gt;.tsv: English text, tab, translation) is read
 * once when the app starts, and a sentence with no entry simply stays English. English needs no table and
 * costs nothing: t() hands the text straight back.
 *
 * The language is the one chosen in Settings (the same choice the games are started in). Text held in
 * constants is translated when its class loads, so a change of language restarts the app: see
 * {@link MainActivity#restartForLanguage}. Tables are made with tools/frontend_strings.py.
 */
final class T {
    private T() {}

    /** Languages the launcher itself is translated into, besides English. */
    static final String[] TAGS = {"es", "pt", "fr", "pl", "ru", "ko", "zh"};

    private static volatile HashMap<String, String> table;
    static volatile String tag = "en";

    static boolean translated(String tag) {
        if ("en".equals(tag)) return true;
        for (String t : TAGS) if (t.equals(tag)) return true;
        return false;
    }

    /** The language to use: the player's choice, or on a first start the device's own when there is a table for it. */
    static String chosen(Context c) {
        String want = Prefs.get(c).getString(Prefs.GAME_LANGUAGE, null);
        if (want != null) return want;
        String device = java.util.Locale.getDefault().getLanguage();
        return translated(device) ? device : "en";
    }

    /** Reads the table for the chosen language. Called once, before anything is drawn. */
    static void load(Context c) {
        String want = chosen(c);
        tag = want;
        table = null;
        if ("en".equals(want) || !translated(want)) return;
        HashMap<String, String> m = new HashMap<>(1024);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getAssets().open("lang/" + want + ".tsv"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                int tab = line.indexOf('\t');
                if (tab <= 0 || line.charAt(0) == '#') continue;
                m.put(plain(line.substring(0, tab)), plain(line.substring(tab + 1)));
            }
            table = m;
        } catch (java.io.IOException | RuntimeException e) {
            table = null;   // no table in this build: English
        }
    }

    private static String plain(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
            } else b.append(ch);
        }
        return b.toString();
    }

    /** The text in the player's language, or as it is when there is no translation for it. */
    static String t(String english) {
        HashMap<String, String> m = table;
        if (m == null) return english;
        String v = m.get(english);
        return v != null ? v : english;
    }
}
