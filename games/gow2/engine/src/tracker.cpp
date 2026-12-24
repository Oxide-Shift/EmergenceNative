// Gears of War 2 (TU6) - collectible tracker and campaign position for the launcher.
// Emergence Native, GPL-3.0-only.
//
// frontend/GAME-CONTRACT.md, "Collectibles" and "Where the player is": the game folder (the app root,
// parent of user/) gets
//   collectibles.json  {"found": ["3", "12"]}   War Journal collectibles this profile has, numbered as in
//                                               frontend/assets/collectibles/gow2.json ("num")
//   status.json        {"act": 2, "chapter": 3} the campaign chapter being played, {} outside the campaign
// both through a temporary file and a rename, and only when their text changes.
//
// Where the game keeps them (docs/GOW2_NOTES.md, "Collectible tracker"):
// - Found collectibles: the profile's title settings, which the runtime stores in
//   <user_root>/4D53082D/profile/User/63E83FFF (and 63E83FFE past 1000 bytes). Unlike Gears of War 1 the
//   blob is LZO1X-compressed: a big-endian uncompressed size, then the LZO stream. Uncompressed it is the
//   usual UE3 profile list: a big-endian count, then per setting the owner byte, the id (be32), the data
//   type (1 int32, 5 float, ...), the value and an advertisement byte. Settings 61 and 62 are two 32-bit
//   masks of found collectibles; kBitToNum below says which bit is which War Journal entry. The game
//   saves the profile when an item is picked up, so watching the file is the pickup hook.
// - The chapter: every campaign checkpoint (<user_root>/<profile>/4D53082D/<n>/Gears2Checkpoint/*.sav)
//   starts with a big-endian version, the persistent map's name (be32 length with its NUL, the text)
//   and one byte, the chapter: the index in the game's chapter list (Coalesced ChapterLevelNames,
//   29 chapters, 0 = Act I chapter 1 ... 28 = Act V chapter 5; six chapters in each act but the last).
//   The first checkpoint after a map loads carries 0, so on any map but the hospital's the chapter then
//   comes from the map: the first chapter played on it.
// - In the campaign or not: the SDK's place (the last map package the game opened): "SP_..." in the
//   campaign, "MP_..." in Horde and Versus, "GearStart" in the front end.
//
// The watcher thread looks at three file stamps and the place every 3 s; nothing else runs.

#include <algorithm>
#include <array>
#include <cctype>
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
#include <vector>

#include <rex/path_settings.h>
#include <rex/perf/frame_events.h>

