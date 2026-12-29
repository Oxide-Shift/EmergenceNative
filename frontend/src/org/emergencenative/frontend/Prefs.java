// SPDX-License-Identifier: GPL-3.0-only
package org.emergencenative.frontend;

import android.content.Context;
import android.content.SharedPreferences;

/** The frontend's own preferences. Games keep their own files, saves and settings. */
final class Prefs {
    // TouchConfig keeps touch settings in "touch", and the host owns "touch-layout-v2". They stay on this
    // device, outside the profile backup's KEPT keys. Launch extras/activity results cross the process boundary.
    /**
     * Developer reset, for filming or testing the first start without reinstalling games: when the file
     * first-run-again sits in the app's external files folder (only adb or the app itself can write there), every
     * launcher setting and folder grant goes, as "clear data" would, but games, saves, packs and pictures stay.
     * Runs from App.onCreate, before any screen or the settings backup watcher (which would otherwise copy the
     * emptied settings over the player's backup). The file is deleted first, so it happens once.
     *
     *   adb shell "echo > /storage/emulated/0/Android/data/org.emergencenative.frontend/files/first-run-again"
     */
    static void firstRunAgainIfAsked(Context c) {
        java.io.File ext = c.getExternalFilesDir(null);
        java.io.File flag = ext == null ? null : new java.io.File(ext, "first-run-again");
        if (flag == null || !flag.isFile() || !flag.delete()) return;
        // Folder grants first (backup folder, game folders): nothing can be written to them from here on.
        android.content.ContentResolver r = c.getContentResolver();
        for (android.content.UriPermission p : r.getPersistedUriPermissions()) {
            try { r.releasePersistableUriPermission(p.getUri(), (p.isReadPermission() ? android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION : 0)
                    | (p.isWritePermission() ? android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0)); }
            catch (SecurityException ignored) {}
        }
        String[] names = new java.io.File(c.getApplicationInfo().dataDir, "shared_prefs").list();
        if (names != null) for (String n : names)
            if (n.endsWith(".xml")) c.getSharedPreferences(n.substring(0, n.length() - 4), Context.MODE_PRIVATE).edit().clear().commit();
        android.util.Log.i("EmergenceNative", "first run again: settings and folder grants cleared, games kept");
    }

    static final String LAST_GAME = "lastGame";
    /** The launcher version code the update prompt was last put off for, and when ("Later" waits a few days per version). */
    static final String UPDATE_LATER_CODE = "updateLaterCode", UPDATE_LATER_AT = "updateLaterAt";
    /** Updates download and install by themselves (default on); and the update question not to be asked again. */
    static final String AUTO_DOWNLOADS = "autoDownloads", UPDATE_NEVER_ASK = "updateNeverAsk";
    /** The last few game starts with their times, newest first ("<wall ms>:<game id>;..."), for crash reports. */
    static final String GAME_STARTS = "gameStarts";
    /** The language games are started in when their copy has it: a tag from Games.LANGUAGES. */
    static final String GAME_LANGUAGE = "gameLanguage";
    /** Which Spanish the games use when a disc has both: "latin" or "spain"; absent until the player picks one. See Spanish. */
    static final String SPANISH = "spanish";
    /** When the player last chose End session in the panel over a game (wall clock, ms). */
    static final String SESSION_ENDED = "sessionEnded";
    static final String REDUCE_MOTION = "reduceMotion";
    /** The launcher's size: 0 = fitted to the screen by itself, 1..4 = one of Ui.SIZES chosen by the player. */
    static final String INTERFACE_SIZE = "interfaceSize";
    static final String SIMPLE_ART = "simpleArt";
    static final String LOWER_BLACK = "lowerBlack";
    static final String LOWER_ALWAYS_CONTROLS = "lowerAlwaysControls";
    /** Anonymous player count; same meaning and default as FightNight3OGX's "usageCount". */
    static final String USAGE_COUNT = "usageCount";
    /** Performance reports after each play session (SessionReports); on unless turned off. */
    static final String PERF_REPORTS = "perfReports";
    /** The one-time note telling the player that performance reports are sent has been shown. */
    static final String PERF_NOTICE = "perfNotice";
    /** The launcher version whose "updated" note the player has seen (or that they started on: see WhatsNew). */
    static final String NEWS_SEEN = "newsSeen";
    /** The ids of the notices from the update list that were shown (NoticeMemory). */
    static final String NOTICE_SEEN = "noticeSeen";
    /** Menu music on or off; on unless the player says otherwise. */
    static final String MENU_MUSIC = "menuMusic";
    /** How loud the menu music is, 0 to 100; MUSIC_DEFAULT unless the player changes it. */
    static final String MUSIC_VOLUME = "musicVolume";
    /**
     * 75: at full level the music rattled the Thor's speakers (owner, 2026-12-04: "Set menu music to 75%").
     * Installs still on the old default of 100 are moved down once (MUSIC_75); a level the player chose stays.
     */
    static final int MUSIC_DEFAULT = 75;
    static final String MUSIC_75 = "music75";

