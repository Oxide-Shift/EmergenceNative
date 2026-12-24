// Gears of War 3 (TU6) Horde bot teammates - Emergence Native, GPL-3.0-only. PROTOTYPE.
//
// Gears 3's Horde switches the lobby bot count off (GearGameHorde_Base.SetNumBots is empty), but
// the game's own script has a Horde command, GearGameHorde_Base.Friends, that fills the player
// team to five with Versus bots (AddBot, the GearAI_TDM controller) and spawns them when the match
// is already running. Nothing in the game calls it and the game reads no keyboard, so this runs it
// once per match: right after the game info's first StartNextWave of a map.
//
// How a script function is run from here: UE3 executes every script UFunction through
// UObject::ProcessInternal (sub_822EFD40, hooked in script_trace.cpp) with r3 = the object, r4 = an
// FFrame (FOutputDevice header 0x10, Node +0x10, Object +0x14, Code +0x18, Locals +0x1C,
// PreviousFrame +0x20, OutParms +0x24) and r5 = the result. A new FFrame for Friends is built on the
// guest stack below the caller's, with zeroed locals, and ProcessInternal is called with it.
// Friends is found by name in the class of the StartNextWave being run (its UStruct Children list).
//
// Off unless EN_GOW3_HORDE_BOTS=1 (the launcher's "Horde bot teammates"); then a few integer
// compares per script call. Valid ONLY for the TU6 image (0.0.6.11).

#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#include <rex/kernel/guest_memory.h>
#include <rex/kernel/title_runtime.h>
#include <rex/logging/log_category.h>
#include <rex/perf/frame_events.h>
#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_822EFD40);

