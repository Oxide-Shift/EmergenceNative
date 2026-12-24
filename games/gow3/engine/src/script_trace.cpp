// Gears of War 3 (TU6) script call trace - Emergence Native, GPL-3.0-only. DIAGNOSTIC ONLY.
//
// Written to find why offline Horde never leaves its 0:30 deployment countdown: the game info's
// EndDeploymentPhase timer is set again every second (read with tools/ue3-diag/ue3_probe.py on the
// PC build, 2026-12-22). This names the script functions on the way to the call.
//
// UE3 runs every UnrealScript function through UObject::ProcessInternal (sub_822EFD40, the Func of
// every script UFunction in this image) with this = the object (r3) and r4 = the new FFrame:
// Node +0x10 (the UFunction), Object +0x14, PreviousFrame +0x20 (the caller's frame, 0 when called
// from native code such as a timer). Names come from the engine's name table: an object's name
// index at +0x2c, the table's entry pointers in a block whose entry 0 is "None", text at entry + 8.
//
// Off unless EN_GOW3_SCRIPT_TRACE=<function name>[,<function name>...] is set; then each call of
// a listed function is written to the file EN_GOW3_SCRIPT_TRACE_OUT (default script_trace.log in
// the working directory) with the object, the function's outer (class or state) and up to five
// callers. A line already written is counted, not written again, until it has been seen 100
// times more. When off, the hook costs one test of a constant per script call. Never set in any
// pack. Valid ONLY for the TU6 image (0.0.6.11).

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_822EFD40);