namespace {

namespace fs = std::filesystem;

// --- LZO1X decompression (the profile blob) -----------------------------------------------------------
// A safe decoder: every read and every back-reference is checked against the buffers; on any error the
// result is empty.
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
  // Run lengths past the instruction byte: zeros add 255 each, then the next byte.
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

// The int settings of the profile blob by id; nullopt when the files are missing or do not parse.
std::optional<std::vector<std::pair<int32_t, int32_t>>> ReadProfileInts(const fs::path& folder) {
  std::string blob = ReadFile(folder / "63E83FFF");
  blob += ReadFile(folder / "63E83FFE");
  if (blob.size() < 8) return std::nullopt;
  const auto* b = reinterpret_cast<const uint8_t*>(blob.data());
  const uint32_t size = Be32(b);
  if (size < 4 || size > (1u << 20)) return std::nullopt;
  const std::vector<uint8_t> raw = Lzo1xDecompress(b + 4, blob.size() - 4, size);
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

// --- Collectibles --------------------------------------------------------------------------------------
// Settings 61 (bits 0-31) and 62 (bits 32-63) are the found mask, bit = the game's EGearDiscoverableType
// value: 0 is eDISC_None, then the 41 collectibles, which inside four chapters (Desperation, Roadblocks,
// Origins, Answers) come in another order than the War Journal shows them. 63 and 64 carry the same bits
// in every profile seen and are or-ed in. Checked bit by bit on the PC build's War Journal (2026-12-09):
// a real profile (bits 3, 10, 13) and two edited ones covering every chapter with more than one item;
// viewing the entries changed neither setting.
// kBitToNum[bit] is the number in frontend/assets/collectibles/gow2.json (the War Journal's order).
constexpr int kFoundIds[] = {61, 62, 63, 64};
constexpr std::array<uint8_t, 64> kBitToNum = {
    0,                                    // eDISC_None
    1, 2, 4, 3, 5, 7, 6,                  // Tut_Newspaper, Tut_AmbulanceLog, Hosp_MedicalFile, Hosp_DrNote,
                                          // Hosp_COGLetterhead, Hosp_COGTag, Hosp_MartialLaw
    8, 9,                                 // Assault_GrindSpec, Assault_AmmoForm
    10, 13, 12, 11,                       // Landown_Newspaper, _COGTag, _PackSlip, _Tombstone
    14, 15, 16,                           // Interv_GrindJournal, _KantusScroll, _LocustNeck
    17, 18, 19,                           // Rescue_HelpAd, _COGTag, _Journal
    20, 21,                               // Riftworm_MagCover, _COGTag
    24, 22, 23, 25, 26,                   // Outpost_MedFile, _Memo, _CompReadout, _Journal, _CaptMarks
    27,                                   // Leviathan_Journal
    29, 28,                               // Maria_Jornal, _PrisCatalog
    30, 31,                               // Highway_JailSched, _FingerNeck
    32, 33,                               // Nexis_LocCalendar, _DefPlans
    34, 35, 36,                           // Palace_LocInvMap, _LocWormStat, _Tablets
    37, 38,                               // Jacinto_ReconRep, _COGTag
    39, 40, 41};                          // Sinkhole_Newspaper, _COGTag, _Journal (text order: journal first)

std::optional<std::string> CollectiblesJson(const fs::path& user_root) {
  const auto ints = ReadProfileInts(user_root / "4D53082D" / "profile" / "User");
  if (!ints) return std::nullopt;
  uint64_t mask = 0;
  for (const auto& [id, v] : *ints) {
    if (id == kFoundIds[0] || id == kFoundIds[2]) mask |= uint64_t(uint32_t(v));
    if (id == kFoundIds[1] || id == kFoundIds[3]) mask |= uint64_t(uint32_t(v)) << 32;
  }
  std::vector<int> nums;
  for (int bit = 0; bit < 64; ++bit) {
    if ((mask >> bit) & 1 && kBitToNum[bit]) nums.push_back(kBitToNum[bit]);
  }
  std::sort(nums.begin(), nums.end());
  std::string json = "{\"found\": [";
  for (size_t i = 0; i < nums.size(); ++i) json += (i ? ", \"" : "\"") + std::to_string(nums[i]) + "\"";
  return json + "]}\n";
}

// --- Campaign position ---------------------------------------------------------------------------------
// The persistent map of each chapter (Coalesced ChapterLevelNames), as map keys: "sp_<key>_p".
constexpr std::string_view kChapterMap[29] = {
    "hospitalintro", "hospital", "assaultintro", "assault", "landown", "landown",          // Act I
    "intervention", "intervention", "intervention", "rescue", "rescue", "riftworm",       // Act II
    "outpost", "outpost", "outpost", "mountkadar", "leviathan", "leviathan",              // Act III
    "maria", "maria", "nexis", "nexis", "palace", "palace",                               // Act IV
    "escape", "jacintointro", "sinkhole", "sinkhole", "closure"};                         // Act V

// "SP_Hospital_Audio_1", "sp_hospital_p" -> "hospital"; "" when the name is no campaign map.
std::string MapKey(std::string_view name) {
  if (const size_t slash = name.find_last_of("/\\"); slash != std::string_view::npos) name.remove_prefix(slash + 1);
  if (const size_t sep = name.rfind(" / "); sep != std::string_view::npos) name.remove_prefix(sep + 3);
  std::string s(name);
  for (char& c : s) c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
  if (s.rfind("sp_", 0) != 0) return {};
  s.erase(0, 3);
  return s.substr(0, s.find('_'));
}

struct Checkpoint {
  std::string map_key;
  int chapter = -1;
};

// The newest checkpoint of any profile and slot under the user root.
std::optional<Checkpoint> NewestCheckpoint(const fs::path& user_root, fs::file_time_type* stamp) {
  std::error_code ec;
  fs::path newest;
  fs::file_time_type newest_time{};
  for (const auto& profile : fs::directory_iterator(user_root, ec)) {
    const fs::path title = profile.path() / "4D53082D";
    if (!fs::is_directory(title, ec)) continue;
    for (const auto& slot : fs::directory_iterator(title, ec)) {
      const fs::path folder = slot.path() / "Gears2Checkpoint";
      if (!fs::is_directory(folder, ec)) continue;
      for (const auto& f : fs::directory_iterator(folder, ec)) {
        if (f.path().extension() != ".sav") continue;
        const auto t = fs::last_write_time(f.path(), ec);
        if (!ec && (newest.empty() || t > newest_time)) {
          newest = f.path();
          newest_time = t;
        }
      }
    }
  }
  *stamp = newest_time;
  if (newest.empty()) return std::nullopt;
  std::ifstream in(newest, std::ios::binary);
  uint8_t head[80] = {};
  in.read(reinterpret_cast<char*>(head), sizeof(head));
  const auto got = static_cast<size_t>(in.gcount());
  if (got < 9) return std::nullopt;
  const uint32_t len = Be32(head + 4);
  if (len < 2 || 8 + len >= got) return std::nullopt;
  Checkpoint c;
  c.map_key = MapKey(std::string_view(reinterpret_cast<const char*>(head + 8), len - 1));
  c.chapter = head[8 + len];
  return c;
}

int FirstChapterOn(const std::string& key) {
  for (int i = 0; i < 29; ++i) {
    if (kChapterMap[i] == key) return i;
  }
  return -1;
}

// status.json's text: {} outside the campaign, nullopt when the chapter is not known yet (keep the last).
// `last` is the chapter written before (-1 none): until the new map's first numbered checkpoint, a chapter
// already on this map stays, and Rolling Thunder, which begins on sp_assaultintro_p, goes on on sp_assault_p.
std::optional<std::string> StatusJson(const std::string& place_key, const std::optional<Checkpoint>& ckpt, int* last) {
  if (place_key.empty()) return "{}\n";
  // Road to Ruin, the deleted scene of the All Fronts Collection (chapter index 30 in the add-on's
  // ChapterLevelNames, sp_choice_p): its levels are sp_choice_* and sp_highway_*, and it streams parts of
  // sp_maria_* as well, so Maria stays the deleted scene once it began. No act or chapter: the launcher shows
  // the scene by name (director, 2026-12-22); readers that want act/chapter read 0.
  constexpr int kDeletedScene = 30;
  if (place_key == "choice" || place_key == "highway" || (ckpt && ckpt->chapter == kDeletedScene) ||
      (*last == kDeletedScene && place_key == "maria")) {
    *last = kDeletedScene;
    return "{\"deleted_scene\": 1}\n";
  }
  if (*last == kDeletedScene) *last = -1;
  int chapter = -1;
  if (ckpt && ckpt->map_key == place_key && ckpt->chapter < 29 && (ckpt->chapter > 0 || FirstChapterOn(place_key) <= 1)) {
    chapter = ckpt->chapter;
  } else if (*last >= 0 && kChapterMap[*last] == place_key) {
    chapter = *last;
  } else if (*last == 2 && place_key == "assault") {
    chapter = 2;
  } else {
    chapter = FirstChapterOn(place_key);
  }
  if (chapter < 0) return std::nullopt;
  *last = chapter;
  return "{\"act\": " + std::to_string(chapter / 6 + 1) + ", \"chapter\": " + std::to_string(chapter % 6 + 1) + "}\n";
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

extern "C" void en_gow2_start_tracker() {
  static std::once_flag once;
  std::call_once(once, [] {
    std::thread([] {
      const fs::path user_root = fs::absolute(REX_PATHS().user_root.Get());
      const fs::path game_folder = user_root.parent_path();
      const fs::path profile = user_root / "4D53082D" / "profile" / "User";
      fs::file_time_type seen_profile[2] = {}, seen_ckpt{};
      std::string last_collectibles, last_status, last_place;
      int last_chapter = -1;
      bool started = false;
      for (;;) {
        const fs::file_time_type p0 = StampOf(profile / "63E83FFF"), p1 = StampOf(profile / "63E83FFE");
        if (!started || p0 != seen_profile[0] || p1 != seen_profile[1]) {
          seen_profile[0] = p0;
          seen_profile[1] = p1;
          if (const auto json = CollectiblesJson(user_root); json && *json != last_collectibles &&
                                                             WriteAtomically(game_folder / "collectibles.json", *json)) {
            last_collectibles = *json;
            std::fprintf(stderr, "gow2 collectibles: %s", json->c_str());
          }
        }
        const std::string place = MapKey(rex::perf::Place());
        fs::file_time_type ckpt_stamp{};
        const auto ckpt = NewestCheckpoint(user_root, &ckpt_stamp);
        if (!started || place != last_place || ckpt_stamp != seen_ckpt) {
          last_place = place;
          seen_ckpt = ckpt_stamp;
          if (const auto json = StatusJson(place, ckpt, &last_chapter); json && *json != last_status &&
                                                          WriteAtomically(game_folder / "status.json", *json)) {
            last_status = *json;
            std::fprintf(stderr, "gow2 status: %s", json->c_str());
          }
        }
        started = true;
        std::this_thread::sleep_for(std::chrono::seconds(3));
      }
    }).detach();
  });
}
