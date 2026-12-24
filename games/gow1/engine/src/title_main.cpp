// Gears of War title entry — Emergence Native, GPL-3.0-only.
//
// The same TitleApp the SDK's project template generates (resources/templates/init/main_cpp.inja),
// bound to the image description that code generation writes into gow1_init.h.
//
// Copied from games/gowj/engine/src/title_main.cpp (Judgment) on 2026-11-29 and renamed, without the
// GPU wait-loop hook options (no perf_hooks.cpp for Gears of War yet). NOT YET COMPILED OR RUN.
//
// On Android the entry is en_title_main, which org.emergencenative.host.GameHostActivity (an
// SDLActivity) runs on SDL's application thread once the activity and its surface exist. It
// prepares the base library for Android, sends stdout/stderr to a file under the app's own
// folder (an Android app has no console), then runs the same Init / LaunchTitle / Run / Shutdown
// sequence as on the desktop. The folders arrive as ordinary SDK settings on the command line
// (--app.root, --title.game_root, --app.cache_root), built by the activity.

#include <algorithm>
#include <array>
#include <chrono>
#include <cstddef>
#include <span>
#include <utility>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <string>
#include <thread>
#include <vector>

#include <rex/app/title_app.h>
#include <rex/hid/input_system.h>
#include <rex/kernel/guest_memory.h>
#include <rex/kernel/title_runtime.h>
#include <rex/xam/content_manager.h>
#include <rex/input_keys.h>
#include <rex/platform.h>

#if REX_PLATFORM_ANDROID
#include <android/log.h>
#include <sys/stat.h>

#include <rex/platform/android.h>
#endif

#include "gow1_init.h"

