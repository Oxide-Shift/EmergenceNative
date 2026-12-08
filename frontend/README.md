# Emergence Native (the mother app)

The home for the four Gears ports: library, per-game options, setup, storage, settings, the lower screen of dual-screen handhelds and the in-game overlay. Java, Android Views with custom-drawn components, no AndroidX, no Gradle. Package `org.emergencenative.frontend`, minimum API 30.

```powershell
tools\py.cmd tools\build_apks.py frontend --label ui      # -> out\EmergenceNative-ui.apk
tools\py.cmd tools\frontend_preview.py start              # private headless emulator, never a real device
tools\py.cmd tools\frontend_preview.py open --soft 1 --demo showcase --screen game
tools\py.cmd tools\frontend_preview.py stop --delete      # always finish with this (the emulator disk is about 2 GB)
```

State (2026-11-28): build-verified and looked at on an Android 13 emulator at the Thor's sizes (1920x1080 and 1240x1080, 320 dpi). Screenshots: bulk root `captures\frontend-ui-20261128\`.

First Thor run (2026-11-28, v0.3, about 20 minutes, keys sent with `adb shell input gamepad keyevent`, not the physical pad): both screens come up as stage and deck, 99th percentile frame time 19 ms; D-pad, A, B and LB/RB drive the deck; Open game dims both screens and starts the external Gears 3 app, the dimmed lower screen stays up under the running game, and the launcher's lights come back when the game ends; the check-in reached the inbox as device type `thor`. The Thor reports displays 0 (upper) and 4 (lower, presentation). Screenshots: bulk root `captures\thor-ui-20261128\`. Not tried on the Thor: touch, the physical controller, the overlay and lower-screen previews, a crash report, the Home key.

Lesson from that run: key presses go to the upper window, so the deck window never leaves touch mode or moves focus by itself; `MainActivity.Deck.pass` does both.

## Source map