namespace {

constexpr uint32_t kNamesData = 0x01A10000;  // the engine's name table (script_trace.cpp)
constexpr uint32_t kNamesMax = 2097135;
constexpr uint32_t kGuestEnd = 0xF0000000;

uint32_t U32(const uint8_t* base, uint32_t address) {
  uint32_t value;
  std::memcpy(&value, base + address, sizeof(value));
  return __builtin_bswap32(value);
}

void Put32(uint8_t* base, uint32_t address, uint32_t value) {
  value = __builtin_bswap32(value);
  std::memcpy(base + address, &value, sizeof(value));
}

bool Plausible(uint32_t address) { return address >= 0x10000 && address < kGuestEnd && !(address & 3); }

struct Names {
  bool ok = false;
  uint32_t start_next_wave = 0, friends = 0, add_bot = 0, restart_player = 0;  // the last two for the log
};

// Whether `length` bytes at `address` are mapped guest memory (reading anything else would fault).
bool Mapped(uint32_t address, uint32_t length) {
  rex::kernel::TitleRuntime* runtime = REX_RUNTIME();
  return runtime && runtime->GetGuestMemory().GetReadOnlySpan(address, length).has_value();
}

// Whether `table` is the name table: its entry 0 points to the entry "None" (text at entry + 8).
bool IsNameTable(const uint8_t* base, uint32_t table) {
  if (!Plausible(table) || !Mapped(table, 4)) {
    return false;
  }
  const uint32_t entry0 = U32(base, table);
  return Plausible(entry0) && Mapped(entry0, 13) && std::memcmp(base + entry0 + 8, "None", 5) == 0;
}

// The engine's name table. It is allocated on the heap, so its address depends on the device (the
// PC's is 0x01A10000, the Odin's is not); its owner, the engine's global TArray of name entries
// (data pointer, count, capacity), is in the image's data, at the same address everywhere. Found by
// checking the PC address, then by scanning the image (mapped 64 KiB pages from 0x82000000) for a
// TArray whose data is the name table. Repeated, at most every 10 s, until found; each try logs
// what it saw.
uint32_t g_names_data = 0;

bool FindNameTable(const uint8_t* base) {
  if (IsNameTable(base, kNamesData)) {
    g_names_data = kNamesData;
    REXLOG_INFO("EN horde bots: name table at {:08X} (the PC address)", g_names_data);
    return true;
  }
  constexpr uint32_t kImageBase = 0x82000000, kChunk = 0x10000;
  uint32_t candidates = 0, image_end = kImageBase;
  for (uint32_t page = kImageBase; page < 0x8C000000 && Mapped(page, kChunk); page += kChunk) {
    image_end = page + kChunk;
    for (uint32_t a = page; a + 12 <= page + kChunk; a += 4) {
      const uint32_t data = U32(base, a), count = U32(base, a + 4), capacity = U32(base, a + 8);
      if (count < 1000 || count > kNamesMax || capacity < count || capacity > kNamesMax ||
          !Plausible(data) || (data >= kImageBase && data < 0x8C000000)) {
        continue;
      }
      ++candidates;
      if (IsNameTable(base, data)) {
        g_names_data = data;
        REXLOG_INFO("EN horde bots: name table at {:08X} ({} names), from the array at {:08X}", data,
                    count, a);
        return true;
      }
    }
  }
  // Last resort: the table is a large allocation, so it starts a 64 KiB page (the PC's does); check
  // the start of every mapped page of the lower heap.
  uint32_t pages = 0;
  for (uint32_t page = 0x00010000; page < 0x40000000; page += kChunk) {
    if (!Mapped(page, 4)) {
      continue;
    }
    ++pages;
    if (IsNameTable(base, page)) {
      g_names_data = page;
      REXLOG_INFO("EN horde bots: name table at {:08X} (page search)", page);
      return true;
    }
  }
  REXLOG_INFO("EN horde bots: no name table yet (PC address {:08X} holds {:08X}; image scanned to {:08X}, "
              "{} arrays looked at; {} heap pages looked at)",
              kNamesData, Mapped(kNamesData, 4) ? U32(base, kNamesData) : 0, image_end, candidates, pages);
  return false;
}

// The indices of the names used, from the name table (entry text at entry + 8). The table fills as
// packages load, so a look that does not find both is repeated, at most every 10 seconds.
Names ScanNames(const uint8_t* base);

const Names& NameIndices(const uint8_t* base) {
  static Names names;
  static std::chrono::steady_clock::time_point next_scan;
  if (!names.ok) {
    const auto now = std::chrono::steady_clock::now();
    if (now >= next_scan) {
      next_scan = now + std::chrono::seconds(10);
      names = ScanNames(base);
    }
  }
  return names;
}

Names ScanNames(const uint8_t* base) {
  {
    Names n;
    if (!g_names_data && !FindNameTable(base)) {
      return n;
    }
    for (uint32_t i = 1;
         i < kNamesMax && !(n.start_next_wave && n.friends && n.add_bot && n.restart_player); ++i) {
      if ((i & 0x3FFF) == 0 && !Mapped(g_names_data + 4 * i, 0x10000)) {
        break;
      }
      const uint32_t entry = U32(base, g_names_data + 4 * i);
      if (!entry) {
        continue;
      }
      if (entry < 0x10000 || entry >= kGuestEnd) {
        continue;
      }
      const char* text = reinterpret_cast<const char*>(base + entry + 8);
      if (!n.start_next_wave && std::strncmp(text, "StartNextWave", 14) == 0) {
        n.start_next_wave = i;
      } else if (!n.friends && std::strncmp(text, "Friends", 8) == 0) {
        n.friends = i;
      } else if (!n.add_bot && std::strncmp(text, "AddBot", 7) == 0) {
        n.add_bot = i;
      } else if (!n.restart_player && std::strncmp(text, "RestartPlayer", 14) == 0) {
        n.restart_player = i;
      }
    }
    n.ok = n.start_next_wave && n.friends;
    if (n.ok) {
      REXLOG_INFO("EN horde bots: on (names {} / {})", n.start_next_wave, n.friends);
    } else {
      REXLOG_INFO("EN horde bots: names not all found yet ({} / {})", n.start_next_wave, n.friends);
    }
    return n;
  }
}

bool NameIs(const uint8_t* base, uint32_t object, uint32_t index) {
  return object && U32(base, object + 0x2c) == index && U32(base, object + 0x30) == 0;
}

// Friends in the class that holds `node` (the running StartNextWave) or its parents. The UStruct
// field offsets are not known for this build, so the candidate pair whose Children/Next chain
// contains `node` itself is used.
uint32_t FindFriends(const uint8_t* base, uint32_t node, uint32_t friends_name) {
  static const uint32_t kChildren[] = {0x44, 0x40, 0x48, 0x4c, 0x50};
  static const uint32_t kNext[] = {0x3c, 0x38, 0x40};
  const uint32_t owner = U32(base, node + 0x28);  // the function's outer: its class or state
  if (!Plausible(owner)) {
    return 0;
  }
  for (uint32_t children : kChildren) {
    for (uint32_t next : kNext) {
      bool saw_node = false;
      uint32_t found = 0;
      uint32_t field = U32(base, owner + children);
      for (int i = 0; i < 4000 && Plausible(field); ++i) {
        saw_node = saw_node || field == node;
        if (NameIs(base, field, friends_name)) {
          found = field;
        }
        field = U32(base, field + next);
      }
      if (saw_node) {
        REXLOG_INFO("EN horde bots: fields at Children +{:X}, Next +{:X}; Friends {}", children, next,
                    found ? "found" : "NOT found");
        return found;
      }
    }
  }
  REXLOG_INFO("EN horde bots: class layout not recognised; off for this map");
  return 0;
}

thread_local bool t_running = false;
// Script calls made inside a Friends run, for its log line.
uint32_t g_add_bot_calls = 0, g_restart_calls = 0;

int Mode() {
  static const int mode = [] {
    const char* v = std::getenv("EN_GOW3_HORDE_BOTS");
    return v && (v[0] == '1' || v[0] == '2') ? v[0] - '0' : 0;
  }();
  return mode;
}

}  // namespace

