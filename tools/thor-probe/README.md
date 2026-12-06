# Thor capability probe — build only

Build with `tools\py.cmd tools\build_apks.py probe`; output `out/ThorProbe-<label>.apk` (label `step2` by default). Development signer is private under `private/`; retain it for updates. The APK is ARM64/API 30, compiled against platform 34. No Internet permission, game code or game assets. The Java shell records displays/refresh modes and one thermal-headroom sample; native code records CPU topology/page size, Vulkan properties/UUIDs, core/extended features, all advertised extensions, renderer-used extension presence and texture/render-target format support. `generate_fields.py` checks all selected SDK `REX_VK_FEATURE`/`REX_VK_FEATURE_2` field names against generated dumps. Core promotion and missing extensions must be interpreted together.

The checked coverage is source coverage, not proof of driver correctness. Unsupported optional feature structures are marked unavailable. A system-Vulkan loader failure is recorded where possible. There is no custom-driver test, graphics surface, game execution or frame-rate test. CPU sysfs permissions can hide values. Thermal NaN may mean unavailable or rate-limited; firmware/API presence alone is not a successful thermal measurement.

## Owner-run workflow (not executed by the agent)

1. Connect and authorize the Thor in your normal Windows session using your existing ADB server.
2. From the repository root, run `tools\thor-probe\Install-Run-Probe.cmd` (or pass `--serial <serial>` if multiple devices are present). It installs the newest `out/ThorProbe-*.apk`.
3. When the app says Report ready, press Enter in the Windows console. The script saves `thor-capabilities-<timestamp>.txt` to `captures/` on the bulk drive when it is plugged in, otherwise to `out/`. Alternatively use the app's Export report button.

The script speaks the ADB client protocol directly to the existing `127.0.0.1:5037` server. It never launches adb.exe, starts/kills a server, changes wireless settings or retries connections. It installs only this probe package, starts its activity and retrieves its private report via run-as. It does not read/copy a disc or contact any game app. If no authorized device/server exists it stops. The script uses the project Python in `toolchain/python`; `EN_PYTHON` may override it.

The game-free runtime tests have their own owner-run script next to this one: `tools\thor-rt-tests\Run-Runtime-Tests.cmd` (see `docs/NEXT_STEPS.md`).

The development APK is debuggable solely to allow owner-run report export. Do not use its signing/debug configuration as a production release policy.
