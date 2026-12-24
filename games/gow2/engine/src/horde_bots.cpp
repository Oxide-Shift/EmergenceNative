// Gears of War 2 (TU6) Horde bot teammates - Emergence Native, GPL-3.0-only.
//
// Gears 2's Horde turns the lobby bot count off (GearGameHorde_Base.SetNumBots is empty and InitGame sets
// RequestedBots to 0), but the game's own script keeps the developer command GearGameHorde_Base.Friends: it fills
// the players' team to five with the Versus bots (AddBot, GearAI_TDM) and spawns them while the match runs. Once
// added, the bots are ordinary team members under Horde's own rules (seen on the PC, 2026-12-23): they fight,
// revive and are revived, a dead one returns at the next wave (StartNextWave respawns every dead team member) and
// the wave fails only when the whole team is down. Nothing in the game calls Friends and the game reads no
// keyboard, so this runs it once per Horde map: right after the game info's first StartNextWave returns (called
// from MatchInProgress.BeginState, so the match is already in progress). Port of Gears 3's horde_bots.cpp.
//
// How: UE3 runs every UnrealScript function through UObject::ProcessInternal (sub_82278260 in this image, the
// same code as Gears 3's sub_822EFD40; hooked below) with r3 = the object, r4 = an FFrame (FOutputDevice header
// 0x10, Node +0x10, Object +0x14, Code +0x18, Locals +0x1C, PreviousFrame +0x20, OutParms +0x24) and r5 = the
// result. Names: an object's FName at +0x2c (ProcessInternal's own name read), the engine's name table looked
// for at run time (FindNameTable; 0x03A90000 on the PC and the Odin; entry 0 "None", text at entry + 8). Learned
// from the game, not assumed: the UFunction's Script.Data offset (the one equal to the frame's Code when
// StartNextWave starts) and the class's Children / UField.Next offsets (the pair whose chain meets the running
// StartNextWave). A new FFrame for Friends is built on the guest stack below the caller's, with zeroed locals.
//
// Off unless EN_GOW2_HORDE_BOTS=1 (the launcher's "Horde bot teammates"); when off, the hook costs one test of a
// constant per script call. Valid ONLY for the TU6 image (0.0.6.5).

#include <chrono>
#include <cstdint>
#include <cstdlib>
#include <cstring>

#include <rex/kernel/guest_memory.h>
#include <rex/kernel/title_runtime.h>
#include <rex/logging/log_category.h>
#include <rex/perf/frame_events.h>
#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_82278260);

