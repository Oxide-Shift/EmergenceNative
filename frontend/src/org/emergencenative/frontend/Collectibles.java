// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;

/**
 * A game's campaign collectibles (COG tags, journals, documents): where each one is, and which the player has.
 *
 * The list ships with the launcher (assets/collectibles/&lt;game&gt;.json): number, name, act, chapter and a short hint
 * in our own words. It holds no game data; names and places follow the Gears of War Wiki (CC BY-SA), which each
 * list credits.
 *
 * What is found comes from two places, joined:
 *   the game        &lt;game folder&gt;/collectibles.json, {"found": ["12", "T3", ...]}, written by the game's own hooks
 *                   when it marks one as picked up (frontend/GAME-CONTRACT.md). Absent until a game provides it.
 *   the player      &lt;external files&gt;/collectibles/&lt;game&gt;.json, the same shape: what they ticked by hand here.
 *                   A file, not a preference, because the lower screen ticks from the game's process.
 * And where the player is, when the game says: &lt;game folder&gt;/status.json, {"act": 2, "chapter": 3}.
 *
 * An item's key is its number; in Gears of War 3, which numbers its collectibles and its COG tags separately,
 * "C12" is collectible 12 and "T3" is tag 3.
 */
final class Collectibles {
    static final class Item {
        String key = "", name = "", area = "", actName = "", chapterName = "";
        int num, act, chapter;
        boolean tag;
        /** Found, and whether the game itself said so (then it cannot be unticked here). */
        boolean found, auto;
    }

    static final class Set {
        final ArrayList<Item> items = new ArrayList<>();
        String source = "";
        int found;
        /** The game writes its own found list: ticking by hand is only for what it missed. */
        boolean tracked;
        /** Where the player is in the campaign, or 0 when the game has not said. */
        int hereAct, hereChapter;

        boolean here(Item it) { return hereChapter > 0 && it.chapter == hereChapter && (hereAct <= 0 || it.act == hereAct); }
    }

    /** The game's list with what is found, or null when the launcher has no list for it. */
    static Set load(Context c, Games.Game g) {
        Set s = new Set();
        try (InputStream in = c.getAssets().open("collectibles/" + g.id + ".json")) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            JSONObject o = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            s.source = o.optString("source", "");
            JSONArray a = o.getJSONArray("items");
            for (int i = 0; i < a.length() && i < 400; i++) {
                JSONObject j = a.getJSONObject(i);
                Item it = new Item();
                it.num = j.getInt("num");
                String kind = j.optString("kind", "");
                it.tag = kind.equals("cog_tag") || kind.isEmpty() && j.optString("name", "").startsWith("COG Tag");
                it.key = (kind.isEmpty() ? "" : kind.equals("cog_tag") ? "T" : "C") + it.num;
                it.name = j.optString("name", "");
                it.area = j.optString("area", "");
                it.act = j.optInt("act", 0);
                it.actName = j.optString("act_name", "");
                it.chapter = j.optInt("chapter", 0);
                it.chapterName = j.optString("chapter_name", "");
                s.items.add(it);
            }
        } catch (IOException | JSONException | RuntimeException e) {
            return null;
        }
        File ext = Games.base(c);
        if (ext == null) return s;
        HashSet<String> game = keys(new File(ext, g.id + "/collectibles.json"));
        s.tracked = game != null;
        HashSet<String> own = keys(marks(ext, g));
        for (Item it : s.items) {
            it.auto = game != null && game.contains(it.key);
            it.found = it.auto || own != null && own.contains(it.key);
            if (it.found) s.found++;
        }
        try {
            File status = new File(ext, g.id + "/status.json");
            if (status.isFile() && status.length() < (1 << 16)) {
                JSONObject o = new JSONObject(new String(Files.readAllBytes(status.toPath()), StandardCharsets.UTF_8));
                s.hereAct = o.optInt("act", 0);
                s.hereChapter = o.optInt("chapter", 0);
            }
        } catch (IOException | JSONException | RuntimeException ignored) {}
        return s;
    }

    private static File marks(File ext, Games.Game g) { return new File(ext, "collectibles/" + g.id + ".json"); }

    /** The keys in a found file, or null when there is no such file. */
    private static HashSet<String> keys(File f) {
        if (!f.isFile() || f.length() > (1 << 20)) return null;
        HashSet<String> out = new HashSet<>();
        try {
            JSONArray a = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).optJSONArray("found");
            for (int i = 0; a != null && i < a.length() && i < 1000; i++) out.add(String.valueOf(a.get(i)));
        } catch (IOException | JSONException | RuntimeException ignored) {}
        return out;
    }

    /** The player ticks or unticks one by hand. Nothing changes for one the game itself reported. */
    static void mark(Context c, Games.Game g, Set s, Item it, boolean found) {
        if (it.auto || it.found == found) return;
        File ext = Games.base(c);
        if (ext == null) return;
        it.found = found;
        s.found += found ? 1 : -1;
        JSONArray a = new JSONArray();
        for (Item x : s.items) if (x.found && !x.auto) a.put(x.key);
        try {
            File f = marks(ext, g);
            File dir = f.getParentFile();
            if (dir != null) dir.mkdirs();
            File part = new File(dir, f.getName() + ".part");
            Files.write(part.toPath(), new JSONObject().put("found", a).toString().getBytes(StandardCharsets.UTF_8));
            if (!part.renameTo(f)) { f.delete(); part.renameTo(f); }
        } catch (IOException | JSONException | RuntimeException e) {
            Journal.note("collectibles", "could not save a mark: " + e);
        }
    }

    private Collectibles() {}
}
