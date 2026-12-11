// Gears of War 3 (TU6) - collectible tracker for the launcher. Emergence Native, GPL-3.0-only.
//
// frontend/GAME-CONTRACT.md, "Collectibles": the game folder (the app root, parent of user/) gets
//   collectibles.json  {"found": ["T1", "C3"]}   what this profile has found, keyed as in
//                                                frontend/assets/collectibles/gow3.json ("C" + num for
//                                                collectibles, "T" + num for COG tags)
// through a temporary file and a rename, and only when its text changes. (status.json is written by
// the map-load hook in game_fixes.cpp.)
//
// Where the game keeps it: the profile's title settings, which the runtime stores in
// <user_root>/4D5308AB/profile/User/63E83FFF (and 63E83FFE past 1000 bytes). The blob is 20 leading
// bytes (a hash; not checked here), a big-endian uncompressed size, then an LZO1X stream, the same
// compression as Gears of War 2's (games/gow2/engine/src/tracker.cpp, which found it). Uncompressed it
// is the usual UE3 profile list: a big-endian count, then per setting the owner byte, the id (be32),
// the data type (1 int32, 5 float, ...), the value and an advertisement byte. Settings 61 (bits 0-31)
// and 62 (bits 32-63) are the found mask, 63 and 64 carry the same bits and are or-ed in. The bit is
// the item's EGearDiscoverableType value (GearProfileSettings.HasDiscoverableBeenFound): 0 is
// InvalidDiscoverable, 1..57 the items in the enum's order, which in places differs from the Stats &
// Awards order the launcher's list follows; kBitKey maps them by name (enum names read from the PC
// build with tools/ue3-diag/ue3_probe.py, 2026-12-10). Seen on the PC build: a profile whose only find
// is the Requisition Form (Ravens_BairdsList, value 4) holds 16 in 61 and 63. Edited profiles are
// refused by the game (the 20 leading bytes are a keyed hash), so the order was not checked by editing.
// The game saves the profile when an item is picked up, so watching the file is the pickup hook.
//
// A thread looks at the two file stamps every 3 s; nothing else runs.

#include <algorithm>
#include <array>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <filesystem>
#include <fstream>
#include <mutex>
#include <optional>
#include <string>
#include <string_view>
#include <thread>
#include <utility>
#include <vector>

#include <rex/path_settings.h>

