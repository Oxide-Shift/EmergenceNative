// Emergence Native - the game host. GPL-3.0-only.
//
// One activity that runs any Emergence Native game inside the Emergence app, in its own process.
// The app starts it with the folders of the game's packs (code the app downloaded and verified)
// and the folder of the player's own game data; nothing here knows a particular game. It uses
// nothing from the launcher's own packages, only Android and SDL's activity.
//
// Intent extras (all strings):
//   game          game id, e.g. "gow3"
//   game_pack     folder of the game pack (pack.json, the game's library)
//   runtime_pack  folder of the runtime pack the game was built against
//   driver_pack   folder of the graphics driver pack; absent = the device's own driver
//   driver_hooks  optional; folder of the AdrenoTools loader and hooks when driver_pack holds only a
//                 player's own driver library (default: driver_pack itself)
//   game_root     folder holding game/ and update/ (the player's data)
//   files         the game's writable folder: user/, logs/, cache/, achievements/, saves-in/
//   en.player_name  optional; the name the player chose
//   en_args       optional; extra engine options for one start (testing)
//
// What it tells the app (broadcasts inside the app's own package):
//   org.emergencenative.host.UNLOCKED  extras game, achievement (int)   an achievement was earned
//   org.emergencenative.host.SAVED     extra game                        save files finished changing
// What it asks of the app: the session panel, started for a result with the action
//   org.emergencenative.frontend.SESSION_OVERLAY (extra game); result 2 = end the session.

package org.emergencenative.host;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.libsdl.app.SDLActivity;

public class GameHostActivity extends SDLActivity {
    private static final String TAG = "EmergenceHost";
    public static final String ACTION_UNLOCKED = "org.emergencenative.host.UNLOCKED";
    public static final String ACTION_SAVED = "org.emergencenative.host.SAVED";
    /** The game came to the screen ("on" true) or left it: the launcher's lower screen comes and goes with it. */
    public static final String ACTION_SHOWN = "org.emergencenative.host.SHOWN";
    // The signed in profile of the runtime (its XUID): the folder under user/ that holds saves.
    public static final String CONTENT_USER = "B13EBABEBABEBABE";
    private static final int REQUEST_SESSION_PANEL = 4101;
    private static final int RESULT_END_SESSION = 2;
    private static final int RESULT_TEST_UNLOCK = 3;  // test builds: show an unlock card over the game

    private String game = "";
    private String titleId = "";
    private String entry = "en_title_main";
    private File files;
    private File gameRoot;
    private final ArrayList<File> packFolders = new ArrayList<File>();
    private final ArrayList<String> loadOrder = new ArrayList<String>();
    private final ArrayList<String> packArguments = new ArrayList<String>();
    private File driverFolder;
    private File hookFolder;   // libadrenotools.so and its hooks: the driver pack, also under a player's own driver
    private boolean configured = false;
    private TouchControls touch;
    private boolean touchShared, editTouchOnResume;
    private long runtimeBuild;    // the runtime pack's build number (its folder's name), 0 when unknown
    private int frameRate = 30;   // the player's frame rate for this start: 30 unless the launcher asked for more

    // The frame rate the launcher asked for ("en.frame_rate"), when this game, Android and the screen can do it.
    // 40 only looks even on a 120 Hz screen (three refreshes a frame), so the window asks for that screen mode.
    private void configureFrameRate() {
        android.view.Display display = android.os.Build.VERSION.SDK_INT >= 30 ? getDisplay() : null;
        if (display == null) display = getWindowManager().getDefaultDisplay();
        int mode120 = 0;
        if (display != null) {
            android.view.Display.Mode current = display.getMode();
            for (android.view.Display.Mode mode : display.getSupportedModes()) {
                if (mode.getPhysicalWidth() == current.getPhysicalWidth()
                        && mode.getPhysicalHeight() == current.getPhysicalHeight()
                        && Math.abs(mode.getRefreshRate() - 120f) < 1f) mode120 = mode.getModeId();
            }
        }
        frameRate = FrameRate.effective(game, extra(FrameRate.EXTRA), android.os.Build.VERSION.SDK_INT, mode120 != 0);
        if (extra(FrameRate.EXTRA) != null) android.util.Log.i(TAG,
                "frame rate: asked for " + extra(FrameRate.EXTRA) + ", using " + frameRate
                        + (mode120 != 0 ? ", the screen has a 120 Hz mode" : ", no 120 Hz screen mode"));
        if (frameRate == 40 && mode120 != 0) {
            android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.preferredDisplayModeId = mode120;
            getWindow().setAttributes(lp);
        }
    }

    private ScreenRate screenRate;   // testing only (EN_SCREEN_RATE); null in every normal start

    // ---- start-up ------------------------------------------------------------------------

    private String extra(String name) {
        return getIntent() != null ? getIntent().getStringExtra(name) : null;
    }

    private void configure() throws IOException {
        game = String.valueOf(extra("game"));
        String gamePack = extra("game_pack");
        String runtimePack = extra("runtime_pack");
        String filesPath = extra("files");
        String rootPath = extra("game_root");
        if (gamePack == null || runtimePack == null || filesPath == null || rootPath == null) {
            throw new IOException("the game was started without its folders");
        }
        files = new File(filesPath);
        gameRoot = new File(rootPath);
        packFolders.add(new File(gamePack));
        packFolders.add(new File(runtimePack));
        runtimeBuild = FrameRate.build(new File(runtimePack).getName());
        if (extra("driver_pack") != null) {
            driverFolder = new File(extra("driver_pack"));
            packFolders.add(driverFolder);
            // A driver the player brought: only its Vulkan library is in driver_pack; the loader and hooks
            // stay those of the driver pack (driver_hooks).
            hookFolder = extra("driver_hooks") != null ? new File(extra("driver_hooks")) : driverFolder;
            if (hookFolder != driverFolder) packFolders.add(hookFolder);
        }
        try {
            JSONObject pack = new JSONObject(new String(
                Files.readAllBytes(new File(gamePack, "pack.json").toPath()), StandardCharsets.UTF_8));
            titleId = pack.optString("title_id", "");
            entry = pack.optString("entry", entry);
            JSONArray load = pack.getJSONArray("load");
            for (int i = 0; i < load.length(); ++i) {
                loadOrder.add(load.getString(i));
            }
            JSONArray arguments = pack.optJSONArray("arguments");
            for (int i = 0; arguments != null && i < arguments.length(); ++i) {
                packArguments.add(arguments.getString(i));
            }
        } catch (org.json.JSONException e) {
            throw new IOException("the game pack's description cannot be read: " + e.getMessage());
        }
        if (loadOrder.isEmpty()) {
            throw new IOException("the game pack lists no libraries");
        }
        for (String folder : new String[] {"user", "logs", "cache", "achievements"}) {
            new File(files, folder).mkdirs();
        }
        // Shaders recorded on other devices, when the pack brings them (compiled before play).
        // It reads the player's own shader files whole: one too large to hold must not stop the game from starting
        // (the game then simply compiles as it goes).
        try {
            ShaderSeed.merge(new File(gamePack), new File(files, "cache"), titleId);
        } catch (RuntimeException | OutOfMemoryError e) {
            android.util.Log.w(TAG, "Shader seed not merged: " + e);
        }
        // Gears of War 2's render scale: 100, or what a test start asks for. The launcher no longer offers it.
        if ("gow2".equals(game)) {
            int scale = 100;
            try { if (extra("en.render_scale") != null) scale = Integer.parseInt(extra("en.render_scale")); } catch (NumberFormatException ignored) {}
            // Test runs: "--en.render_scale=N" in the test options wins over the launcher's choice.
            String options = testOptions();
            if (options != null)
                for (String token : options.trim().split("\\s+"))
                    if (token.startsWith("--en.render_scale="))
                        try { scale = Integer.parseInt(token.substring("--en.render_scale=".length())); } catch (NumberFormatException ignored) {}
            android.util.Log.i(TAG, "gow2: " + Gow2Config.ensure(files, gameRoot, scale));
        }
        // Gears of War: brighter starting options for a profile that has none yet (Gow1Profile).
        if ("gow1".equals(game)) {
            try {
                android.util.Log.i(TAG, "gow1: " + Gow1Profile.seedOptions(new File(files, "user"), gameRoot));
            } catch (IOException e) {
                android.util.Log.w(TAG, "gow1: starting options not written: " + e.getMessage());
            }
        }
        configured = true;
    }

    private File findLibrary(String name) {
        for (File folder : packFolders) {
            File file = new File(folder, name);
            if (file.isFile()) {
                return file;
            }
        }
        return null;
    }

    // Extra engine options for one start: the "en_args" extra, else <files>/en_args.txt. Read once per start and kept.
    //
    // "--en.once=1" in the file: the file is removed as soon as it has been read, so it cannot outlive the start it
    // was written for. A test's options file left on a handheld changed what the owner's own next start did: his
    // campaign session went into a test copy of the user folder and was lost (2026-12-25). Tests should always pass
    // it. A small marker (en_args.used) stays so the session report can still say the start had test options; the
    // next start without options removes it.
    private String testOptionsRead;
    private boolean testOptionsKnown;

