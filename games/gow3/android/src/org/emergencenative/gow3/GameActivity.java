// Gears of War 3 game activity — Emergence Native, GPL-3.0-only.
//
// A thin SDLActivity: SDL's own Java glue (org.libsdl.app, zlib licence, compiled from the pinned
// SDL submodule so it matches libSDL3.so) owns the surface, lifecycle, input and audio plumbing.
// This class only says which libraries to load, which native function to run and where the
// app's folders are.
//
// Folders, all inside this app's own external files folder (no storage permission needed):
//   <files>/game    the owner's extracted disc files, plus the title update's default.xexp
//   <files>/update  the rest of the title update package, mounted as update:
//   <files>/user    saves and profile data (SDK default: {app.root}/user)
//   <files>/logs    SDK log and captured stdout/stderr
//   <files>/cache   shader and pipeline caches
package org.emergencenative.gow3;

import java.io.File;

import org.libsdl.app.SDLActivity;

public class GameActivity extends SDLActivity {

    @Override
    protected String[] getLibraries() {
        // Dependencies first. The engine library must be last: SDL runs the entry point from it.
        return new String[] {
            "c++_shared", "SDL3", "rexbase", "rexppc", "rexkernel", "rexapp", "rexxam", "rexxbdm", "gow3"
        };
    }

    // The session panel of the Emergence Native app (resume, end session). Android never gives
    // the system Home key to an app, so the panel opens on the controller's Mode button, if the
    // device delivers one, and on Back. The panel is a translucent activity of the app: this
    // activity is paused under it and stays visible. Result 2 means the player chose to end the
    // session; the panel itself never closes anything.
    private static final int REQUEST_SESSION_PANEL = 4101;
    private static final int RESULT_END_SESSION = 2;
    private final java.util.HashSet<Integer> loggedKeys = new java.util.HashSet<Integer>();
    private boolean sessionPanelOpen = false;

