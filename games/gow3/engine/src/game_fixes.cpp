// Gears of War 3 (TU6) game fixes - Emergence Native, GPL-3.0-only.
//
// Fixes for places where the game depends on something this port deliberately does not provide.
// Valid ONLY for the TU6 image (0.0.6.11). The generated functions are weak aliases of their
// __imp__ bodies, so a strong definition here replaces them without regenerating code.

#include <rex/perf/frame_events.h>
#include <string>
#include <cstdint>
#include <cstring>

#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_82A1D420);
REX_EXTERN(__imp__sub_8254AEF8);

namespace {
thread_local int t_gear_load_map_depth = 0;
}  // namespace

// --- A campaign started from the menu loads no level when the network is unavailable ---------
//
// The game starts every campaign as a listen server ("GearGame_P?listen?game=...?chapter=N").
// Its engine class (sub_82A1D420, the game's LoadMap) first calls the engine's own LoadMap
// (sub_8254AEF8), which loads the small persistent map GearGame_P and then tries to open the
// listen socket. When that fails the call still succeeds, but leaves the text "Error initializing
// network layer." in the caller's error string, and the game's LoadMap then skips the step that
// streams in the chapter's real map. The player is left in an empty world and dies.
//
// On Android the socket could not be opened (first seen in the stand-alone development app; the
// Emergence app does hold the Internet permission, and a title port below 1024 is refused to apps,
// which SDK xam_net now works around by shifting such ports), and every New Campaign or Select
// Chapter ended this way (Continue takes a different path). Single player
// does not need the socket: when the inner LoadMap has succeeded, the error text is dropped, and
// the game carries on exactly as it does where the socket can be opened.
REX_HOOK_RAW(sub_82A1D420) {
  ++t_gear_load_map_depth;
  __imp__sub_82A1D420(ctx, base);
  --t_gear_load_map_depth;
}

namespace {
// The engine's FString in guest memory: data pointer, count (with the terminator), capacity, all
// big-endian; the characters are 16-bit big-endian.
std::string GuestFString(const uint8_t* base, uint32_t address) {
  auto be32 = [&](uint32_t a) {
    uint32_t v;
    std::memcpy(&v, base + a, 4);
    return __builtin_bswap32(v);
  };
  std::string text;
  if (!address) {
    return text;
  }
  const uint32_t data = be32(address), count = be32(address + 4);
  if (!data || count == 0 || count > 128) {
    return text;
  }
  for (uint32_t i = 0; i + 1 < count; ++i) {
    const uint8_t hi = base[data + i * 2], lo = base[data + i * 2 + 1];
    text += (hi == 0 && lo >= 0x20 && lo < 0x7F) ? static_cast<char>(lo) : '_';
  }
  return text;
}
}  // namespace

REX_HOOK_RAW(sub_8254AEF8) {
  // Where the title is, for the SDK's "EN frames 5 s" line (rex::perf::SetPlace): the map of the
  // FURL being loaded (r4: Protocol, Host, Port, then Map at +28 and the options array at +40) and,
  // when the campaign passes one, its "chapter=N" option.
  if (const uint32_t url = ctx.r4.u32) {
    std::string place = GuestFString(base, url + 28);
    uint32_t options, option_count;
    std::memcpy(&options, base + url + 40, 4);
    std::memcpy(&option_count, base + url + 44, 4);
    options = __builtin_bswap32(options);
    option_count = __builtin_bswap32(option_count);
    for (uint32_t i = 0; options && i < option_count && i < 32; ++i) {
      const std::string option = GuestFString(base, options + i * 12);
      if (option.rfind("chapter=", 0) == 0) {
        place += " " + option;
      }
    }
    if (!place.empty()) {
      rex::perf::SetPlace(place);
    }
  }
  const uint32_t error_string = ctx.r6.u32;  // FString*: data, count, capacity (big-endian)
  const bool from_game_load_map = t_gear_load_map_depth > 0;
  __imp__sub_8254AEF8(ctx, base);
  if (from_game_load_map && ctx.r3.u32 != 0 && error_string != 0) {
    const uint32_t zero = 0;
    std::memcpy(base + error_string + 4, &zero, sizeof(zero));  // count = 0: an empty string
  }
}