    private String testOptions() {
        if (testOptionsKnown) {
            return testOptionsRead;
        }
        String options = extra("en_args");
        if (options != null || files == null) {
            return options;   // not kept: the folders may not be known yet, and the extra costs nothing to read again
        }
        testOptionsKnown = true;
        File file = new File(files, "en_args.txt");
        File used = new File(files, "en_args.used");
        if (!file.isFile()) {
            used.delete();
            return null;
        }
        try {
            testOptionsRead = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
        if (java.util.Arrays.asList(testOptionsRead.split("\\s+")).contains("--en.once=1")) {
            boolean gone = file.delete();
            try {
                Files.write(used.toPath(), "1".getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) { }
            android.util.Log.i(TAG, "test options: read once, file " + (gone ? "removed" : "COULD NOT BE REMOVED"));
        } else {
            used.delete();
        }
        return testOptionsRead;
    }

    /** Per game: the switch that brings back the game's own motion blur in cutscenes only (each game session's). */
    private static final java.util.Map<String, String> CINEMATIC_BLUR = new java.util.HashMap<>();
    static {
        CINEMATIC_BLUR.put("gow2", "EN_GOW2_MOTION_BLUR=play-off");   // Gears 2 session, 2026-12-04 (c3cedc2)
        CINEMATIC_BLUR.put("gowj", "EN_GOWJ_MOTION_BLUR=play-off");   // Judgment session, 2026-12-04 (in-engine only; Bink keeps its own)
        CINEMATIC_BLUR.put("gow3", "EN_GOW3_MOTION_BLUR=cutscenes");  // Gears 3 session, 2026-12-04 (64f0776)
        CINEMATIC_BLUR.put("gow1", "EN_GOW1_MOTION_BLUR=cinematic");  // Gears 1 session, 2026-12-04 (library 15:36)
    }

    /**
     * Per game: the switch that brings bot teammates into Horde (the games' own Versus bots, on the player's team).
     * A game is listed here once its library knows the switch; the launcher offers the choice for these games only.
     */
    public static final java.util.Map<String, String> HORDE_BOTS = new java.util.HashMap<>();
    static {
        HORDE_BOTS.put("gow3", "EN_GOW3_HORDE_BOTS=1");   // Gears 3 session, 2026-12-23 (horde_bots.cpp)
        HORDE_BOTS.put("gow2", "EN_GOW2_HORDE_BOTS=1");   // Gears 2 session, 2026-12-23 (05d25ad)
    }

    /**
     * Per game: the switch that tells the game a second player is signed in. The runtime signs in one player only, so
     * without it a game that wants two for split-screen stops at "sign in" (a player's report, 2026-12-26).
     * A game is listed here once its library knows the switch.
     */
    private static final java.util.Map<String, String> SECOND_PLAYER = new java.util.HashMap<>();
    static {
        SECOND_PLAYER.put("gow1", "EN_GOW1_SECOND_PLAYER");   // Gears 1 session, 2026-12-23 (perf_hooks.cpp)
    }

    /** Split-screen on: each controller is a player (getArguments), and the game hears that player 2 is there. */
    private boolean splitScreen() {
        return "1".equals(extra("en.split_pads")) && !touchShared;
    }

    /** After touchShared is known and before native code starts. A test option that names the switch keeps its say. */
    private void signInSecondPlayer() {
        String name = SECOND_PLAYER.get(game);
        if (name == null || !splitScreen() || System.getenv(name) != null) return;
        // Only with a second controller there: a game with two players signed in refuses single player ("too many
        // players signed in", seen in Gears 1 2026-12-26), and the setting may have been left on.
        int pads = allPads();
        if (pads < 2) {
            android.util.Log.i(TAG, "split-screen: on, but " + pads + " controller(s); player 2 not signed in");
            return;
        }
        try {
            android.system.Os.setenv(name, "1", true);
            android.util.Log.i(TAG, "split-screen: player 2 signed in for " + game);
        } catch (android.system.ErrnoException e) {
            android.util.Log.w(TAG, "Could not sign in player 2: " + e);
        }
    }

    // "--en.env=NAME=VALUE" among the pack's arguments or the test options sets an environment
    // variable before any native code starts (test options last, so they win); getArguments()
    // does not pass these on to the game, whose settings parser does not know them.
    private void applyEnvironmentOptions() {
        ArrayList<String> tokens = new ArrayList<String>(packArguments);
        // The player's "Cinematic motion blur" choice (launcher extra "en.cinematic_blur" = "1"): the game's own
        // motion blur in real cutscenes only. Off everywhere otherwise (owner, 2026-12-04). After the pack's own
        // arguments, so it wins over their default; before the test options, so a test can still choose.
        if ("1".equals(extra("en.cinematic_blur"))) {
            String blur = CINEMATIC_BLUR.get(game);
            if (blur != null) tokens.add("--en.env=" + blur);
        }
        // The player's "Horde bot teammates" choice (launcher extra "en.horde_bots" = "1"), same order as above.
        if ("1".equals(extra("en.horde_bots"))) {
            String bots = HORDE_BOTS.get(game);
            if (bots != null) tokens.add("--en.env=" + bots);
        }
        // "en.spanish": which Spanish Gears of War takes when the disc has both (SpanishText).
        String region = SpanishText.region(game, extra("en.spanish"));
        if (region != null) tokens.add("--en.env=" + SpanishText.REGION + "=" + region);
        // The last start died while it prepared its shaders on a Mali: the plainer start (StartCrash).
        if (StartCrash.plainStart(this, files, runtimeBuild, driverFolder == null)) {
            tokens.addAll(java.util.Arrays.asList(StartCrash.switches(game)));
            android.util.Log.i(TAG, "plain shader start for " + game + " after a crash in the preparation");
        }
        String options = testOptions();
        if (options != null) {
            tokens.addAll(java.util.Arrays.asList(options.trim().split("\\s+")));
        }
        for (String token : tokens) {
            if (!token.startsWith("--en.env=")) {
                continue;
            }
            String pair = token.substring("--en.env=".length());
            int eq = pair.indexOf('=');
            if (eq > 0) {
                try {
                    android.system.Os.setenv(pair.substring(0, eq), pair.substring(eq + 1), true);
                } catch (android.system.ErrnoException e) {
                    android.util.Log.w(TAG, "Could not set " + pair + ": " + e);
                }
            }
        }
    }

    // The driver pack, when there is one and the start does not ask for the device's own driver
    // ("--en.driver=stock"). The runtime's loader reads these two variables and falls back to
    // the device's driver when the libraries do not load.
    private void selectDriver() {
        String options = testOptions();
        if (driverFolder == null || (options != null && options.contains("--en.driver=stock"))) {
            return;
        }
        if (!new File(driverFolder, "libvulkan_freedreno.so").isFile()
                || !new File(hookFolder, "libadrenotools.so").isFile()) {
            android.util.Log.w(TAG, "Driver pack without a driver; using the device's own");
            return;
        }
        try {
            android.system.Os.setenv("EMERGENCE_DRIVER_DIR", driverFolder.getAbsolutePath(), true);
            android.system.Os.setenv("EMERGENCE_DRIVER_HOOK_DIR", hookFolder.getAbsolutePath(), true);
        } catch (android.system.ErrnoException e) {
            android.util.Log.w(TAG, "Could not select the driver pack: " + e);
        }
    }

    @Override
    public void loadLibraries() {
        if (!configured) {
            throw new UnsatisfiedLinkError("the game was started without its packs");
        }
        // By absolute path, dependencies first: each library's own dependencies are then already
        // in the process and are matched by name. The runtime finds its remaining modules beside
        // its own base library.
        for (String name : loadOrder) {
            File library = findLibrary(name);
            if (library == null) {
                throw new UnsatisfiedLinkError(name + " is in none of the packs");
            }
            System.load(library.getAbsolutePath());
        }
        // The runtime opens the driver loader by its bare name; loaded here, that finds it.
        File loader = hookFolder == null ? null : new File(hookFolder, "libadrenotools.so");
        if (loader != null && loader.isFile()) {
            System.load(loader.getAbsolutePath());
        }
        android.util.Log.i(TAG, game + ": " + loadOrder.size() + " libraries loaded from the packs");
    }

    // The surface view that tells the runtime when Android takes the surface away and gives a
    // new one (leaving the game for Home, Settings or sleep, and coming back): see EnSurface.
    @Override
    protected org.libsdl.app.SDLSurface createSDLSurface(android.content.Context context) {
        return new EnSurface(context, configured ? findLibrary("librexgpu.so") : null, frameRate, screenRate);
    }

    @Override
    protected String getMainSharedObject() {
        File library = configured ? findLibrary(loadOrder.get(loadOrder.size() - 1)) : null;
        return library == null ? "" : library.getAbsolutePath();
    }

    @Override
    protected String getMainFunction() {
        return entry;
    }

    /**
     * Keys for the engine's keyboard-and-mouse pad, after Gears 5 on PC (design/research-multiplayer-keyboard-polish):
     * WASD move, mouse looks (arrows too), Space cover/run (A), right mouse aims (LT), left mouse fires (RT), middle
     * mouse or Z zooms (right stick press), R reloads (RB), F melee (B), E action/pick up (X), C or V (Y), Q (LB),
     * 1-4 the D-pad weapon slots, Tab scoreboard (Back), Esc or Enter pause (Start). Shift and Ctrl cannot be
     * bound on their own (the engine treats them as modifiers only), so LB is on Q. All four games share it.
     */
    private static final String[][] KEYBOARD_LAYOUT = {
        {"a", "Space"}, {"b", "F"}, {"x", "E"}, {"y", "C,V"},
        {"left_shoulder", "Q"}, {"right_shoulder", "R"},
        {"left_trigger", "RMB"}, {"right_trigger", "LMB"},
        {"lstick_press", "X"}, {"rstick_press", "MMB,Z"},
        {"back", "Tab"}, {"start", "Escape,Return"}, {"guide", ""},
        {"dpad_up", "1"}, {"dpad_right", "2"}, {"dpad_down", "3"}, {"dpad_left", "4"},
        {"lstick_up", "W"}, {"lstick_down", "S"}, {"lstick_left", "A"}, {"lstick_right", "D"},
        {"rstick_up", "Up"}, {"rstick_down", "Down"}, {"rstick_left", "Left"}, {"rstick_right", "Right"},
    };

    /** A real keyboard: external, letters on it, not a controller (the Thor's pad reports a keyboard too). */
    private static boolean keyboardConnected() {
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (d == null || d.isVirtual()) continue;
            int src = d.getSources();
            boolean pad = (src & android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD
                    || (src & android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK;
            if (!pad && d.getKeyboardType() == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC
                    && (android.os.Build.VERSION.SDK_INT < 29 || d.isExternal())) return true;
        }
        return false;
    }

    /** Physical gamepads plugged in or paired (external), by vendor and product so one pad listed twice counts once. */
    private static int externalPads() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (d == null || d.isVirtual() || android.os.Build.VERSION.SDK_INT < 29 || !d.isExternal()) continue;
            int src = d.getSources();
            if ((src & android.view.InputDevice.SOURCE_GAMEPAD) != android.view.InputDevice.SOURCE_GAMEPAD
                    && (src & android.view.InputDevice.SOURCE_JOYSTICK) != android.view.InputDevice.SOURCE_JOYSTICK) continue;
            seen.add(d.getVendorId() + ":" + d.getProductId() + ":" + d.getDescriptor());
        }
        return seen.size();
    }

    /** Every physical gamepad, built-in ones too (they may or may not call themselves external); one listed twice counts once. */
    private static int allPads() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int id : android.view.InputDevice.getDeviceIds()) {
            android.view.InputDevice d = android.view.InputDevice.getDevice(id);
            if (d == null || d.isVirtual() || !TouchConfig.pad(d)) continue;
            seen.add(d.getVendorId() + ":" + d.getProductId() + ":" + d.getDescriptor());
        }
        return seen.size();
    }

    @Override
    protected String[] getArguments() {
        ArrayList<String> args = new ArrayList<String>();
        for (String argument : packArguments) {
            if (argument.startsWith("--en.env=")) {
                continue;  // applied as an environment variable (applyEnvironmentOptions)
            }
            if (argument.startsWith("--en.sustained=")) {
                continue;  // a switch of the host itself (sustainedPerformance), unknown to the game
            }
            args.add(argument.replace("${files}", files.getAbsolutePath())
                .replace("${game_root}", gameRoot.getAbsolutePath())
                .replace("${cache}", new File(files, "cache").getAbsolutePath())
                .replace("${pack}", packFolders.get(0).getAbsolutePath()));
        }
        String player = extra("en.player_name");
        if (player != null && player.matches("[A-Za-z][A-Za-z0-9]*( [A-Za-z0-9]+)*") && player.length() <= 15) {
            args.add("--kernel.user_name=" + player);
        }
        // "en.language": the player's language from the launcher, as a lowercase tag. It becomes
        // the console language the game asks for (XLanguage id). Absent or unknown: English.
        // Czech and Hungarian are not here: the console has no language id for them, and how
        // a game picks them (console locale) is not supported yet.
        String language = extra("en.language");
        if (language != null) {
            String[][] ids = {{"en", "1"}, {"ja", "2"}, {"de", "3"}, {"fr", "4"}, {"es", "5"}, {"it", "6"},
                              {"ko", "7"}, {"zh", "8"}, {"pt", "9"}, {"pl", "11"}, {"ru", "12"},
                              {"sv", "13"}, {"tr", "14"}, {"no", "15"}, {"nl", "16"}};
            for (String[] id : ids) {
                if (id[0].equals(language)) {
                    args.add("--kernel.user_language=" + id[1]);
                }
            }
        }
        String spain = SpanishText.argument(game, extra("en.spanish"));   // which Spanish, when the disc has both
        if (spain != null) args.add(spain);
        // "en.graphics": the player's graphics quality from the launcher (its Graphics class picks it for the device
        // unless they chose). High is the full picture the games were tested with: nothing is added. Medium and Low
        // reduce from there; today that is texture filtering (anisotropic 2x / 1x; the engine's own is 4x), and
        // further reductions belong here as the engine and the games offer them. Before the test options, so a test
        // can still override it. Nothing here may touch anti-aliasing or the shader path (the shadow fix depends on
        // them), and anything that changes a cutscene's look must pass a frame-by-frame check first.
        String graphics = extra("en.graphics");
        String frameArgument = FrameRate.argument(frameRate, runtimeBuild);
        if (frameArgument != null) args.add(frameArgument);
        if ("medium".equals(graphics)) {
            args.add("--gpu.anisotropic_override=2");
        } else if ("low".equals(graphics)) {
            args.add("--gpu.anisotropic_override=1");
        }
        // "en.screen_fit": how the 16:9 picture meets a screen of another shape (the launcher's Settings > Picture).
        // fit: the engine's default, whole picture with bars. zoom: overscan cut-off on, so up to the 10% edge the
        // games keep clear of their HUD (the engine's 90% safe area) is trimmed before any bar is drawn. stretch:
        // no bars, the picture is scaled to the whole screen. Presentation only: nothing the game draws changes.
        String options = testOptions();
        String fit = extra("en.screen_fit");
        if ("zoom".equals(fit)) {
            args.add("--gpu.xenos.present_allow_overscan_cutoff=true");
        } else if ("stretch".equals(fit)) {
            args.add("--gpu.xenos.present_letterbox=false");
        }
        // Keyboard and mouse (owner, 2026-12-09: "Add keyboard for all games"): with a real keyboard plugged in or
        // paired, the engine's keyboard-and-mouse pad goes on with a layout after Gears 5 on PC, and the mouse looks
        // around. It joins the controller on player 1, so both work at once. Without one nothing changes, so
        // controller players are untouched. (The Thor lists its own "virtual mouse", so a mouse alone does not count.)
        // Test runs: "--en.keyboard=1" in the test options switches it on without a keyboard.
        boolean forced = options != null && options.contains("--en.keyboard=1");
        if (forced || keyboardConnected()) {
            android.util.Log.i(TAG, "keyboard and mouse on" + (forced ? " (test options)" : ""));
            args.add("--hid.mnk_mode=true");
            args.add("--hid.mnk_mouse=true");
            for (String[] bind : KEYBOARD_LAYOUT) args.add("--hid.keybind_" + bind[0] + "=" + bind[1]);
        }
        // Controllers: a handheld can list its built-in pad as more than one device, and the game listens to player 1
        // only, so the pad that works may be the one it ignores (a Konkr Pocket FIT, 2026-12-14: "not recognizing my
        // controller", stuck on the menu). Built-in pads report themselves as external (the Thor's "Odin Controller"
        // does), so counting cannot tell them from a second player's. Every pad feeds player 1 (the engine's shared
        // pads) unless the player turned on split-screen in the launcher (Settings > Playing).
        boolean split = splitScreen();
        if (!split) args.add("--hid.shared_pads=true");
        android.util.Log.i(TAG, "controllers: " + externalPads() + " external, " + (split ? "one player each (split-screen on)" : "all feed player 1"));
        // Every game logs each frame over 50 ms with its cause (SDK patch 0027): any session played on a test
        // device, in any of the four games, leaves a record to work from without setting anything up first. It
        // only writes on a slow frame. Test options can still override it (=0 turns it off).
        args.add("--gpu.vulkan.hitch_log_ms=50");
        if (options != null) {
            for (String token : options.trim().split("\\s+")) {
                if (token.startsWith("--") && !token.startsWith("--en.driver=") && !token.startsWith("--en.env=")
                        && !token.startsWith("--en.sustained=") && !token.startsWith("--en.render_scale=")
                        && !token.startsWith("--en.keyboard=") && !token.startsWith("--en.once=")) {
                    args.add(token);
                }
            }
        }
        return args.toArray(new String[0]);
    }

    /**
     * A crash in this process's Java (not the game's own code) reached the project as "crash" and nothing else.
     * Before the process dies, the exception's class, message and top frames go to logs/java_crash.txt, which the
     * launcher puts in the crash report it offers. Android's own handler still runs after, so the crash is recorded
     * as before.
     */
    private void keepJavaCrash() {
        final File out = new File(files, "logs/java_crash.txt");
        final Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringBuilder s = new StringBuilder();
                    for (Throwable x = e; x != null && s.length() < 1500; x = x.getCause()) {
                        s.append(x.getClass().getName()).append(": ").append(x.getMessage()).append('\n');
                        StackTraceElement[] st = x.getStackTrace();
                        for (int i = 0; i < Math.min(8, st.length); i++) s.append("  at ").append(st[i]).append('\n');
                    }
                    Files.write(out.toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
                } catch (IOException | RuntimeException | OutOfMemoryError ignored) {}
                if (next != null) next.uncaughtException(t, e);
            }
        });
    }

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        try {
            configure();
            configureFrameRate();
            keepJavaCrash();
            applyEnvironmentOptions();
            screenRate = ScreenRate.start(this, System.getenv(ScreenRate.SWITCH));
            selectDriver();
            // A leftover from a start that was killed half way would show a stuck bar. StartCrash has read it by now
            // (applyEnvironmentOptions).
            new File(files, "cache/shaders/startup_progress.txt").delete();
            new File(files, "cache/shaders/startup_done").delete();   // last run's first-frame marker (SDK 0048)
        } catch (IOException e) {
            android.util.Log.e(TAG, "Cannot start: " + e.getMessage());
        }
        // A save the player brought in that cannot be read (a damaged or very large package) used to end this process
        // here, before the game, and again at every start since the inbox was kept (seven crash reports in 17 minutes
        // from one handheld on 0.5.3, 2026-12-10, both drivers; the likeliest cause, not proven). Now it is put aside
        // and the game starts without it.
        if (configured) {
            try {
                importSaves();
            } catch (RuntimeException | OutOfMemoryError e) {
                android.util.Log.e(TAG, "Save import failed, inbox put aside: " + e);
                File inbox = new File(files, "saves-in");
                File failed = new File(files, "saves-in-failed/"
                    + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()));
                failed.getParentFile().mkdirs();
                if (inbox.isDirectory() && !inbox.renameTo(failed)) deleteTree(inbox);
            }
        }
        // Keep player 1 stable when touch and a physical controller take turns. Handheld Auto and Off
        // preserve the existing split-screen setting and do not register an unused virtual pad.
        TouchConfig touchConfig = TouchConfig.read(getIntent());
        touchShared = touchConfig.available(this);
        // Split-screen with two controllers there: touch on Auto steps aside, or it would keep every pad on player 1.
        if (touchShared && touchConfig.mode == TouchPolicy.AUTO && "1".equals(extra("en.split_pads")) && allPads() >= 2) touchShared = false;
        org.libsdl.app.TouchPad.prepare(touchShared);
        signInSecondPlayer();
        super.onCreate(savedInstanceState);
        // Game rumble on the handheld's own motor when the built-in pad has none (SDL's onCreate set up its handler).
        try { org.libsdl.app.EnHaptics.install(this); } catch (RuntimeException | LinkageError e) {
            android.util.Log.w(TAG, "rumble fallback not installed: " + e);
        }
        if (!configured) {
            finish();
            return;
        }
        useWholeScreen();
        sustainedPerformance();
        startProgressOverlay();
        touch = new TouchControls(this, touchConfig, touchShared || !"1".equals(extra("en.split_pads")), this::openSessionPanel);
        addContentView(touch, new android.view.ViewGroup.LayoutParams(-1, -1));
        touch.requestApplyInsets();
        startWatching();
        perfHud(PerfHud.mode(extra(PerfHud.EXTRA)));
    }

    // ---- the performance overlay (PerfHud; Settings > In game, and the session panel) ----

    private PerfHud hud;
    private final long startedAt = System.currentTimeMillis();

    private void perfHud(int mode) {
        if (hud == null) {
            if (mode == PerfHud.OFF) return;
            hud = new PerfHud(this, frameRate);
            int edge = Math.round(10 * getResources().getDisplayMetrics().density);
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP | android.view.Gravity.START);
            lp.setMargins(edge, edge, 0, 0);
            addContentView(hud, lp);
            android.util.Log.i(TAG, "Performance overlay: " + (mode == PerfHud.FULL ? "full" : mode == PerfHud.LITE ? "lite" : "frame rate"));
        }
        hud.setMode(mode);
        if (mode == PerfHud.OFF) hud.stop();
        else hud.watch(new File(files, "logs"), game, startedAt);
    }

    // "--en.sustained=1" among the pack's arguments or the test options: ask Android for sustained performance on the
    // game window, which trades the first minutes' peak clocks for a level the device can hold without throttling
    // (Gears 2 measured fps sinking minute by minute at 95 °C, e.g. 28.6 -> 25.5 in Intervention). Off by default
    // until a long A/B on the Thor shows a better floor. Never passed on to the game (getArguments skips --en.*
    // switches of the host).
    private boolean hostSwitch(String name) {
        ArrayList<String> tokens = new ArrayList<String>(packArguments);
        String options = testOptions();
        if (options != null) {
            tokens.addAll(java.util.Arrays.asList(options.trim().split("\\s+")));
        }
        String on = null;
        for (String token : tokens) {
            if (token.startsWith("--" + name + "=")) {
                on = token.substring(name.length() + 3);   // the last one wins: test options come after the pack's
            }
        }
        return "1".equals(on) || "true".equals(on);
    }

    private void sustainedPerformance() {
        if (!hostSwitch("en.sustained")) {
            return;
        }
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        boolean supported = pm != null && pm.isSustainedPerformanceModeSupported();
        if (supported) {
            getWindow().setSustainedPerformanceMode(true);
        }
        android.util.Log.i(TAG, "Sustained performance mode: " + (supported ? "on" : "not supported by this device"));
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        if (!hasFocus && touch != null) touch.resume(false);
        if (!hasFocus && gyro != null) gyro.stop();
        if (!hasFocus) {
            // Android ends a held stick with a cancel, which SDL ignores: the game kept walking, turning or firing
            // until the pad was touched again. Before super: SDL drops input once it knows the focus is gone.
            android.util.Log.i(TAG, "The game's window lost the controller" + (sessionPanelOpen ? " (session panel)" : ""));
            letGoOfQuickKeys();
            try { org.libsdl.app.SDLControllerManager.releaseAll(); } catch (RuntimeException | LinkageError e) {
                android.util.Log.w(TAG, "held input not released: " + e);
            }
            if (remap != null) remap.reset();
        }
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            useWholeScreen();
            if (touch != null) touch.resume(!sessionPanelOpen && loading == null);
            if (gyro != null && !sessionPanelOpen && (touch == null || !touch.editing())) gyro.start();
        }
    }

    // Landscape only, never portrait, whatever SDL asks for once the game window exists. Either landscape side by the
    // tilt sensor, like the launcher, so a phone in a clip-on controller can be held whichever way up (owner,
    // 2026-12-10; until 0.6.1 it was one side only, owner 2026-12-03).
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    // Use the whole screen: without this the system keeps a strip for the hidden status bar.
    private void useWholeScreen() {
        android.view.Window window = getWindow();
        if (window == null) {
            return;
        }
        android.view.WindowManager.LayoutParams params = window.getAttributes();
        params.layoutInDisplayCutoutMode =
            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        window.setAttributes(params);
        window.setDecorFitsSystemWindows(false);
        android.view.WindowInsetsController controller = window.getInsetsController();
        if (controller != null) {
            controller.hide(android.view.WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(
                android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    // ---- session panel -------------------------------------------------------------------

    // Android never gives the system Home key to an app, so the panel opens on the controller's
    // Mode button, where the device delivers one, and on Back. This activity is paused under the
    // panel and stays visible. Result 2: the player chose to end the session.
    private final HashSet<Integer> loggedKeys = new HashSet<Integer>();
    private boolean sessionPanelOpen = false;

    private void openSessionPanel() {
        if (sessionPanelOpen) {
            return;
        }
        if (touch != null) touch.resume(false);
        if (gyro != null) gyro.stop();
        android.content.Intent intent =
            new android.content.Intent("org.emergencenative.frontend.SESSION_OVERLAY")
                .setPackage(getPackageName())
                .putExtra("game", game)
                .putExtra("en.touch.allowed", touchShared || !"1".equals(extra("en.split_pads")));
        try {
            startActivityForResult(intent, REQUEST_SESSION_PANEL);
            sessionPanelOpen = true;
            EnSurface.panel(true);   // the game pauses under the panel, as it does under the console's guide
        } catch (android.content.ActivityNotFoundException e) {
            android.util.Log.i(TAG, "No session panel: " + e.getMessage());
            if (touch != null) touch.resume(loading == null);
            if (gyro != null) gyro.start();
        }
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        int code = event.getKeyCode();
        if (touch != null && TouchConfig.pad(event.getDevice()) && event.getAction() == android.view.KeyEvent.ACTION_DOWN) touch.controller(event.getDeviceId());
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && loggedKeys.add(code)) {
            // Once per key code: what this device's buttons deliver.
            android.util.Log.i(TAG, "key " + android.view.KeyEvent.keyCodeToString(code) + " (" + code
                + ") scan " + event.getScanCode() + " source 0x" + Integer.toHexString(event.getSource())
                + " device " + (event.getDevice() != null ? event.getDevice().getName() : "?"));
        }
        if (code == android.view.KeyEvent.KEYCODE_BUTTON_MODE || code == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) {
                openSessionPanel();
            }
            return true;  // never passed on: Back must not close the game by itself
        }
        // Quick keys (owner, 2026-12-04; any buttons since 2026-12-26): QuickChord decides what the game may see.
        boolean down = event.getAction() == android.view.KeyEvent.ACTION_DOWN;
        if (down || event.getAction() == android.view.KeyEvent.ACTION_UP) {
            boolean held = chord().held();
            boolean taken = chord().key(event, QuickPad.id(event), down, event.getRepeatCount());
            if (held && !chord().held()) catchUpWithSticks();
            if (taken) return true;
        }
        return keyToGame(event);
    }

    // ---- the player's own buttons (PadMap; Settings > In game > Buttons) ----------------

    private PadMap padMap;      // null: every button as the game expects it, and nothing below does anything
    private PadRemap remap;
    private boolean padRead;
    private android.view.KeyEvent padFrom;   // the key event being translated, while it is
    private int padDevice;
    private long padTime;
    private final float[] padTriggers = new float[2];
    /** Per pad: its last stick-and-trigger event as it came, before the triggers were rewritten. */
    private final android.util.SparseArray<android.view.MotionEvent> padLast = new android.util.SparseArray<android.view.MotionEvent>();

    private PadRemap remap() {
        if (padRead) return remap;
        padRead = true;
        PadMap m = PadMap.parse(extra(PadMap.EXTRA));
        if (!m.isStandard()) {
            padMap = m;
            remap = new PadRemap(m);
            android.util.Log.i(TAG, "Buttons " + m);
        }
        return remap;
    }

    private final PadRemap.Out padOut = new PadRemap.Out() {
        @Override public void button(int button, boolean down) {
            int code = PadMap.key(button), action = down ? android.view.KeyEvent.ACTION_DOWN : android.view.KeyEvent.ACTION_UP;
            android.view.KeyEvent from = padFrom;
            android.view.KeyEvent event = from != null && from.getKeyCode() == code && from.getAction() == action && from.getDeviceId() == padDevice ? from
                    : new android.view.KeyEvent(padTime, padTime, action, code, 0, 0, padDevice, 0, 0, android.view.InputDevice.SOURCE_GAMEPAD);
            GameHostActivity.super.dispatchKeyEvent(event);
        }
        @Override public void triggers() { triggersToGame(padDevice, padTime); }
    };

    /**
     * The pad the game should hear this from. A back paddle can be a device of its own that is no game pad (a small
     * keyboard): what it presses is sent as coming from the pad that was used last.
     */
    private int padFor(int device) {
        try {
            if (org.libsdl.app.SDLControllerManager.isDeviceSDLJoystick(device)) return lastPad = device;
            if (lastPad != 0) return lastPad;
            for (int id : android.view.InputDevice.getDeviceIds()) if (org.libsdl.app.SDLControllerManager.isDeviceSDLJoystick(id)) return lastPad = id;
        } catch (RuntimeException | LinkageError ignored) {}
        return device;
    }
    private int lastPad;

    /** A key on its way to the game (straight, or let through by the quick keys). */
    private boolean keyToGame(android.view.KeyEvent event) {
        PadRemap r = remap();
        int action = event.getAction();
        if (r == null || (action != android.view.KeyEvent.ACTION_DOWN && action != android.view.KeyEvent.ACTION_UP)) return super.dispatchKeyEvent(event);
        int id = QuickPad.id(event), own = PadMap.index(id);
        int device = padFor(event.getDeviceId());
        boolean axes = QuickPad.axisTriggers(android.view.InputDevice.getDevice(device));
        if (padMap.target(id) < 0 && !(axes && (own == PadMap.LT || own == PadMap.RT))) return super.dispatchKeyEvent(event);
        // A held key's repeats say nothing new to a game.
        if (action == android.view.KeyEvent.ACTION_DOWN && event.getRepeatCount() > 0) return true;
        padFrom = event; padDevice = device; padTime = event.getEventTime();
        r.key(id, action == android.view.KeyEvent.ACTION_DOWN, axes, padOut);
        padFrom = null;
        return true;
    }

    /** A stick-and-trigger event with the triggers as the map makes them. Null: this one goes as it is. */
    private android.view.MotionEvent retriggered(android.view.MotionEvent event) {
        PadRemap r = remap();
        if (r == null || !padMap.touchesTriggers() || !QuickPad.isStick(event)) return null;
        int device = event.getDeviceId();
        android.view.MotionEvent old = padLast.get(device);
        if (old != event) {
            if (old != null) old.recycle();
            padLast.put(device, android.view.MotionEvent.obtain(event));
        }
        padFrom = null; padDevice = device; padTime = event.getEventTime();
        r.triggers(QuickPad.lt(event), QuickPad.rt(event), padTriggers, padOut);
        return QuickPad.withTriggers(event, padTriggers[0], padTriggers[1]);
    }

    /** A button that presses a trigger went down or up: the game is told where the triggers are now. */
    private void triggersToGame(int device, long time) {
        android.view.MotionEvent last = padLast.get(device), made = last == null ? QuickPad.rest(device, time) : null;
        android.view.MotionEvent from = last != null ? last : made;
        // SDL takes an axis's first value for its rest: a pad that has sent none yet shows its triggers at rest first,
        // or the first press of a button that is a trigger would be lost (2026-12-27).
        if (made != null) { super.dispatchGenericMotionEvent(made); padLast.put(device, android.view.MotionEvent.obtain(made)); }
        remap.triggers(QuickPad.lt(from), QuickPad.rt(from), padTriggers, padOut);
        android.view.MotionEvent sent = QuickPad.withTriggers(from, padTriggers[0], padTriggers[1]);
        super.dispatchGenericMotionEvent(sent);
        if (gyro != null) gyro.afterMotion(sent);
        sent.recycle();
        if (made != null) made.recycle();
    }

    private final QuickKeys quick = new QuickKeys(this);
    private final android.os.Handler chordHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private QuickChord<android.view.KeyEvent> chord;

    /** The player's quick keys, from the launcher (Settings > In game > Quick keys); the standard ones without it. */
    private QuickChord<android.view.KeyEvent> chord() {
        if (chord != null) return chord;
        final QuickBinds binds = QuickBinds.parse(extra(QuickBinds.EXTRA));
        android.util.Log.i(TAG, "Quick keys " + binds + (binds.isStandard() ? " (standard)" : ""));
        final Runnable[] later = new Runnable[3];
        chord = new QuickChord<android.view.KeyEvent>(binds, new QuickChord.Host<android.view.KeyEvent>() {
            @Override public void send(android.view.KeyEvent event, boolean down) {
                int want = down ? android.view.KeyEvent.ACTION_DOWN : android.view.KeyEvent.ACTION_UP;
                keyToGame(event.getAction() == want ? event : android.view.KeyEvent.changeAction(event, want));
            }
            @Override public void step(int role) {
                if (role == QuickBinds.BRIGHT_UP || role == QuickBinds.BRIGHT_DOWN) quick.brightness(role == QuickBinds.BRIGHT_UP ? 1 : -1);
                else quick.volume(role == QuickBinds.VOLUME_UP ? 1 : -1);
            }
            @Override public void after(int what, long ms) { chordHandler.postDelayed(later[what], ms); }
            @Override public void cancel(int what) { chordHandler.removeCallbacks(later[what]); }
        });
        for (int i = 0; i < later.length; i++) {
            final int what = i;
            later[i] = new Runnable() { @Override public void run() { chord.later(what); } };
        }
        return chord;
    }

    /** Per pad: what is pushed on it, and its last event the game was not given. */
    private final android.util.SparseIntArray padPushes = new android.util.SparseIntArray();
    private final android.util.SparseArray<android.view.MotionEvent> padWaiting = new android.util.SparseArray<android.view.MotionEvent>();

    /** While the held key is down nothing from the sticks, D-pad or triggers reaches the game; a push that is a quick key steps. */
    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent event) {
        if (touch != null && TouchControls.used(event)) touch.controller(event.getDeviceId());
        if (!QuickPad.isStick(event)) return motionToGame(event);
        int pad = event.getDeviceId(), all = 0;
        padPushes.put(pad, QuickPad.pushed(event, padPushes.get(pad)));
        for (int i = 0; i < padPushes.size(); i++) all |= padPushes.valueAt(i);
        if (chord().motion(all)) {
            android.view.MotionEvent old = padWaiting.get(pad);
            if (old != null) old.recycle();
            padWaiting.put(pad, android.view.MotionEvent.obtain(event));
            return true;
        }
        int ours = chord().ourPushes();
        if (ours == 0) return motionToGame(event);
        // The held key was let go first and a quick key is still pushed: the game sees that one at rest.
        android.view.MotionEvent rested = QuickPad.without(event, ours);
        boolean taken = motionToGame(rested);
        rested.recycle();
        return taken;
    }

    private boolean motionToGame(android.view.MotionEvent event) {
        android.view.MotionEvent mapped = retriggered(event);   // the player's own buttons, where a trigger is among them
        if (mapped == null) {
            boolean taken = super.dispatchGenericMotionEvent(event);
            if (gyro != null) gyro.afterMotion(event);
            return taken;
        }
        boolean taken = super.dispatchGenericMotionEvent(mapped);
        if (gyro != null) gyro.afterMotion(mapped);
        mapped.recycle();
        return taken;
    }

    /** The held key was let go: the game learns where the sticks are now. One let go meanwhile stayed pushed for it. */
    private void catchUpWithSticks() {
        for (int i = 0; i < padWaiting.size(); i++) {
            android.view.MotionEvent event = padWaiting.valueAt(i), rested = QuickPad.without(event, chord().ourPushes());
            motionToGame(rested);
            rested.recycle();
            event.recycle();
        }
        padWaiting.clear();
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        if (touch != null && touch.touch(event)) return true;
        return super.dispatchTouchEvent(event);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SESSION_PANEL) {
            return;
        }
        sessionPanelOpen = false;
        if (data != null && data.hasExtra(TouchConfig.PREFIX + "mode") && touch != null) {
            touch.apply(TouchConfig.read(data));
            editTouchOnResume = data.getBooleanExtra(TouchConfig.PREFIX + "edit", false);
        }
        if (resultCode != RESULT_END_SESSION) EnSurface.panel(false);
        if (data != null && data.hasExtra(PerfHud.EXTRA)) perfHud(PerfHud.mode(data.getStringExtra(PerfHud.EXTRA)));
        // Gyro aim tuned in the panel: the new mode and sensitivity take over as the game resumes (onResume).
        if (data != null && data.hasExtra("en.gyro_aim")) {
            gyroMode = data.getStringExtra("en.gyro_aim");
            gyroGain = data.getStringExtra("en.gyro_gain");
            if (gyro != null) { gyro.stop(); gyro = null; }
            android.util.Log.i(TAG, "Gyro aim from the panel: " + gyroMode + " gain " + gyroGain);
        }
        if (resultCode == RESULT_TEST_UNLOCK) {
            // Test builds: "Test achievement card" in the panel. Shown once the panel has slid away, at this
            // game's notice position, exactly as an unlock from the game would be (id -1: any of its achievements).
            getWindow().getDecorView().postDelayed(new Runnable() {
                @Override
                public void run() {
                    // Through the same door as a real unlock: with a second screen the launcher's card there shows it
                    // (achievement -1 = a sample), and only if it does not answer does the card come up over the game.
                    sendBroadcast(new android.content.Intent(ACTION_UNLOCKED).setPackage(getPackageName())
                        .putExtra("game", game).putExtra("achievement", -1));
                    unlockOnce(-1);
                }
            }, 400);
            return;
        }
        if (resultCode == RESULT_END_SESSION) {
            android.util.Log.i(TAG, "End session chosen");
            // The game writes its checkpoint when it reaches one; there is nothing more to save
            // on request. Close the task and end the process at once, without the engine's own
            // shutdown: that shutdown sometimes crashed (SIGSEGV on the Thor, 2026-11-29) and the
            // launcher then offered a crash report for a session the player had ended. halt, not
            // exit: no shutdown hooks, no destructors of the native libraries. The driver's
            // pipeline cache for what was first drawn in this session is written first (at most
            // 2 s; SDK 0065), or the next start would compile all of it again.
            if (mSurface instanceof EnSurface) {
                ((EnSurface) mSurface).saveCaches(2000);
            }
            finishAndRemoveTask();
            Runtime.getRuntime().halt(0);
        }
    }

    // ---- saves the player brought in -----------------------------------------------------

    // The app puts saves from another emulator, a console or a backup into <files>/saves-in/,
    // laid out like the content folder: <TITLEID>/00000001/<save>/<file> with
    // <TITLEID>/Headers/00000001/<save>.header, or a console package as the single file
    // <TITLEID>/00000001/<name>, and optionally <TITLEID>.toml (achievement unlocks to merge).
    // They are taken in here, before the engine starts. Whatever is replaced is first moved to
    // <files>/user/before-import/<time>/. The inbox is emptied only when everything went in.
    private void importSaves() {
        File inbox = new File(files, "saves-in");
        if (titleId.isEmpty() || !inbox.isDirectory()) {
            return;
        }
        File content = new File(files, "user/" + CONTENT_USER);
        File aside = new File(files, "user/before-import/"
            + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()));
        ArrayList<File> found = new ArrayList<File>();
        collect(inbox, found);
        String prefix = inbox.getAbsolutePath() + "/";
        long started = System.currentTimeMillis() - 2000;
        int done = 0;
        try {
            for (File file : found) {
                String path = file.getAbsolutePath().substring(prefix.length());
                if (path.equals(titleId + ".toml")) {
                    mergeUnlocks(new File(files, "user/achievements/" + titleId + ".toml"),
                                 new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                } else if (!path.startsWith(titleId + "/")) {
                    continue;  // another game's: not ours to take
                } else if (path.matches(titleId + "/00000001/[^/]+") && isPackage(file)) {
                    importPackage(content, aside, file.getName(), Files.readAllBytes(file.toPath()));
                } else {
                    File target = new File(content, path);
                    if (target.isFile()) {
                        File kept = new File(aside, path);
                        kept.getParentFile().mkdirs();
                        if (!target.renameTo(kept)) {
                            throw new IOException("cannot move " + path + " aside");
                        }
                    }
                    target.getParentFile().mkdirs();
                    Files.copy(file.toPath(), target.toPath());
                }
                ++done;
            }
            renameGow1Checkpoint(content, aside, started);
        } catch (IOException e) {
            android.util.Log.w(TAG, "Save import stopped, inbox kept: " + e.getMessage());
            return;
        }
        deleteTree(inbox);
        android.util.Log.i(TAG, "Save import: " + done + " item(s) taken in");
    }

    // Gears of War keeps its checkpoint as 00000001/default_checkpoint.sav/<the first three letters of
    // the player's name> ("Use" for "User", "PLA" for "PLAYERONE") and opens only the file of the player
    // now playing. A checkpoint from another emulator or console carries that profile's letters, so it
    // was taken in but never opened: Continue loaded the player's old checkpoint instead (XenDroid
    // save, player report 2026-12-16). The newest file just taken in becomes this player's; the one it
    // replaces is moved aside like any other.
    private void renameGow1Checkpoint(File content, File aside, long started) throws IOException {
        if (!"4D5307D5".equalsIgnoreCase(titleId)) {
            return;
        }
        File folder = new File(content, titleId + "/00000001/default_checkpoint.sav");
        String player = extra("en.player_name");
        String name = player != null && player.matches("[A-Za-z][A-Za-z0-9]*( [A-Za-z0-9]+)*") && player.length() <= 15
            ? player : "User";
        String own = name.substring(0, Math.min(3, name.length()));
        File[] files = folder.listFiles();
        File newest = null;
        for (File f : files == null ? new File[0] : files) {
            if (f.isFile() && f.lastModified() >= started && (newest == null || f.lastModified() > newest.lastModified())) {
                newest = f;
            }
        }
        if (newest == null || newest.getName().equals(own)) {
            return;
        }
        File target = new File(folder, own);
        if (target.isFile()) {
            File kept = new File(aside, titleId + "/00000001/default_checkpoint.sav/" + own);
            if (kept.exists()) kept = new File(kept.getPath() + ".old");
            kept.getParentFile().mkdirs();
            if (!target.renameTo(kept)) {
                throw new IOException("cannot move the checkpoint " + own + " aside");
            }
        }
        if (!newest.renameTo(target)) {
            throw new IOException("cannot rename the checkpoint " + newest.getName());
        }
        android.util.Log.i(TAG, "Save import: checkpoint " + newest.getName() + " is now " + own);
    }

    private static void collect(File folder, ArrayList<File> out) {
        File[] entries = folder.listFiles();
        if (entries == null) {
            return;
        }
        java.util.Arrays.sort(entries);
        for (File entry : entries) {
            if (entry.isDirectory()) {
                collect(entry, out);
            } else {
                out.add(entry);
            }
        }
    }

    private static void deleteTree(File folder) {
        File[] entries = folder.listFiles();
        if (entries != null) {
            for (File entry : entries) {
                if (entry.isDirectory()) {
                    deleteTree(entry);
                } else {
                    entry.delete();
                }
            }
        }
        folder.delete();
    }

    private static boolean isPackage(File file) throws IOException {
        if (file.length() < 0x971A) {
            return false;
        }
        byte[] head = new byte[4];
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            if (in.read(head) != 4) {
                return false;
            }
        }
        String magic = new String(head, StandardCharsets.ISO_8859_1);
        return magic.equals("CON ") || magic.equals("LIVE") || magic.equals("PIRS");
    }

    private void importPackage(File content, File aside, String name, byte[] bytes) throws IOException {
        if (Stfs.titleId(bytes) != (int) Long.parseLong(titleId, 16)) {
            throw new IOException("package " + name + " belongs to another game");
        }
        if (name.length() > 41 || !name.matches("[A-Za-z0-9._ -]+")) {
            throw new IOException("package name " + name);
        }
        Map<String, byte[]> unpacked = Stfs.unpack(bytes);
        File folder = new File(content, titleId + "/00000001/" + name);
        File header = new File(content, titleId + "/Headers/00000001/" + name + ".header");
        if (folder.exists()) {
            File kept = new File(aside, titleId + "/00000001/" + name);
            kept.getParentFile().mkdirs();
            if (!folder.renameTo(kept)) {
                throw new IOException("cannot move the existing save " + name + " aside");
            }
        }
        if (header.isFile()) {
            File kept = new File(aside, titleId + "/Headers/00000001/" + name + ".header");
            kept.getParentFile().mkdirs();
            header.renameTo(kept);
        }
        for (Map.Entry<String, byte[]> file : unpacked.entrySet()) {
            File target = new File(folder, file.getKey());
            target.getParentFile().mkdirs();
            Files.write(target.toPath(), file.getValue());
        }
        // The header the runtime keeps beside each save (328 bytes, big-endian): device 1,
        // content type 1 (saved game), display name (128 UTF-16 units), folder name (42 bytes),
        // two unused bytes, an owner id of zero and the title id.
        java.nio.ByteBuffer data = java.nio.ByteBuffer.allocate(328);
        data.putInt(1).putInt(1).put(Stfs.displayName(bytes));
        data.put(java.util.Arrays.copyOf(name.getBytes(StandardCharsets.US_ASCII), 42));
        data.position(320);
        data.putInt(Stfs.titleId(bytes));
        header.getParentFile().mkdirs();
        Files.write(header.toPath(), data.array());
    }

    private static HashSet<Integer> unlockIds(String text) {
        HashSet<Integer> ids = new HashSet<Integer>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?m)^\\[unlocked\\.(\\d+)\\]").matcher(text);
        while (m.find()) {
            ids.add(Integer.parseInt(m.group(1)));
        }
        return ids;
    }

    // The unlock file is a list of "[unlocked.<id>]" blocks, each with a "filetime = N" line.
    // Blocks of the incoming text whose id this device does not have are appended.
    private static void mergeUnlocks(File file, String incoming) throws IOException {
        String own = file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
        StringBuilder merged = new StringBuilder(own);
        java.util.regex.Matcher block = java.util.regex.Pattern
            .compile("(?m)^\\[unlocked\\.(\\d+)\\]\\s*\\n(?:(?!\\[).*\\n?)*").matcher(incoming.replace("\r\n", "\n"));
        boolean changed = false;
        while (block.find()) {
            if (!own.contains("[unlocked." + block.group(1) + "]")) {
                if (merged.length() > 0 && merged.charAt(merged.length() - 1) != '\n') {
                    merged.append('\n');
                }
                merged.append(block.group().trim()).append("\n\n");
                changed = true;
            }
        }
        if (changed) {
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), merged.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---- telling the app about unlocks and saves ------------------------------------------

    private android.os.FileObserver unlockWatch;  // kept: an unreferenced observer stops watching
    private final Object unlockLock = new Object();
    private HashSet<Integer> knownUnlocks = new HashSet<Integer>();

    private String readText(File file) {
        try {
            return file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    // ---- the unlock card over the game ----
    // The launcher's own card (org.emergencenative.frontend.HostUnlock), found by name: a host built without the
    // launcher has no such class and shows nothing of ours. Placed where the Xbox 360 put its notice: low, centred.
    private android.view.View unlockCard;
    private java.lang.reflect.Method unlockShow;

    // One card per unlock (owner, 2026-12-03: "Achievements don't need to appear on top AND bottom screen"). With a second
    // screen the launcher's copy there shows it and says so (UNLOCK_SHOWN); the card over the game is then held back.
    // It waits a moment for that word, and shows over the game if none comes (single screen, or the launcher's lower
    // screen is not there).
    public static final String ACTION_UNLOCK_SHOWN = "org.emergencenative.host.UNLOCK_SHOWN";
    private final java.util.ArrayList<Integer> pendingUnlocks = new java.util.ArrayList<>();
    private android.content.BroadcastReceiver unlockShown;

    private boolean secondScreen() {
        // The same test as the launcher's Displays.lower: a built-in lower panel is on, public and close to square.
        // A TV, a recorder's virtual display or a phantom output must not hold the unlock card back.
        android.hardware.display.DisplayManager dm = getSystemService(android.hardware.display.DisplayManager.class);
        if (dm == null) return false;
        for (android.view.Display d : dm.getDisplays(android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if ((d.getFlags() & android.view.Display.FLAG_PRIVATE) != 0 || d.getState() != android.view.Display.STATE_ON) continue;
            android.graphics.Point s = new android.graphics.Point();
            d.getRealSize(s);
            int lo = Math.min(s.x, s.y), hi = Math.max(s.x, s.y);
            if (lo >= 400 && hi / (float) lo < 1.45f) return true;
        }
        return false;
    }

    private void unlockOnce(final int id) {
        if (!secondScreen()) { showUnlock(id); return; }
        if (unlockShown == null) {
            unlockShown = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context c, android.content.Intent in) {
                    if (game.equals(in.getStringExtra("game"))) pendingUnlocks.clear();
                }
            };
            android.content.IntentFilter f = new android.content.IntentFilter(ACTION_UNLOCK_SHOWN);
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unlockShown, f, android.content.Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(unlockShown, f);
        }
        pendingUnlocks.add(id);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (pendingUnlocks.remove(Integer.valueOf(id))) showUnlock(id);
            }
        }, 1500);
    }

    private void showUnlock(int id) {
        try {
            if (unlockCard == null) {
                Class<?> k = Class.forName("org.emergencenative.frontend.HostUnlock");
                unlockCard = (android.view.View) k.getMethod("card", android.app.Activity.class).invoke(null, this);
                unlockShow = k.getMethod("show", android.view.View.class, String.class, int.class);
                addContentView(unlockCard, unlockPlace());
            } else {
                unlockCard.setLayoutParams(unlockPlace());
            }
            unlockShow.invoke(null, unlockCard, game, id);
        } catch (ReflectiveOperationException | RuntimeException e) {
            android.util.Log.w(TAG, "unlock card: " + e);
        }
    }

    // Where this game asked the console to put its notices (XNotifyPositionUI, written by SDK 0051 to
    // user/notify_position.txt; bits 1 top, 2 bottom, 4 left, 8 right, neither of a pair = centred). Read at each
    // unlock, since titles change it as they go. No file: bottom centre, the console's default.
    private android.widget.FrameLayout.LayoutParams unlockPlace() {
        int bits = 2;
        try {
            String s = readText(new File(files, "user/notify_position.txt")).trim();
            if (!s.isEmpty()) bits = Integer.parseInt(s);
        } catch (NumberFormatException e) {
            bits = 2;
        }
        int v = (bits & 1) != 0 ? android.view.Gravity.TOP : (bits & 2) != 0 ? android.view.Gravity.BOTTOM : android.view.Gravity.CENTER_VERTICAL;
        int h = (bits & 4) != 0 ? android.view.Gravity.LEFT : (bits & 8) != 0 ? android.view.Gravity.RIGHT : android.view.Gravity.CENTER_HORIZONTAL;
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, v | h);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        int edgeV = (int) (m.heightPixels * 0.07f), edgeH = (int) (m.widthPixels * 0.05f);   // inside the 360's title-safe area
        lp.topMargin = edgeV; lp.bottomMargin = edgeV; lp.leftMargin = edgeH; lp.rightMargin = edgeH;
        return lp;
    }

    private void startWatching() {
        if (titleId.isEmpty()) {
            return;
        }
        // The runtime rewrites the unlock file the moment an achievement is earned.
        final File unlocks = new File(files, "user/achievements/" + titleId + ".toml");
        unlocks.getParentFile().mkdirs();
        knownUnlocks = unlockIds(readText(unlocks));
        unlockWatch = new android.os.FileObserver(unlocks.getParentFile().getAbsolutePath(),
                android.os.FileObserver.CLOSE_WRITE | android.os.FileObserver.MOVED_TO) {
            @Override
            public void onEvent(int event, String name) {
                if (name == null || !name.startsWith(titleId)) {
                    return;
                }
                synchronized (unlockLock) {
                    HashSet<Integer> now = unlockIds(readText(unlocks));
                    for (Integer id : now) {
                        if (!knownUnlocks.contains(id)) {
                            sendBroadcast(new android.content.Intent(ACTION_UNLOCKED).setPackage(getPackageName())
                                .putExtra("game", game).putExtra("achievement", id.intValue()));
                            final int unlocked = id.intValue();
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    unlockOnce(unlocked);
                                }
                            });
                        }
                    }
                    knownUnlocks = now;
                }
            }
        };
        unlockWatch.startWatching();
        // Saves: every five seconds, look for files that changed and have been left alone for
        // three seconds (so one still being written is not announced), then say so once.
        final File saves = new File(files, "user/" + CONTENT_USER + "/" + titleId);
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                HashMap<String, Long> seen = new HashMap<String, Long>();
                boolean first = true;
                try {
                    while (true) {
                        ArrayList<File> all = new ArrayList<File>();
                        collect(saves, all);
                        boolean changed = false;
                        long now = System.currentTimeMillis();
                        for (File file : all) {
                            long modified = file.lastModified();
                            if (now - modified < 3000) {
                                continue;
                            }
                            long stamp = modified * 31 + file.length();
                            Long before = seen.put(file.getAbsolutePath(), stamp);
                            changed |= before == null || before != stamp;
                        }
                        if (changed && !first) {
                            sendBroadcast(new android.content.Intent(ACTION_SAVED).setPackage(getPackageName())
                                .putExtra("game", game));
                            keepCheckpoint(saves);
                        }
                        first = false;
                        Thread.sleep(5000);
                    }
                } catch (InterruptedException e) {
                    // The activity is going away.
                }
            }
        }, "SaveWatch");
        thread.setDaemon(true);
        thread.start();
    }

    // ---- the checkpoint library (testing) ---------------------------------------------------
    // Every time the game's saves settle after a change (a checkpoint, a chapter, settings), a copy of the whole save
    // folder goes to <files>/checkpoints/<yyyymmdd-hhmmss>/, so the test tools can start from any point the player
    // has reached (owner, 2026-12-03: "as I get new areas, it'd be good to save checkpoints"). The game's own files
    // are only read. Copies are made by this app, so tools on the PC can pull them (the game's own save files are
    // not readable from outside). At most one copy a minute; the oldest go past 300.
    private long lastKept;

    private void keepCheckpoint(File saves) {
        long now = System.currentTimeMillis();
        if (now - lastKept < 60000 || !saves.isDirectory()) return;
        lastKept = now;
        File root = new File(files, "checkpoints");
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date(now));
        File dest = new File(root, stamp + ".partial");
        try {
            ArrayList<File> all = new ArrayList<File>();
            collect(saves, all);
            String base = saves.getAbsolutePath();
            for (File f : all) {
                File out = new File(dest, f.getAbsolutePath().substring(base.length() + 1));
                out.getParentFile().mkdirs();
                Files.copy(f.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            if (!dest.renameTo(new File(root, stamp))) return;
            String[] kept = root.list();
            if (kept != null && kept.length > 300) {
                java.util.Arrays.sort(kept);
                for (int i = 0; i < kept.length - 300; i++) deleteTree(new File(root, kept[i]));
            }
        } catch (IOException | RuntimeException e) {
            android.util.Log.w(TAG, "checkpoint copy: " + e);
            deleteTree(dest);
        }
    }

    // ---- start-up progress ---------------------------------------------------------------

    // Before the game starts, the graphics module prepares every shader combination it has
    // stored and writes "<done> <total>" to <files>/cache/shaders/startup_progress.txt while it
    // does. This shows that as a bar instead of a black screen and goes away with the file.
    private android.widget.LinearLayout progressPanel;
    private android.widget.ProgressBar progressBar;
    private android.widget.TextView progressText;
    private final android.os.Handler progressHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private File progressFile;
    private boolean progressSeen;
    private long progressStarted;
    private long progressFirstCount = -1;
    private long progressFirstTime;

    // The launcher's start picture (en.splash_* extras): when it is there, the whole screen shows it from the first
    // frame and the bar is drawn on it (LoadingView); otherwise the small panel below, as before.
    private LoadingView loading;
    // The launcher's menu music, carried through a real preparation (LoadingMusic); started once per start.
    private LoadingMusic loadingMusic;
    private boolean musicTried;
    private File startupDone;
    private boolean loadingShown = true;
    private long prepStarted = -1, finishedAt = -1, lastCount = -1, lastChange;
    private final long[] rateTime = new long[256], rateDone = new long[256];
    private int rateNext, rateCount;

    private boolean startLoadingView() {
        android.content.Intent in = getIntent();
        if (in == null) return false;
        String bgPath = in.getStringExtra("en.splash_bg"), logoPath = in.getStringExtra("en.splash_logo");
        float[] rect = in.getFloatArrayExtra("en.splash_logo_rect");
        String[] text = in.getStringArrayExtra("en.splash_text");
        if (bgPath == null || logoPath == null || rect == null || rect.length != 4 || text == null || text.length < 10) return false;
        // Decoded here, on the interface thread, on purpose: the first frame has to be this picture or the hand-over
        // from the launcher shows a black blink. It is one screen-sized JPEG and a small PNG (some tens of ms).
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        android.graphics.Bitmap bg = decode(bgPath, Math.max(m.widthPixels, m.heightPixels));
        android.graphics.Bitmap logo = decode(logoPath, Math.max(m.widthPixels, m.heightPixels));
        if (bg == null || logo == null) {
            if (bg != null) bg.recycle();
            if (logo != null) logo.recycle();
            return false;
        }
        loading = new LoadingView(this, bg, logo, rect, text, in.getStringArrayExtra("en.splash_facts"));
        // The launcher's music carries straight on from where it was, until preparing ends: one unbroken soundtrack.
        if (!musicTried) { musicTried = true; startLoadingMusic(); }
        addContentView(loading, new android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        return true;
    }

    private static android.graphics.Bitmap decode(String path, int longest) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(path, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            o.inSampleSize = 1;
            while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= longest) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            return android.graphics.BitmapFactory.decodeFile(path, o);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    // The estimate shown, in seconds (-1 before the first one), and when it was last moved.
    private double shownLeft = -1;
    private long shownAt;

    // When the slow stage began (elapsedRealtime), -1 until seen; and the fastest 2-second rate so far (items/ms).
    private long slowSince = -1;
    private double fastestRate;

    // Seconds left, as a steady countdown. The count the SDK writes covers two very different stages: translating the
    // stored shaders (Gears 2 first start: 3,147 in 3.4 s) and then creating the stored pipelines (3,425 in 53 s, about
    // 14 times slower each). Averaging across both said "10 sec" with nearly a minute to go and sat on the 10-second
    // floor. So the rate is measured over the slow stage only: it begins when the 2-second rate
    // drops below a quarter of the fastest seen; a run without a fast stage (translations already stored) just uses
    // the last 12 s once 6 s have passed. The shown figure counts down by itself and is eased toward the measured one
    // (time constant 4 s). -1 ("Estimating time") until there is enough of the slow stage to tell. No allocation.
    private long timeLeft(long now, long done, long total) {
        rateTime[rateNext] = now; rateDone[rateNext] = done;
        rateNext = (rateNext + 1) % rateTime.length;
        if (rateCount < rateTime.length) rateCount++;
        int win = -1, two = -1;    // oldest sample within 12 s (and after the slow stage began), oldest within 2 s
        for (int k = 1; k <= rateCount; k++) {
            int i = (rateNext - k + rateTime.length) % rateTime.length;
            long age = now - rateTime[i];
            if (age > 12000 || (slowSince >= 0 && rateTime[i] < slowSince)) break;
            win = i;
            if (age <= 2000) two = i;
        }
        if (two >= 0 && now - rateTime[two] >= 1000) {
            double r = (done - rateDone[two]) / (double) (now - rateTime[two]);
            if (r > fastestRate) fastestRate = r;
            else if (slowSince < 0 && r < fastestRate / 4) slowSince = now;   // from here on, no fast items mixed in
        }
        boolean settled = slowSince >= 0 ? now - slowSince >= 4000 : prepStarted > 0 && now - prepStarted >= 6000;
        if (!settled || win < 0 || now - rateTime[win] < 3000 || done - rateDone[win] < 16) {
            if (shownLeft < 0) return -1;
            shownLeft = Math.max(0, shownLeft - (now - shownAt) / 1000.0);   // keep counting down meanwhile
            shownAt = now;
            return Math.round(shownLeft);
        }
        double perMs = (done - rateDone[win]) / (double) (now - rateTime[win]);
        if (perMs <= 0) return shownLeft < 0 ? -1 : Math.round(shownLeft);
        double raw = (total - done) / perMs / 1000.0;
        if (shownLeft < 0) {
            shownLeft = raw;
        } else {
            double dt = (now - shownAt) / 1000.0;
            double ticking = Math.max(0, shownLeft - dt);           // the countdown on its own
            shownLeft = ticking + (raw - ticking) * Math.min(1.0, dt / 4.0);
        }
        shownAt = now;
        return Math.max(0, Math.round(shownLeft));
    }

    @Override
    protected void onDestroy() {
        if (screenRate != null) screenRate.stop();
        if (hud != null) hud.stop();
        if (touch != null) touch.close();
        if (unlockShown != null) { try { unregisterReceiver(unlockShown); } catch (RuntimeException ignored) {} unlockShown = null; }
        // Closed in the middle of the fade: the end action may never run, so the pictures go here.
        if (loading != null) { loading.release(); loading = null; }
        endLoadingMusic(true);
        super.onDestroy();
    }

    @Override
    protected void onStart() { super.onStart(); tellShown(true); }

    @Override
    protected void onStop() { tellShown(false); super.onStop(); }

    private void tellShown(boolean on) {
        try { sendBroadcast(new android.content.Intent(ACTION_SHOWN).setPackage(getPackageName()).putExtra("on", on)); }
        catch (RuntimeException e) { android.util.Log.w(TAG, "shown: " + e); }
    }

    private void startLoadingMusic() {
        android.content.Intent in = getIntent();
        if (in == null) return;
        String asset = in.getStringExtra("en.splash_music");
        float level = in.getFloatExtra("en.splash_music_level", 0f);
        if (asset == null || level <= 0f) return;
        final LoadingMusic music = new LoadingMusic();
        loadingMusic = music;
        // Picked up where the launcher left it: its position plus the time the hand-over took (one clock, both processes).
        long at = in.getLongExtra("en.splash_music_at", 0);
        music.start(this, asset, in.getStringArrayExtra("en.splash_music_files"), in.getStringArrayExtra("en.splash_music_titles"),
            in.getIntExtra("en.splash_music_index", -1), in.getIntExtra("en.splash_music_pos", 0), at, level,
            new LoadingMusic.Listener() {
                @Override
                public void playing(String title) {
                    if (loadingMusic == music && loading != null && loadingShown) showMusicCard(music, title);
                }
            });
    }

    // ---- the Now Playing card over "Preparing shaders" ----
    // The launcher's own card (org.emergencenative.frontend.HostNowPlaying), found by name like the unlock card: it
    // names each piece as it starts, top right, clear of the logo. Gone with the music.
    private android.view.View musicCard;
    private java.lang.reflect.Method musicCardShow;

    private void showMusicCard(final LoadingMusic music, String title) {
        try {
            if (musicCard == null) {
                Class<?> k = Class.forName("org.emergencenative.frontend.HostNowPlaying");
                musicCard = (android.view.View) k.getMethod("card", android.app.Activity.class, java.util.concurrent.Callable.class)
                    .invoke(null, this, new java.util.concurrent.Callable<Float>() {
                        @Override
                        public Float call() {
                            LoadingMusic m = loadingMusic;
                            return m != null ? m.progress() : -1f;
                        }
                    });
                musicCardShow = k.getMethod("show", android.view.View.class, String.class);
                android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.TOP | android.view.Gravity.RIGHT);
                android.util.DisplayMetrics m = getResources().getDisplayMetrics();
                lp.topMargin = (int) (m.heightPixels * 0.03f);
                lp.rightMargin = (int) (m.widthPixels * 0.025f);
                addContentView(musicCard, lp);
            }
            musicCard.setAlpha(1f);
            musicCardShow.invoke(null, musicCard, title);
        } catch (ReflectiveOperationException | RuntimeException e) {
            android.util.Log.w(TAG, "music card: " + e);
        }
    }

    /** The music ends with preparing (a fade), or at once when the activity is going away; the card goes with it. */
    private void endLoadingMusic(boolean now) {
        if (loadingMusic != null) {
            loadingMusic.leaveNote(getFilesDir());   // the launcher carries on from here when the player comes back
            if (now) loadingMusic.stop(); else loadingMusic.finish();
            loadingMusic = null;
        }
        final android.view.View card = musicCard;
        musicCard = null;
        if (card == null) return;
        Runnable gone = new Runnable() {
            @Override
            public void run() {
                android.view.ViewParent parent = card.getParent();
                if (parent instanceof android.view.ViewGroup) ((android.view.ViewGroup) parent).removeView(card);
            }
        };
        if (now) gone.run();
        else card.animate().alpha(0f).setDuration(400).withEndAction(gone);
    }

    // How long this game has been on the screen (PlayTime): noted every minute, so a crash loses little.
    private long shownSince;
    private final Runnable playTimer = new Runnable() {
        @Override public void run() { notePlayTime(); chordHandler.postDelayed(this, 60000); }
    };

    private void notePlayTime() {
        long now = android.os.SystemClock.uptimeMillis(), seconds = shownSince == 0 ? 0 : (now - shownSince) / 1000;
        if (seconds <= 0 || game == null) return;
        shownSince += seconds * 1000;
        PlayTime.add(getFilesDir(), game, seconds);
    }

    @Override
    protected void onPause() {
        notePlayTime();
        chordHandler.removeCallbacks(playTimer);
        if (touch != null) touch.resume(false);
        // Away from the game (Home, another app, screen off): the loading music stops with it, not in the background.
        endLoadingMusic(true);
        letGoOfQuickKeys();
        if (gyro != null) gyro.stop();
        if (hud != null) hud.stop();   // nothing to count while the game is away, and nothing may run for it
        super.onPause();
    }

    /** The quick keys' held key must not stay down in the game while the player is away. */
    private void letGoOfQuickKeys() {
        if (chord != null) chord.reset();
        padPushes.clear();
        for (int i = 0; i < padWaiting.size(); i++) padWaiting.valueAt(i).recycle();
        padWaiting.clear();
    }

    /**
     * Gyro aim, when the player switched it on in the launcher (Settings > In game; off by default):
     * "en.gyro_aim" is "aim" (while the left trigger is held) or "always", "en.gyro_gain" the stick per rad/s.
     */
    private org.libsdl.app.GyroAim gyro;
    void pauseTouchGyro(boolean paused) {
        if (gyro == null) return;
        if (paused) gyro.stop();
        else if (hasWindowFocus() && !sessionPanelOpen) gyro.start();
    }
    /** Set once the player changes gyro aim in the session panel during this game; until then the launch extras hold. */
    private String gyroMode, gyroGain;

    /**
     * Where the game is, for the touch controls: fewer of them in the front-end menus and in a cutscene. The
     * caller is the engine (the SDK's patch; an engine without it never calls this and nothing changes), on SDL's
     * own thread, whenever the place or the cutscene state changes, before or after the touch layer exists.
     * place is the label the engine logs ("Package / Level"; at a map load a package's name alone for a moment),
     * and may be null or empty. Never throws: it only posts to the main thread, where TouchControls keeps the
     * last word, waits for it to settle and decides (TouchPolicy.state, TouchPolicy.Settle).
     */
    public static void onGameState(String place, boolean cinematic) {
        try { TouchControls.gameState(place, cinematic); } catch (Throwable ignored) {}
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hud != null) perfHud(hud.mode());
        shownSince = android.os.SystemClock.uptimeMillis();
        chordHandler.postDelayed(playTimer, 60000);
        String mode = gyroMode != null ? gyroMode : extra("en.gyro_aim");
        if (gyro == null && ("aim".equals(mode) || "always".equals(mode))) {
            float gain = 0.65f;
            try { gain = Float.parseFloat(String.valueOf(gyroMode != null ? gyroGain : extra("en.gyro_gain"))); } catch (NumberFormatException ignored) {}
            gyro = new org.libsdl.app.GyroAim(this, mode, Math.max(0.1f, Math.min(2f, gain)));
        }
        if (gyro != null && (touch == null || !touch.editing())) gyro.start();
        if (touch != null) {
            touch.resume(!sessionPanelOpen && loading == null);
            if (editTouchOnResume) { editTouchOnResume = false; touch.edit(); }
        }
    }

    private void endLoadingView() {
        endLoadingMusic(false);
        final LoadingView v = loading;
        loading = null;
        if (touch != null) touch.resume(hasWindowFocus() && !sessionPanelOpen);
        if (v == null) return;
        v.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
            @Override
            public void run() {
                android.view.ViewParent parent = v.getParent();
                if (parent instanceof android.view.ViewGroup) ((android.view.ViewGroup) parent).removeView(v);
                v.release();
            }
        });
    }

    private void startProgressOverlay() {
        progressFile = new File(files, "cache/shaders/startup_progress.txt");
        progressStarted = android.os.SystemClock.elapsedRealtime();
        if (startLoadingView()) {
            progressHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (updateLoading()) {
                        progressHandler.postDelayed(this, 100);
                    }
                }
            });
            return;
        }
        float dp = getResources().getDisplayMetrics().density;
        progressPanel = new android.widget.LinearLayout(this);
        progressPanel.setOrientation(android.widget.LinearLayout.VERTICAL);
        progressPanel.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        progressPanel.setPadding((int) (24 * dp), (int) (16 * dp), (int) (24 * dp), (int) (20 * dp));
        progressPanel.setVisibility(android.view.View.GONE);
        android.widget.TextView title = new android.widget.TextView(this);
        title.setText("PREPARING SHADERS");
        title.setTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD));
        title.setTextColor(0xFFEDEDED);
        title.setTextSize(22);
        title.setLetterSpacing(0.12f);
        title.setGravity(android.view.Gravity.CENTER);
        progressPanel.addView(title, new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        progressText = new android.widget.TextView(this);
        progressText.setTextColor(0xFFA8A8A8);
        progressText.setTextSize(14);
        progressText.setGravity(android.view.Gravity.CENTER);
        android.widget.LinearLayout.LayoutParams textParams = new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        textParams.topMargin = (int) (6 * dp);
        progressPanel.addView(progressText, textParams);
        progressBar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFB3261E));
        progressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF3A3A3A));
        android.widget.LinearLayout.LayoutParams barParams = new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, (int) (6 * dp));
        barParams.topMargin = (int) (12 * dp);
        progressPanel.addView(progressBar, barParams);
        android.widget.FrameLayout.LayoutParams panelParams = new android.widget.FrameLayout.LayoutParams(
            (int) (420 * dp), android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        panelParams.bottomMargin = (int) (72 * dp);
        addContentView(progressPanel, panelParams);
        progressHandler.post(new Runnable() {
            @Override
            public void run() {
                if (updateProgress()) {
                    progressHandler.postDelayed(this, 100);
                }
            }
        });
    }

    // The start picture's poll. False when the picture has gone for good.
    // - The file appears (during or after shader translation): the bar shows from its first read.
    // - The file goes after it was seen: the shaders are ready, the picture fades and the game has the screen.
    // - No file within 12 s of the start (the SDK writes it a few seconds in, when the stored list begins): nothing
    //   to prepare this time; the picture steps aside so it never covers a running title screen. Should a list
    //   still turn up later, the picture comes back for it.
    private boolean updateLoading() {
        if (loading == null) return false;
        // The hard signal (SDK 0048): the game is about to present its first frame. The rules below stay as the
        // fallback for runtimes without it.
        if (startupDone == null) startupDone = new File(files, "cache/shaders/startup_done");
        if (startupDone.isFile()) {
            endLoadingView();
            return false;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        long done = -1, total = -1;
        if (progressFile.isFile()) {
            progressSeen = true;   // any sight of the file counts, even between two writes: its going then means done
            String[] parts = readText(progressFile).trim().split("\\s+");
            if (parts.length != 2) return true;  // caught between two writes
            try {
                done = Long.parseLong(parts[0]);
                total = Long.parseLong(parts[1]);
            } catch (NumberFormatException e) {
                return true;
            }
        }
        if (total > 0) {
            progressSeen = true;
            if (prepStarted < 0) prepStarted = now;
            if (!loadingShown) {
                loadingShown = true;
                loading.animate().cancel();
                loading.setVisibility(android.view.View.VISIBLE);
                loading.animate().alpha(1f).setDuration(250);
            }
            if (done != lastCount) { lastCount = done; lastChange = now; }
            long left = now - lastChange > 10000 ? -2 : timeLeft(now, done, total);   // no work done for 10 s: "Still preparing"
            loading.progress(done, total, left, (now - prepStarted) / 1000);
            return true;
        }
        if (progressSeen) {
            // The list is done. "Starting game" over a full bar until the game's first frame (SDK 0048 writes the
            // marker, handled above); a runtime without the marker gets a few seconds, then the game has the screen.
            if (finishedAt < 0) {
                finishedAt = now;
                loading.done();
                // The music plays on through "Starting game" and fades as the game's first frame takes the screen
                // (endLoadingView). Ending it here cut it off a second or two in whenever the shaders were already
                // prepared, often before its player had even started: silence until the game's own sound.
            }
            if (now - finishedAt > 8000) { endLoadingView(); return false; }
            return true;
        }
        long waited = now - progressStarted;
        if (waited > 12000 && loadingShown) {
            loadingShown = false;
            endLoadingMusic(false);   // nothing to prepare this time
            final LoadingView v = loading;
            v.animate().alpha(0f).setDuration(400).withEndAction(new Runnable() {
                @Override
                public void run() {
                    if (!loadingShown) v.setVisibility(android.view.View.INVISIBLE);   // no composition cost while hidden
                }
            });
        }
        if (waited > 120000) {   // nothing came: let it go entirely
            endLoadingView();
            return false;
        }
        loading.waiting();
        return true;
    }

    // Returns false when there is nothing more to show.
    private boolean updateProgress() {
        long done = -1, total = -1;
        if (progressFile.isFile()) {
            String[] parts = readText(progressFile).trim().split("\\s+");
            if (parts.length != 2) {
                return true;  // caught between two writes: read again next time
            }
            try {
                done = Long.parseLong(parts[0]);
                total = Long.parseLong(parts[1]);
            } catch (NumberFormatException e) {
                return true;
            }
        }
        if (total > 0) {
            progressSeen = true;
            progressPanel.setVisibility(android.view.View.VISIBLE);
            progressBar.setProgress((int) (1000 * done / total));
            // Time left, from the speed so far, once enough has been done for the speed to mean
            // something; rounded so the text does not flicker.
            long now = android.os.SystemClock.elapsedRealtime();
            if (progressFirstCount < 0 && done > 0) {
                progressFirstCount = done;
                progressFirstTime = now;
            }
            String left = "";
            long counted = done - progressFirstCount;
            if (progressFirstCount >= 0 && counted >= 64 && now - progressFirstTime >= 1500) {
                long seconds = (now - progressFirstTime) * (total - done) / counted / 1000;
                if (seconds >= 90) {
                    left = "  ·  about " + ((seconds + 30) / 60) + " min left";
                } else if (seconds >= 10) {
                    left = "  ·  about " + ((seconds + 4) / 5 * 5) + " s left";
                } else {
                    left = "  ·  almost done";
                }
            }
            progressText.setText((100 * done / total) + "%" + left);
            return true;
        }
        if (progressSeen || android.os.SystemClock.elapsedRealtime() - progressStarted > 60000) {
            progressPanel.animate().alpha(0f).setDuration(400).withEndAction(new Runnable() {
                @Override
                public void run() {
                    progressPanel.setVisibility(android.view.View.GONE);
                }
            });
            return false;
        }
        return true;
    }
}
