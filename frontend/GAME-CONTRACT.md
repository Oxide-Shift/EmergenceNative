# What every game owes the launcher

One page for whoever works on a game (Gears of War, 2, 3, Judgment). The launcher is the product the player
sees; each game plugs into it the same way. Gears 3 has all of this built (2026-11-29); none of it has had a
device run yet. Details and reasons are in `frontend/README.md`.

Game ids: `gow1`, `gow2`, `gow3`, `gowj`. Package: `org.emergencenative.<id>`. Everything below goes through
the launcher package `org.emergencenative.frontend`. Both apps must be signed with the same key, and the
launcher must be installed first (the permission is signature-level).

Manifest: `<uses-permission android:name="org.emergencenative.frontend.permission.SHARE"/>` and `<queries>`
for the package `org.emergencenative.frontend` and the provider authority `org.emergencenative.frontend.share`.

| # | What | How |
|---|------|-----|
| 1 | Player name | Launch intent string extra `en.player_name` (1 to 15 letters, digits, single spaces; absent if not set). It becomes the profile's display name. The save folder name must not change with it. |
| 2 | Achievements | At start, write through the provider: `<id>/achievements/<TITLEID>/catalog.json` (array of `id, label, description, unachieved_description, gamerscore, flags, image_id`), `<image_id>.png`, `title.png`; and `<id>/achievements/<TITLEID>.toml` (`[unlocked.<n>]` / `filetime = N`) at start and whenever it changes. |
| 3 | Saves out | Push every save file as it is written: `<id>/saves/<TITLEID>/00000001/<save>/<file>` and `<id>/saves/<TITLEID>/Headers/00000001/<save>.header`. The launcher backs them up and exports them. |
| 4 | Saves in | Before the engine starts: `query(<id>/saves-in)` gives rows `path, size`; read each with `openInputStream(<id>/saves-in/<path>)`; a row `<TITLEID>/00000001/<name>` with no sub-folder that starts with `CON `, `LIVE` or `PIRS` is a console package to unpack; `<TITLEID>.toml` is achievement progress to merge. Move anything replaced aside, never delete it. Then `delete(<id>/saves-in)`. |
| 5 | Overlay | On `KEYCODE_BUTTON_MODE` and Back: `startActivityForResult(new Intent("org.emergencenative.frontend.SESSION_OVERLAY").setPackage("org.emergencenative.frontend").putExtra("game", "<id>"), n)`. Result 2 means the player confirmed End session: save and close. |
| 6 | Artwork | The launcher shows each game's own art everywhere (backdrop, card cover, emblem, menu backdrop, achievement pictures), always taken from the player's own files on the device, never shipped. The game session must tell the launcher session, with file names and texture names: the key art (Gears 3: `nxeart` inside the disc image, `nxebg.jpg` 1920x1080 and `nxeslot.jpg`), the emblem and menu backdrop (Gears 3: `GearStart.xxx`, textures `img_OmenLogo`, `img_DingOmen`, `img_BGlg`), the package and texture formats if they differ from Gears 3's, and anything in the picture that repeats the title (Gears 3's logo is painted out at 1066..1606 x 106..204). Also the tagline the owner chose and the title id. |
| 7 | Numbers | During steady play, send the launcher session `top` and `dumpsys meminfo` for the launcher. It must cost the game nothing. |

All provider addresses start `content://org.emergencenative.frontend.share/`. Writes are whole files through
`ContentResolver.openOutputStream`; if the launcher is absent, skip quietly.

## What a game can expect from the launcher

The other half of the bargain. A game does not build any of this itself.

- **Player name:** asked for once, shown up front, changed any time; handed over on every start.
- **Saves:** every save the game hands over is mirrored and, if the player chose a backup folder, copied there within seconds (newest set plus one copy a day for a week). The player can bring saves in from another Xbox 360 emulator or a console (folders or single package files) and take them out for an emulator. Name, settings and achievement progress are backed up apart from the saves.
- **Overlay:** the panel that swings in over the game from the left or right edge: Return to game, Achievements, Controller settings, More settings, End session with a confirm. The game only opens it and obeys the result.
- **Lower screen** on two-screen handhelds: dimmed beside the game with time, signal and battery, the achievement count, and a tucked-away tray; a touch wakes it, it sleeps again after twelve seconds.
- **Achievements:** the game's own list and pictures shown on its wall, in the hub across all games, on the lower screen and in the overlay, with progress.
- **Artwork:** the game's key art, emblem and menu backdrop, read from the player's files, used across the launcher.
- **Install and title updates:** the install screen (stage, time passed, time left) and the title-update guide with a file check; the game supplies an `Install.Worker`.
- **First start:** the walkthrough explains names, installs, saves, achievements and the overlay, so a game needs no tutorial for them.
- **Staying out of the way:** menu music stops when a game starts; the launcher gives up its memory and draws nothing while a game runs; its diary records why a process ended; crash reports are offered to the player and sent only on their say.

Rules that hold for every game: never install or force-stop the launcher while a game is running; no game
discs, extracted data, logos or artwork in a commit, an APK or a release; the player never installs a game app
by hand in the finished product.

## One app: game packs and updates

Approved by the owner 2026-11-29. Emergence Native is the only installed app. It holds the launcher and a generic
game host (own process). A game's code arrives as signed packs the launcher downloads into its private
storage; updating a game is a download and a switch, with no system prompt. Only the launcher itself updates
as an APK. Launcher side (`Packs`, `SelfUpdate`, `UpdatesScreen`) is built and passed an emulator run against
the real Gears 3 packs; the host module and the load-from-app-storage proof on a device are the game side's.