namespace {

namespace fs = std::filesystem;

// --- LZO1X decompression (as in Gears 2's tracker) ---------------------------------------------------
// Every read and every back-reference is checked against the buffers; on any error the result is empty.
std::vector<uint8_t> Lzo1xDecompress(const uint8_t* src, size_t n, size_t expected) {
  std::vector<uint8_t> out;
  out.reserve(expected);
  size_t ip = 0;
  bool bad = false;
  auto in = [&](size_t k) -> uint32_t {
    if (ip + k >= n) {
      bad = true;
      return 0;
    }
    return src[ip + k];
  };
  auto literal = [&](size_t len) {
    if (ip + len > n || out.size() + len > expected) {
      bad = true;
      return;
    }
    out.insert(out.end(), src + ip, src + ip + len);
    ip += len;
  };
  auto match = [&](size_t dist, size_t len) {
    if (dist == 0 || dist > out.size() || out.size() + len > expected) {
      bad = true;
      return;
    }
    const size_t from = out.size() - dist;
    for (size_t k = 0; k < len; ++k) out.push_back(out[from + k]);
  };
  auto run = [&](size_t base) -> size_t {
    size_t len = 0;
    while (!bad && in(0) == 0) {
      len += 255;
      ++ip;
    }
    len += base + in(0);
    ++ip;
    return len;
  };
  if (n == 0) return {};
  int state = 0;
  if (src[0] > 17) {
    ++ip;
    const size_t len = src[0] - 17u;
    literal(len);
    state = len >= 4 ? 4 : static_cast<int>(len);
  }
  while (!bad && ip < n) {
    const uint32_t t = src[ip++];
    uint32_t s = 0;
    if (t < 16) {
      if (state == 0) {
        const size_t len = (t == 0 ? run(15) : t) + 3;
        literal(len);
        state = 4;
        continue;
      }
      const size_t dist = 1 + (t >> 2) + (in(0) << 2) + (state < 4 ? 0 : 0x800);
      ++ip;
      match(dist, state < 4 ? 2 : 3);
      s = t & 3;
    } else if (t >= 64) {
      const size_t dist = 1 + ((t >> 2) & 7) + (in(0) << 3);
      ++ip;
      match(dist, (t >> 5) + 1);
      s = t & 3;
    } else if (t >= 32) {
      const size_t len = ((t & 31) == 0 ? run(31) : (t & 31)) + 2;
      const uint32_t v = in(0) | (in(1) << 8);
      ip += 2;
      match(1 + (v >> 2), len);
      s = v & 3;
    } else {  // 16..31
      const size_t len = ((t & 7) == 0 ? run(7) : (t & 7)) + 2;
      const uint32_t v = in(0) | (in(1) << 8);
      ip += 2;
      const size_t dist = ((t & 8) << 11) + (v >> 2);
      if (dist == 0) break;  // end of stream
      match(dist + 0x4000, len);
      s = v & 3;
    }
    state = static_cast<int>(s);
    if (s) literal(s);
  }
  if (bad || out.size() != expected) return {};
  return out;
}

uint32_t Be32(const uint8_t* p) {
  return (uint32_t(p[0]) << 24) | (uint32_t(p[1]) << 16) | (uint32_t(p[2]) << 8) | uint32_t(p[3]);
}

std::string ReadFile(const fs::path& p) {
  std::ifstream in(p, std::ios::binary);
  if (!in) return {};
  return std::string(std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>());
}

constexpr size_t kProfileHeader = 20;  // before the size field

// The int settings of the profile blob by id; nullopt when the files are missing or do not parse.
std::optional<std::vector<std::pair<int32_t, int32_t>>> ReadProfileInts(const fs::path& folder) {
  std::string blob = ReadFile(folder / "63E83FFF");
  blob += ReadFile(folder / "63E83FFE");
  if (blob.size() < kProfileHeader + 8) return std::nullopt;
  const auto* b = reinterpret_cast<const uint8_t*>(blob.data()) + kProfileHeader;
  const size_t n = blob.size() - kProfileHeader;
  const uint32_t size = Be32(b);
  if (size < 4 || size > (1u << 20)) return std::nullopt;
  const std::vector<uint8_t> raw = Lzo1xDecompress(b + 4, n - 4, size);
  if (raw.empty()) return std::nullopt;
  std::vector<std::pair<int32_t, int32_t>> ints;
  size_t p = 4;
  const uint32_t count = Be32(raw.data());
  for (uint32_t i = 0; i < count; ++i) {
    if (p + 6 > raw.size()) return std::nullopt;
    const int32_t id = static_cast<int32_t>(Be32(&raw[p + 1]));
    const uint8_t type = raw[p + 5];
    p += 6;
    size_t len = 0;
    switch (type) {
      case 0: len = 0; break;                  // empty
      case 1: case 5: len = 4; break;          // int32, float
      case 2: case 3: case 7: len = 8; break;  // int64, double, date
      case 8: len = 1; break;                  // byte
      case 4: case 6:                          // string, blob: be32 length first
        if (p + 4 > raw.size()) return std::nullopt;
        len = 4 + Be32(&raw[p]);
        break;
      default: return std::nullopt;
    }
    if (p + len + 1 > raw.size()) return std::nullopt;
    if (type == 1) ints.emplace_back(id, static_cast<int32_t>(Be32(&raw[p])));
    p += len + 1;  // the value and the advertisement byte
  }
  return ints;
}

// --- Collectibles -----------------------------------------------------------------------------------
// kBitKey[bit]: the launcher's key for each EGearDiscoverableType value (0: InvalidDiscoverable).
constexpr std::array<std::string_view, 58> kBitKey = {
    "",
    "T1",                               // Nightmare_CogTag
    "C1", "C2", "C3", "C4", "T2",       // Ravens_Doms20, _DomsHealth, _BairdsList, _SilverbackManual, _CogTag
    "C5", "C6", "C7", "T3",             // Hanover_Journal, _Diary, _GroceryList, _CogTag
    "C9", "C10", "C11", "C8", "T4",     // Stadium_Program, _ThrashballRules, _ChampionshipRing, _Clipping, _CogTag
    "C12", "C13", "C14", "T5",          // Bridge_Bayonet, _TollboothTokens, _SightseeingBook, _CogTag
    "C15", "C16", "C17", "T6",          // Wreckage_GardeningBook, _MedalBox, _CaptLog, _CogTag
    "C18", "C19", "T7",                 // Badlands_LocustHammer, _QueenSymbol, _CogTag
    "C20", "T8",                        // Blimp_Manifest, _CogTag
    "C21", "C22", "C24", "C23", "T9",   // Fort_AnvilGatePlaque, _Painting, _Journal, _SamsDadsMedals, _CogTag
    "C25", "C26", "C27", "T10",         // Mercy_PanickedNote, _Message, _AirRaidSign, _CogTag
    "C29", "C28", "C30", "T11",         // Char_OldMagazine, _Journal, _FuelOrder, _CogTag
    "C32", "C33", "C31", "T12",         // Shipyard_Bulletin, _MaintenanceManual (Contractor Report), _Tabloid, _CogTag
    "C34", "C35", "C36", "T13",         // Coast_Pamphlet, _AssaultPlans, _Schematics, _CogTag
    "C40", "C38", "C37", "C39", "T14",  // Azura_Announcement, _Diary, _MoneyStack, _Memorial, _CogTag
    "C41", "C42", "T15"};               // Tower_Brochure, _FenixResearch, _CogTag

std::optional<std::string> CollectiblesJson(const fs::path& user_root) {
  const auto ints = ReadProfileInts(user_root / "4D5308AB" / "profile" / "User");
  if (!ints) return std::nullopt;
  uint64_t mask = 0;
  for (const auto& [id, v] : *ints) {
    if (id == 61 || id == 63) mask |= uint64_t(uint32_t(v));
    if (id == 62 || id == 64) mask |= uint64_t(uint32_t(v)) << 32;
  }
  std::string json = "{\"found\": [";
  bool first = true;
  for (size_t bit = 1; bit < kBitKey.size(); ++bit) {
    if ((mask >> bit) & 1) {
      json += first ? "\"" : ", \"";
      json += kBitKey[bit];
      json += "\"";
      first = false;
    }
  }
  return json + "]}\n";
}

bool WriteAtomically(const fs::path& path, const std::string& text) {
  const fs::path temp = path.string() + ".part";
  {
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out) return false;
    out << text;
    if (!out) return false;
  }
  std::error_code ec;
  fs::rename(temp, path, ec);
  return !ec;
}