    private boolean openSessionPanel() {
        if (sessionPanelOpen) {
            return true;
        }
        android.content.Intent intent =
            new android.content.Intent("org.emergencenative.frontend.SESSION_OVERLAY")
                .setPackage("org.emergencenative.frontend")
                .putExtra("game", "gow3");
        try {
            startActivityForResult(intent, REQUEST_SESSION_PANEL);
            sessionPanelOpen = true;
            return true;
        } catch (android.content.ActivityNotFoundException e) {
            // The app is not installed, or an older one without the panel: the key does nothing.
            android.util.Log.i("EmergenceGow3", "No session panel: " + e.getMessage());
            return false;
        }
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        int code = event.getKeyCode();
        // Once per key code: what the device's buttons deliver (decides which button can open
        // the panel on a given handheld).
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && loggedKeys.add(code)) {
            android.util.Log.i("EmergenceGow3", "key " + android.view.KeyEvent.keyCodeToString(code)
                + " (" + code + ") source 0x" + Integer.toHexString(event.getSource())
                + " device " + (event.getDevice() != null ? event.getDevice().getName() : "?"));
        }
        if (code == android.view.KeyEvent.KEYCODE_BUTTON_MODE || code == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) {
                openSessionPanel();
            }
            return true;  // never passed on: Back must not close the game by itself
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SESSION_PANEL) {
            return;
        }
        sessionPanelOpen = false;
        if (resultCode == RESULT_END_SESSION) {
            android.util.Log.i("EmergenceGow3", "End session chosen in the session panel");
            // The game writes its checkpoint when it reaches one; there is nothing more to save
            // on request. Close the task; if the engine has not gone within three seconds, end
            // the process, so "End session" always ends it.
            finishAndRemoveTask();
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    System.exit(0);
                }
            }, 3000);
        }
    }

    // Achievements for the Emergence Native app. The engine writes the game's achievement list
    // and icons to <files>/achievements/<TITLEID>/ at start and keeps the player's unlocks in
    // <files>/user/achievements/<TITLEID>.toml. Another app cannot read this app's folder, so
    // both are copied into the Emergence Native app through its write-only share: the list and
    // the pictures once per start, the unlock file at start and whenever it has changed.
    // Without that app (or with one that has no share) nothing happens.
    private static final String SHARE = "content://org.emergencenative.frontend.share/gow3/";
    // The signed in profile of this port (its XUID), under which the game keeps its saves.
    private static final String CONTENT_USER = "B13EBABEBABEBABE";
    private static final String TITLE_ID = "4D5308AB";

    private boolean shareFile(File file, String name) {
        try (java.io.OutputStream out =
                 getContentResolver().openOutputStream(android.net.Uri.parse(SHARE + name), "w")) {
            if (out == null) {
                return false;
            }
            out.write(java.nio.file.Files.readAllBytes(file.toPath()));
            return true;
        } catch (Exception e) {
            // Not installed, no share, or refused: stay quiet apart from one line.
            android.util.Log.i("EmergenceGow3", "Share: " + name + " not sent (" + e + ")");
            return false;
        }
    }

    // Saves for the Emergence Native app (its backups and its export to other Xbox 360
    // emulators). Every file under <files>/user/<XUID>/<TITLEID>/ (the saves in 00000001/ and
    // their headers in Headers/00000001/, the layout the Xenia family uses) is copied into the
    // app's share when it is new or has changed. A file is left for the next round while it is
    // younger than three seconds, so one the game is still writing is not copied half done.
    private boolean mirrorSaves(File titleFolder, java.util.HashMap<String, Long> sent) {
        java.util.ArrayDeque<File> pending = new java.util.ArrayDeque<File>();
        pending.add(titleFolder);
        String prefix = titleFolder.getAbsolutePath() + "/";
        long now = System.currentTimeMillis();
        while (!pending.isEmpty()) {
            File[] entries = pending.poll().listFiles();
            if (entries == null) {
                continue;
            }
            for (File entry : entries) {
                if (entry.isDirectory()) {
                    pending.add(entry);
                    continue;
                }
                String relative = entry.getAbsolutePath().substring(prefix.length());
                if (!(relative.startsWith("00000001/") || relative.startsWith("Headers/00000001/"))) {
                    continue;
                }
                long modified = entry.lastModified();
                long stamp = modified * 31 + entry.length();
                Long before = sent.get(relative);
                if ((before != null && before == stamp) || now - modified < 3000 || entry.length() == 0) {
                    continue;
                }
                if (!shareFile(entry, "saves/" + TITLE_ID + "/" + relative)) {
                    return false;
                }
                sent.put(relative, stamp);
            }
        }
        return true;
    }

    // Saves the player brought in through the Emergence Native app (from another emulator or a
    // backup) wait in the app's inbox. They are fetched here before the engine starts, so the
    // game finds them like its own. A file that is replaced is first moved to
    // <files>/user/before-import/<time>/, never deleted. Achievement unlocks from a backup are
    // merged: an unlock this device already has is kept as it is.
    private void importSaves() {
        File root = getExternalFilesDir(null);
        if (root == null) {
            return;
        }
        android.net.Uri inbox = android.net.Uri.parse(SHARE + "saves-in");
        java.util.ArrayList<String> paths = new java.util.ArrayList<String>();
        try (android.database.Cursor rows = getContentResolver().query(inbox, null, null, null, null)) {
            if (rows == null) {
                return;
            }
            int column = rows.getColumnIndex("path");
            while (column >= 0 && rows.moveToNext()) {
                paths.add(rows.getString(column));
            }
        } catch (Exception e) {
            return;  // no app, no share, or not allowed: nothing to import
        }
        if (paths.isEmpty()) {
            return;
        }
        File content = new File(root, "user/" + CONTENT_USER);
        File aside = new File(root, "user/before-import/"
            + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date()));
        int done = 0;
        for (String path : paths) {
            // Only this game's title, only plain relative paths.
            if (path == null || path.contains("..") || path.startsWith("/") || path.contains("\\")) {
                continue;
            }
            boolean unlocks = path.equals(TITLE_ID + ".toml");
            if (!unlocks && !path.startsWith(TITLE_ID + "/")) {
                continue;
            }
            try (java.io.InputStream in = getContentResolver().openInputStream(
                     android.net.Uri.parse(SHARE + "saves-in/" + path))) {
                if (in == null) {
                    continue;
                }
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    bytes.write(buffer, 0, n);
                }
                if (unlocks) {
                    mergeUnlocks(new File(root, "user/achievements/" + TITLE_ID + ".toml"), bytes.toString("UTF-8"));
                } else if (path.matches(TITLE_ID + "/00000001/[^/]+") && Stfs.isPackage(bytes.toByteArray())) {
                    // A save as it comes off a console: one package file. Unpack it into the
                    // folder the game expects and write the header that goes with it.
                    importPackage(content, aside, path.substring(path.lastIndexOf('/') + 1), bytes.toByteArray());
                } else {
                    File target = new File(content, path);
                    if (target.isFile()) {
                        File kept = new File(aside, path);
                        kept.getParentFile().mkdirs();
                        if (!target.renameTo(kept)) {
                            continue;  // cannot keep the old one: leave it in place
                        }
                    }
                    target.getParentFile().mkdirs();
                    java.nio.file.Files.write(target.toPath(), bytes.toByteArray());
                }
                ++done;
            } catch (Exception e) {
                android.util.Log.w("EmergenceGow3", "Save import: " + path + " failed (" + e + ")");
                return;  // keep the inbox: the next start tries again
            }
        }
        try {
            getContentResolver().delete(inbox, null, null);
        } catch (Exception e) {
            android.util.Log.w("EmergenceGow3", "Save import: inbox not emptied (" + e + ")");
        }
        android.util.Log.i("EmergenceGow3", "Save import: " + done + " of " + paths.size() + " files taken in");
    }

    private void importPackage(File content, File aside, String name, byte[] bytes) throws java.io.IOException {
        if (Stfs.titleId(bytes) != (int) Long.parseLong(TITLE_ID, 16)) {
            throw new java.io.IOException("package " + name + " belongs to another game");
        }
        if (name.length() > 41 || !name.matches("[A-Za-z0-9._ -]+")) {
            throw new java.io.IOException("package name " + name);
        }
        java.util.Map<String, byte[]> files = Stfs.unpack(bytes);
        File folder = new File(content, TITLE_ID + "/00000001/" + name);
        File header = new File(content, TITLE_ID + "/Headers/00000001/" + name + ".header");
        // The save of the same name that is there now is kept, whole, outside the content tree.
        if (folder.exists()) {
            File kept = new File(aside, TITLE_ID + "/00000001/" + name);
            kept.getParentFile().mkdirs();
            if (!folder.renameTo(kept)) {
                throw new java.io.IOException("cannot move the existing save " + name + " aside");
            }
        }
        if (header.isFile()) {
            File kept = new File(aside, TITLE_ID + "/Headers/00000001/" + name + ".header");
            kept.getParentFile().mkdirs();
            header.renameTo(kept);
        }
        for (java.util.Map.Entry<String, byte[]> file : files.entrySet()) {
            File target = new File(folder, file.getKey());
            target.getParentFile().mkdirs();
            java.nio.file.Files.write(target.toPath(), file.getValue());
        }
        // The header the engine keeps beside each save (328 bytes, big-endian): device 1, content
        // type 1 (saved game), the display name (128 UTF-16 units), the folder name (42 bytes),
        // two unused bytes, an owner id of zero and the title id.
        java.nio.ByteBuffer data = java.nio.ByteBuffer.allocate(328);
        data.putInt(1).putInt(1).put(Stfs.displayName(bytes));
        data.put(java.util.Arrays.copyOf(name.getBytes(java.nio.charset.StandardCharsets.US_ASCII), 42));
        data.position(320);
        data.putInt(Stfs.titleId(bytes));
        header.getParentFile().mkdirs();
        java.nio.file.Files.write(header.toPath(), data.array());
        android.util.Log.i("EmergenceGow3", "Save import: package " + name + " unpacked, " + files.size() + " files");
    }

    // The unlock file is a list of "[unlocked.<id>]" blocks, each with a "filetime = N" line.
    // Blocks of the incoming text whose id this device does not have are appended.
    private void mergeUnlocks(File file, String incoming) throws java.io.IOException {
        String own = file.isFile()
            ? new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8)
            : "";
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
            java.nio.file.Files.write(file.toPath(), merged.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private final Object shareWake = new Object();
    private android.os.FileObserver unlockWatch;  // kept: an unreferenced observer stops watching

    private void startAchievementShare() {
        File root = getExternalFilesDir(null);
        if (root == null) {
            return;
        }
        final File catalogue = new File(root, "achievements/" + TITLE_ID);
        final File unlocks = new File(root, "user/achievements/" + TITLE_ID + ".toml");
        final File saves = new File(root, "user/" + CONTENT_USER + "/" + TITLE_ID);
        final java.util.HashMap<String, Long> savesSent = new java.util.HashMap<String, Long>();
        // The engine rewrites the unlock file the moment an achievement is earned; watching its
        // folder lets the app show the unlock without waiting for the next round.
        unlocks.getParentFile().mkdirs();
        unlockWatch = new android.os.FileObserver(unlocks.getParentFile().getAbsolutePath(),
                android.os.FileObserver.CLOSE_WRITE | android.os.FileObserver.MOVED_TO) {
            @Override
            public void onEvent(int event, String name) {
                if (name != null && name.startsWith(TITLE_ID)) {
                    synchronized (shareWake) {
                        shareWake.notifyAll();
                    }
                }
            }
        };
        unlockWatch.startWatching();
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // The engine writes catalog.json last, a few seconds into the start.
                    File list = new File(catalogue, "catalog.json");
                    for (int i = 0; i < 120 && !list.isFile(); ++i) {
                        Thread.sleep(2000);
                    }
                    if (list.isFile()) {
                        File[] files = catalogue.listFiles();
                        int sent = 0;
                        if (files != null) {
                            for (File file : files) {
                                String name = file.getName();
                                if (name.equals("title.png") || name.matches("[0-9]+\\.png")) {
                                    if (!shareFile(file, "achievements/" + TITLE_ID + "/" + name)) {
                                        return;  // no share: do not try the rest
                                    }
                                    ++sent;
                                }
                            }
                        }
                        if (!shareFile(list, "achievements/" + TITLE_ID + "/catalog.json")) {
                            return;
                        }
                        android.util.Log.i("EmergenceGow3", "Achievement share: list and " + sent + " pictures sent");
                    }
                    long sentStamp = -1;
                    while (true) {
                        long stamp = unlocks.isFile() ? unlocks.lastModified() + unlocks.length() : 0;
                        if (stamp != 0 && stamp != sentStamp) {
                            if (!shareFile(unlocks, "achievements/" + TITLE_ID + ".toml")) {
                                return;
                            }
                            sentStamp = stamp;
                        }
                        if (!mirrorSaves(saves, savesSent)) {
                            return;
                        }
                        // Every 15 seconds, or at once when the unlock file is written.
                        synchronized (shareWake) {
                            shareWake.wait(15000);
                        }
                    }
                } catch (InterruptedException e) {
                    // The activity is going away.
                }
            }
        }, "AchievementShare");
        thread.setDaemon(true);
        thread.start();
    }

    // Use the whole screen. Without this the system keeps a strip for the (hidden) status bar and
    // the picture is squeezed into the area below it (1920x1025 on the Thor, black band on top).
    private void useWholeScreen() {
        android.view.Window window = getWindow();
        if (window == null) {
            return;
        }
        android.view.WindowManager.LayoutParams params = window.getAttributes();
        params.layoutInDisplayCutoutMode =
            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        window.setAttributes(params);
        // The content must not be laid out inside the system bar insets (API 30+; minSdk is 30).
        window.setDecorFitsSystemWindows(false);
        android.view.WindowInsetsController controller = window.getInsetsController();
        if (controller != null) {
            controller.hide(android.view.WindowInsets.Type.systemBars());
            controller.setSystemBarsBehavior(
                android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    // Bring-up aid: extra options for a launch. Either the "en_args" extra of the intent that
    // started the activity (adb: am start ... --es en_args "..."), or, when the game is opened the
    // normal way (from the Emergence Native app, which passes nothing), the text of
    // <files>/en_args.txt if someone put that file there. No file, no extra: no options.
    private String extraArgs() {
        String extra = getIntent() != null ? getIntent().getStringExtra("en_args") : null;
        if (extra != null) {
            return extra;
        }
        File root = getExternalFilesDir(null);
        File file = root == null ? null : new File(root, "en_args.txt");
        if (file == null || !file.isFile()) {
            return null;
        }
        try {
            return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (java.io.IOException e) {
            android.util.Log.w("EmergenceGow3", "Could not read en_args.txt: " + e);
            return null;
        }
    }

    // Experiment for the "one app, games as downloaded modules" design: "--en.modules=files" in the
    // start options makes this start load every native library, the graphics driver included,
    // from a copy under the app's internal files folder instead of from the installed APK. The
    // copy is made here on first use and set read-only. It has to be internal storage: the
    // shared storage (Android/data) is mounted without permission to run code from it.
    private String moduleFolder = null;
    private boolean moduleFolderChecked = false;

    private String libraryFolder() {
        String installed = getApplicationInfo().nativeLibraryDir;
        if (moduleFolderChecked) {
            return moduleFolder != null ? moduleFolder : installed;
        }
        moduleFolderChecked = true;
        String extra = extraArgs();
        if (extra == null || !extra.contains("--en.modules=files")) {
            return installed;
        }
        File folder = new File(getFilesDir(), "modules/gow3/test");
        File[] sources = new File(installed).listFiles();
        if (sources == null) {
            android.util.Log.w("EmergenceGow3", "Modules: cannot list " + installed);
            return installed;
        }
        folder.mkdirs();
        int copied = 0;
        try {
            for (File source : sources) {
                File target = new File(folder, source.getName());
                if (target.isFile() && target.length() == source.length()) {
                    continue;
                }
                target.delete();
                java.nio.file.Files.copy(source.toPath(), target.toPath());
                target.setReadOnly();
                ++copied;
            }
        } catch (java.io.IOException e) {
            android.util.Log.w("EmergenceGow3", "Modules: copy failed, " + e);
            return installed;
        }
        moduleFolder = folder.getAbsolutePath();
        android.util.Log.i("EmergenceGow3", "Modules: loading from " + moduleFolder + " (" + copied + " files copied now)");
        return moduleFolder;
    }

    @Override
    public void loadLibraries() {
        String folder = libraryFolder();
        if (moduleFolder == null) {
            super.loadLibraries();
            return;
        }
        // By absolute path, dependencies first: each library's own dependencies are then
        // already in the process and are matched by name.
        for (String name : getLibraries()) {
            System.load(folder + "/lib" + name + ".so");
        }
        // The engine opens the driver loader by its bare name; loaded here first, that finds this copy.
        File loader = new File(folder, "libadrenotools.so");
        if (loader.isFile()) {
            System.load(loader.getAbsolutePath());
        }
        android.util.Log.i("EmergenceGow3", "Modules: " + getLibraries().length + " libraries loaded by path");
    }

    @Override
    protected String getMainSharedObject() {
        String[] libraries = getLibraries();
        return libraryFolder() + "/lib" + libraries[libraries.length - 1] + ".so";
    }

    // Graphics driver choice. When this APK was packaged with the Turnip driver
    // (tools/build_gow3_apk.py --turnip) it is used by default: the SDK's loader (patch 0003)
    // reads these two variables, and falls back to the stock driver when the libraries do not
    // load. "--en.driver=stock" in en_args keeps the device's own driver for one launch.
    private void selectDriver() {
        String extra = extraArgs();
        if (extra != null && extra.contains("--en.driver=stock")) {
            android.util.Log.i("EmergenceGow3", "Stock driver requested");
            return;
        }
        String libs = libraryFolder();
        if (!new File(libs, "libvulkan_freedreno.so").isFile()
                || !new File(libs, "libadrenotools.so").isFile()) {
            android.util.Log.i("EmergenceGow3", "No Turnip driver in this APK; using the stock driver");
            return;
        }
        try {
            android.system.Os.setenv("EMERGENCE_DRIVER_DIR", libs, true);
            android.system.Os.setenv("EMERGENCE_DRIVER_HOOK_DIR", libs, true);
            android.util.Log.i("EmergenceGow3", "Turnip driver selected from " + libs);
        } catch (android.system.ErrnoException e) {
            android.util.Log.w("EmergenceGow3", "Could not select Turnip: " + e);
        }
    }

    // Bring-up aid: "--en.env=NAME=VALUE" in en_args sets an environment variable for this
    // launch before any native code starts (driver options such as TU_DEBUG).
    private void applyEnvironmentOptions() {
        String extra = extraArgs();
        if (extra == null) {
            return;
        }
        for (String token : extra.trim().split("\\s+")) {
            if (!token.startsWith("--en.env=")) {
                continue;
            }
            String pair = token.substring("--en.env=".length());
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                android.system.Os.setenv(pair.substring(0, eq), pair.substring(eq + 1), true);
                android.util.Log.i("EmergenceGow3", "environment: " + pair);
            } catch (android.system.ErrnoException e) {
                android.util.Log.w("EmergenceGow3", "Could not set " + pair + ": " + e);
            }
        }
    }

    // Edited engine config (tools/gow3_config.py): tells the engine library where the list of
    // changed file hashes is. Nothing happens when the file does not exist.
    private void pointAtConfigHashes() {
        File root = getExternalFilesDir(null);
        if (root == null) {
            return;
        }
        try {
            android.system.Os.setenv("EN_GOW3_HASHES", new File(root, "en_hashes.txt").getAbsolutePath(), true);
        } catch (android.system.ErrnoException e) {
            android.util.Log.w("EmergenceGow3", "Could not set EN_GOW3_HASHES: " + e);
        }
    }

    // Start-up progress. Before the game starts, the graphics module compiles every shader
    // combination it has stored (several thousand; tens of seconds) and writes
    // "<done> <total>" to <files>/cache/shaders/startup_progress.txt while it does (SDK patch
    // 0024). This shows that as a bar instead of a black screen, and goes away when the file is
    // removed. It is an ordinary view on top of the game surface: a later launcher overlay or a
    // second-screen view can read the same file.
    private android.widget.LinearLayout progressPanel;
    private android.widget.ProgressBar progressBar;
    private android.widget.TextView progressText;
    private final android.os.Handler progressHandler =
        new android.os.Handler(android.os.Looper.getMainLooper());
    private File progressFile;
    private boolean progressSeen;
    private long progressStarted;
    private long progressFirstCount = -1;
    private long progressFirstTime;

    private void startProgressOverlay() {
        File root = getExternalFilesDir(null);
        if (root == null) {
            return;
        }
        progressFile = new File(root, "cache/shaders/startup_progress.txt");
        float dp = getResources().getDisplayMetrics().density;
        progressPanel = new android.widget.LinearLayout(this);
        progressPanel.setOrientation(android.widget.LinearLayout.VERTICAL);
        progressPanel.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        progressPanel.setPadding((int) (24 * dp), (int) (16 * dp), (int) (24 * dp), (int) (20 * dp));
        progressPanel.setVisibility(android.view.View.GONE);
        // Type as in the launcher's design notes (docs/design): the system's condensed bold face,
        // upper case, for the title; ordinary sans for the detail line.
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
        progressBar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFB3261E));
        progressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF3A3A3A));
        progressPanel.addView(progressText, new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        android.widget.LinearLayout.LayoutParams barParams = new android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, (int) (6 * dp));
        barParams.topMargin = (int) (12 * dp);
        android.widget.LinearLayout.LayoutParams textParams = (android.widget.LinearLayout.LayoutParams) progressText.getLayoutParams();
        textParams.topMargin = (int) (6 * dp);
        progressPanel.addView(progressBar, barParams);
        android.widget.FrameLayout.LayoutParams panelParams = new android.widget.FrameLayout.LayoutParams(
            (int) (420 * dp), android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        panelParams.bottomMargin = (int) (72 * dp);
        addContentView(progressPanel, panelParams);
        progressStarted = android.os.SystemClock.elapsedRealtime();
        progressHandler.post(new Runnable() {
            @Override
            public void run() {
                if (updateProgress()) {
                    progressHandler.postDelayed(this, 100);
                }
            }
        });
    }

    // Returns false when there is nothing more to show.
    private boolean updateProgress() {
        long done = -1, total = -1;
        if (progressFile.isFile()) {
            try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(progressFile))) {
                String line = reader.readLine();
                String[] parts = line == null ? new String[0] : line.trim().split("\\s+");
                if (parts.length == 2) {
                    done = Long.parseLong(parts[0]);
                    total = Long.parseLong(parts[1]);
                }
            } catch (java.io.IOException | NumberFormatException e) {
                // Caught between two writes: keep what is shown and read again next time.
                return true;
            }
        }
        if (total > 0) {
            progressSeen = true;
            progressPanel.setVisibility(android.view.View.VISIBLE);
            progressBar.setProgress((int) (1000 * done / total));
            // Time left, from the speed so far. The first value comes once enough has been done
            // for the speed to mean something; it is rounded so the text does not flicker.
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
                    left = "  \u00b7  about " + ((seconds + 30) / 60) + " min left";
                } else if (seconds >= 10) {
                    left = "  \u00b7  about " + ((seconds + 4) / 5 * 5) + " s left";
                } else {
                    left = "  \u00b7  almost done";
                }
            }
            // Steps are shaders translated plus combinations compiled; a percentage says it best.
            progressText.setText((100 * done / total) + "%" + left);
            return true;
        }
        if (progressSeen || android.os.SystemClock.elapsedRealtime() - progressStarted > 60000) {
            // Finished (the file is gone), or nothing was stored to compile: fade out.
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

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        pointAtConfigHashes();
        applyEnvironmentOptions();
        selectDriver();
        File root = getExternalFilesDir(null);
        if (root != null) {
            // A leftover from a start that was killed half way would show a stuck bar.
            new File(root, "cache/shaders/startup_progress.txt").delete();
        }
        importSaves();
        super.onCreate(savedInstanceState);
        useWholeScreen();
        startProgressOverlay();
        startAchievementShare();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            useWholeScreen();
        }
    }

    @Override
    protected String getMainFunction() {
        return "en_title_main";
    }

    @Override
    protected String[] getArguments() {
        File root = getExternalFilesDir(null);
        if (root == null) {
            root = getFilesDir();
        }
        new File(root, "cache").mkdirs();
        new File(root, "logs").mkdirs();
        java.util.ArrayList<String> args = new java.util.ArrayList<String>();
        args.add("--app.root=" + root.getAbsolutePath());
        args.add("--title.game_root=" + new File(root, "game").getAbsolutePath());
        args.add("--title.update_root=" + new File(root, "update").getAbsolutePath());
        args.add("--app.cache_root=" + new File(root, "cache").getAbsolutePath());
        // Bring-up aid: extra SDK settings for one launch, e.g.
        //   am start -n org.emergencenative.gow3/.GameActivity --es en_args "--log.level=debug"
        // The player's name, set in the Emergence Native app, which sends it with the launch
        // (string extra "en.player_name": 1 to 15 letters, digits and single spaces, starting
        // with a letter). Anything else is ignored and the game uses its built-in name.
        String player = getIntent() != null ? getIntent().getStringExtra("en.player_name") : null;
        if (player != null && player.matches("[A-Za-z][A-Za-z0-9]*( [A-Za-z0-9]+)*") && player.length() <= 15) {
            args.add("--kernel.user_name=" + player);
        }
        String extra = extraArgs();
        if (extra != null) {
            for (String token : extra.trim().split("\\s+")) {
                if (token.startsWith("--en.driver=") || token.startsWith("--en.env=")
                        || token.startsWith("--en.modules=")) {
                    continue;  // handled in selectDriver()
                }
                if (token.startsWith("--")) {
                    args.add(token);
                }
            }
        }
        return args.toArray(new String[0]);
    }
}