// Scripted input for unattended test runs (benchmarks, the PC diagnosis rig). The environment
// variable EN_GOW1_KEYS holds a list of key presses with times in seconds after the title was
// launched and an optional hold time in milliseconds (default 150):
//   EN_GOW1_KEYS="start@60,a@67,a@70,a@74,up@120:3000"
// The keys are those of the SDK's keyboard-as-gamepad mode, so --hid.mnk_mode=true must be on
// (and --hid.mnk_unfocused=true when the window is not the focused one). Names: start a b x y up
// down left right (left stick), look_up look_down look_left look_right (right stick), lt rt lb rb.
// Nothing happens when the variable is not set.
//
// Live input for the same rigs: EN_GOW1_KEYFILE names a text file that is read while the game
// runs. Every line appended to it is one press, "name[+name...][:hold_ms]", for example
// "up+look_left:1200" (walk forward while turning left for 1.2 s). Lines run one after another.
namespace {

unsigned ScriptedKeyCode(const std::string& name) {
  static const struct {
    const char* name;
    unsigned key;
  } kNames[] = {{"start", 0x0D},     {"a", 0x20},          {"b", 0x08},        {"x", 0x4C},
                {"y", 0x50},         {"up", 0x57},         {"down", 0x53},     {"left", 0x41},
                {"right", 0x44},     {"look_left", 0x25},  {"look_up", 0x26},  {"look_right", 0x27},
                {"look_down", 0x28}, {"lt", 0x51},         {"rt", 0x45},       {"lb", 0x31},
                {"rb", 0x33},        {"shift", 0x10},      {"lshift", 0xA0}};  // D pad: shift+look_<dir>
  for (const auto& known : kNames) {
    if (name == known.name) {
      return known.key;
    }
  }
  return 0;
}

struct ScriptedKey {
  double at_seconds;
  unsigned hold_ms;
  unsigned key;
};

std::vector<ScriptedKey> ParseScriptedKeys(const char* text) {
  std::vector<ScriptedKey> keys;

  std::string all(text ? text : "");
  size_t pos = 0;
  while (pos < all.size()) {
    size_t end = all.find(',', pos);
    if (end == std::string::npos) {
      end = all.size();
    }
    std::string item = all.substr(pos, end - pos);
    pos = end + 1;
    size_t at = item.find('@');
    if (at == std::string::npos) {
      continue;
    }
    std::string name = item.substr(0, at);
    std::string when = item.substr(at + 1);
    unsigned hold = 150;
    size_t colon = when.find(':');
    if (colon != std::string::npos) {
      hold = static_cast<unsigned>(std::strtoul(when.c_str() + colon + 1, nullptr, 10));
      when.resize(colon);
    }
    if (const unsigned code = ScriptedKeyCode(name)) {
      keys.push_back({std::strtod(when.c_str(), nullptr), hold, code});
    }
  }
  std::sort(keys.begin(), keys.end(),
            [](const ScriptedKey& a, const ScriptedKey& b) { return a.at_seconds < b.at_seconds; });
  return keys;
}

// Edited config bundles (tools/gow1_config.py). The executable checks its start-up files against a
// table of SHA-1 hashes compiled into it and shows the "dirty disc" error when one differs. The
// tool writes "<file name> <old sha1> <new sha1>" per edited file; before the game starts, every
// copy of an old hash in the loaded image is replaced by the new one. The file is en_hashes.txt in
// the app root (--app.root) or the working directory, or the path in EN_GOW1_HASHES. Nothing happens when it is missing.
bool ParseSha1(const std::string& hex, std::array<std::byte, 20>& out) {
  if (hex.size() != 40) {
    return false;
  }
  for (size_t i = 0; i < 20; ++i) {
    char* end = nullptr;
    const std::string pair = hex.substr(i * 2, 2);
    const unsigned long value = std::strtoul(pair.c_str(), &end, 16);
    if (end != pair.c_str() + 2) {
      return false;
    }
    out[i] = static_cast<std::byte>(value);
  }
  return true;
}

void ApplyHashFixups(rex::kernel::TitleRuntime& title, const std::string& path) {
  std::FILE* file = std::fopen(path.c_str(), "r");
  if (!file) {
    return;
  }
  std::vector<std::pair<std::array<std::byte, 20>, std::array<std::byte, 20>>> fixups;
  char name[256], old_hex[64], new_hex[64];
  while (std::fscanf(file, "%255s %63s %63s", name, old_hex, new_hex) == 3) {
    std::array<std::byte, 20> old_hash, new_hash;
    if (ParseSha1(old_hex, old_hash) && ParseSha1(new_hex, new_hash)) {
      fixups.emplace_back(old_hash, new_hash);
    }
  }
  std::fclose(file);
  if (fixups.empty()) {
    return;
  }
  rex::kernel::GuestMemory& memory = title.GetGuestMemory();
  constexpr rex::u32 kImageBase = 0x82000000;
  constexpr rex::u32 kChunk = 0x10000;
  unsigned replaced = 0;
  rex::u32 scanned_end = kImageBase;
  // The image is mapped in 64 KiB pages from its base; stop at the first unmapped one.
  for (rex::u32 address = kImageBase; address < 0x8C000000; address += kChunk) {
    auto chunk = memory.GetReadOnlySpan(address, kChunk);
    if (!chunk) {
      break;
    }
    scanned_end = address + kChunk;
    // 19 more bytes when the next page is mapped too, so a hash across the boundary is found.
    auto wider = memory.GetReadOnlySpan(address, kChunk + 19);
    const std::span<const std::byte> view = wider ? *wider : *chunk;
    for (const auto& [old_hash, new_hash] : fixups) {
      auto begin = view.begin();
      while (true) {
        auto hit = std::search(begin, view.end(), old_hash.begin(), old_hash.end());
        if (hit == view.end()) {
          break;
        }
        const rex::u32 hit_address = address + static_cast<rex::u32>(hit - view.begin());
        auto written = memory.CopyTo(hit_address, new_hash);
        if (!written) {
          (void)memory.Protect(hit_address, 20, rex::kernel::GuestProtect::kReadWrite);
          written = memory.CopyTo(hit_address, new_hash);
        }
        if (written) {
          ++replaced;
        }
        begin = hit + 20;
      }
    }
  }
  std::fprintf(stderr, "gow1: %u start-up hash table entries updated from %s (%zu files)\n", replaced,
               path.c_str(), fixups.size());
  if (std::FILE* log = std::fopen((path + ".log").c_str(), "w")) {
    std::fprintf(log, "%u entries updated, %zu files, scanned up to %08X\n", replaced, fixups.size(), scanned_end);
    std::fclose(log);
  }
}

// The generated code is valid only for the disc executable with Title Update 5 applied. When
// default.xexp is missing beside default.xex, the SDK loads the disc executable alone without a
// word, and the game then dies on the first thread or call whose address is not in this build's
// function table (a 0.6.5 player report, 2026-12: "KernelThread::Execute - No function registered
// at 82612BF0", which in TU5 is the middle of a function). Code words that only TU5 has, checked
// before the title starts, turn that into one plain line and a clean stop.
bool IsTitleUpdate5Image(rex::kernel::TitleRuntime& title, rex::u32& bad_address) {
  static const struct {
    rex::u32 address;
    std::array<unsigned char, 8> bytes;
  } kMarks[] = {
      {0x825EDB10, {0x7D, 0x88, 0x02, 0xA6, 0x48, 0x4B, 0x07, 0x7D}},  // mflr r12; bl 0x82A9E290
      {0x82612BF0, {0x3D, 0x80, 0x00, 0x00, 0x61, 0x8C, 0x85, 0x07}},  // lis r12,0; ori r12,r12,0x8507
      {0x82A9E3E0, {0xF8, 0x61, 0xFF, 0xF8, 0x54, 0x66, 0x07, 0x7E}},  // memcpy: std r3,-8(r1)
  };
  rex::kernel::GuestMemory& memory = title.GetGuestMemory();
  for (const auto& mark : kMarks) {
    auto span = memory.GetReadOnlySpan(mark.address, mark.bytes.size());
    if (!span || !std::equal(mark.bytes.begin(), mark.bytes.end(), span->begin(),
                             [](unsigned char want, std::byte got) { return want == static_cast<unsigned char>(got); })) {
      bad_address = mark.address;
      return false;
    }
  }
  return true;
}

}  // namespace