fs::file_time_type StampOf(const fs::path& p) {
  std::error_code ec;
  const auto t = fs::last_write_time(p, ec);
  return ec ? fs::file_time_type{} : t;
}

}  // namespace

extern "C" void en_gow3_start_tracker() {
  static std::once_flag once;
  std::call_once(once, [] {
    std::thread([] {
      const fs::path user_root = fs::absolute(REX_PATHS().user_root.Get());
      const fs::path game_folder = user_root.parent_path();
      const fs::path profile = user_root / "4D5308AB" / "profile" / "User";
      fs::file_time_type seen[2] = {};
      std::string last;
      bool started = false;
      for (;;) {
        const fs::file_time_type p0 = StampOf(profile / "63E83FFF"), p1 = StampOf(profile / "63E83FFE");
        if (!started || p0 != seen[0] || p1 != seen[1]) {
          seen[0] = p0;
          seen[1] = p1;
          if (const auto json = CollectiblesJson(user_root);
              json && *json != last && WriteAtomically(game_folder / "collectibles.json", *json)) {
            last = *json;
            std::fprintf(stderr, "gow3 collectibles: %s", json->c_str());
          }
        }
        started = true;
        std::this_thread::sleep_for(std::chrono::seconds(3));
      }
    }).detach();
  });
}
