// Gears of War 3 (TU6) game fixes - Emergence Native, GPL-3.0-only.
//
// Fixes for places where the game depends on something this port deliberately does not provide.
// Valid ONLY for the TU6 image (0.0.6.11). The generated functions are weak aliases of their
// __imp__ bodies, so a strong definition here replaces them without regenerating code.

#include <rex/path_settings.h>
#include <rex/perf/frame_events.h>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <string>
#include <system_error>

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

// Where the player is, for the launcher's collectible finder (frontend/GAME-CONTRACT.md, "Where the
// player is"): <game folder>/status.json, {"act": A, "chapter": C} while a campaign chapter is
// loaded, {} for any other map (menus, Versus, Horde, Beast). Written only when it changes, on the
// map loads below, through a temporary file and a rename.
//
// The game numbers its campaign chapters in one run across the acts ("chapter=N" in the map URL,
// the EChapterPoint value): 0 is the prologue (Act I chapter 0, as in the launcher's list). The act
// of each chapter is the game's own (GearCampaignChapterData.ActNum, read on the PC build with
// tools/ue3-diag/ue3_probe.py): Act I 0-6, Act II 7-13, Act III 14-18, Act IV 19-24, Act V 25-30;
// 31 and up are RAAM's Shadow and later add-on chapters, outside the list (written as {}).
// Cross-checked with the logs (SP_Hanover 3, SP_Char 20 = Act IV ch2, SP_Coast 26 = Act V ch2).
constexpr int kActFirstChapter[] = {0, 7, 14, 19, 25};
constexpr int kLastCampaignChapter = 30;

void WriteCampaignStatus(int global_chapter) {
  static int written = -2;  // -1: {} written
  if (global_chapter == written) {
    return;
  }
  std::string json = "{}";
  if (global_chapter >= 0) {
    int act = 1;
    while (act < 5 && global_chapter >= kActFirstChapter[act]) {
      ++act;
    }
    const int chapter = global_chapter - kActFirstChapter[act - 1] + (act == 1 ? 0 : 1);
    json = "{\"act\": " + std::to_string(act) + ", \"chapter\": " + std::to_string(chapter) + "}";
  }
  std::error_code error;
  const std::filesystem::path folder = REX_PATHS().user_root.Get().parent_path();
  if (folder.empty()) {
    return;
  }
  const std::filesystem::path file = folder / "status.json", temp = folder / "status.json.tmp";
  {
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out || !(out << json)) {
      return;
    }
  }
  std::filesystem::rename(temp, file, error);
  if (!error) {
    written = global_chapter;
  }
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
    int global_chapter = -1;
    for (uint32_t i = 0; options && i < option_count && i < 32; ++i) {
      const std::string option = GuestFString(base, options + i * 12);
      if (option.rfind("chapter=", 0) == 0) {
        place += " " + option;
        global_chapter = std::atoi(option.c_str() + 8);
      }
    }
    if (!place.empty()) {
      rex::perf::SetPlace(place);
#ifdef REX_PERF_CLEAR_PLACE_PACKAGE
      // A map already loaded earlier in this process is not opened again, so without this the
      // log kept the previous map's package name (Beast on a map played before, 2026-12-23).
      rex::perf::ClearPlacePackage();
#endif
#ifdef REX_PERF_MAP_LOAD_STARTING
      // SDK 0211 (gpu.vulkan.map_release): the pipeline cache lets go of what only earlier maps
      // drew with.
      rex::perf::MapLoadStarting();
#endif
      WriteCampaignStatus(global_chapter >= 0 && global_chapter <= kLastCampaignChapter ? global_chapter
                                                                                         : -1);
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