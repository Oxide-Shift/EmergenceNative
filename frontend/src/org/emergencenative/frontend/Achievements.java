// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A game's own Xbox 360 achievements, as the game itself keeps them. The launcher only reads.
 *
 * Two things are read, both written by the game's engine:
 *   the catalogue   &lt;game folder&gt;/achievements/&lt;TITLEID&gt;/catalog.json, an array of
 *                   {id, label, description, unachieved_description, gamerscore, flags, image_id},
 *                   with each picture beside it as &lt;image_id&gt;.png (asked of the game side 2026-11-28;
 *                   the names, texts and pictures come out of the player's own game file, never from this app)
 *   the unlocks     &lt;game folder&gt;/user/achievements/&lt;TITLEID&gt;.toml, the SDK's own file:
 *                   [unlocked.&lt;id&gt;] then filetime = &lt;Windows file time&gt;
 *
 * The game folder is &lt;external files&gt;/&lt;game id&gt; once a game lives inside this app. Until then a copy placed in
 * &lt;external files&gt;/import/&lt;game id&gt;/achievements/ (the catalogue folder and the .toml side by side) is read.
 */
final class Achievements {
    static final class Item {
        int id, score, flags;
        String label = "", text = "", lockedText = "";
        File icon;
        /** When it was unlocked, in milliseconds since 1970, or 0 while it is locked. */
        long at;
        /** How far along a counted achievement is (kills, collectibles, chapters): have of need; need 0 = not known. */
        int have, need;
        /** 0 to 1 for a locked achievement whose progress is known, else -1. */
        float progress() { return at == 0 && need > 0 ? Math.max(0f, Math.min(1f, have / (float) need)) : -1f; }
        /** Not to be described until it is earned. */
        boolean secret() { return (flags & 0x8) == 0; }
    }

    static final class Set {
        final ArrayList<Item> items = new ArrayList<>();
        int unlocked, score, scoreTotal;
        boolean demo;
        /** A stand-in list with made-up entries, shown until the game provides its own. Never mixed with real ones. */
        boolean placeholder;
    }

    private static final java.util.Set<String> UNREADABLE = java.util.concurrent.ConcurrentHashMap.newKeySet();   // noted once per run
    private static final Pattern UNLOCK = Pattern.compile("\\[unlocked\\.(\\d+)\\]\\s*filetime\\s*=\\s*(\\d+)");

    /** The game's achievements, or null when the game has not written a catalogue yet. */
    /** Design review only: every game shows the made-up set. Set by the launcher when demo data is on. */
    static boolean demoMode;

    static Set load(Context c, Games.Game g) {
        if (demoMode) return demo();
        File ext = Games.base(c);
        if (ext == null) return null;
        File[][] places = {
                {new File(ext, g.id + "/achievements"), new File(ext, g.id + "/user/achievements")},
                {new File(ext, "import/" + g.id + "/achievements"), new File(ext, "import/" + g.id + "/achievements")}};
        for (File[] place : places) {
            File[] titles = place[0].listFiles(File::isDirectory);
            if (titles == null) continue;
            for (File title : titles) {
                File catalog = new File(title, "catalog.json");
                if (!catalog.isFile() || catalog.length() > (4 << 20)) continue;
                try {
                    Set s = parse(catalog, title);
                    // An unlock file that cannot be read (wrong permissions, seen 2026-12-27) must not hide the whole list.
                    try { unlocks(s, new File(place[1], title.getName() + ".toml")); }
                    catch (IOException | RuntimeException e) { if (UNREADABLE.add(g.id)) Journal.note("achievements", g.id + ": unlocks not read: " + e.getClass().getSimpleName()); }
                    try { progress(s, new File(title, "progress.json")); } catch (IOException | JSONException | RuntimeException ignored) {}
                    return s;
                } catch (IOException | JSONException | RuntimeException e) { /* not a catalogue after all */ }
            }
        }
        return null;
    }

    private static Set parse(File catalog, File dir) throws IOException, JSONException {
        JSONArray a = new JSONArray(new String(Files.readAllBytes(catalog.toPath()), StandardCharsets.UTF_8));
        Set s = new Set();
        for (int i = 0; i < a.length() && i < 400; i++) {
            JSONObject o = a.getJSONObject(i);
            Item it = new Item();
            it.id = o.getInt("id");
            it.label = o.optString("label", "");
            it.text = o.optString("description", "");
            it.lockedText = o.optString("unachieved_description", "");
            it.score = o.optInt("gamerscore", 0);
            it.flags = o.optInt("flags", 0x8);
            File icon = new File(dir, o.optLong("image_id", -1) + ".png");
            if (icon.isFile() && icon.length() < (1 << 20)) it.icon = icon;
            s.items.add(it);
            s.scoreTotal += it.score;
        }
        return s;
    }

    /**
     * Progress towards counted achievements, when the game writes it: achievements/&lt;TITLEID&gt;/progress.json beside the
     * catalogue, {"&lt;achievement id&gt;": {"have": 37, "need": 100}, ...}. Written by the game's own hooks from the
     * game's own counters (frontend/GAME-CONTRACT.md); absent for a game that does not provide it, and for an
     * achievement that is not counted. The launcher only reads.
     */
    private static void progress(Set s, File file) throws IOException, JSONException {
        if (!file.isFile() || file.length() > (1 << 20)) return;
        JSONObject o = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        for (Item it : s.items) {
            JSONObject p = o.optJSONObject(String.valueOf(it.id));
            if (p == null) continue;
            int need = p.optInt("need", 0), have = p.optInt("have", 0);
            if (need <= 0 || have < 0) continue;
            it.need = need; it.have = Math.min(have, need);
        }
    }

    private static void unlocks(Set s, File toml) throws IOException {
        if (!toml.isFile() || toml.length() > (1 << 20)) return;
        Matcher m = UNLOCK.matcher(new String(Files.readAllBytes(toml.toPath()), StandardCharsets.UTF_8));
        while (m.find()) {
            long id = Long.parseLong(m.group(1)), filetime = Long.parseLong(m.group(2));
            for (Item it : s.items) {
                if (it.id != id || it.at != 0) continue;
                // Windows file time: 100 ns steps since 1601. A missing time still counts as unlocked.
                it.at = Math.max(1, filetime / 10000 - 11644473600000L);
                s.unlocked++;
                s.score += it.score;
            }
        }
    }

    /** Why a game's list is not there, in the player's words. An installed game's is being read from its own files. */
    static String missing(Context c, Games.Game g) {
        File home = Games.home(c, g);
        if (home == null || !new File(home, "game/default.xex").isFile()) return T.t("Its achievements appear here once the game is installed");
        if (Install.listUnread(g)) return T.t("Its achievement list could not be read from the game's files");
        return T.t("Reading its achievements from the game's files...");
    }

    /** An installed game without its list: read it now, not at the next start of the launcher. */
    static void ask(Context c) {
        for (Games.Game g : Games.ALL) {
            File home = Games.home(c, g);
            if (home != null && !Install.listUnread(g) && new File(home, "game/default.xex").isFile() && load(c, g) == null) { Install.fillAchievementLists(c); return; }
        }
    }

    /** The game's own list when it has written one, otherwise a labelled stand-in so the screens have something to show. */
    static Set orPlaceholder(Context c, Games.Game g) {
        Set s = load(c, g);
        return s != null && !s.items.isEmpty() ? s : placeholder(g);
    }

    /**
     * Sixteen invented entries per game, all locked, different for each title. They are not the games' real
     * achievements (those are the publisher's text and come out of the player's own game file); they only fill
     * the wall until then, and every screen that shows them says so.
     */
    static Set placeholder(Games.Game g) {
        String[] first = {"Iron", "Last", "Broken", "Silent", "Burning", "Hollow", "Long", "Cold", "Red", "Buried", "Final", "Lost", "Dead", "Black", "Open", "Old"};
        String[] second = {"Vigil", "Light", "Ground", "Watch", "Line", "Road", "Night", "Harbour", "Signal", "Ridge", "Oath", "Tide", "Gate", "Hour", "Wound", "Guard"};
        int[] worth = {10, 10, 10, 15, 15, 20, 20, 25, 25, 30, 30, 40, 50, 50, 75, 100};
        Set s = new Set();
        s.placeholder = true;
        int salt = g.id.hashCode() & 0x7FFFFFFF;
        for (int i = 0; i < worth.length; i++) {
            Item it = new Item();
            it.id = 1000 + (salt % 97) * 16 + i;
            it.label = first[(i * 5 + salt) % first.length] + " " + second[(i * 7 + salt / 3) % second.length];
            it.text = T.t("Placeholder. The real achievement appears here once this game provides its list.");
            it.lockedText = it.text;
            it.score = worth[i];
            it.flags = 0x8;
            s.items.add(it);
            s.scoreTotal += it.score;
        }
        return s;
    }

    /** Made-up entries for looking at the screen. Never shown without the Demo data tag. */
    static Set demo() {
        String[][] rows = {
                {"First Blood", "Finish the first chapter", "10"}, {"Hold the Line", "Survive ten waves with a friend", "20"},
                {"Ground Zero", "Close an emergence hole", "15"}, {"Brothers", "Finish any chapter in co-op", "25"},
                {"Iron Lungs", "Roadie run for a total of five minutes", "10"}, {"No Stone Unturned", "Find every collectible in one act", "30"},
                {"Clean Sweep", "Finish a chapter without going down", "40"}, {"Year Zero", "Finish the campaign", "50"},
                {"Unbroken", "Finish the campaign on the hardest setting", "75"}, {"Quartermaster", "Use every weapon once", "20"}};
        Set s = new Set();
        s.demo = true;
        long now = System.currentTimeMillis();
        for (int i = 0; i < rows.length; i++) {
            Item it = new Item();
            it.id = i + 1; it.label = rows[i][0]; it.text = rows[i][1]; it.lockedText = rows[i][1];
            it.score = Integer.parseInt(rows[i][2]);
            it.flags = i == 8 ? 0 : 0x8;
            if (i < 4) { it.at = now - (i + 1) * 86400000L * 3; s.unlocked++; s.score += it.score; }
            s.items.add(it);
            s.scoreTotal += it.score;
        }
        return s;
    }

    private Achievements() {}
}
