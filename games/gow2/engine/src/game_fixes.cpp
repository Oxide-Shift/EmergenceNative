// Gears of War 2 (TU6) game fixes - Emergence Native, GPL-3.0-only.
//
// Fixes for places where the game depends on something this port deliberately does not provide.
// Valid ONLY for the TU6 image (0.0.6.5, media ID 63AF211E). The generated functions are weak
// aliases of their __imp__ bodies, so a strong definition here replaces them without
// regenerating code.
//
// Copied from games/gowj/engine/src/game_fixes.cpp (itself Gears 3's) on 2026-11-29 with Gears 2's
// addresses. The engine's LoadMap was matched by code: Gears 3's sub_8254AEF8 (1,914 instructions)
// against every Gears 2 function of similar length, best sub_8249FAA8 (1,832 instructions, opcode
// sequence ratio 0.736; the next best 0.19). Its only caller, the game's LoadMap, is sub_828B81F0;
// the call site sets up the same registers as Gears 3's (r3 this, r4/r5 URL and travel data, r6 the
// error string) and tests r3 afterwards. NOT YET RUN on Android; on the PC, where the socket opens,
// a new campaign already loads the chapter without this fix.

#include <cstdint>
#include <cstring>

#include <rex/perf/frame_events.h>
#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_828B81F0);
REX_EXTERN(__imp__sub_8249FAA8);

namespace {
thread_local int t_gear_load_map_depth = 0;
}  // namespace

// --- A campaign started from the menu loads no level when the network is unavailable ---------
//
// In Gears 3 and Judgment the game starts every campaign as a listen server. Its LoadMap first
// calls the engine's own LoadMap, which loads the persistent map and then tries to open the listen
// socket. When that fails the call still succeeds, but leaves "Error initializing network layer."
// in the caller's error string, and the game's LoadMap then skips streaming in the chapter's real
// map: an empty, black world. In Gears 2 the listen fails on Android for a specific reason: the
// game's [URL] Port is 1000 (Xe-GearEngine.ini), and Android does not let an app bind a port below
// 1024, while Windows does (found 2026-11-30; the app does hold INTERNET). When the inner LoadMap has
// succeeded, the error text is dropped, and the game carries on exactly as it does where the socket
// can be opened. Gears 2's engine also shows the same failure as a dialog, which ends the campaign
// when accepted; that is fixed at the bind (SDK, privileged ports moved on Android), not here.
REX_HOOK_RAW(sub_828B81F0) {
  ++t_gear_load_map_depth;
  __imp__sub_828B81F0(ctx, base);
  --t_gear_load_map_depth;
}

REX_HOOK_RAW(sub_8249FAA8) {
#ifdef REX_PERF_MAP_LOAD_STARTING
  // SDK 0211 (gpu.vulkan.map_release): every map load, so the pipeline cache can let go of what
  // only earlier maps drew with.
  rex::perf::MapLoadStarting();
#endif
  const uint32_t error_string = ctx.r6.u32;  // FString*: data, count, capacity (big-endian)
  const bool from_game_load_map = t_gear_load_map_depth > 0;
  __imp__sub_8249FAA8(ctx, base);
  if (from_game_load_map && ctx.r3.u32 != 0 && error_string != 0) {
    const uint32_t zero = 0;
    std::memcpy(base + error_string + 4, &zero, sizeof(zero));  // count = 0: an empty string
  }
}
