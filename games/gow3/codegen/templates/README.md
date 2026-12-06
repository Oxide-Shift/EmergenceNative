# Gears 3 code generator templates

**Decision: no template overrides.** The Gears 3 TU6 manifest does not set `template_dir`, so `rexglue codegen` uses the templates built into the pinned SDK (`sdk/upstream/resources/templates/codegen/`, rexglue `ebac1cf`, 0.11.0). Those are the only templates guaranteed to match the runtime this project builds.

## What COGBox does, and why it is not copied

COGBox (MIT, commit `43b3a4bb5fca92f0d7dae67d42a06bf5f821e12c`) points its Gears manifests at `Gears2-Native/codegen-templates/`, which replaces two templates:

| COGBox override | Purpose | Status here |
|---|---|---|
| `codegen/pch_h.inja` | Its "patch 110": on Windows, generated code adds no `0x1000` physical offset for guest addresses from `0xE0000000` (`REX_PHYS_HOST_OFFSET(addr) 0u`). | Not adopted. Windows-only layout, made from SDK 0.10 templates, and it needs COGBox's patched runtime (`rexruntime 064c`). |
| `codegen/init_cpp.inja` | Asks that patched runtime for the matching layout (`SetE0ViewMapped(true)`) before creating guest memory. | Not adopted. The function does not exist in the pinned SDK. |

Its own README says the two files "must be re-made from its new templates" whenever the SDK's generator changes. The pinned SDK is newer (0.11.0 against COGBox's 0.10.0) and handles the physical offset itself (`REX_PHYSICAL_OFFSET_IN_CODE`, set by `cmake/rexglue_physical_offset.cmake`; the Android build configures it as `0`). Using the old overrides with the new runtime would generate code for a memory layout the runtime does not create.

## If an override becomes necessary

1. Copy the built-in template from `sdk/upstream/resources/templates/codegen/` at the pinned commit into this folder, keeping its relative path (for example `codegen/pch_h.inja`).
2. Make the smallest change, and record here what changed, why, and which runtime patch in `sdk/patches/` it depends on.
3. Add `template_dir` to the manifest template. Changing a template makes codegen regenerate everything.

Nothing in this folder contains or is derived from game data.