// 1: on. 2: on, and Friends is run a second time right after the first (a test: the second run must add
// no bot).
bool EnGow3HordeBotsOn() { return Mode() != 0; }

// Called by the ProcessInternal hook after a script function returned. `frame` is the FFrame it ran
// with (still on the caller's stack), `saved` its first 0x28 bytes copied before the call.
void EnGow3HordeBotsAfterCall(PPCContext& ctx, uint8_t* base, uint32_t object, uint32_t node,
                              const uint8_t* saved) {
  if (t_running) {
    const Names& n = NameIndices(base);
    g_add_bot_calls += NameIs(base, node, n.add_bot);
    g_restart_calls += NameIs(base, node, n.restart_player);
    return;
  }
  const Names& names = NameIndices(base);
  if (!names.ok || !NameIs(base, node, names.start_next_wave)) {
    return;
  }
  {
    // Which StartNextWave this is: its caller (0 when called from native code such as a timer).
    uint32_t previous;
    std::memcpy(&previous, saved + 0x20, 4);
    previous = __builtin_bswap32(previous);
    const uint32_t caller_node = Plausible(previous) ? U32(base, previous + 0x10) : 0;
    const uint32_t name = caller_node ? U32(base, caller_node + 0x2c) : 0;
    const uint32_t entry = name && g_names_data ? U32(base, g_names_data + 4 * name) : 0;
    char text[40] = "-";
    if (entry >= 0x10000 && entry < kGuestEnd) {
      std::snprintf(text, sizeof(text), "%.32s", reinterpret_cast<const char*>(base + entry + 8));
    }
    REXLOG_INFO("EN horde bots: StartNextWave on {:08X}, called from {}", object, text);
  }
  static uint32_t done_object = 0, done_generation = ~0u;
  uint32_t generation = 0;
#ifdef REX_PERF_MAP_LOAD_STARTING
  generation = rex::perf::MapGeneration();
#endif
  if (object == done_object && generation == done_generation) {
    return;
  }
  done_object = object;
  done_generation = generation;
  const uint32_t friends = FindFriends(base, node, names.friends);
  const uint32_t code = friends ? U32(base, friends + 0x4c) : 0;
  if (!Plausible(code & ~3u) || !code) {
    return;
  }
  // A frame, its locals and the result on the guest stack, below the caller's (16-byte aligned,
  // with the back chain), clear of the 288-byte area below the caller's stack pointer that PowerPC
  // code may use without moving it: 0x300 bytes ending 0x300 below r1.
  PPCContext call = ctx;
  const uint32_t sp = (ctx.r1.u32 - 0x600) & ~0xFu;
  std::memset(base + sp, 0, 0x300);
  Put32(base, sp, ctx.r1.u32);
  const uint32_t frame = sp + 0x100, locals = sp + 0x180, result = sp + 0x280;
  std::memcpy(base + frame, saved, 0x10);  // FOutputDevice header (vtable and flags)
  Put32(base, frame + 0x10, friends);
  Put32(base, frame + 0x14, object);
  Put32(base, frame + 0x18, code);
  Put32(base, frame + 0x1c, locals);
  Put32(base, frame + 0x20, 0);
  Put32(base, frame + 0x24, 0);
  call.r1.u64 = sp;
  call.r3.u64 = object;
  call.r4.u64 = frame;
  call.r5.u64 = result;
  for (int run = 1; run <= Mode(); ++run) {
    REXLOG_INFO("EN horde bots: running Friends on the Horde game info (map {}, run {})", generation, run);
    PPCContext again = call;
    std::memset(base + locals, 0, 0x100);
    Put32(base, frame + 0x18, code);
    g_add_bot_calls = g_restart_calls = 0;
    t_running = true;
    __imp__sub_822EFD40(again, base);
    t_running = false;
    REXLOG_INFO("EN horde bots: Friends returned ({} AddBot calls, {} RestartPlayer calls)", g_add_bot_calls,
                g_restart_calls);
  }
}
