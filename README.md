# Emergence Native

> **AI disclosure.** I used AI coding tools to help write the Android ports and the launcher. I tested the campaigns on my AYN Thor. The performance figures below come from that handheld.

**Play the four Xbox 360 *Gears of War* campaigns natively on Android.** Start at the prison with Marcus and Dom, jump straight into *Gears 3*, or take Kilo Squad through *Judgment*. One app holds whichever games you choose. On a Thor, the firefight fills the upper screen. The lower one stays dark until you want it.

**[Quick start](#quick-start)** · [What's new](#whats-new-in-0612) · [Help us test](#help-us-test) · [Getting started](#getting-started) · [The four campaigns](#the-four-campaigns) · [Why play natively?](#why-play-natively) · [Performance on the Thor](#performance-on-the-ayn-thor) · [First start, step by step](#first-start-step-by-step) · [One screen or two](#playing-on-one-screen) · [Saves and backups](#your-checkpoints-achievements-and-backups) · [FAQ](#faq) · [Roadmap](#on-the-roadmap)

<p align="center"><img src="docs/screenshots/thor-two-screens-library.jpg" width="560" alt="Emergence Native on both screens of an AYN Thor: the selected game with Play now and Details on the upper screen, and the four campaigns as cards on the lower screen."></p>
<p align="center"><sub>Emergence Native on an AYN Thor: the game you pick fills the upper screen, and all four campaigns wait on the lower one.</sub></p>

> **About the screenshots.** In the app, every game shows its real artwork: the box art and backdrop from your own game files, and key art from [IGDB](https://www.igdb.com/) if online artwork is on. That artwork belongs to its owners, so these screenshots were taken in a mode that hides it and shows the launcher's own art instead. The README contains no game footage for the same reason.

**Public test release, not 1.0 yet.** In campaign testing on the AYN Thor, all four games usually reach the Xbox 360’s original 30 fps cap. Heavy scenes can dip into the mid-20s, and some chapters still have visual faults. The Thor is the only device tested so far, so this release is about getting the games into more players’ hands. Every report helps identify the exact map, shader or device that needs attention. See [Help us test](#help-us-test).

## Quick start

1. **Download the app.** Get the latest `EmergenceNative-….apk` from **[Releases](../../releases/latest)**.
2. **Install it.** Open the APK on your device. If Android asks, allow installs from that source once.
3. **Have your games ready.** Put your own *Gears of War* disc images (`.iso`) or game folders, and their title updates, anywhere on the device or microSD card. Zipped is fine.
4. **Open Emergence Native and follow the walkthrough.** It finds your files, asks where to install, and installs every game by itself while you read.
5. **Pick a game and press Play now.** The first launch prepares shaders for a few minutes; after that it starts quickly.

That’s it. Updates arrive inside the app from then on. More detail is in [Getting started](#getting-started).

## Help us test

This is an early public build, and fixes land through in-app updates, often several a week. The most useful things to send:

- **Something looks wrong:** black shapes, flicker, objects popping in late, missing textures. Open **Report a problem** (from **Settings → Help**, a game’s **Details**, or the panel over a running game) right after it happens, and say where you were. The launcher attaches the map, frame timings and recent logs.
- **It crashed:** after a crash the launcher offers a crash report. Nothing is sent unless you choose **Send**.
- **Your device:** if you play on anything other than an AYN Thor, a report from a single session tells us how your chip copes, even if everything worked.

Leaving **Help improve the ports** on in **Settings → Player** also helps (anonymous player count and performance reports), and you can turn it down or off. [What each one sends.](#privacy-and-network-use)

## What's new in 0.6.12

Everything since 0.6.7, the last release here. Installed launchers update themselves. Full notes are on the **[release page](../../releases/latest)**.

- **A new, more reliable server.** Downloads and reports have moved. The launcher now knows more than one server and tries the next if one is down. If downloads stalled or the launcher said the server was down in the last few days, this fixes it.
- **The walkthrough fits every screen.** On short single screens, such as 1080p handhelds like the Odin 3, long steps lay out side by side instead of running off the bottom.
- **Game taglines on single-screen handhelds,** not only on the Thor.
- **The right stick scrolls** long pages and lists, as well as touch.
- **The device check knows more chips.** It says so when players already run the games on yours (Adreno 735, 750, 830 and 840). The Odin 3's Adreno 830 is getting a graphics driver of its own.
- **Fixes:** a launcher crash while looking for game files next to another large `.zip`; a crash during the opening on some handhelds; and a *Gears of War* checkpoint from another emulator now loads with **Continue Campaign**.
- **Graphics:** new *Gears of War* shader lists from players' play, so fewer first-time stutters.

## At a glance

| | |
| --- | --- |
| 🎯 **Made for handhelds** | Gyro aim, screen fit (fit, zoom or stretch), quick brightness and volume keys, and a **Troubleshoot** guide for a broken picture, a game closing or slow play. |
| 🎮 **Four campaigns, one app** | *Gears of War*, *2*, *3* (with *RAAM’s Shadow*) and *Judgment*. Install only the ones you want. |
| ⚡ **Native ARM64 code** | Each game’s PowerPC code is translated ahead of time, not emulated while you play. |
| 🔎 **Finds your files for you** | Disc images, extracted folders and title updates on the device or microSD card, even inside `.zip` and `.7z`. |
| 🖥️ **One screen or two** | On a Thor the game fills the top screen; the lower one holds the menus and sleeps while you play. Phones and single-screen handhelds get the same launcher on one landscape screen ([see it](#playing-on-one-screen)). |
| 💾 **Backups that look after themselves** | Saves, checkpoints, achievements, launcher settings and each game’s own options, copied a few seconds after they change. |
| 🔄 **Updates inside the app** | Game code, engine and graphics driver update by themselves, each signed and each with a one-step rollback. |
| 🏆 **Achievements** | A medal pops over the action, and the hub gathers all four campaigns. |
| 🌐 **Eight languages** | English, Spanish, Brazilian Portuguese, French, Polish, Russian, Korean and Traditional Chinese. |

## The four campaigns

Every game currently carries an **Experimental build** label on its card. Each game drops it on its own, through a normal game update, once it holds 30 fps in real play with no known release-blocking faults. A **Preview** label marks a game that is nearly there.

| Campaign | Title update it needs | Status | Typical frame rate on the Thor | Still rough |
| --- | :---: | :---: | :---: | --- |
| *Gears of War* | TU5 | Experimental build | 25–30 fps | Some pop-in, most in the later acts; a brief flicker in the cutscene after the prison; a rare crash as the resonator cutscene starts |
| *Gears of War 2* | TU6 | Experimental build | 25–30 fps | Some shadow flicker; pop-in at Sinkhole |
| *Gears of War 3* + *RAAM’s Shadow* | TU6 | Experimental build | 27–30 fps | Late-loading textures; a rare one-frame shard can still flash on Locust stalks in fights |
| *Gears of War: Judgment* | TU4 | Experimental build | 25–30 fps | Black rectangles in Act III; pop-in after some camera cuts |

## Why play natively?

A general-purpose Xbox 360 emulator has to handle whichever game you load. Emergence Native knows these four games ahead of time. Their original PowerPC CPU code is translated into ARM64 **before you play**, so your handheld runs it directly. A runtime supplies the Xbox services the games expect. The renderer handles Xbox graphics through Vulkan and a bundled Mesa Turnip driver for Adreno GPUs. You can switch to your device's own driver or your own driver zip in Settings.

Knowing the games ahead of time lets us fix problems at the point where you feel them.

- **Fewer hitches on entering a room.** The first launch prepares known shaders for your GPU and keeps them for later sessions. Preparing more of those effects ahead of time means less work when an explosion or a new enemy first comes into view.
- **More time to finish each frame.** In *Gears 2*, the console’s renderer split a scene into tiles. Putting compatible tiles back together lets the handheld draw that part of the scene once. That gives the GPU more time to finish the rest of the frame.
- **Fewer things disappearing in front of you.** The renderer asks the GPU what is hidden behind cover. A late answer used to make visible objects vanish. It now keeps recently visible objects on screen while it waits. Matching the 360’s exact anti-aliasing sample positions also fixed black bands across characters in the first two games.

## Performance on the AYN Thor

These are **before-and-after measurements from the same scenes in earlier and later Emergence Native builds** on the Snapdragon 8 Gen 2 / Adreno 740. They show where the work paid off and where the original 30 fps cap is still out of reach.

| Campaign and scene | Earlier build | After tuning | What changed |
| --- | ---: | ---: | --- |
| *Gears of War* · a demanding chapter | 21.5 fps | **29.9 fps** | Changed how the GPU draws the scene and moved uploads ahead of the draw |
| *Gears of War 2* · the balcony | 27.3 fps | **29.1 fps** | Combined repeated draws across tiles |
| *Gears of War 3* · Crater | 18.0 fps | **29.6 fps** | Tuned the game’s rendering settings and how it waits for the GPU |
| *Gears of War: Judgment* · the plaza | 23.3 fps | **25.6 fps** | Grouped uploads, reducing separate rendering passes from 416 to 111 |

**Where you’ll still see rough edges.** The [campaign table](#the-four-campaigns) lists what each game still gets wrong. Fixes arrive through the launcher as they land, with no reinstall.

## Getting started

You’ll need a **64-bit Android handheld or phone with a supported Snapdragon/Adreno chip**, Android 11 or later, about 8 GB of RAM, and a built-in or paired controller. The app checks your GPU before copying anything. Each game takes about 8 GB. Other compatible Adreno devices can try lower **Quality** levels. Single-screen phones use landscape and a controller.

The first start walks you through setup. On a Thor, the steps play on the lower screen and the upper screen shows what each one is about.

1. **Say what to call you.** Your name goes into every game’s menus, profile and achievements.
2. **Let it find your files.** Allow file access once and the launcher looks through the device and your microSD card. It only reads. It recognises disc images (`.iso`) and extracted disc folders. It picks out the title update each game needs by its exact fingerprint, so a folder full of differently numbered copies is fine: *Gears of War* uses **TU5**, *Gears of War 2* and *3* use **TU6**, and *Gears of War: Judgment* uses **TU4**. It also asks whether to look for **RAAM’s Shadow**, the optional *Gears 3* add-on, which it finds even inside a `.zip`. A checklist shows what it found, for example *Found 9 of 9*. **Locate and provide your own** game files, title updates and add-on.
3. **Choose where the games live.** This device is recommended: installs run several times faster than on a microSD card, and games load faster. A microSD card works if you’re short on space.
4. **Watch them install.** Every game it found installs by itself, one after another, while you finish the walkthrough. A progress board shows each game’s stage, gigabytes copied, speed, time elapsed and the time left for everything. RAAM’s Shadow follows *Gears 3*.
5. **Play.** Choose a game and **Play now**. Allow a few minutes for **Preparing shaders** on the first launch. Later starts reuse that work. **Settings → Picture → Quality: Auto** picks a level for your GPU.

<p align="center"><img src="docs/screenshots/walkthrough-files-found.jpg" width="48%" alt="The walkthrough's upper screen explaining that each game needs your game files and its title update, with a card for each of the four games and RAAM's Shadow as an optional add-on."> <img src="docs/screenshots/install-board.jpg" width="48%" alt="The install board headed All four games are ready, with each game ticked as Ready and RAAM's Shadow added to Gears 3."></p>
<p align="center"><sub>Setup on a Thor: what each game needs, then the install board once every game is in.</sub></p>

No title update yet? The walkthrough tells you which one each game is missing. The game installs anyway and starts once you add its update from its card.

Anything the launcher didn’t find, you can add later: choose the game in **Library**, then **Set up**, and pick your files. Add-ons are added or removed from the game’s **Details**, and your saves stay. Replay the walkthrough from **Settings → Help → Quick start** (under *rarely needed settings*).

The app includes no disc content, title updates or DLC. Game files, extracted assets, keys and generated game code are excluded from the public source and GitHub release downloads. Game code, the runtime and the graphics driver update inside the app.

## First start, step by step

Fifteen short steps on a two-screen device (fourteen on one screen), each with a Gears name, set everything up. **A** moves on, **B** goes back, and **Skip** leaves at any point. On a Thor the words play on the upper screen and the buttons sit on the lower one.

<table>
<tr>
<td width="33%" align="center"><img src="docs/screenshots/walkthrough/welcome.jpg" alt="Welcome to Delta: step 1 of 15, with A Next and B Back shown large on the lower screen."><br><sub><b>1 · Welcome to Delta.</b> The game code starts downloading while you read.</sub></td>
<td width="33%" align="center"><img src="docs/screenshots/walkthrough/two-screens.jpg" alt="Tac-Com Online: the upper screen explains the stage and the controls with a small diagram of both screens."><br><sub><b>5 · Tac-Com Online.</b> How the two screens split the work.</sub></td>
<td width="33%" align="center"><img src="docs/screenshots/walkthrough/orders.jpg" alt="The Allfathers' Orders: the two things each game needs, your game files and its title update, with the title update each game wants."><br><sub><b>7 · The Allfathers’ Orders.</b> What each game needs. Step 8 then finds it all by itself.</sub></td>
</tr>
<tr>
<td width="33%" align="center"><img src="docs/screenshots/walkthrough/storage.jpg" alt="Supply Depot: the install board on the upper screen with all four games ready, and the step's progress on the lower screen."><br><sub><b>9 · Supply Depot.</b> Pick where the games live; every game found starts installing, and the board tracks them.</sub></td>
<td width="33%" align="center"><img src="docs/screenshots/walkthrough/backup.jpg" alt="Never Leave a Gear Behind: how backups work on the upper screen, and Confirm, Choose another folder and Later on the lower screen."><br><sub><b>11 · Never Leave a Gear Behind.</b> Choose or create a backup folder. If it already holds a backup, the launcher offers to install it.</sub></td>
<td width="33%" align="center"><img src="docs/screenshots/walkthrough/move-out.jpg" alt="Tip of the Spear: step 15 of 15, the Emergence Native seal on the lower screen and A Move out."><br><sub><b>15 · Tip of the Spear.</b> Move out. Replay it any time from Settings → Help → Quick start.</sub></td>
</tr>
</table>

## Playing on two screens

The first-start walkthrough already uses both screens: the steps and the controller buttons on the lower one, the checklist, install board and key art on the upper one. On steps that ask for something, **A** does it and **X** leaves it for later.

Choose a game card on the lower display and its artwork fills the upper one. Open Settings, Storage or Achievements and the upper screen changes with you. Once you launch a campaign, the lower display dims to that game’s emblem. Tap it to wake it: you get **Achievements** and the session controls (back to the game, controller settings, **End session**). It sleeps again after a few seconds. On a single screen, **Guide** or **Back** brings the controls over the game.

**Without letting go of the controller**, hold **Select** and move the right stick to change brightness, or hold **Select** and tap the bumpers for volume. Game rumble also works through the Thor’s own vibration motor. Switching apps or putting the device to sleep pauses the game. To finish for the day, reach a checkpoint and choose **End session**.

## Playing on one screen

No second screen? Emergence Native runs the same on phones and single-screen handhelds. You get the same library, walkthrough, settings and backups, laid out on one landscape display. The game fills the screen, and **Guide** or **Back** brings up the session controls over it. You'll need a controller for now; touch controls are on the roadmap.

<table>
<tr>
<td width="33%" align="center"><img src="docs/screenshots/phone/welcome.jpg" alt="The first-start walkthrough on a single landscape screen: Welcome to Delta, step 1 of 14, with A Next and B Back."></td>
<td width="33%" align="center"><img src="docs/screenshots/phone/library.jpg" alt="The Library on a single landscape screen: Gears of War 3 selected with Play now and Details, the four campaigns as cards below, and the sections in a rail on the left."></td>
<td width="33%" align="center"><img src="docs/screenshots/phone/settings.jpg" alt="Settings on a single landscape screen: the graphics driver, then tiles for Picture, Sound, Look, In game, Player and Help, and Troubleshoot."></td>
</tr>
</table>
<p align="center"><sub>The single-screen layout that phones and one-screen handhelds get, shown here on the Thor's upper screen. So far the Thor is the only real device we've tested, so reports from phone players help a lot.</sub></p>

## Your checkpoints, achievements and backups

Already partway through a campaign in Xenia? Open **Storage → Saves and backups** to import your saves. Export uses the Xenia-family folder layout, so you can take them back. The launcher also accepts console save packages.

**Pick a backup folder once and the rest looks after itself.** A few seconds after a game writes a save, it is copied. So is anything else that changes:

| What | Where in the backup folder | Notes |
| --- | --- | --- |
| Saves and checkpoints | `Saves/<Game>/Latest/` | Laid out the way Xbox 360 emulators keep them, so they drop straight into Xenia and its relatives |
| A copy a day for a week | `Saves/<Game>/Earlier/<date>/` | For when a checkpoint goes wrong |
| Achievements | `Profile/Achievements/` | Restoring adds to what a device already has; an unlock is never lost |
| Launcher settings | `Profile/profile.json` | Name, menu music and volume, animation, sounds and rumble, picture quality, language and more |
| Each game’s own options | `Profile/Options/` | Sensitivity, invert, brightness and the rest of the game’s options menu |

```
Emergence Native Backups/
├── Saves/
│   ├── Gears of War/
│   │   ├── Latest/4D5307D5/…
│   │   └── Earlier/2026-12-06/4D5307D5/…
│   └── Gears of War 2/ …
└── Profile/
    ├── profile.json
    ├── Achievements/
    └── Options/
```

**New device, or a fresh install?** Point the launcher at the same folder. It spots the backup, says what is in it and when it was saved, and offers **Install backup**: your name, settings, achievements and options come straight back, and saves go into each game the next time it starts.

Earn an achievement in the game and a medal appears over the action with its own sound. The **Achievements** hub brings the four campaigns together. Open a game’s medal wall and flip a card to see what you did and when you earned it. The achievement names, artwork and progress come from your copy of the game. The **Collectibles** tab keeps track of what you've found in each campaign.

## Updates, music and controls

<p align="center"><img src="docs/screenshots/emergence-opening.jpg" width="650" alt="The Emergence Native emblem hangs above a red-lit fissure between gothic arches during the launcher’s opening."></p>

**Updates come to you.** Game code, the runtime and the graphics driver download in the background and are checked against the project’s signature before use. When a new launcher is out, it asks at a quiet moment (never mid-game), and Android installs it over the old one with your games and saves intact. **Settings → Help → Updates** shows everything at once, and **Automatic downloads** can be switched off there. If a game, runtime or driver update causes trouble, you can roll that pack back to its previous version.

At startup, a crack opens through black iron to reveal the menu. Its original music carries through shader preparation and fades as the game starts. Menus move at 60 fps by default; **Settings → Look → Animation** offers 120 for fast screens, or 30 and 15 to save battery. **Settings → Look → Effects** goes from Full to Simple or Still, and **Settings → Sound** turns the menu music down. **Y** switches the music on or off from anywhere in the menus. The launcher is available in English, Spanish, Brazilian Portuguese, French, Polish, Russian, Korean and Traditional Chinese. In-game languages depend on your copy.

<p align="center"><img src="docs/screenshots/interface-settings.jpg" width="44%" alt="Settings on the lower screen: the graphics driver strip, tiles for Picture, Sound, Look, In game, Player and Help, and Troubleshoot."> <img src="docs/screenshots/pack-updates.jpg" width="44%" alt="Updates screen with a Check again button and separate entries for the app, the engine and the graphics driver, each with its version."></p>
<p align="center"><sub>Settings and updates on the Thor's lower screen.</sub></p>

## Privacy and network use

**Settings → Player → Help improve the ports** offers **Everything** (anonymous player count and performance reports, the default), **Count only**, or **Nothing**. **Show a performance report** there previews exactly what would be sent. Crash reports ask permission each time.

<details>
<summary>What leaves the device and what the launcher fetches</summary>


| Feature | What it sends or fetches |
| --- | --- |
| Anonymous player count | About every five minutes while the app or a game is open, the project receives a random install ID, app and Android versions, language, device type, maker and model, screen count, CPU/GPU details, games set up and the game currently running. No player account is required. |
| Performance reports | After a session of at least a minute, the project can receive the game and map, frame timings and causes of slow frames, device and graphics settings, software versions, missing shader IDs and new graphics pipeline records. These reports exclude names, saves, game files and shader code. |
| Crash reports | You can review the technical details after a crash. They are sent to the project only when you choose **Send** for that report. |
| Report a problem | From **Settings → Help**, a game’s **Details** or the panel over a running game, describe what went wrong and pick what kind of problem it is. Your note goes with device and sound details, the launcher’s settings, installed versions, the last session’s performance summary and recent logs. Your player name is removed from the logs. No saves, no game files, no account. |
| Updates and artwork | The app checks the project’s signed update list. With online artwork enabled, it fetches game art from IGDB and the Crimson Omen from the Gears wiki and caches them locally. SteamGridDB is an optional fallback using your own key. Switch off **Settings → Look → Game artwork from IGDB** to use only art from your own game files. |

</details>

## FAQ

<details>
<summary><b>Where do I get the games?</b></summary>

From your own copies. Locate and provide your own disc images or extracted game folders, title updates and the *RAAM’s Shadow* add-on. The app contains none of them and never downloads them.
</details>

<details>
<summary><b>Which title updates do I need?</b></summary>

*Gears of War* TU5, *Gears of War 2* TU6, *Gears of War 3* TU6 and *Gears of War: Judgment* TU4. The launcher tells the right file apart by its fingerprint, so a folder of differently numbered copies is fine. If one is missing, the game still installs and starts once you add it.
</details>

<details>
<summary><b>Does it work on my device?</b></summary>

It is built and tested on the AYN Thor (Snapdragon 8 Gen 2, Adreno 740). Other 64-bit Snapdragon devices with Adreno graphics, Android 11 or later and about 8 GB of RAM should work, some at lower settings. The launcher checks your GPU before copying anything, and **Quality: Auto** picks a level for it. You need a controller.
</details>

<details>
<summary><b>The picture is static or broken. Can I use another graphics driver?</b></summary>

Yes. **Settings → Graphics driver** (the strip at the top, also under **Picture**) chooses between **Emergence** (our Turnip build, tuned for these games), **this device's own** driver, or a driver you add yourself from a zip made for Android emulators (a `meta.json` and a `.so` file). **Recommended** uses Emergence on Adreno 6xx and 7xx chips, and the device's own driver on newer Adreno 8xx chips (such as the Odin 3's 830 or the Poco F7's 825), where our build doesn't draw correctly yet, and on any GPU that isn't an Adreno. If the picture is broken, try another choice or a newer Turnip driver zip. If a driver can't run on your GPU at all, the game falls back to the device's own driver instead of closing. Some fixes, such as the Gears 3 stalk fix, live in the Emergence driver and don't apply with other drivers.
</details>

<details>
<summary><b>Device storage or microSD card?</b></summary>

Device storage if you have room: installs run several times faster and games load faster. A microSD card works, but a slow card can make textures arrive late.
</details>

<details>
<summary><b>Can I bring my Xenia saves, or take mine back?</b></summary>

Yes, both ways, from **Storage → Saves and backups**. The backup folder itself uses the same layout, so its saves drop straight into Xenia.
</details>

<details>
<summary><b>Is multiplayer supported?</b></summary>

Not yet. The campaigns are single-player for now. Same-Wi-Fi Horde is on the list to try.
</details>

<details>
<summary><b>Something looks wrong. How do I tell you?</b></summary>

Use **Report a problem** from **Settings → Help**, a game’s **Details**, or the panel over a running game. Say what happened and where; the launcher attaches the technical details. Your player name is removed and nothing personal is sent.
</details>

## On the roadmap

**Next priorities.** Shorter first launches by preparing shaders when a game updates, wider coverage of effects that cause first-use hitches, and faster installs, above all on microSD cards.

**Longer-term plans.** A quality upscale from 720p to 1080p on stronger chips, per-game button remapping and touch controls for phones. Same-Wi-Fi **Horde** is an experiment the team wants to try. Multiplayer and save states are still research ideas.

## Credits and license

Emergence Native builds on **rexglue** and its **Xenia** foundations, **Mesa/Turnip**, **SDL**, **Vulkan-Headers** and **Vulkan Memory Allocator**. **COGBox** supplied reference function hints for *Gears 3*. The team also studied the **MCLA recompilation patches**. The project’s original code is licensed under **GPL-3.0-only**. The menu music is original to the project. Official builds include licensed UI sounds that can't be redistributed, so builds from public source use fallback sounds. [Source license](LICENSE) · [Third-party credits and provenance](docs/THIRD_PARTY.md)

Gears of War and Xbox are trademarks of Microsoft. Emergence Native is an independent fan project unaffiliated with Microsoft or The Coalition.
