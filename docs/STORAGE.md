# Storage layout

Set up and verified 2026-11-27. The project uses **two roots and nothing else**. Both are named in `tools/toolchain.local.json` (gitignored) as `fast_root` and `bulk_root`; every script reads them through `tools/env.py`. No script contains a drive path.

| Root | On this PC | Drive | Used for |
|---|---|---|---|
| Fast | `C:\dev\EmergenceNative\` | C:, NTFS, internal | Everything builds read or write often |
| Bulk | `D:\Projects\Emergence Native\` | D:, **NTFS**, WD My Passport (USB), 1,688.8 GB free of 3,726 GB | Large files written once and rarely read |

The bulk path contains a space. Scripts quote it, and the archive, report and codegen-check paths were all run against it.

**C: free space:** the task brief expected about 109 GB free. C: actually had **938.1 GB** free at the start of this session (937.9 GB at the end). The 60/80 GB budget below is enforced regardless.

## Fast root (`fast_root`)

| Folder | In git | Contents | Removed by |
|---|---|---|---|
| `tools/`, `sdk/patches/`, `frontend/`, `games/`, `tests/`, `docs/`, ... | yes | Source, patches, docs | never |
| `sdk/upstream/` | submodule | Pinned rexglue `ebac1cf` plus the applied patch series | never (`prepare_sdk.py --restore` un-applies) |
| `toolchain/` | no | NDK r30, Python, git, llvm-mingw, CMake/Ninja, Vulkan-Headers, VMA | never by `clean.py` (see below to rebuild) |
| `build/` | no | One tree per configuration: `sdk-android`, `sdk-host`, `gow3-android` and `gow3-host` (game-derived object files, `libgow3.so`, and the Windows reference `gow3.exe`), `frontend`, `probe`, `rt-tests`, `logs` | `clean.py --build` |
| `cache/`, `tmp/` | no | Redirected tool caches and temp files | `clean.py --cache` |
| `private/work/` | no | Owner-generated game C++ and engine binaries (empty until the owner runs codegen) | `clean.py --generated` |
| `private/development.p12` | no | APK signing key | **never** |
| `out/` | no | Current APKs and `rt-tests/` | older APKs and captures move to D: with `clean.py --archive-older-than N` |
| `scratch/<date>-<name>/` | no | Disposable experiments | `clean.py --scratch` |

## Bulk root (`bulk_root`)

```
D:\Projects\Emergence Native\
  game-inputs\        owner's discs/ISOs, extracted game files, title updates (read only during codegen/import)
  archive\apks\       older APK builds          (2026-11-27\: the four step 1 APK files)
  archive\generated\  optional zipped snapshots of generated C++
  archive\caches\     optional archived shader caches
  captures\           Thor run logs, probe reports, frame captures, crash dumps  (2026-11-27\screenshots\)
  backup\keys\        backup copy of development.p12
  scratch-bulk\       large one-off experiment output that does not need speed