namespace {

constexpr uint32_t kNamesData = 0x03A90000;
constexpr uint32_t kNamesMax = 2097151;
constexpr uint32_t kGuestEnd = 0xA0000000;

uint32_t U32(const uint8_t* base, uint32_t address) {
  uint32_t value;
  std::memcpy(&value, base + address, sizeof(value));
  return __builtin_bswap32(value);
}

void Put32(uint8_t* base, uint32_t address, uint32_t value) {
  value = __builtin_bswap32(value);
  std::memcpy(base + address, &value, sizeof(value));
}

bool Object(uint32_t address) { return address >= 0x10000 && address < kGuestEnd && !(address & 3); }
bool Entry(uint32_t address) { return address >= 0x10000 && address < kGuestEnd; }  // name entries: any alignment

bool On() {
  static const bool on = [] {
    const char* v = std::getenv("EN_GOW2_HORDE_BOTS");
    return v && v[0] == '1';
  }();
  return on;
}

struct Names {
  uint32_t start_next_wave = 0, friends = 0;
  bool ok() const { return start_next_wave && friends; }
};

// Whether `length` bytes at `address` are mapped guest memory (reading anything else would fault).
bool Mapped(uint32_t address, uint32_t length) {
  rex::kernel::TitleRuntime* runtime = REX_RUNTIME();
  return runtime && runtime->GetGuestMemory().GetReadOnlySpan(address, length).has_value();
}

// Whether `table` is the name table: its entry 0 points to the entry "None" (text at entry + 8).
bool IsNameTable(const uint8_t* base, uint32_t table) {
  if (!Object(table) || !Mapped(table, 4)) {
    return false;
  }
  const uint32_t entry0 = U32(base, table);
  return Entry(entry0) && Mapped(entry0, 13) && std::memcmp(base + entry0 + 8, "None", 5) == 0;
}

// The engine's name table. It is a heap allocation, so its address can differ between devices (the PC's and the
// Odin's are 0x03A90000; Gears 3's PC address was wrong on the Odin). Its owner, the engine's global TArray of
// name entries (data pointer, count, capacity), lives in the image's data, at the same address everywhere. Found
// as Gears 3 does (its commit 007585c): the known address, then the image (mapped 64 KiB pages from 0x82000000)
// for a TArray whose data is the name table, then the start of every mapped 64 KiB page of the lower heap.
uint32_t g_names_data = 0;

bool FindNameTable(const uint8_t* base) {
  if (IsNameTable(base, kNamesData)) {
    g_names_data = kNamesData;
    REXLOG_INFO("EN horde bots: name table at {:08X} (the known address)", g_names_data);
    return true;
  }
  constexpr uint32_t kImageBase = 0x82000000, kChunk = 0x10000;
  uint32_t candidates = 0, image_end = kImageBase;
  for (uint32_t page = kImageBase; page < 0x8C000000 && Mapped(page, kChunk); page += kChunk) {
    image_end = page + kChunk;
    for (uint32_t a = page; a + 12 <= page + kChunk; a += 4) {
      const uint32_t data = U32(base, a), count = U32(base, a + 4), capacity = U32(base, a + 8);
      if (count < 1000 || count > kNamesMax || capacity < count || capacity > kNamesMax || !Object(data) ||
          (data >= kImageBase && data < 0x8C000000)) {
        continue;
      }
      ++candidates;
      if (IsNameTable(base, data)) {
        g_names_data = data;
        REXLOG_INFO("EN horde bots: name table at {:08X} ({} names), from the array at {:08X}", data, count, a);
        return true;
      }
    }
  }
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
  REXLOG_INFO("EN horde bots: no name table yet (known address {:08X} holds {:08X}; image scanned to {:08X}, "
              "{} arrays looked at; {} heap pages looked at)",
              kNamesData, Mapped(kNamesData, 4) ? U32(base, kNamesData) : 0, image_end, candidates, pages);
  return false;
}

// The two name indices, looked up in the name table. The table fills as packages load, so a failed look is
// repeated, at most every 10 s.
const Names& NameIndices(const uint8_t* base) {
  static Names names;
  static std::chrono::steady_clock::time_point next_try{};
  if (names.ok()) {
    return names;
  }
  const auto now = std::chrono::steady_clock::now();
  if (now < next_try) {
    return names;
  }
  next_try = now + std::chrono::seconds(10);
  static int tries = 0;
  ++tries;
  if (!g_names_data && !FindNameTable(base)) {
    return names;
  }
  for (uint32_t i = 1; i < kNamesMax && !names.ok(); ++i) {
    if ((i & 0x3FFF) == 0 && !Mapped(g_names_data + 4 * i, 0x10000)) {
      break;
    }
    const uint32_t entry = U32(base, g_names_data + 4 * i);
    if (!entry) {
      continue;
    }
    if (!Entry(entry) || !Mapped(entry, 8 + 14)) {
      break;
    }
    const char* text = reinterpret_cast<const char*>(base + entry + 8);
    if (!names.start_next_wave && std::strncmp(text, "StartNextWave", 14) == 0) {
      names.start_next_wave = i;
    } else if (!names.friends && std::strncmp(text, "Friends", 8) == 0) {
      names.friends = i;
    }
  }
  if (names.ok()) {
    REXLOG_INFO("EN horde bots: names found ({} / {})", names.start_next_wave, names.friends);
  } else if (tries <= 3 || tries % 30 == 0) {
    REXLOG_INFO("EN horde bots: names not all found yet ({} / {})", names.start_next_wave, names.friends);
  }
  return names;
}

bool NameIs(const uint8_t* base, uint32_t object, uint32_t index) {
  return Object(object) && U32(base, object + 0x2c) == index && U32(base, object + 0x30) == 0;
}

// The UFunction's Script.Data offset: the field that equals the frame's Code as the function starts.
uint32_t ScriptOffset(const uint8_t* base, uint32_t node, uint32_t code) {
  static uint32_t offset = 0;
  if (!offset && Object(node) && code) {
    for (uint32_t at = 0x40; at <= 0xA0; at += 4) {
      if (U32(base, node + at) == code && U32(base, node + at + 4) > 0 && U32(base, node + at + 4) < 0x100000) {
        offset = at;
        REXLOG_INFO("EN horde bots: function script at +{:X}", at);
        break;
      }
    }
  }
  return offset;
}

// Friends in the class (or state) that holds `node`: the Children/Next pair whose chain meets `node` itself.
uint32_t FindFriends(const uint8_t* base, uint32_t node, uint32_t friends_name) {
  const uint32_t owner = U32(base, node + 0x28);  // the function's outer: its class or state
  if (!Object(owner)) {
    return 0;
  }
  for (uint32_t children = 0x38; children <= 0x80; children += 4) {
    for (uint32_t next = 0x30; next <= 0x48; next += 4) {
      bool saw_node = false;
      uint32_t found = 0;
      uint32_t field = U32(base, owner + children);
      for (int i = 0; i < 4000 && Object(field); ++i) {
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

void AfterCall(PPCContext& ctx, uint8_t* base, uint32_t object, uint32_t node, const uint8_t* saved) {
  if (t_running) {
    return;
  }
  const Names& names = NameIndices(base);
  if (!names.ok() || !NameIs(base, node, names.start_next_wave)) {
    return;
  }
  uint32_t code_at_start;
  std::memcpy(&code_at_start, saved + 0x18, 4);
  const uint32_t script = ScriptOffset(base, node, __builtin_bswap32(code_at_start));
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
  const uint32_t friends = script ? FindFriends(base, node, names.friends) : 0;
  const uint32_t code = friends ? U32(base, friends + script) : 0;
  if (!Entry(code)) {
    REXLOG_INFO("EN horde bots: Friends not callable (script +{:X}); off for this map", script);
    return;
  }
  // A frame, its locals and the result on the guest stack, below the caller's and clear of its 288-byte red zone
  // (16-byte aligned, back chain).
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
  REXLOG_INFO("EN horde bots: running Friends on the Horde game info (map {})", generation);
  t_running = true;
  __imp__sub_82278260(call, base);
  t_running = false;
  REXLOG_INFO("EN horde bots: Friends returned");
}

}  // namespace

REX_HOOK_RAW(sub_82278260) {
  static const bool on = [] {
    const bool v = On();
    REXLOG_INFO("EN horde bots: {}", v ? "on (EN_GOW2_HORDE_BOTS=1)" : "off");
    return v;
  }();
  if (!on) {
    __imp__sub_82278260(ctx, base);
    return;
  }
  const uint32_t object = ctx.r3.u32, frame = ctx.r4.u32;
  uint8_t saved[0x28];
  std::memcpy(saved, base + frame, sizeof(saved));
  const uint32_t node = U32(base, frame + 0x10);
  __imp__sub_82278260(ctx, base);
  AfterCall(ctx, base, object, node, saved);
}