class Gow1App : public rex::app::TitleApp {
 public:
  Gow1App() : TitleApp("gow1", kPPCImageConfig) {}

 protected:
  rex::Result<void> OnTitleLaunch(rex::kernel::TitleRuntime& title) override {
    if (rex::u32 bad = 0; !IsTitleUpdate5Image(title, bad)) {
      std::fprintf(stderr,
                   "gow1 FATAL: the loaded game code is not Gears of War with Title Update 5 (differs at %08X). "
                   "default.xexp is missing or does not belong to this disc; add the title update again.\n",
                   bad);
      std::fflush(stderr);
      return rex::Err(rex::ErrorCategory::kModule,
                      "the game files are not Gears of War with Title Update 5 (default.xexp missing or wrong)");
    }
    std::vector<ScriptedKey> keys = ParseScriptedKeys(std::getenv("EN_GOW1_KEYS"));
    if (!keys.empty()) {
      std::thread([this, keys = std::move(keys)] {
        const auto start = std::chrono::steady_clock::now();
        for (const ScriptedKey& key : keys) {
          std::this_thread::sleep_until(start + std::chrono::duration<double>(key.at_seconds));
          rex::InputEvent down{.type = rex::InputEvent::Type::kKeyDown,
                               .key = static_cast<rex::VirtualKey>(key.key)};
          GetInput().OnInputEvent(down);
          std::this_thread::sleep_for(std::chrono::milliseconds(key.hold_ms));
          rex::InputEvent up{.type = rex::InputEvent::Type::kKeyUp,
                             .key = static_cast<rex::VirtualKey>(key.key)};
          GetInput().OnInputEvent(up);
        }
      }).detach();
    }
    if (const char* key_file = std::getenv("EN_GOW1_KEYFILE")) {
      std::thread([this, path = std::string(key_file)] {
        long offset = 0;
        std::string pending;
        for (;;) {
          std::this_thread::sleep_for(std::chrono::milliseconds(50));
          std::FILE* file = std::fopen(path.c_str(), "rb");
          if (!file) {
            continue;
          }
          std::fseek(file, offset, SEEK_SET);
          char buffer[512];
          size_t got;
          while ((got = std::fread(buffer, 1, sizeof(buffer), file)) > 0) {
            pending.append(buffer, got);
            offset += static_cast<long>(got);
          }
          std::fclose(file);
          size_t end;
          while ((end = pending.find('\n')) != std::string::npos) {
            std::string line = pending.substr(0, end);
            pending.erase(0, end + 1);
            while (!line.empty() && (line.back() == '\r' || line.back() == ' ')) {
              line.pop_back();
            }
            unsigned hold = 150;
            if (const size_t colon = line.find(':'); colon != std::string::npos) {
              hold = static_cast<unsigned>(std::strtoul(line.c_str() + colon + 1, nullptr, 10));
              line.resize(colon);
            }
            std::vector<unsigned> codes;
            size_t pos = 0;
            while (pos <= line.size()) {
              size_t plus = line.find('+', pos);
              if (plus == std::string::npos) {
                plus = line.size();
              }
              if (const unsigned code = ScriptedKeyCode(line.substr(pos, plus - pos))) {
                codes.push_back(code);
              }
              pos = plus + 1;
            }
            for (const unsigned code : codes) {
              rex::InputEvent down{.type = rex::InputEvent::Type::kKeyDown,
                                   .key = static_cast<rex::VirtualKey>(code)};
              GetInput().OnInputEvent(down);
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(std::min(hold, 20000u)));
            for (const unsigned code : codes) {
              rex::InputEvent up{.type = rex::InputEvent::Type::kKeyUp,
                                 .key = static_cast<rex::VirtualKey>(code)};
              GetInput().OnInputEvent(up);
            }
          }
        }
      }).detach();
    }
    std::string hashes = std::getenv("EN_GOW1_HASHES") ? std::getenv("EN_GOW1_HASHES") : "";
    if (hashes.empty()) {
      for (const std::string& arg : GetArgs()) {
        if (arg.rfind("--app.root=", 0) == 0) {
          hashes = arg.substr(11) + "/en_hashes.txt";
        }
      }
    }
    if (hashes.empty()) {
      hashes = "en_hashes.txt";  // the working directory (the PC rig starts the game in its app root)
    }
    ApplyHashFixups(title, hashes);
    // EN_GOW1_DUMP_IMAGE=<file>: write the loaded executable image (base 0x82000000, title update
    // applied, up to the first unmapped 64 KiB page) to a file, for tools/scan_pointer_tables.py.
    // Development aid; the file is game code and stays in private/work.
    if (const char* dump_path = std::getenv("EN_GOW1_DUMP_IMAGE")) {
      if (std::FILE* out = std::fopen(dump_path, "wb")) {
        rex::kernel::GuestMemory& memory = title.GetGuestMemory();
        rex::u32 address = 0x82000000;
        for (; address < 0x8C000000; address += 0x10000) {
          auto chunk = memory.GetReadOnlySpan(address, 0x10000);
          if (!chunk) {
            break;
          }
          std::fwrite(chunk->data(), 1, chunk->size(), out);
        }
        std::fclose(out);
        std::fprintf(stderr, "gow1: image dumped to %s, 0x82000000..%08X\n", dump_path, address);
      }
    }
    // EN_GOW1_INSTALL_CONTENT: downloadable content packages (the multiplayer map packs, as the
    // owner's own files come off a console, title 4D5307D5) to install before the game starts,
    // separated by ';'. Same path as Gears 3's RAAM's Shadow: each is extracted into the user data
    // folder (0000000000000000/4D5307D5/00000002/<package> plus its Headers file). Map packs allowed
    // from 2026-12-22 (owner). The Annex mode files come with Title Update 5 itself, not as DLC.
    if (const char* packages = std::getenv("EN_GOW1_INSTALL_CONTENT")) {
      std::string list = packages;
      size_t pos = 0;
      while (pos <= list.size()) {
        size_t end = list.find(';', pos);
        if (end == std::string::npos) {
          end = list.size();
        }
        const std::string path = list.substr(pos, end - pos);
        pos = end + 1;
        if (path.empty()) {
          continue;
        }
        rex::xam::InstallOptions options;
        options.require_running_title = false;
        auto installed = title.GetContentManager().InstallContent(std::filesystem::path(path), options);
        std::fprintf(stderr, "gow1: content package %s: %s\n", path.c_str(),
                     installed ? "installed" : installed.error().GetDescription().c_str());
      }
    }
    return TitleApp::OnTitleLaunch(title);
  }
};

