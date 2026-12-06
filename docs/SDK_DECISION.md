# SDK base decision

**DECISION / INFERRED:** start from current upstream rexglue **ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d** (v0.11.0). `git ls-remote` reported this as HEAD and main on 2026-11-26. Retain a small explicit Android patch series. COGBox behavior is selectively adapted later; its full desktop patch stack is not our runtime baseline.

## Comparison

| Criterion | Current upstream ebac1cf | bd833a2 + COGBox patches |
|---|---|---|
| Source layout | Reorganized base, PPC, kernel, GPU and provider modules | Older core/system/graphics runtime layout |
| ARM64 evidence | Linux ARM64 workflow exists, ARM64/platform abstractions present | SIMDe/ARM64 foundations exist; COGBox adds desktop title integration |
| Android evidence | Compiler reaches most runtime/provider sources after narrow adaptations; six diagnostics remain in three platform files | Not compiled in this step; do not infer Android success from the COGBox patch applying |
| Reference patch portability | Old paths/API names need adaptation | More similar paths, but the tested MCLA patches still do not apply unchanged after COGBox's combined patch |
| Gears integration | Need to map hooks/manifests/save behavior into current APIs | Closer to COGBox's game hooks, but inherits its desktop renderer coupling and large overlapping patch history |
| Maintenance choice | Better starting point for our independent Android structure; explicit port debt | Useful behavioral reference and fallback experiment if current APIs prove unsuitable |

**VERIFIED:** the current root creates distinct runtime/provider modules ([`CMakeLists.txt:298-312`](https://github.com/rexglue/rexglue-sdk/blob/ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d/CMakeLists.txt#L298-L312)), defines Android alongside its Linux-family flag ([`include/rex/platform.h:24-32`](https://github.com/rexglue/rexglue-sdk/blob/ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d/include/rex/platform.h#L24-L32)), and has a Linux ARM64 workflow ([`.github/workflows/build-linux-arm64.yaml:1-19`](https://github.com/rexglue/rexglue-sdk/blob/ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d/.github/workflows/build-linux-arm64.yaml#L1-L19)). A workflow definition is not proof that Android runs. Its POSIX fibers still use ucontext ([`src/base/fiber_posix.cpp:30-44`](https://github.com/rexglue/rexglue-sdk/blob/ebac1cf0d04bab0042a5dd6148b34ab3953e9c0d/src/base/fiber_posix.cpp#L30-L44)).

**VERIFIED correction to the earlier audit:** `rexglue-sdk-full.diff` contains CRLF in the reference checkout. After normalization to LF, `git apply --check` succeeds on bd833a2 for **55 files**. The earlier 49-file failure was not evidence of SDK drift. [Exact correction](evidence/cogbox-normalized-check.txt). The published base recipe is [`Gears2-Native/patches/README.md:4-13`](https://github.com/Shagg88/COGBox/blob/43b3a4bb5fca92f0d7dae67d42a06bf5f821e12c/Gears2-Native/patches/README.md#L4-L13). This task applied the normalized combined patch only to a disposable source-only comparison checkout under our cache; it did not change COGBox or its original SDK checkout.

**VERIFIED reference mismatch:** MCLA's documented base is f5337cdc947ff6d4c4196737e2c807a48f2a1fc2, not either candidate. [`docs/android-build.md:9-19`](https://github.com/gabrielbskk/mcla-recomp-source/blob/e27ed2f95a9fdd5fbe552a9e627bc3d3bd049650/docs/android-build.md#L9-L19). We checked the LF-normalized Bionic, Turnip and combined ARM64 patches against both current upstream and bd833a2 with COGBox's combined patch. None applies wholesale. The legacy candidate has 1, 2 and 21 failed hunks respectively; current upstream has missing renamed paths as well as hunk conflicts. These are context checks, not percentages of portable functionality. [Structured comparison](evidence/patch-comparison.json); detailed `reference-check-*` and `legacy-reference-check-*` logs retain exact failures. The legacy experiment did not apply all later numbered COGBox patches and is labeled accordingly.

## Minimal patch series

1. `0001-android-build-bionic.patch`: Bionic libc supplies pthread/realtime symbols; link dl/log/android, exclude desktop X11/Wayland dependencies, stop forcing desktop SDL backends, identify the target as Android.
2. `0002-android-aarch64-fibers.patch`: adapt the reference's explicitly BSD-noticed cooperative AArch64 fiber source to the current platform namespace/header/CMake selection. Preserves the reference callee-saved-register/SP layout. Compiled successfully; no context-switch or unwind test has run. FP environment, stack/guard behavior, exception unwinding and scheduling correctness remain review/test items.
3. `0003-android-turnip-loader.patch`: adapt the MCLA loader pattern to current dynamic-library ownership and Vulkan namespace. Stock Vulkan by default; optional validated private driver/hook paths supplied by the future app. Dynamically load AdrenoTools if present, fall back on loader-open failure, retain hook code for the process lifetime. No driver or AdrenoTools binary is bundled. Device/instance-creation failures and crash-recovery selection are future work.

**VERIFIED compile evidence:** all patched fiber/loader translation units compiled. The complete runtime did **not** link: Android memory/thread initialization references missing helpers/header, and crash handling assumes unavailable backtrace declarations. See [BUILD_LOG_ANDROID.md](BUILD_LOG_ANDROID.md). Do not mistake Linux ARM64 support for complete Bionic support.

**INFERRED Gears work still required:** audit TU6 manifests, hook signatures, physical-offset generator/runtime agreement, content/profile identity and save-signing behavior. Current upstream is not binary compatible with the old COGBox generated code. A generic runtime build deliberately does not establish Gears compatibility. Port only required behavior, with COGBox MIT attribution when copied, and use a matched current host generator/template/runtime set.

See [patch provenance](../sdk/patches/README.md) and [THIRD_PARTY.md](THIRD_PARTY.md). The original upstream submodule stays at its public pin; builds apply the recorded series, and `tools/prepare_sdk.py --restore` reverses only that series for a clean checkout.