namespace {

constexpr uint32_t kNamesDataDefault = 0x01A10000;  // seen on the PC build (ue3_probe cache)
constexpr uint32_t kNamesMax = 2097135;

uint32_t U32(const uint8_t* base, uint32_t address) {
  uint32_t value;
  std::memcpy(&value, base + address, sizeof(value));
  return __builtin_bswap32(value);
}

struct TraceConfig {
  bool on = false;
  std::vector<std::string> functions;
  std::string out_path;
  uint32_t names_data = kNamesDataDefault;
};

const TraceConfig& Config() {
  static const TraceConfig config = [] {
    TraceConfig c;
    const char* list = std::getenv("EN_GOW3_SCRIPT_TRACE");
    if (!list || !*list) {
      return c;
    }
    std::string text = list;
    size_t pos = 0;
    while (pos <= text.size()) {
      size_t end = text.find(',', pos);
      if (end == std::string::npos) {
        end = text.size();
      }
      if (end > pos) {
        c.functions.push_back(text.substr(pos, end - pos));
      }
      pos = end + 1;
    }
    const char* out = std::getenv("EN_GOW3_SCRIPT_TRACE_OUT");
    c.out_path = out && *out ? out : "script_trace.log";
    if (const char* names = std::getenv("EN_GOW3_SCRIPT_TRACE_NAMES")) {
      c.names_data = static_cast<uint32_t>(std::strtoul(names, nullptr, 16));
    }
    c.on = !c.functions.empty();
    return c;
  }();
  return config;
}

std::string Name(const uint8_t* base, uint32_t names_data, uint32_t object) {
  if (!object) {
    return "-";
  }
  const uint32_t index = U32(base, object + 0x2c), number = U32(base, object + 0x30);
  if (index >= kNamesMax) {
    return "?";
  }
  const uint32_t entry = U32(base, names_data + 4 * index);
  if (!entry) {
    return "?";
  }
  std::string text;
  for (uint32_t i = 0; i < 64; ++i) {
    const char ch = static_cast<char>(base[entry + 8 + i]);
    if (ch == 0) {
      break;
    }
    text += (ch >= 0x20 && ch < 0x7f) ? ch : '_';
  }
  if (number) {
    text += "_" + std::to_string(number - 1);
  }
  return text;
}

std::mutex g_mutex;
std::FILE* g_file = nullptr;
bool g_failed = false;
std::unordered_map<std::string, uint64_t> g_seen;

void TraceCall(const uint8_t* base, uint32_t object, uint32_t frame) {
  const TraceConfig& c = Config();
  const uint32_t node = U32(base, frame + 0x10);
  const std::string function = Name(base, c.names_data, node);
  bool wanted = false;
  for (const std::string& f : c.functions) {
    wanted = wanted || f == function;
  }
  if (!wanted) {
    return;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  if (g_failed) {
    return;
  }
  if (!g_file) {
    g_file = std::fopen(c.out_path.c_str(), "a");
    if (!g_file) {
      g_failed = true;
      return;
    }
    // The name table must be where it is expected: entry 0 is "None".
    const uint32_t entry0 = U32(base, c.names_data);
    if (!entry0 || std::memcmp(base + entry0 + 8, "None", 5) != 0) {
      std::fprintf(g_file, "script trace off: no name table at %08X\n", c.names_data);
      std::fclose(g_file);
      g_file = nullptr;
      g_failed = true;
      return;
    }
    std::fprintf(g_file, "script trace on: %zu functions\n", c.functions.size());
  }
  const uint32_t object_class = object ? U32(base, object + 0x34) : 0;
  std::string line = function + " in " + Name(base, c.names_data, U32(base, node + 0x28)) + " on " +
                     Name(base, c.names_data, object) + " (" + Name(base, c.names_data, object_class) +
                     ") <-";
  uint32_t caller = U32(base, frame + 0x20);
  for (int depth = 0; depth < 5 && caller; ++depth) {
    const uint32_t caller_node = U32(base, caller + 0x10);
    line += " " + Name(base, c.names_data, U32(base, caller_node + 0x28)) + "." +
            Name(base, c.names_data, caller_node);
    caller = U32(base, caller + 0x20);
  }
  if (!caller && line.back() == '-') {
    line += " (native)";
  }
  const uint64_t count = ++g_seen[line];
  if (count == 1 || count % 100 == 0) {
    std::fprintf(g_file, "%s [x%llu]\n", line.c_str(), static_cast<unsigned long long>(count));
    std::fflush(g_file);
  }
}

// AActor::SetTimer (sub_8264AE48; execSetTimer, sub_82536A38, calls it for script): r3 the actor,
// f1 the rate, r5 bLoop, r6 the function's FName (index in the high word, number in the low word),
// r7 the object. EN_GOW3_TIMER_TRACE=<function name>[,...] (or "all") writes each such call, with
// the caller's return address (0x82536B84 = from script), to the same file.
std::vector<std::string> TimerNames() {
  std::vector<std::string> names;
  const char* list = std::getenv("EN_GOW3_TIMER_TRACE");
  if (!list || !*list) {
    return names;
  }
  std::string text = list;
  size_t pos = 0;
  while (pos <= text.size()) {
    size_t end = text.find(',', pos);
    if (end == std::string::npos) {
      end = text.size();
    }
    if (end > pos) {
      names.push_back(text.substr(pos, end - pos));
    }
    pos = end + 1;
  }
  return names;
}

std::string NameOf(const uint8_t* base, uint32_t names_data, uint32_t index, uint32_t number) {
  if (index >= kNamesMax) {
    return "?";
  }
  const uint32_t entry = U32(base, names_data + 4 * index);
  if (!entry) {
    return "?";
  }
  std::string text;
  for (uint32_t i = 0; i < 64 && base[entry + 8 + i]; ++i) {
    const char ch = static_cast<char>(base[entry + 8 + i]);
    text += (ch >= 0x20 && ch < 0x7f) ? ch : '_';
  }
  if (number) {
    text += "_" + std::to_string(number - 1);
  }
  return text;
}

extern thread_local uint32_t t_set_timer_frame;
std::string CallerOf(const uint8_t* base, uint32_t names_data, uint32_t frame);

void TraceSetTimer(const uint8_t* base, uint32_t actor, double rate, uint32_t loop, uint64_t name,
                   uint32_t object, uint32_t lr) {
  static const std::vector<std::string> wanted = TimerNames();
  const TraceConfig& c = Config();
  const std::string function =
      NameOf(base, c.names_data, static_cast<uint32_t>(name >> 32), static_cast<uint32_t>(name));
  bool match = false;
  for (const std::string& w : wanted) {
    match = match || w == "all" || w == function;
  }
  if (!match) {
    return;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_file) {
    const char* out = std::getenv("EN_GOW3_SCRIPT_TRACE_OUT");
    g_file = std::fopen(out && *out ? out : "script_trace.log", "a");
    if (!g_file) {
      return;
    }
  }
  char rate_text[32];
  std::snprintf(rate_text, sizeof(rate_text), "%.3f", rate);
  std::string line = "SetTimer " + function + " rate " + rate_text + (loop ? " loop" : "") + " on " +
                     Name(base, c.names_data, actor) + " (" +
                     Name(base, c.names_data, actor ? U32(base, actor + 0x34) : 0) + ") for " +
                     Name(base, c.names_data, object);
  char lr_text[16];
  std::snprintf(lr_text, sizeof(lr_text), "%08X", lr);
  line += std::string(" from ") + lr_text + (lr == 0x82536B84 ? " (script)" : " (native)");
  if (lr == 0x82536B84) {
    line += CallerOf(base, c.names_data, t_set_timer_frame);
  }
  const uint64_t count = ++g_seen[line];
  if (count == 1 || count % 100 == 0) {
    std::fprintf(g_file, "%s [x%llu]\n", line.c_str(), static_cast<unsigned long long>(count));
    std::fflush(g_file);
  }
}

// The script function that called SetTimer: execSetTimer (sub_82536A38) gets r3 the actor and r4 the
// calling FFrame (Node +0x10, Code +0x18; the Node's Script data at +0x4c). Kept for the next call of
// the hooked AActor::SetTimer on this thread.
thread_local uint32_t t_set_timer_frame = 0;

std::string CallerOf(const uint8_t* base, uint32_t names_data, uint32_t frame) {
  if (!frame) {
    return "";
  }
  const uint32_t node = U32(base, frame + 0x10);
  const uint32_t code = U32(base, frame + 0x18), script = node ? U32(base, node + 0x4c) : 0;
  char offset[24];
  std::snprintf(offset, sizeof(offset), "+%04X", script && code >= script ? code - script : 0);
  std::string text = " in script " + Name(base, names_data, node ? U32(base, node + 0x28) : 0) + "." +
                     Name(base, names_data, node) + offset;
  const uint32_t up = U32(base, frame + 0x20);
  if (up) {
    const uint32_t up_node = U32(base, up + 0x10);
    text += " <- " + Name(base, names_data, up_node ? U32(base, up_node + 0x28) : 0) + "." +
            Name(base, names_data, up_node);
  }
  return text;
}

}  // namespace

REX_EXTERN(__imp__sub_82536A38);

REX_HOOK_RAW(sub_82536A38) {
  static const bool on = !TimerNames().empty();
  if (on) {
    t_set_timer_frame = ctx.r4.u32;
  }
  __imp__sub_82536A38(ctx, base);
  if (on) {
    t_set_timer_frame = 0;
  }
}

REX_EXTERN(__imp__sub_8264AE48);

REX_HOOK_RAW(sub_8264AE48) {
  static const bool on = !TimerNames().empty();
  if (on) {
    TraceSetTimer(base, ctx.r3.u32, ctx.f1.f64, ctx.r5.u32, ctx.r6.u64, ctx.r7.u32,
                  static_cast<uint32_t>(ctx.lr));
  }
  __imp__sub_8264AE48(ctx, base);
}

bool EnGow3HordeBotsOn();
void EnGow3HordeBotsAfterCall(PPCContext& ctx, uint8_t* base, uint32_t object, uint32_t node,
                              const uint8_t* saved);

REX_HOOK_RAW(sub_822EFD40) {
  static const bool on = Config().on;
  if (on) {
    TraceCall(base, ctx.r3.u32, ctx.r4.u32);
  }
  // Horde bot teammates (horde_bots.cpp): off unless EN_GOW3_HORDE_BOTS=1.
  static const bool bots = EnGow3HordeBotsOn();
  if (bots) {
    const uint32_t object = ctx.r3.u32, frame = ctx.r4.u32;
    uint8_t saved[0x28];
    std::memcpy(saved, base + frame, sizeof(saved));
    const uint32_t node = U32(base, frame + 0x10);
    __imp__sub_822EFD40(ctx, base);
    EnGow3HordeBotsAfterCall(ctx, base, object, node, saved);
    return;
  }
  __imp__sub_822EFD40(ctx, base);
}