    static int musicVolume(Context c) {
        SharedPreferences p = get(c);
        if (!p.getBoolean(MUSIC_75, false)) {
            SharedPreferences.Editor e = p.edit().putBoolean(MUSIC_75, true);
            if (p.getInt(MUSIC_VOLUME, 100) == 100) e.putInt(MUSIC_VOLUME, MUSIC_DEFAULT);
            e.apply();
            return MUSIC_DEFAULT;
        }
        return Math.max(0, Math.min(100, p.getInt(MUSIC_VOLUME, MUSIC_DEFAULT)));
    }
    /** Interface sounds for controller presses (move, select, back); on unless switched off. */
    static final String UI_SOUNDS = "uiSounds";
    /** A light rumble for controller presses in the launcher; on unless switched off. */
    static final String UI_RUMBLE = "uiRumble";
    /** How often the background's ambient motion is drawn: 15, 30, 60 or 120 frames a second. */
    static final String ANIM_FPS = "animFps";
    /** The name the player goes by; handed to each game as its profile name. Empty until set. */
    static final String PLAYER_NAME = "playerName";

    /** Graphics quality for every game: "auto" (picked for the device), "low", "medium" or "high". See Graphics. */
    static final String GRAPHICS = "graphics";

    /** The graphics driver games draw through: auto, emergence, device or custom (see Drivers). */
    static final String DRIVER = "driver";
    /** The games' own motion blur in cutscenes (never in play). Off unless the player turns it on (owner, 2026-12-04). */
    static final String CINEMATIC_BLUR = "cinematicBlur";
    /** Bot teammates in Horde, per game: this key followed by the game id. */
    static final String HORDE_BOTS = "hordeBots_";
    /**
     * How the games' 16:9 picture meets a screen of another shape (players asked, GitHub #2 and two reports,
     * 2026-12-09): "fit" (whole picture, black bars), "zoom" (fills more, trimming no more than the 10% edge the
     * games keep clear of their HUD) or "stretch" (fills the screen, shapes widened). Fit unless the player chooses.
     */
    static final String SCREEN_FIT = "screenFit";

    /**
     * Split-screen with a second controller (off by default, 2026-12-15): off, every controller drives player 1, so a
     * handheld whose built-in pad shows as two devices works whichever one the game would have listened to.
     */
    static final String SPLIT_PADS = "splitPads";
    /** The quick keys' buttons, as QuickBinds writes them; absent: the standard ones. Not backed up: another device has other buttons. */
    static final String QUICK_KEYS = "quickKeys";
    /** The player's own buttons in a game (ButtonsPage; host PadMap). Absent: every button as the game expects it. */
    static final String PAD_MAP = "padMap";
    /** The performance overlay in a game: 0 off, 1 the frame rate, 2 lite, 3 the full panel (host PerfHud, PerfBar). */
    static final String PERF_HUD = "perfHud";
    /** The feedback form (Feedback): 0 never offered, 1 put off once, 2 done. */
    static final String FEEDBACK = "feedbackAsked";

    /**
     * Gyro aim (owner, 2026-12-09: detected, "defaulted to off"): "off", "aim" (while the left trigger is held) or
     * "always"; and its sensitivity, "low", "medium" or "high". Offered only on a device with a gyroscope.
     */
    static final String GYRO_AIM = "gyroAim", GYRO_SENS = "gyroSens";

    static String gyroAim(android.content.Context c) {
        String v = get(c).getString(GYRO_AIM, "off");
        return "aim".equals(v) || "always".equals(v) ? v : "off";
    }