```

Never on D:: build trees, compiler caches, temp folders, toolchains, git repositories.

## Works with D: unplugged

`build_apks.py`, `build_sdk.py`, `build_rt_tests.py`, `validate.py` and `bootstrap.py` never touch the bulk root. Verified by pointing `bulk_root` at a missing path (`Q:/Missing Drive/Emergence Native`) and rebuilding: both APKs built, signed and verified. Scripts that need D: stop with a clear message and change nothing:

```
Bulk storage is not available: "Q:\Missing Drive\Emergence Native" does not exist.
Plug in the external drive (or fix bulk_root in tools/toolchain.local.json) and run this again. Nothing was changed.
```

That applies to `clean.py --archive-older-than` and `owner_codegen.py`. `clean.py --report` prints the fast root and reports the bulk root as not present. Owner device scripts save to `captures\` on D: when it is present and to `out\` otherwise.

## Tool caches and temp files

`tools/env.py` builds the environment for every child process, so the redirection does not depend on the shell that started the script:

| Variable | Points to |
|---|---|
| `TEMP`, `TMP`, `TMPDIR`, Java `java.io.tmpdir` | `tmp/` |
| `PIP_CACHE_DIR` | `cache/pip` |
| `GRADLE_USER_HOME` | `cache/gradle` (Gradle is not used today) |
| `CCACHE_DIR` | `cache/ccache` (not used today) |
| `XDG_CACHE_HOME`, `XDG_CONFIG_HOME` | `cache/xdg`, `cache/xdg-config` |
| `ANDROID_USER_HOME`, `ANDROID_EMULATOR_HOME`, `ANDROID_AVD_HOME` | `cache/android-user` |
| `PYTHONPYCACHEPREFIX` (and `PYTHONDONTWRITEBYTECODE=1`) | `cache/pycache` |
| `CLANG_MODULE_CACHE_PATH`, `NUGET_PACKAGES`, `npm_config_cache` | under `cache/` |

Run scripts with `tools\py.cmd <script>` so the project Python is used. The SDK build used to write its libraries into the submodule (`sdk/upstream/out`); patch 0004 redirects them into the build tree.

## Budgets and rules

- Fast root: warning at **60 GB**, stop and ask the owner at **80 GB**. `env.check_budget()` runs before SDK builds and codegen; `clean.py --report` exits with code 2 at the stop level. Current size: **4.79 GB**.
- Bulk root: warning at **500 GB** (the folder, not the drive). Current size: 1.3 MB.
- One build tree per configuration. To change settings use `build_sdk.py configure --fresh`, which deletes the old tree first. No `build2`, `build-old`.
- Logs: `build/logs/` keeps the newest 12 files. Only small result records are committed under `docs/evidence/`.
- Shader caches do not exist on the PC yet. When the game host creates them on the device they must be size-capped there; archived copies go to `archive\caches\` and count toward the 500 GB warning.

## `tools/clean.py`

```
tools\py.cmd tools\clean.py --report                  sizes of both roots, deletes nothing
tools\py.cmd tools\clean.py --build                   delete build trees
tools\py.cmd tools\clean.py --cache                   delete cache/ and tmp/
tools\py.cmd tools\clean.py --generated               delete private/work/ (generated game code, engine binaries)
tools\py.cmd tools\clean.py --scratch                 delete scratch/ experiments
tools\py.cmd tools\clean.py --archive-older-than N    move old APKs and captures from out/ to D:
```

Add `--dry-run` to see what would happen. Deletion is only possible inside `build/`, `cache/`, `tmp/`, `private/work/` and `scratch/` of the fast root; anything else is refused. It never deletes `development.p12`, `private/keys/`, `backup/keys/`, `game-inputs/`, any `saves/` folder, `docs/` or committed source. Archiving copies to D:, verifies SHA-256, then removes the source, and always leaves the newest APK of each app in `out/`.

## Signing key

`private/development.p12` was copied to `D:\Projects\Emergence Native\backup\keys\development.p12` and verified: both files have SHA-256 `EF683FAAF8B95E85C0A66B143E3F594380DB4772CB6EC0F4A5926B489EA807E4`.

**Keep a third copy somewhere safe that is not this PC and not git** (a password manager attachment or a USB stick). If the key is lost, new APKs cannot install over existing ones: each app would have to be uninstalled first, which deletes its saves and imported game files.

## Toolchain

| Tool | Location | Version | Source |
|---|---|---|---|
| Android NDK | `toolchain/android-ndk-r30` | r30, 30.0.16248370 (clang 21.0.0) | Copied from the FightNight3OGX Temp folder, which was not modified. 8,675 files, 2,159,660,812 bytes, same count and size as the source; `clang`, `clang++` and the CMake toolchain file hash-identical |
| Python | `toolchain/python/python.exe` | 3.12.10 | Official `python` NuGet package (SHA-256 `0EB85C2D...3DE3B8`); `python.exe` carries a valid Python Software Foundation signature |
| git | `toolchain/git/cmd/git.exe` | 2.56.0.windows.4 | Copied from the Codex runtime folder (no git was installed system-wide) |
| Host compiler | `toolchain/llvm-mingw` | llvm-mingw 20261117, clang 23.1.6 | Copied from the FightNight3OGX Temp folder; builds the Windows code generator |
| CMake, Ninja | `toolchain/host-tools` | 3.31.10, 1.13.0 | `pip install --target` |
| Vulkan-Headers, VMA | `toolchain/deps` | v1.4.313, v3.2.1 | Pinned git clones (moved from `cache/`) |
| libadrenotools source | `toolchain/deps/libadrenotools` | commit `8fae8ce` (2024-09-10) | `github.com/bylaws/libadrenotools` with its `linkernsbypass` submodule, BSD-2-Clause. Not built or used yet; kept for a possible custom-driver test |
| Vulkan validation layer (ARM64) | `toolchain/deps/vulkan-validation` | 1.4.363.1 | Khronos `android-binaries-1.4.363.1.zip` (SHA-256 `2C17B00A...C41AF4`), downloaded 2026-11-27 with the owner's approval. Debug aid; only in the private APK when `build_gow3_apk.py --validation` is used |
| Mesa source (for Turnip) | `toolchain/deps/mesa-26.3.1` | 26.3.1 | `archive.mesa3d.org/mesa-26.3.1.tar.xz` (SHA-256 `4e4e438e...7348961`), downloaded 2026-11-27, about 384 MB unpacked. Built by `tools/build_turnip.py` into `build/turnip-android` (output `out/turnip`); the script changes one line of its `meson.build` (flex `--wincompat`). |
| Mesa build tools (Python) | `toolchain/host-tools/mesa-pydeps` | meson 1.12.1, mako 1.4.3, pyyaml 6.0.4, packaging 26.4 | PyPI, installed with `pip --no-cache-dir --target`; used only through `PYTHONPATH` by `tools/build_turnip.py`. |
| winflexbison | `toolchain/host-tools/winflexbison` | 2.5.25 | `github.com/lexxmark/winflexbison` release zip (SHA-256 `8d324b62...2b6ac135`), downloaded 2026-11-27. |
| glslang (Khronos) | `toolchain/host-tools/glslang` | 16.6.0 | `github.com/KhronosGroup/glslang` release `glslang-16.6.0-windows-x86_64-release.zip` (SHA-256 `82bf434e...694a8d9b`), downloaded 2026-11-27 with the owner's approval. Build-time shader compiler for Mesa; `glslang.exe` is copied to `glslangValidator.exe`. |
| Android SDK | `C:\Users\<user>\AppData\Local\Android\Sdk` | platform 34, build-tools 36.0.0 | Left in place, recorded in the config |
| JDK | `C:\Program Files\Java\jdk-24` | 24.0.1 | Left in place, recorded in the config |

Nothing depends on `%TEMP%` or the Codex runtime any more. To rebuild `toolchain/` on another machine: copy `tools/toolchain.example.json` to `tools/toolchain.local.json`, place the NDK, Python, git and llvm-mingw as above, and run `tools\py.cmd tools\bootstrap.py`.

## Verification record (2026-11-27)

| Check | Result |
|---|---|
| D: reachable, filesystem, free space | Yes; NTFS; 1,688.8 GB free |
| Key backup SHA-256 matches | Yes |
| NDK copy verified | Yes (count, total size, three file hashes, `clang --version`) |
| Hard-coded paths in scripts and configs | None (`tools/validate.py` checks tracked sources). Step 1 logs under `docs/evidence/` keep their original paths as historical records |
| Both APKs rebuild, sign and verify | Yes (APK Signature Scheme v3; `zipalign -c -P 16` passed) |
| SDK reconfigured and rebuilt from the new toolchain location; same 6 diagnostics | Yes, with the Step 1 patch state (`build_sdk.py --through 4`). The same three files and six lines |
| Frontend and probe build with the bulk root missing | Yes |
| Step 1 APKs and screenshots moved to D: | Yes, with `clean.py --archive-older-than 0` |