| File | What it is |
|---|---|
| `Ui`, `Plate`, `Kit` | Tokens, the iron slab every control is drawn with, components (buttons, rows, toggle, focus ring) |
| `BreachView`, `Art`, `Grit` | The animated backdrop (emergence hole, ribs, embers), the omen and glyphs, generated blood and scored steel |
| `Games` | The four titles, their states, demo fixtures, and how a game is launched |
| `MainActivity`, `Screens` | Shell, navigation, controller input, dual-screen mode (upper screen stage, lower screen deck, lights down on launch); Library, Game options, Setup, Storage, Settings, dialogs |
| `Install`, `InstallScreen` | The install hook (stages, progress, time estimate, the worker a game provides) and the screen that shows an install as it runs |
| `GameArt` | Artwork read on the device from the player's own game files (the disc's `nxeart` package: 1920x1080 backdrop and a small cover), kept per game in private storage; the STFS reader; the library card cover |
| `UpdateGuide` | The title update guide and file check |
| `Shortcuts` | Per-game home-screen shortcuts (pinned from a game's page; installed games also on a long press of the app icon). Each opens `MainActivity` with the string extra `play` = game id, which frontends like ES-DE can use too |
| `BrandKit` | Saves the project's own launcher artwork (`assets/brand`, see `brand/README.md`) to Pictures > Emergence Native on first start |
| `Journal` | Local diary at `<external files>/logs/launcher.log` (and logcat tag `EmergenceNative`): each start, why the previous process ended as the system recorded it (low memory, crash, force stop, memory held), every memory warning, game start, low-memory mode on and off. Never sent anywhere |
| `Music`, `NowPlaying` | Menu music (the owner's own three pieces, collection "Year Zero", `assets/music` as 192 kbps AAC made from his WAV masters with Windows' built-in transcoder, level 0.5) and the hand-drawn card that names the piece. Fades out when a game starts or the launcher is covered, resumes where it stopped. Toggle: the speaker in the navigation, Y on a controller, or Settings |
| `Achievements`, `AchievementsScreen` | Reads a game's own achievement catalogue and unlock file (formats in `Achievements.java`) and lists them with their pictures. Nothing is written. The catalogue has to be exported by the game side; until that exists the screen says "Nothing yet" (demo data shows the layout) |
| `AchievementsHub` | The Achievements section of the navigation: totals across all four games and a slab per game with a row of its medals; opens that game's wall. Games without a real list show `Achievements.placeholder` (sixteen invented, locked entries, labelled as stand-ins; the real names and pictures are the publisher's and come only from the player's own game file) |
| `Medal` | Each achievement's emblem: a toothed medal in the metal of its worth (bronze to 10 G, steel to 25, gold to 50, blood red above), with the game's own picture set into it when the game has provided one and otherwise a sign and pips derived from the achievement's number. Moves only while its card is lifted |
| `Tagline`, `StatusStrip` | The stamped poster line under a game's title; the handheld's status line |
| `Reports` | Player count check-in and crash reports to the project inbox |
| `SessionPanel` | Return to game / Controller settings / More settings / End session. Used by the three below |
| `LowerScreenView`, `LowerPresentation`, `LowerScreenActivity` | Lower screen while playing: dimmed mark, session controls. The Presentation is for the game host; the activity is the Settings preview |
| `OverlayActivity` | Translucent overlay over a running game |

## Where the games plug in

One install (owner's decision, 2026-11-28): the player installs Emergence Native and nothing else. The games' code is merged into this app; the separate game APKs are development builds only. The interface never tells anyone to install a game app. A title whose code is not in this version shows "Not in this version yet".

- **Install hook.** A game adds a class `org.emergencenative.frontend.host.<Id>Install` (for example `host.Gow3Install`) implementing `Install.Worker`. Setup then offers "Choose folder" (system folder picker), hands the folder to the worker and opens `InstallScreen`. The worker reports stage, bytes, files and the current item through `Install.Sink`, checks `cancelled()`, and throws `Install.Problem` with a message for the player. No worker exists yet; Settings > "Preview an install" (or `--es screen install`) runs the screen on made-up numbers, labelled Preview. For Gears 3 the worker has to produce what the development build expects: `<files>/game` (extracted disc files plus the title update's `default.xexp`) and `<files>/update` (rest of the title update). Not built: resuming after the app is closed mid-install, a foreground notification.
- **Title update.** `Install.titleUpdate(game)` holds the facts of the one update a game was built against (Gears 3: Title Update 6, version 0.0.6.11, file name, size, SHA-256 of the owner's package). `UpdateGuide` (from Setup) asks the player to locate and provide their own file and has "Check my file", which runs `Install.mismatch()` on a picked file; workers use the same check. The file is never shipped, hosted or downloaded by the app. Seen on the Thor; the check itself was not exercised on a device.

- `Games.launch()` first looks for an activity named `org.emergencenative.frontend.host.<Id>Activity` (for example `host.Gow3Activity`) declared in this app, and falls back to the separate package `org.emergencenative.<id>/.GameActivity`. Putting a title's recompiled code inside this app means adding that host activity (own process, so a game crash cannot take the shell down); the interface does not change.
- A host activity shows the lower screen with `LowerPresentation.open(activity, game, host)` and opens `OverlayActivity` on Back. Both call back through `SessionPanel.Host` (`resume()`, `end()`).
- `Games.status()` reports only what is known. Without a status source from the game a present title is "Available", not "Ready". Replace the body of `status()` when the host can report setup state.
- The system Home button cannot be intercepted by an ordinary app. Back and controller buttons can. Whether the Thor lets an app see its Home key has to be tested on the device.

## Demo data

`--es demo showcase|all|running|importing|error|empty` on the launch intent selects synthetic states for design review; the screen then carries a "Demo data" tag and nothing is launched. `--es screen library|game|setup|install|storage|settings|crash|end|lower|panel|overlay` opens a screen directly, `--es game gow1|gow2|gow3|gowj` picks the title. `--es soft 1` draws in software (the emulator's GPU translation crashed on hardware drawing).

## Look

Display face: `assets/locust.ttf`, CGF Locust Resistance by Chris Garrett ("100% Free" per its read-me, dafont.com, SHA-256 of the downloaded zip `41042154...9AB71D`). The emblem is the project's own Breach seal (Art.seal). No game logo or artwork ships with the app: Art.loadDeviceArt() uses iles/art/emblem.png from this app's private storage when a game's setup has extracted it from the player's own game files, and nothing writes that file yet. The font file as downloaded carried a game logo on its question mark; that outline was emptied on 2026-11-29 with `tools/brand/strip_glyph.py` (the character is now a blank), and the other punctuation was checked: it is a worn set of digits. Blood and scratched steel are generated at start-up by `Grit`; no game artwork is in this repository.

## Player name

The button at the top of the Library (the name, or "Set your name" until there is one) and Settings > Player > Player name (1 to 15 letters, digits and spaces, starting with a letter). `Games.launch()` puts it on the launch intent as the string extra `en.player_name`. The game side has to read it: the SDK hardcodes the profile name today (`sdk/upstream/src/xam/user_profile.cpp`), and the save folder is built from that name (`content_manager.cpp`), so the folder name must stay fixed when the display name changes. Asked of the Gears 3 session 2026-11-28.

## Lower screen during play

`LowerScreenView`: asleep it shows the emblem, the wordmark, `StatusStrip` (time, mobile signal where there is a radio and a SIM, Wi-Fi, Bluetooth, battery) and the achievement count, all at 42% and still. A touch wakes it (the first touch only wakes) and brings in a tray with Achievements (and Session controls when a game host is attached); twelve seconds without a touch and it sinks back, whatever is open. Achievements opens the same card wall as the launcher (`AchievementsScreen.wall`). Run on the Thor 2026-11-28 with demo entries.

## Removing a game

Details > Remove game. A title that still runs from its separate development build goes through Android's own uninstall; a built-in title has its working copy, title update, caches and extracted pictures deleted (`Install.remove`), keeping saves unless "Remove everything" is chosen. Only the dialog has been looked at; nothing has been removed with it yet.

## Battery

The launcher asks for a 60 Hz panel (`Ui.calm`) on both windows. `BreachView` draws ambient motion at the rate chosen in Settings > Background animation (15, 30, 60 or 120 frames a second; 30 by default; 15 at most and the lightest art on battery saver; only the 120 setting asks the panel for 120 Hz) and full rate only during the intro, a landing blow or a scene change. The focused button's sheen passes once and rests five seconds instead of animating without end. The now-playing card asks for frames only while it is up. After 45 seconds without input the background rests at 12 frames a second. The static veil (scrim, vignette, scratches) is baked into one half-size picture. The cursor ring used to ask for a frame on every pre-draw, which kept the lower screen redrawing at up to 60 frames a second for ever; it now draws only when its target changes, while it moves, and twelve times a second for its breath. Thor, library screen, measured 2026-11-28: first build 44-47% of a core; now 4.7% in touch mode with the lower screen drawing nothing, about 12-14% right after a controller press. Later the same night: ambient frames are now paced by counting the display's own frames (every second one at 30 on a 60 Hz panel) instead of a timer, which was landing unevenly at about 23 a second and made the embers judder; sparks are drawn as short streaks along their path; pictures are kept as hardware bitmaps (native heap 44 MB to 28 MB, graphics memory up by about the same); the status line redraws only when a value it shows changes; after three minutes without input the background stops drawing altogether. Thor, library, touch mode: 8.2% of a core at a true, even 30 frames a second. The Thor's lower panel stays in its 120 Hz mode despite the request (`mActiveModeId=3`); not solved.

The lower screen also dims whenever something else covers the launcher (`onStop` without Play now: a game started by a tool or another launcher, the folder picker), not only on Play now.

## While a game runs

`MainActivity.lean()` runs 1.5 s after a game is started (and on the system's memory warnings): pictures, generated textures and the screen stack's views are released, keeping only what the dimmed lower screen draws; `fat()` reads them back on return. Measured on the Thor with Gears 3 running (2.3 GB): launcher 67 MB before this mode, 55 MB with it; 25 MB of that is the lower-screen window itself. The Thor has 11.5 GB and 5.6 GB was free with the game up, and no low-memory kill of the launcher is on record there: the launcher "dying" during game loads on 2026-11-28 was this session reinstalling it while another session tested the game. **Do not install or force-stop the launcher while a game is running** (check `pidof` for the game first): the game's screen is recreated when the launcher's process goes, and the engine does not survive that yet.

Second pass, 2026-11-29 (emulator only, not yet measured on a device): while the launcher is covered the whole deck under the dimmed mark is made invisible, not just transparent, so nothing in it can ask for a frame; `StatusStrip` listens only while it can be seen (`onVisibilityAggregated`), has no timer of its own (the clock moves on the system's minute beat) and redraws only when a shown value changed; the focused button's sheen stops repeating when its window is hidden or without focus; `lean()` also runs when the launcher has been covered for twenty seconds, however the game was started, and the screen is rebuilt on return even under an open dialog.

Thor, 2026-11-29 (measured, launcher alone, 6 s per screen): Library, Achievements hub and wall (72 real entries), Storage, Saves, Settings and Updates all sit at about 9% of one core and 190 frames, which is the upper screen's ambient scene at 30 frames a second and nothing else; 13% right after a controller press. With the lights down but the launcher still in front the scene used to keep drawing under the blackout (8% of a core, 190 frames); it is now hidden once the stage is dark: 0.0% and 0 frames. During steady Gears 3 play (the game session's measurement): 0.0% CPU on three 5 s samples, 1 frame in 60 s, 98 MB (native heap 44, graphics 38).

## In-game overlay (the contract)

`OverlayActivity`, exported: a panel hinged on the left or right screen edge (Settings > Overlay on the right, or the extra `side` = `left`/`right`) with Return to game, Achievements, Controller settings, More settings and End session. Android gives the system Home key to no app, so the game opens it itself, on `KEYCODE_BUTTON_MODE` and on Back:

    startActivityForResult(new Intent("org.emergencenative.frontend.SESSION_OVERLAY")
            .setPackage("org.emergencenative.frontend").putExtra("game", "gow3"), request)

Result `RESULT_OK`: returned to the game. Result 2 (`OverlayActivity.RESULT_END`): End session was confirmed and the game saves and closes itself; the overlay never stops a game. The button that opened it closes it. Gears 3 has its side built (2026-11-29); which key the Thor's Home button delivers is still to be read on the device.

## Achievements hand-over

A game in its own app passes its catalogue through `ShareProvider` (authority `org.emergencenative.frontend.share`, write-only, guarded by the signature permission `org.emergencenative.frontend.permission.SHARE`, so the launcher must be installed before the game): `/<game id>/achievements/<TITLEID>/catalog.json`, `/<image id>.png`, `title.png`, and `/<game id>/achievements/<TITLEID>.toml` for the unlock times. Files land in the import folder `Achievements.load` already reads. On the PC, `rexglue init achievements` plus `tools/gow3-art/achievements.py` makes the same folder from the owner's game file for side-loading (Gears 3: 72 achievements, 1750 G); that output is the publisher's text and pictures and stays under `private\work`. The other three games show labelled stand-in lists until their own files exist.

## Saves and backups

`Saves`, `SavesScreen` (Storage > Saves and backups, also in Settings > Help). The exchange format is the SDK's own content layout below the XUID folder, which Xenia-family emulators share: `<TITLEID>/00000001/<save>/...` and `<TITLEID>/Headers/00000001/<save>.header`.

- The game pushes every save file through `ShareProvider` (`/<game>/saves/<TITLEID>/...`) into `saves/<game>/current/`. Eight seconds after the last one arrives, a background-priority thread copies it to the backup folder.
- Backup folder: picked once (a document tree, permission kept). Inside it `Emergence Native Backups/Saves/<Game>/Latest/<TITLEID>/...`, `.../Earlier/<date>/` (one copy a day, last seven) and, apart from the saves, `Profile/` (`profile.json` with name and settings, `Achievements/<game>-<TITLEID>.toml`). Restore my profile reads it back.
- Bring saves in: the player points at any folder (an emulator's content folder, a profile folder, the title folder, a backup made here); the title's folder is found, other games' title folders are skipped, and the files wait in `saves/<game>/inbox/` until the game collects them at its next start (`query` and `openInputStream` on `/<game>/saves-in`, then `delete`).
- Take saves out: `<Game> saves/<TITLEID>/...` in a folder of the player's choosing.

Emulator run 2026-11-29 with made-up files: import from a fake content folder holding two titles, export and backup all produced the right trees through Android's real picker (which refuses the top of storage and the Download folder itself). Gears 3 has its side built; nothing has run on a device, and a real Xenia Canary save has not been tried against the SDK's header check, so cross-emulator import is unproven.

## Walkthrough

`Tour`: on the first start (and from Settings > Help) the real screens are dimmed except the thing being described, with a card beside it: welcome, name, the four games, installing and Title Update 6, achievements, saves and backups, while you play, music and settings, done. It changes section itself, A or a tap is Next (also as the very first press), B is back, Skip leaves. Dialogs it opens (Set my name now) sit above it. `--es screen tour` forces it; a `--es play` start never shows it. Views are found by tag (`tour:name`, `tour:card`, `tour:primary`, `tour:saves`).

## Game artwork

`GameArt.harvest(context, game, nxeartFile)` pulls `nxebg.jpg` and `nxeslot.jpg` out of the disc's `nxeart` (an STFS package; the reader was checked against the SDK tool's extraction) into `files/art/<id>/`. An install worker should call it early so the install screen shows the game's own picture, which goes from dark and grey to full colour with the progress. Until workers exist, a file placed at `<external files>/import/<id>/nxeart` is picked up at start. With a game's own picture the upper screen (or the single-screen backdrop) shows it with a slow drift, embers and grain, and the Breach scene steps aside; games without one get a dark red ghost of whichever picture exists behind the usual scene. Run on the Thor 2026-11-28 with the owner's Gears 3 file (99th percentile frame time 17 ms). The picture's own game logo is painted out when it is loaded (`GameArt.unbrand`, position known for Gears 3 only).

The crimson omen and the menu backdrop are inside the game's packages (`GearStart.xxx`: `img_OmenLogo` 256, `img_DingOmen` 512, `img_OmenTop` 512, `img_OmenVains1/2`, `img_BGlg` 1024, `img_Gears3Logo`). `tools/gow3-art/ue3x.py` (LZX and package decompression) and `textures.py` (export table, Texture2D, console tiling, DXT, PNG) read them on the PC; both were written here and checked on the owner's files (all 1,171 non-localised packages decompress). `Ue3.java` is the same reader inside the app (`GameArt.harvestPackage`, `GameArt.harvestAll(context, game, gameFolder)` for install workers): it decompresses only the chunks a picture lives in. Run on the Thor 2026-11-28 against the owner's real `GearStart.xxx`: all three pictures decoded (256, 512 and 1024 pixels) inside a 0.6 s app start. With them present `Art.omen` draws the real omen everywhere the Breach seal was, titles without their own picture get the menu backdrop behind the scene, and the embers start outside the omen's rim and are drawn behind it. Over a game's own picture the omen stays, on the right (`BreachView.pictureOmen`): a pool of shadow, a red halo, blood behind it, a slow hover (a rise and fall with a trace of tilt, on every game, with or without a picture), and the same landing blow when the game changes; it dims with the picture while an install runs. Until install workers exist, a `GearStart.xxx` placed in `<external files>/import/gow3/` is read at start. Which textures to take is known for Gears 3 only (`GameArt.wanted`). Not done: the vein layers (`img_OmenVains*`), an animation sheet nobody has taken apart yet; the black veined omen (`img_OmenTop`) is unused.

## Reporting

`Reports.java` sends the anonymous player count every ten minutes while the app is open (Privacy switch, on by default, never in demo mode) and crash reports only after the player chooses Send in the dialog that shows the whole report. Server and tools: `tools/reporting/`. Verified 2026-11-28 from the emulator against the live inbox (check-in counted, an induced crash offered, sent and received); the test records were removed. Game crashes need a game host to call `Reports.record()`; setup failures have a server route but nothing in the app sends them yet.

## What is not in the source

The report inbox's address and the certificate it must present are not in this repository. 	ools/build_apks.py adds every file in private/frontend-assets/ (ignored by git: eport-inbox.txt, eport-inbox.pem) to the APK's assets; a build made without them has no inbox and sends nothing. The server scripts in 	ools/reporting/ read the address from the same private file. This keeps the address out of the repository only: it is still inside the project's own APK.

## Not built yet

Controller and display settings pages. On-device extraction of game artwork. Game hosts inside this app (they bring the lower screen during play and the overlay). Phone (narrow) layout is written but was not looked at.