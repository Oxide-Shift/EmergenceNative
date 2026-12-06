# Emergence Native

> **AI disclosure.** I used AI coding tools to help write the Android ports and the launcher. I tested the campaigns on my AYN Thor. The performance figures below come from that handheld.

**Play the four Xbox 360 *Gears of War* campaigns natively on Android.** Start at the prison with Marcus and Dom, jump straight into *Gears 3*, or take Kilo Squad through *Judgment*. One app holds whichever games you choose. On a Thor, the firefight fills the upper screen. The lower one stays dark until you want it.

**[Get started](#getting-started)** · [Why play natively?](#why-play-natively) · [Performance on the Thor](#performance-on-the-ayn-thor) · [Two-screen play](#playing-on-two-screens) · [Roadmap](#on-the-roadmap)

<p align="center"><img src="docs/screenshots/thor-two-screens-library.jpg" width="560" alt="Emergence Native on both screens of an AYN Thor: Gears of War's artwork with Play now on the upper screen, and the four campaigns as cards on the lower screen."></p>
<p align="center"><sub>Emergence Native on an AYN Thor: the game you pick fills the upper screen, and all four campaigns wait on the lower one.</sub></p>

**Work in progress.** In campaign testing on the AYN Thor, all four games usually reach the Xbox 360’s original 30 fps cap. Heavy scenes can dip into the mid-20s, and some chapters still have visual faults. The Thor is the only device tested so far. Reports from other players help identify the exact map, shader or device that needs attention.

## Why play natively?

A general-purpose Xbox 360 emulator has to handle whichever game you load. Emergence Native knows these four games ahead of time. Their original PowerPC CPU code is translated into ARM64 **before you play**, so your handheld runs it directly. A runtime supplies the Xbox services the games expect. The renderer handles Xbox graphics through Vulkan and a bundled Mesa Turnip driver for Adreno GPUs.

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

<p align="center"><img src="docs/screenshots/gears-2-cover.jpg" width="48%" alt="Marcus crouches behind a barricade in a ruined Gears of War 2 plaza."> <img src="docs/screenshots/judgment-gates.jpg" width="48%" alt="A Kilo Squad soldier approaches a tall iron gate in the blue evening light in Judgment."></p>
<p align="center"><sub>Gears of War 2 and Judgment on the Thor. Both captures show the games in play.</sub></p>

**Where you’ll still see rough edges.** In the first game, objects can pop into view in the later acts, and one cutscene still flickers dark. *Gears 2* still has some shadow flicker and pop-in at Sinkhole. *Gears 3* has occasional stray triangles and late-loading textures. *Judgment* can show black rectangles in Act III and pop-in after a camera cut. Fixes arrive through the launcher as they land.

## Getting started

You’ll need a **64-bit Android handheld or phone with a supported Snapdragon/Adreno chip**, Android 11 or later, about 8 GB of RAM, and a built-in or paired controller. The app checks your GPU before copying anything. Each game takes about 8 GB. Other compatible Adreno devices can try the graphics presets. Single-screen phones use landscape and a controller.

The first start walks you through setup. On a Thor, the steps play on the lower screen and the upper screen shows what each one is about.

1. **Say what to call you.** Your name goes into every game’s menus, profile and achievements.
2. **Let it find your files.** Allow file access once and the launcher looks through the device and your microSD card. It only reads. It recognises disc images (`.iso`) and extracted disc folders. It picks out the title update each game needs by its exact fingerprint, so a folder full of differently numbered copies is fine: *Gears of War* uses **TU5**, *Gears of War 2* and *3* use **TU6**, and *Gears of War: Judgment* uses **TU4**. It also asks whether to look for **RAAM’s Shadow**, the optional *Gears 3* add-on, which it finds even inside a `.zip`. A checklist shows what it found, for example *Found 9 of 9*. **Locate and provide your own** game files, title updates and add-on.
3. **Choose where the games live.** This device is recommended: installs run several times faster than on a microSD card, and games load faster. A microSD card works if you’re short on space.
4. **Watch them install.** Every game it found installs by itself, one after another, while you finish the walkthrough. A progress board shows each game’s stage, gigabytes copied, speed, time elapsed and the time left for everything. RAAM’s Shadow follows *Gears 3*.
5. **Play.** Choose a game and **Play now**. Allow a few minutes for **Preparing shaders** on the first launch. Later starts reuse that work. **Recommended** chooses a graphics preset for your GPU.

<p align="center"><img src="docs/screenshots/walkthrough-files-found.jpg" width="48%" alt="The walkthrough's file step on the upper screen: a checklist with each Gears game and its title update ticked, RAAM's Shadow ticked as an optional add-on, headed Found 9 of 9."> <img src="docs/screenshots/install-board.jpg" width="48%" alt="The install board: Gears of War ready, Gears of War 2 copying at 7 percent with gigabytes copied, speed, time elapsed and time left, and the other games next in line."></p>
<p align="center"><sub>Setup on a Thor: everything found, then every game installing by itself.</sub></p>

Anything the launcher didn’t find, you can add later: choose the game in **Library**, then **Set up**, and pick your files. Add-ons are added or removed from the game’s **Details**, and your saves stay. Replay the walkthrough from **Settings → Help → Quick start**.

The app includes no disc content, title updates or DLC. Game files, extracted assets, keys and generated game code are excluded from the public source and GitHub release downloads. Game code, the runtime and the graphics driver update inside the app.

## Playing on two screens

The first-start walkthrough already uses both screens: the steps and the controller buttons on the lower one, the checklist, install board and key art on the upper one. On steps that ask for something, **A** does it and **X** leaves it for later.

Choose a game card on the lower display and its artwork fills the upper one. Open Settings, Storage or Achievements and the upper screen changes with you. Once you launch a campaign, the lower display dims to the Emergence Native emblem. Tap it to wake it: you get **Achievements** and the session controls (back to the game, controller settings, **End session**). It sleeps again after a few seconds. On a single screen, **Guide** or **Back** brings the controls over the game.

<p align="center"><img src="docs/screenshots/gears-3-title.jpg" width="56%" alt="Gears of War 3 title screen on the upper display."> <img src="docs/screenshots/lower-screen-idle.jpg" width="36%" alt="The lower display is nearly black, with the Emergence Native emblem and a small status row."></p>
<p align="center"><sub>Gears 3 at its title screen on a Thor. The dimmed lower display is one tap away.</sub></p>

**Without letting go of the controller**, hold **Select** and move the right stick to change brightness, or hold **Select** and tap the bumpers for volume. Game rumble also works through the Thor’s own vibration motor. Switching apps or putting the device to sleep pauses the game. To finish for the day, reach a checkpoint and choose **End session**.

## Your checkpoints and achievements

Already partway through a campaign in Xenia? Open **Storage → Saves and backups** to import your saves. Export uses the Xenia-family folder layout, so you can take them back. The launcher also accepts console save packages. Pick a backup folder once for automatic copies, or choose **Back up now**. Your player profile, settings and achievement progress have their own backup alongside the saves.

Earn an achievement in the game and a medal appears over the action with its own sound. The **Achievements** hub brings the four campaigns together. Open a game’s medal wall and flip a card to see what you did and when you earned it. The achievement names, artwork and progress come from your copy of the game.

<p align="center"><img src="docs/screenshots/gears-3-ruins.jpg" width="760" alt="In Gears of War 3, Marcus and a squadmate look across sunlit ruins."></p>
<p align="center"><sub>Gears of War 3 on the Thor. An existing campaign save can come with you.</sub></p>

## Updates, music and controls

<p align="center"><img src="docs/screenshots/emergence-opening.jpg" width="650" alt="The Emergence Native emblem hangs above a red-lit fissure between gothic arches during the launcher’s opening."></p>

**Settings → Updates** covers the launcher, game code, runtime and graphics driver. One action applies available signed updates. If a game, runtime or driver update causes trouble, you can roll that pack back to its previous version. Android handles the launcher’s own app update.

At startup, a crack opens through black iron to reveal the menu. Its original music carries through shader preparation and fades as the game starts. Turn down the menu music, reduce background animation or switch on **Reduce motion**. The launcher is available in English, Spanish, Brazilian Portuguese, French, Polish, Russian, Korean and Traditional Chinese. In-game languages depend on your copy.

<p align="center"><img src="docs/screenshots/interface-settings.jpg" width="44%" alt="Lower-screen settings for reduced motion, simplified artwork, menu music and volume."> <img src="docs/screenshots/pack-updates.jpg" width="44%" alt="Updates screen with an Update now button and separate entries for the app, engine and graphics driver."></p>
<p align="center"><sub>Adjust the interface or check for a new driver without leaving the launcher.</sub></p>

## Privacy and network use

Open **Settings → Privacy** to control **Anonymous player count** and **Performance reports** separately. Both are on by default. Crash reports ask permission each time.

<details>
<summary>What leaves the device and what the launcher fetches</summary>


| Feature | What it sends or fetches |
| --- | --- |
| Anonymous player count | About every five minutes while the app or a game is open, the project receives a random install ID, app and Android versions, language, device type, maker and model, screen count, CPU/GPU details, games set up and the game currently running. No player account is required. |
| Performance reports | After a session of at least a minute, the project can receive the game and map, frame timings and causes of slow frames, device and graphics settings, software versions, missing shader IDs and new graphics pipeline records. These reports exclude names, saves, game files and shader code. |
| Crash reports | You can review the technical details after a crash. They are sent to the project only when you choose **Send** for that report. |
| Report a problem | From **Settings → Help**, a game’s **Details** or the panel over a running game, describe what went wrong and pick what kind of problem it is. Your note goes with device and sound details, the launcher’s settings, installed versions, the last session’s performance summary and recent logs. Your player name is removed from the logs. No saves, no game files, no account. |
| Updates and artwork | The app checks the project’s signed update list. With online artwork enabled, it fetches game art from IGDB and the Crimson Omen from the Gears wiki and caches them locally. SteamGridDB is an optional fallback using your own key. Switch off online artwork to use art from your own game files. |

</details>

## On the roadmap

**Next priorities.** Shorter first launches by preparing shaders when a game updates, wider coverage of effects that cause first-use hitches, and faster installs, above all on microSD cards.

**Longer-term plans.** A quality upscale from 720p to 1080p on stronger chips, per-game button remapping and touch controls for phones. Same-Wi-Fi **Horde** is an experiment the team wants to try. Multiplayer and save states are still research ideas.

## Credits and license

Emergence Native builds on **rexglue** and its **Xenia** foundations, **Mesa/Turnip**, **SDL**, **Vulkan-Headers** and **Vulkan Memory Allocator**. **COGBox** supplied reference function hints for *Gears 3*. The team also studied the **MCLA recompilation patches**. The project’s original code is licensed under **GPL-3.0-only**. The menu music is original to the project. Official builds include licensed UI sounds that can't be redistributed, so builds from public source use fallback sounds. [Source license](LICENSE) · [Third-party credits and provenance](docs/THIRD_PARTY.md)

Gears of War and Xbox are trademarks of Microsoft. Emergence Native is an independent fan project unaffiliated with Microsoft or The Coalition.
