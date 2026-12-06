// Gears of War: Judgment (TU4) game fixes - Emergence Native, GPL-3.0-only.
//
// Fixes for places where the game depends on something this port deliberately does not provide.
// Valid ONLY for the TU4 image (0.0.4.3). The generated functions are weak aliases of their
// __imp__ bodies, so a strong definition here replaces them without regenerating code.
//
// Copied from games/gow3/engine/src/game_fixes.cpp on 2026-11-29 with Judgment's addresses. The
// engine's LoadMap was matched by code (sub_8254AEF8 in Gears 3, sub_8255A9F8 here: 98.7% the same
// opcode sequence, 1,937 instructions); the game's LoadMap is its only caller in both games
// (sub_82A1D420 there, sub_82A6ABB0 here; that function itself is different code). Seen on the
// Thor on 2026-11-29 before this fix: a new campaign put the player in a black, empty world.

#include <cstdint>
#include <cstring>

#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_82A6ABB0);
REX_EXTERN(__imp__sub_8255A9F8);

namespace {
thread_local int t_gear_load_map_depth = 0;
}  // namespace

// --- A campaign started from the menu loads no level when the network is unavailable ---------
//
// The game starts every campaign as a listen server ("GearGame_P?listen?game=...?chapter=N").
// Its engine class (sub_82A6ABB0, the game's LoadMap) first calls the engine's own LoadMap
// (sub_8255A9F8), which loads the small persistent map GearGame_P and then tries to open the
// listen socket. When that fails the call still succeeds, but leaves the text "Error initializing
// network layer." in the caller's error string, and the game's LoadMap then skips the step that
// streams in the chapter's real map. The player is left in an empty world and dies.
//
// The Android app has no Internet permission on purpose, so socket() is refused there and every
// New Campaign or Select Chapter ended this way (Continue takes a different path). Single player
// does not need the socket: when the inner LoadMap has succeeded, the error text is dropped, and
// the game carries on exactly as it does where the socket can be opened.
REX_HOOK_RAW(sub_82A6ABB0) {
  ++t_gear_load_map_depth;
  __imp__sub_82A6ABB0(ctx, base);
  --t_gear_load_map_depth;
}

// perf_hooks.cpp: the map (and chapter) of the FURL in r4, for the SDK's "EN frames 5 s" line.
void GowjSetPlaceFromUrl(const uint8_t* base, uint32_t url);

REX_HOOK_RAW(sub_8255A9F8) {
  GowjSetPlaceFromUrl(base, ctx.r4.u32);
  const uint32_t error_string = ctx.r6.u32;  // FString*: data, count, capacity (big-endian)
  const bool from_game_load_map = t_gear_load_map_depth > 0;
  __imp__sub_8255A9F8(ctx, base);
  if (from_game_load_map && ctx.r3.u32 != 0 && error_string != 0) {
    const uint32_t zero = 0;
    std::memcpy(base + error_string + 4, &zero, sizeof(zero));  // count = 0: an empty string
  }
}