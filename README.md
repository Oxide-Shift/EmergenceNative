# Emergence Native

**The four Xbox 360 *Gears of War* games, running natively on Android phones, tablets and handhelds.** Play the campaigns, Horde with a squad of bots, and Versus against bots, with a controller or just your thumbs. You bring your own copies of the games.

**[Download](../../releases/latest)** · **[Guide](docs/GUIDE.md)** · [FAQ](docs/GUIDE.md#faq) · [Changelog](CHANGELOG.md) · [Report a problem](../../issues/new/choose) · [Website](https://oxideshift.com)

<p align="center"><a href="https://www.youtube.com/watch?v=t5SqdB1R_k8"><img src="docs/screenshots/trailer.jpg" width="720" alt="Watch the trailer: Emergence Native - Everybody Comes Home"></a></p>

<p align="center"><img src="docs/screenshots/phone/library.jpg" height="230" alt="The library on a phone: the four games as cards on one landscape screen."> <img src="docs/screenshots/thor-two-screens-library.jpg" height="230" alt="The library on a handheld with two screens: the selected game on the upper screen, the four games as cards on the lower one."></p>
<p align="center"><sub>One app for one screen or two: on a phone, and on a handheld with two screens.</sub></p>

> **A public test, not 1.0 yet.** All four games can be played, and some chapters still have visual faults. What to expect from each is [below](#where-each-game-stands).

> **AI disclosure.** I used AI coding tools to help write the Android ports and the launcher. I tested the games on my AYN Thor and my AYN Odin 3 Portal. The page says where its speed figures come from.

## What you need

- A **64-bit Android device** with Android 11 or later and about 8 GB of RAM.
- A **Snapdragon chip with Adreno graphics** is best. [Mali support](docs/GUIDE.md#mali-graphics-chips) is early.
- About **8 GB of storage per game**.
- **Your own game files:** disc images (`.iso`) or game folders, and each game's title update. The app contains no game files and never downloads them.

## Quick start

1. **Download the app.** Get the latest `EmergenceNative-….apk` from **[Releases](../../releases/latest)**.
2. **Install it.** Open the APK on your device. If Android asks, allow installs from that source once.
3. **Have your games ready.** Put your own *Gears of War* disc images (`.iso`) or game folders, their title updates, and any DLC you own, anywhere on the device or microSD card. Zipped is fine.
4. **Open Emergence Native and follow the walkthrough.** It finds your files, asks where to install, and installs every game by itself while you read.
5. **Pick a game and press Play now.** The first launch prepares shaders for a few minutes; after that it starts quickly.

That’s it. Updates arrive inside the app from then on. More detail is in [the guide](docs/GUIDE.md#getting-started).

## Where each game stands

All four games can be played today, and all four are still marked **Experimental** in the app.

| Game | Title update | Snapdragon 8 Gen 2<br><sub>AYN Thor, Odin 2, Galaxy S23</sub> | Snapdragon 8 Elite<br><sub>AYN Odin 3, Galaxy S25</sub> | Still rough |
| --- | :---: | :---: | :---: | --- |
| *Gears of War* | TU5 | 25-30 fps | 30 fps, holds 40, up to 60 | Some pop-in, mostly in later acts; a rare crash at one cutscene |
| *Gears of War 2* | TU6 | 25-30 fps | 30 fps, mostly holds 40, up to 60 | Some shadow flicker; pop-in at Sinkhole |
| *Gears of War 3* | TU6 | 27-30 fps | 30 fps, holds 40, up to 60 | Late-loading textures; a rare flash on Locust stalks |
| *Gears of War: Judgment* | TU4 | 25-30 fps | 30 fps, up to 60, drops in big fights | Black rectangles in Act III; pop-in after some camera cuts |

**On other devices**

- **Snapdragon 8 Elite Gen 5:** usually 30 fps in all four games.
- **Snapdragon 8 Gen 3:** usually close to 30 fps in *Gears 2*, *3* and *Judgment*. We have too few reports for the first game.
- **Older or smaller Snapdragon chips:** they vary a lot. Lower **Quality** levels help.
- **Mali chips:** [early support](docs/GUIDE.md#mali-graphics-chips), slower for now, and being worked on.
- **Samsung Exynos:** some of these phones run the games slowly, and some can't start them yet.

We measure on an AYN Thor, an AYN Odin 3 and a Galaxy tablet. The rest comes from the speed reports players share. People have opened the app on more than 400 different device models, and most of them are phones.

## Getting help

- **Something went wrong in a game?** Open **Report a problem** in the app right after it happens. It attaches the technical details, and nothing is sent until you press **Send**.
- **Want an answer, or have an idea?** Open an [issue](../../issues/new/choose). The form asks for what we need.
- **Want to help?** See [Helping out](CONTRIBUTING.md). A report from a device we don't own is worth a lot.
- **What does the app send?** [Privacy and network use](docs/GUIDE.md#privacy-and-network-use) lists all of it, and you can turn it off.

## New versions

New features come in planned versions, with at most one smaller fix version in between. The app offers each one by itself. Every change is in the [changelog](CHANGELOG.md), and [how a version is made](docs/RELEASING.md) explains the steps.

## What's next

**Next priorities.** More speed on Mali chips. Smoother 40 and 60 fps on more chips. Tuning Hollow, our driver for Adreno 8xx. Touch controls that know the pause menu. Shorter first launches and faster installs, above all on microSD cards.

**Longer-term plans.** A quality upscale from 720p to 1080p on stronger chips and per-game button remapping. Same-Wi-Fi **Horde** is an experiment the team wants to try. Online multiplayer and save states are still research ideas.

## Credits and license

Emergence Native builds on **rexglue** and its **Xenia** foundations, **Mesa/Turnip**, **SDL**, **Vulkan-Headers** and **Vulkan Memory Allocator**. **COGBox** supplied reference function hints for *Gears 3*. The team also studied the **MCLA recompilation patches**. The graphics drivers the launcher offers for download belong to their authors, named beside each one; **Turnip V39-patched** and the recipe **Hollow** is built from are by **StevenMXZ**. The project’s original code is licensed under **GPL-3.0-only**. The menu music is original to the project. Official builds include licensed UI sounds that can't be redistributed, so builds from public source use fallback sounds. [Source license](LICENSE) · [Third-party credits and provenance](docs/THIRD_PARTY.md)

Gears of War and Xbox are trademarks of Microsoft. Emergence Native is an independent fan project unaffiliated with Microsoft or The Coalition.

> **About the screenshots.** In the app, every game shows its real artwork: the box art and backdrop from your own game files, and key art from [IGDB](https://www.igdb.com/) if online artwork is on. That artwork belongs to its owners, so these screenshots were taken in a mode that hides it and shows the launcher's own art instead. The README contains no game footage for the same reason.