**Pack** (`tools/build_pack.py`, game side): a zip with `pack.json` and the files at its root (folders up to
four deep, names `[A-Za-z0-9._+-]`). `pack.json`: `format` 1, `kind` (`game` | `runtime` | `driver`), `id`,
`version` (for people), `build` (64-bit integer, `YYYYMMDDHHMM`, compared for newer), `content`, `host_api`,
`abi`, `files` [{`path`, `size`, `sha256`}] listing every file, and for games `title_id`, `requires`
[{`kind`, `id`, `build`}], `load` (libraries in order, the entry library last), `entry`, `arguments`
(`${files}` `${game_root}` `${cache}` `${pack}`), `notes`, and `stage` (`experimental` | `preview` | `release`:
the maturity chip on the game's card, "Experimental build", "Preview" or none; absent means `experimental`).

**Index** (`index.json`, beside the public release): `launcher` {`version`, `versionCode`, `size`, `sha256`,
`url`} and `packs` [{`kind`, `id`, `version`, `build`, `host_api`, `size`, `sha256`, `url`, `requires`,
`notes`, `min_free_bytes`}]. A bare file name in `url` means "beside the index".

**Signatures**: SHA256withECDSA, DER, detached: `index.json.sig` and `<pack>.zip.sig`, fetched from the same
address plus `.sig`. The public key (X.509 PEM) ships in the APK as `assets/packs.pub`. Today that is the
development key; the release key is the owner's to create and hold, and never enters a repository.

**On the device**: `files/packs/<kind>/<id>/<build>/` (internal storage; files read-only), `current` (one line:
the build in use) and `previous` (for going back). The host loads from `Packs.current(context, kind, id)`.
`Packs.HOST_API` is 1; a pack asking for more waits for a launcher update. The index address is empty in the
source until the public repository exists, and while it is empty the app contacts nothing.

**Unlocks**: `UnlockCard` is the launcher's "achievement unlocked" card and sound. The host calls
`show(name, what it took, game, gamerscore, picture)` on a card it adds to its own window; until the host
lives in this APK, the launcher shows it on the lower screen when the unlock file arrives.

## Running inside the launcher (host/android)

Agreed with the Gears 3 session on 2026-11-29; compiled into the launcher, not yet run on a device.

- `org.emergencenative.host.GameHostActivity` (own process `:game`) is compiled into the launcher from
  `host/android/src` with SDL's Java side. It imports nothing from the launcher.
- The launcher starts it when the game pack and the runtime pack it names in `requires` are on the device
  (`Games.hosted`); otherwise the separate development app is opened as before. Extras: `game`, `game_pack`,
  `runtime_pack`, `driver_pack` (optional), `game_root`, `files`, `en.player_name`, `en_args` (testing).
- One folder per game on the app's shared storage, `<external files>/<id>/`: `game/`, `update/`, `user/`,
  `achievements/`, `cache/`, `logs/`, `saves-in/`. `game_root` and `files` are both this folder today.
- Live saves: `user/B13EBABEBABEBABE/<TITLEID>/00000001/<save>/` and `.../Headers/00000001/<save>.header`; the
  launcher exports and backs up straight from there. Imports wait in `saves-in/` (same shapes as the provider
  inbox, console packages as single files); the host takes them in at start and empties it.
- Achievements: `achievements/<TITLEID>/catalog.json` with the pictures, unlocks in
  `user/achievements/<TITLEID>.toml`.
- Achievement progress (optional): `achievements/<TITLEID>/progress.json`, one object keyed by achievement id:
  `{"12": {"have": 37, "need": 100}, "15": {"have": 3, "need": 5}}`. Only counted achievements that are still
  locked need an entry (kills, collectibles, chapters, matches); `need` is the game's own target, `have` the
  game's own counter, both whole numbers. Written by the game's hooks from the game's counters: at start, at
  each checkpoint or save, and when a counter the game reports changes; written to a temporary file and renamed
  so the launcher never reads half a file. The launcher shows a bar and "37 / 100" on the locked card and lists
  achievements under way first. A game that writes nothing shows its cards as before.
- Collectibles (optional): `collectibles.json` in the game folder, `{"found": ["3", "12"]}`: the collectibles this
  profile has picked up, by the numbers in the launcher's own list (`frontend/assets/collectibles/<game>.json`,
  field `num`). Gears of War 3 numbers its collectibles and its COG tags separately, so there the keys are `"C12"`
  (collectible 12) and `"T3"` (tag 3). Written by the game's hooks from the game's own record of what is found
  (the profile or save, so items found before this existed count too): at start, and whenever one is picked up;
  temporary file and rename, as above. The launcher's finder (Achievements > Collectibles, and the lower screen
  during play) ticks these; until a game writes the file the player ticks by hand. If the list's order or
  numbering does not match the game's own, say so and the list is changed, not the game.
- Where the player is (optional): `status.json` in the game folder, `{"act": 2, "chapter": 3}`, the campaign act
  and chapter being played, numbered as in the same list (`act`, `chapter`); `{}` or no file outside the campaign.
  Written when the chapter changes. The finder marks that chapter "You are here" and opens on it.
- News, as broadcasts limited to this package: `org.emergencenative.host.UNLOCKED` (`game`, `achievement`) and
  `org.emergencenative.host.SAVED` (`game`). The launcher shows the unlock card and starts the backup.
- Install: the game provides `Gow3Install.run(Context, Uri source, File root, InstallSink)` in the host package,
  stages 0 inspect, 1 copy, 2 title update, 3 verify, 4 finish, `InstallProblem` for what the player should read.
  Not written yet; the launcher's adapter to `Install.Worker` follows it.