    /**
     * Finer sensitivity, set from the in-game overlay's gyro bar (owner, 2026-12-09: "tweak it live"): a step from 1
     * to GYRO_LEVELS, each GYRO_STEP stick per rad/s. Absent until the bar is used; Settings' Low/Medium/High clears it.
     */
    static final String GYRO_LEVEL = "gyroLevel";
    static final int GYRO_LEVELS = 20;
    private static final float GYRO_STEP = 0.075f;

    /** Stick per radian per second for the chosen sensitivity. */
    static float gyroGain(android.content.Context c) {
        SharedPreferences p = get(c);
        if (p.contains(GYRO_LEVEL)) return Math.max(1, Math.min(GYRO_LEVELS, p.getInt(GYRO_LEVEL, 9))) * GYRO_STEP;
        String v = p.getString(GYRO_SENS, "medium");
        return "low".equals(v) ? 0.4f : "high".equals(v) ? 1.0f : 0.65f;
    }

    /** The sensitivity as a bar step: the overlay's own, or the nearest to Low/Medium/High. */
    static int gyroLevel(android.content.Context c) {
        return Math.max(1, Math.min(GYRO_LEVELS, Math.round(gyroGain(c) / GYRO_STEP)));
    }

    /** From the overlay: mode and step; Settings shows the nearest of Low/Medium/High. */
    static void setGyro(android.content.Context c, String mode, int level) {
        float g = level * GYRO_STEP;
        get(c).edit().putString(GYRO_AIM, mode).putInt(GYRO_LEVEL, level)
                .putString(GYRO_SENS, g < 0.52f ? "low" : g < 0.83f ? "medium" : "high").apply();
    }

    static String screenFit(android.content.Context c) {
        String v = get(c).getString(SCREEN_FIT, "fit");
        return "zoom".equals(v) || "stretch".equals(v) ? v : "fit";
    }

    /** The in-game overlay swings in from the right edge instead of the left. */
    static final String OVERLAY_RIGHT = "overlayRight";

    /** The folder the player chose for backups (a document-tree address), automatic backups on or off, and when the last one ran. */
    /** Where the games' working copies live: 0 this device, 1 the microSD card (Games.base). Chosen in the walkthrough. */
    static final String GAME_STORAGE = "gameStorage";
    /**
     * Whether to look for (and install) add-ons too, RAAM's Shadow and the map packs: absent until asked in the
     * walkthrough, then true or false. The key keeps its first name, from when RAAM's Shadow was the only one.
     */
    static final String RAAM_LOOK = "raamLook";

    /** Add-ons are wanted unless the player said no. */
    static boolean raamWanted(Context c) { return get(c).getBoolean(RAAM_LOOK, true); }

    /** Add-ons found on the device that the player has been asked about once ("gow3/fenix"): not asked again. */
    static final String ADDONS_OFFERED = "addonsOffered";
    static final String BACKUP_TREE = "backupTree", BACKUP_AUTO = "backupAuto", BACKUP_LAST = "backupLast";
    /** The first-run walkthrough has been seen (or skipped). */
    static final String TOUR_DONE = "tourDone";
    /** The walkthrough was waiting for Android's update switch: if the app was restarted for it, open on that page again. */
    static final String TOUR_GATE = "tourGate";

    /** Updates: where the signed list is read from (testing only; absent = the pack host this build carries) and when it was last read. */
    static final String UPDATE_INDEX = "updateIndex", UPDATE_CHECKED = "updateChecked", UPDATE_NEWEST = "updateNewest";

    /** Key art fetched from IGDB (on unless turned off), IGDB having refused once, and the player's own SteamGridDB key. */
    static final String ONLINE_ART = "onlineArt", ONLINE_ART_FAILED = "onlineArtFailed", SGDB_KEY = "sgdbKey";

    /** 1 to 15 characters: letters, digits and single spaces, starting with a letter (the console's own rule). */
    static String cleanName(String s) {
        if (s == null) return "";
        String t = s.replaceAll("[^A-Za-z0-9 ]", "").replaceAll(" +", " ").trim();
        if (t.length() > 15) t = t.substring(0, 15).trim();
        return t.isEmpty() || !Character.isLetter(t.charAt(0)) ? "" : t;
    }

    static SharedPreferences get(Context c) {
        return c.getApplicationContext().getSharedPreferences("frontend", Context.MODE_PRIVATE);
    }

    private Prefs() {}
}