REX_TITLE_APP(Gow1App)

#if REX_PLATFORM_ANDROID

namespace {

constexpr const char* kTag = "EmergenceGow1";

// Finds "--app.root=<folder>" so stdio can be captured before the SDK parses anything.
std::string FindAppRoot(int argc, char** argv) {
  constexpr const char* kOption = "--app.root=";
  for (int i = 1; i < argc; ++i) {
    if (std::strncmp(argv[i], kOption, std::strlen(kOption)) == 0) {
      return argv[i] + std::strlen(kOption);
    }
  }
  return {};
}

void RedirectStdio(const std::string& app_root) {
  if (app_root.empty()) {
    return;
  }
  const std::string logs = app_root + "/logs";
  mkdir(logs.c_str(), 0770);
  const std::string path = logs + "/stdio.txt";
  if (std::freopen(path.c_str(), "w", stderr)) {
    setvbuf(stderr, nullptr, _IOLBF, 0);
  }
  if (std::freopen((logs + "/stdout.txt").c_str(), "w", stdout)) {
    setvbuf(stdout, nullptr, _IOLBF, 0);
  }
}

}  // namespace

extern "C" __attribute__((visibility("default"))) int en_title_main(int argc, char** argv) {
  const std::string app_root = FindAppRoot(argc, argv);
  RedirectStdio(app_root);
  // The hash list of edited config bundles lies in the app root unless the activity named
  // another place. (The SDK does not hand "--app.root" on to the title, so it is taken here.)
  if (!app_root.empty()) {
    setenv("EN_GOW1_HASHES", (app_root + "/en_hashes.txt").c_str(), 0);
  }
  for (int i = 0; i < argc; ++i) {
    __android_log_print(ANDROID_LOG_INFO, kTag, "argv[%d] = %s", i, argv[i]);
  }
  if (!rex::InitializeAndroidPlatform()) {
    __android_log_print(ANDROID_LOG_ERROR, kTag, "InitializeAndroidPlatform failed (device API %d)",
                        rex::GetAndroidAPILevel());
    return 70;
  }
  __android_log_print(ANDROID_LOG_INFO, kTag, "starting title, device API %d", rex::GetAndroidAPILevel());
  // Options of this host ("--en.") are taken out before the SDK parses the rest. Gears of War has
  // none yet (Judgment's wait-hook options come with a perf_hooks.cpp at this game's addresses), so
  // each is dropped with a log line instead of reaching the SDK.
  int kept = 0;
  for (int i = 0; i < argc; ++i) {
    if (i > 0 && std::strncmp(argv[i], "--en.", 5) == 0) {
      __android_log_print(ANDROID_LOG_WARN, kTag, "host option not supported yet, ignored: %s", argv[i]);
      continue;
    }
    argv[kept++] = argv[i];
  }
  argc = kept;
  const int exit_code = ::rex::app::detail::RunGuarded(
      [&] { return ReXTitleEntry(::rex::CLIArgList::Parse(argc, argv)); });
  __android_log_print(ANDROID_LOG_INFO, kTag, "title returned %d", exit_code);
  std::fflush(stderr);
  std::fflush(stdout);
  rex::ShutdownAndroidPlatform();
  return exit_code;
}

#endif  // REX_PLATFORM_ANDROID
