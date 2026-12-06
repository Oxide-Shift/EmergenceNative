// Gears of War 3 (TU6) wait-loop hooks - Emergence Native, GPL-3.0-only.
//
// The Xbox 360 Direct3D library that is linked into the game waits for the GPU by polling in a
// loop whose only delay is a run of `db16cyc` instructions. Those are no-ops in recompiled code,
// so the game's render thread spins on a full CPU core for as long as the GPU thread is busy
// (measured on the Thor: 35% of all CPU samples of the process in sub_82B09158 / sub_82B0D078 /
// sub_82B0DEA8).
//
// The generated functions are weak aliases of their __imp__ bodies, so a strong definition here
// replaces them without regenerating code. Each hook runs the original step unchanged and only
// adds a wait in front of it when the step is being called in a tight loop.
//
// The sites are the ones COGBox found (hooks "Gow3GpuWaitStep" at 0x82B0D08C inside sub_82B0D078
// and "Gow3QueryPollYield" in the loop that calls sub_82B0DEA8; see
// games/gow3/codegen/gow3_tu6_hooks_reference.toml, MIT, LICENSES/COGBox-MIT.txt). The code is
// this project's own: COGBox waits on an event of its patched runtime, which does not exist here.
//
// Valid ONLY for the TU6 image (0.0.6.11). Off switch for comparison: the host option
// --en.wait_hooks=0 (title_main.cpp), or the environment variable EN_GOW3_WAIT_HOOKS=0.

#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <thread>
#include <unordered_map>

#include <rex/perf/frame_events.h>
#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_82B09158);
REX_EXTERN(__imp__sub_82B0D078);
REX_EXTERN(__imp__sub_82B0DEA8);
REX_EXTERN(__imp__sub_82972948);

namespace {

std::atomic<int> g_wait_hooks{-1};

// How occlusion results the game cannot wait for are answered (see the sub_82972948 hook).
enum OcclusionModeKind { kOcclusionByObject = 0, kOcclusionByRecord = 1, kOcclusionWait = 2 };
std::atomic<int> g_occlusion_mode{-1};

// Big-endian words of guest memory.
u32 GuestU32(const uint8_t* base, u32 address) {
  u32 value;
  std::memcpy(&value, base + address, sizeof(value));
  return __builtin_bswap32(value);
}

void PutGuestU32(uint8_t* base, u32 address, u32 value) {
  value = __builtin_bswap32(value);
  std::memcpy(base + address, &value, sizeof(value));
}

int OcclusionMode() {
  int mode = g_occlusion_mode.load(std::memory_order_relaxed);
  if (mode < 0) {
    const char* value = std::getenv("EN_GOW3_OCCLUSION");
    mode = !value ? kOcclusionByObject
           : value[0] == 'r' ? kOcclusionByRecord
           : value[0] == 'w' ? kOcclusionWait
                             : kOcclusionByObject;
    g_occlusion_mode.store(mode, std::memory_order_relaxed);
  }
  return mode;
}

bool WaitHooksEnabled() {
  int state = g_wait_hooks.load(std::memory_order_relaxed);
  if (state < 0) {
    const char* value = std::getenv("EN_GOW3_WAIT_HOOKS");
    state = (value && value[0] == '0') ? 0 : 1;
    g_wait_hooks.store(state, std::memory_order_relaxed);
  }
  return state != 0;
}

// How a wait is treated depends on how long that one wait has lasted:
//   - the first 300 microseconds: nothing added. Most waits are over by then, and a sleep here
//     costs far more than it saves: on Android a 100 microsecond sleep returns after 200 or more;
//   - up to 4 milliseconds: the thread yields between polls;
//   - longer (the GPU really is the limit): short sleeps, so a long wait costs almost no CPU.
//
// "That one wait" matters. The first versions of this code guessed a wait from calls following
// each other closely. A level whose render thread waits hundreds of times per frame, back to
// back, then looked like one endless wait and every poll slept: Act IV "Crater" and Act V
// "Ascension" ran at 18 fps on the Thor with the hooks and 29 without. The D3D wait is now timed
// from the entry of the function that loops over the steps (sub_82B09158).
void PaceWait(std::chrono::steady_clock::duration waited) {
  if (waited > std::chrono::milliseconds(4)) {
    std::this_thread::sleep_for(std::chrono::microseconds(100));
  } else if (waited > std::chrono::microseconds(300)) {
    std::this_thread::yield();
  }
}

thread_local bool t_in_gpu_wait = false;
thread_local std::chrono::steady_clock::time_point t_gpu_wait_start{};

// The query poll loop has no function of its own to time, so a run of polls is recognised by
// calls less than 100 microseconds apart; anything slower starts a new run.
struct PollRun {
  std::chrono::steady_clock::time_point last{};
  std::chrono::steady_clock::time_point start{};

  void Step() {
    const auto now = std::chrono::steady_clock::now();
    if (now - last > std::chrono::microseconds(100)) {
      start = now;
    }
    // Yield only: a sleep here would make the next poll look like a new run anyway.
    if (now - start > std::chrono::microseconds(300)) {
      std::this_thread::yield();
    }
    last = std::chrono::steady_clock::now();
  }
};

}  // namespace

// The D3D library's wait for the GPU: loops over sub_82B0D078 until the GPU has caught up.
// EN_GOW3_FIND_STRING=<ascii> (diagnosis): once, a while after start, the loaded image is searched
// for the text as UTF-16 (either byte order) and as ASCII, and every address is written to
// stderr; used to find the [SystemSettings] key table (e.g. "MotionBlur") for the blur switch.
static void FindStringOnce(const uint8_t* base) {
  static const char* const text = std::getenv("EN_GOW3_FIND_STRING");
  static int calls = 0;
  if (!text || !*text || ++calls != 300) {
    return;
  }
  const size_t n = std::strlen(text);
  const char* const out_path = std::getenv("EN_GOW3_FIND_OUT");
  std::FILE* out = out_path && *out_path ? std::fopen(out_path, "a") : nullptr;
  if (!out) {
    out = stderr;
  }
  const u32 lo = 0x82000000, hi = 0x83800000;
  for (u32 a = lo; a + 2 * n < hi; ++a) {
    bool ascii = true, be = true, le = true;
    for (size_t k = 0; k < n && (ascii || be || le); ++k) {
      const uint8_t c = static_cast<uint8_t>(text[k]);
      ascii = ascii && base[a + k] == c;
      be = be && base[a + 2 * k] == 0 && base[a + 2 * k + 1] == c;
      le = le && base[a + 2 * k] == c && base[a + 2 * k + 1] == 0;
    }
    if (ascii || be || le) {
      std::fprintf(out, "gow3 found \"%s\" at %08X (%s)\n", text, a,
                   be ? "UTF-16BE" : le ? "UTF-16LE" : "ASCII");
    }
  }
  std::fprintf(out, "gow3 string search done\n");
  if (out != stderr) {
    std::fclose(out);
  }
}
// Motion blur (owner, 2026-12-02): off in play, the game's own setting in cutscenes. UE3's
// FSystemSettings object is filled by sub_82420D70 from a table of [SystemSettings] key names
// and field addresses; "MotionBlur" (UTF-16 at 8210A204) maps to object + 52, a 32-bit UBOOL
// the renderer reads live. sub_82424988 calls it with its own object + 4, the settings object
// in use. The field is held at 0 while no cinematic plays (rex::perf::Cinematic, SDK 0079) and
// given back the game's value while one does, checked at every GPU wait. Method from the
// Gears 2 session.
// Owner, 2026-12-04: off everywhere, cutscenes included (the play/cutscene switching kept
// causing faults). EN_GOW3_MOTION_BLUR = off (default) | cutscenes (off in play, the game's own
// in cutscenes: the launcher's optional "Cinematic motion blur"; play-off is the old name) |
// game (untouched).
namespace {
std::atomic<u32> g_settings{0};
u32 g_blur_game_value = 0;  // the game's own MotionBlur value, once it has written one
int g_blur_written = -1;    // what this hook last wrote

int BlurMode() {
  static const int mode = [] {
    const char* v = std::getenv("EN_GOW3_MOTION_BLUR");
    if (v && std::strcmp(v, "game") == 0) return 0;
    if (v && (std::strcmp(v, "cutscenes") == 0 || std::strcmp(v, "play-off") == 0)) return 1;
    return 2;  // off everywhere
  }();
  return mode;
}

void BlurLog(const char* what, u32 value) {
  static const char* const path = std::getenv("EN_GOW3_CINEMATIC_LOG");
  if (!path || !*path) {
    return;
  }
  if (std::FILE* file = std::fopen(path, "a")) {
    std::fprintf(file, "gow3 motion blur %s %u\n", what, value);
    std::fclose(file);
  }
}

void BlurTick(uint8_t* base) {
  const u32 settings = g_settings.load(std::memory_order_relaxed);
  if (!settings || BlurMode() == 0) {
    return;
  }
  const u32 field = settings + 52;
  const u32 now = GuestU32(base, field);
  if (static_cast<int>(now) != g_blur_written) {
    // Written by the game since our last write (start-up, or a settings change): its value.
    g_blur_game_value = now;
    BlurLog("game value", now);
  }
#ifdef REX_PERF_CINEMATIC
  const bool cinematic = rex::perf::Cinematic();
#else
  const bool cinematic = false;
#endif
  const u32 want = (BlurMode() == 2 || !cinematic) ? 0 : g_blur_game_value;
  if (now != want) {
    const u32 be = ((want & 0xFF) << 24) | ((want & 0xFF00) << 8) | ((want >> 8) & 0xFF00) | (want >> 24);
    std::memcpy(base + field, &be, 4);
    BlurLog(cinematic ? "-> cutscene" : "-> play", want);
  }
  g_blur_written = static_cast<int>(want);
}
}  // namespace

REX_EXTERN(__imp__sub_82424988);

REX_HOOK_RAW(sub_82424988) {
  g_settings.store(ctx.r3.u32 + 4, std::memory_order_relaxed);
  BlurLog("settings object at", ctx.r3.u32 + 4);
  __imp__sub_82424988(ctx, base);
}
REX_HOOK_RAW(sub_82B09158) {
  FindStringOnce(base);
  BlurTick(base);
  const bool outer = !t_in_gpu_wait;
  if (outer) {
    t_in_gpu_wait = true;
    t_gpu_wait_start = std::chrono::steady_clock::now();
  }
  __imp__sub_82B09158(ctx, base);
  if (outer) {
    t_in_gpu_wait = false;
  }
}

// One step of that wait.
REX_HOOK_RAW(sub_82B0D078) {
  if (t_in_gpu_wait && WaitHooksEnabled()) {
    PaceWait(std::chrono::steady_clock::now() - t_gpu_wait_start);
  }
  __imp__sub_82B0D078(ctx, base);
}

// One poll of a GPU query result (called in a loop by the render thread, sub_82972948).
REX_HOOK_RAW(sub_82B0DEA8) {
  if (WaitHooksEnabled()) {
    thread_local PollRun run;
    run.Step();
  }
  {
    // With real occlusion queries the game waits here for last frame's results. Past one
    // millisecond of polling it is losing frame time: tell the graphics side, which answers
    // from the newest results it has (SDK patch 0029). Polls less than two milliseconds apart
    // count as one wait.
    //
    // What this amounts to (measured 2026-11-29, PC, Act I chapter 1): the game polls its
    // queries one after another, so the polls run together into one wait and practically every
    // result is answered early. Timing each query on its own instead (the caller, sub_82972948,
    // polls once with return address 0x82972964 and then from its wait loop with 0x82972988)
    // changed nothing at limits of 1 and 4 ms, and at 12 ms a quarter to a half of the results
    // were still late: the real results arrive most of a frame after the game asks. Using them
    // again needs the graphics side to deliver sooner, not a longer wait here.
    thread_local std::chrono::steady_clock::time_point wait_start{};
    thread_local std::chrono::steady_clock::time_point last_poll{};
    const auto now = std::chrono::steady_clock::now();
    if (now - last_poll > std::chrono::milliseconds(2)) {
      wait_start = now;
    }
    last_poll = now;
    // EN_GOW3_QUERY_WAIT_US changes the limit for tests (0: every poll is overdue, which shows
    // on a fast PC what a slow GPU does to the picture).
    static const std::chrono::microseconds limit = [] {
      const char* value = std::getenv("EN_GOW3_QUERY_WAIT_US");
      return std::chrono::microseconds(value ? std::atol(value) : 1000);
    }();
    if (OcclusionMode() == kOcclusionByRecord && now - wait_start >= limit) {
      rex::perf::QueryResultsOverdue().store(true, std::memory_order_relaxed);
    }
  }
  __imp__sub_82B0DEA8(ctx, base);
}

// The game's "wait for an occlusion result" (D3D GetData in a loop, the time added to a stat).
// Three callers, each reading the pending query of one object from the slot that object keeps
// it in: 0x827D38D8 and 0x82645DA4 from a per-primitive history entry (the slot at +4 of the
// entry in r28 or r29), 0x827C4AEC from a slot whose address is in r11.
//
// Lights shining through bodies (owner, 2026-11-29: headlights, elevator lights, floor glare)
// came from answering a query the game could not wait for with the last result of the same
// record (patch 0032, made "never hidden" by 0033): the game reuses its query objects for other
// objects from frame to frame, so that result was usually another object's. Here the read is
// answered with this object's own last real result instead, by the object's slot, and the
// query being read is registered so that its result, when the GPU produces it, becomes the
// object's next one (rex::perf::OcclusionQuery*). Each use of a query object is matched to the
// command processor's end of it by the use's fence stamp (the game reuses a query object before
// the GPU has reached its previous use). The game never waits; an object seen for the first time
// counts as visible. Verified 2026-11-30 on the PC, Act III chapter 1 opening: 95 pictures within
// 2.2 (mean |difference|) of the waiting reference, no glare. The PC does not show the Thor's
// symptom (its results come in time), so the Thor is the real check. EN_GOW3_OCCLUSION=record gives the old behaviour, =wait lets the
// game wait for every real result (correct and slow, the reference for comparisons).
//
// EN_GOW3_OCCLUSION_CUTSCENES=wait (off by default, NOT YET MEASURED): while a cinematic plays the
// game waits for every real result, as Gears 2 does (its cut faults were per-object answers from
// the camera before the cut). The owner saw "very fast pop in" in Gears 3's cutscenes with no
// shader left out (2026-12-02), which a per-object answer that is a few frames old would give.
REX_HOOK_RAW(sub_82972948) {
  static const bool wait_in_cutscenes = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_CUTSCENES");
    return v && v[0] == 'w';
  }();
#ifdef REX_PERF_CINEMATIC
  const bool cutscene_wait = wait_in_cutscenes && rex::perf::Cinematic();
#else
  const bool cutscene_wait = false;
#endif
  if (OcclusionMode() != kOcclusionByObject || cutscene_wait) {
    __imp__sub_82972948(ctx, base);
    return;
  }
  if (std::getenv("EN_GOW3_OCCLUSION_TRACE")) {
    // Debugging aid: the first calls, to see which callers reach this and with what.
    static std::atomic<int> traced{0};
    if (traced.fetch_add(1) < 40) {
      if (std::FILE* f = std::fopen("en_occlusion_trace.txt", "a")) {
        std::fprintf(f, "lr %08X r3 %08X r4 %08X r11 %08X r28 %08X r29 %08X type %u count %u\n",
                     static_cast<u32>(ctx.lr), ctx.r3.u32, ctx.r4.u32, ctx.r11.u32, ctx.r28.u32,
                     ctx.r29.u32, ctx.r3.u32 ? GuestU32(base, GuestU32(base, ctx.r3.u32 + 4) + 4) : 0,
                     ctx.r3.u32 ? GuestU32(base, GuestU32(base, ctx.r3.u32 + 4) + 148) : 0);
        std::fclose(f);
      }
    }
  }
  u32 slot;
  switch (static_cast<u32>(ctx.lr)) {
    case 0x827D38D8:
      slot = ctx.r28.u32 + 4;
      break;
    case 0x82645DA4:
      slot = ctx.r29.u32 + 4;
      break;
    case 0x827C4AEC:
      slot = ctx.r11.u32;
      break;
    default:
      __imp__sub_82972948(ctx, base);
      return;
  }
  // r3 is the engine's query wrapper; the D3D query object is at +4 (sub_82972948 polls
  // "lwz r3,4(r3)").
  const u32 query = ctx.r3.u32 ? GuestU32(base, ctx.r3.u32 + 4) : 0;
  if (!query) {
    __imp__sub_82972948(ctx, base);
    return;
  }
  const u32 out = ctx.r4.u32;
  // The D3D query object: +0 device, +4 type (9 occlusion), +24 the fence stamp of its end,
  // +28 the physical addresses of its sample count records (one per tile), +148 their number.
  const u32 count = GuestU32(base, query + 148);
  if (GuestU32(base, query + 4) != 9 || !count || count > 8) {
    __imp__sub_82972948(ctx, base);
    return;
  }
  // EN_GOW3_OCCLUSION_PRIMS=visible: the two callers that read a primitive's history entry are
  // answered "visible" always; only the third (the lights' coronas, whose brightness is the
  // sample count) keeps real results by object. Nothing can then pop in for a late occlusion
  // answer; the price is drawing what is covered (2026-11-29, Thor: fake queries, which answer
  // everything visible, ran within 0.5 fps of real ones in chapters 5, 14 and 20).
  //
  // EN_GOW3_OCCLUSION_PRIMS=auto: "visible" as long as the frame rate holds. Thor, 2026-12-03,
  // roaming: answering by object gave 4,771 answers "hidden" for objects that were really
  // visible in 200 s (the owner's "pop in like wildfire"), always-visible gave 2; it cost nothing
  // in chapters 2 and 26, 0.3 to 0.5 fps in 5 and 14 and 1.6 fps in chapter 20. So objects are
  // only hidden while the mean frame time says the frame rate is suffering, and then only by a
  // result that is fresh and for an object that has not been visible for a while (the two rules
  // below); every so often always-visible is tried again. Never during a cinematic.
  enum { kPrimsByObject = 0, kPrimsVisible = 1, kPrimsAuto = 2 };
  static const int prims_mode = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_PRIMS");
    return !v ? kPrimsByObject : v[0] == 'v' ? kPrimsVisible : v[0] == 'a' ? kPrimsAuto : kPrimsByObject;
  }();
  bool auto_hiding = false;
  if (prims_mode == kPrimsAuto) {
    // One render thread reads the queries, so plain statics do.
    using Clock = std::chrono::steady_clock;
    static bool hiding = false;
    static Clock::time_point changed = Clock::now(), checked{}, retry_at{};
    static int backoff_s = 6;
    static bool trial = false;
    static const long slow_us = [] {
      const char* v = std::getenv("EN_GOW3_OCCLUSION_AUTO_SLOW_US");
      // 27 fps. At 28.9 fps hiding was on in 22 to 31% of the frames of chapters 1 and 20 (Thor,
      // 2026-12-03), and while it is on the pop-in is back at nearly the by-object rate.
      return v ? std::atol(v) : 37000L;
    }();
    const auto now = Clock::now();
    if (now - checked > std::chrono::milliseconds(100)) {
      checked = now;
      const long frame_us = static_cast<long>(rex::perf::FrameTimeUs());
      const auto since = now - changed;
      // Slow for most of a second, so one long frame (a load) does not count.
      static int slow_checks = 0;
      slow_checks = frame_us > slow_us ? slow_checks + 1 : 0;
      if (!hiding) {
        if (slow_checks >= 15 && since > std::chrono::milliseconds(1200)) {
          hiding = true;
          changed = now;
          if (trial) {
            backoff_s = std::min(backoff_s * 2, 48);  // always-visible did not hold: try later
          }
          trial = false;
          retry_at = now + std::chrono::seconds(backoff_s);
        } else if (trial && since > std::chrono::seconds(8)) {
          trial = false;
          backoff_s = 6;
        }
      } else if (now >= retry_at) {
        hiding = false;
        changed = now;
        trial = true;
      }
      rex::perf::OcclusionNoteHiding(hiding);
    }
    auto_hiding = hiding;
#ifdef REX_PERF_CINEMATIC
    if (rex::perf::Cinematic()) {
      auto_hiding = false;
    }
#endif
  }
  // The two primitive callers store samples x (1 / pixels of the view) in the primitive's history
  // (+16), which lens flares and coronas take their brightness from. So "visible" must not be a
  // made-up count: the object keeps its own by-object result, and only a result of zero becomes
  // one sample (drawn, but as good as dark for anything that scales with the count; the same
  // rule as SDK 0033). The third caller (0x827C4AEC) only asks "hidden or not" of a table of its
  // own, about 790 entries in a busy scene (shadows, by the look of it); it keeps by-object answers.
  const bool never_hide = (prims_mode == kPrimsVisible || (prims_mode == kPrimsAuto && !auto_hiding)) &&
                          static_cast<u32>(ctx.lr) != 0x827C4AEC;
  u32 records[8];
  for (u32 i = 0; i < count; ++i) {
    // Virtual addresses; the 0xE0000000 range maps 4 KB further on in physical memory, where the
    // command processor sees the record (RB_SAMPLE_COUNT_ADDR).
    const u32 va = GuestU32(base, query + 28 + 4 * i);
    records[i] = (va & 0x1FFFFFFF) + (va >= 0xE0000000u ? 0x1000u : 0u);
  }
  // Has the graphics side reached the query's end? The same test as the D3D poll's.
  // The completed fence (device +11024 points at it) is written by the command processor as it
  // goes, so the SDK can also note it at every query end and match each use to its end by stamp.
  bool reached = true;
  const u32 stamp = GuestU32(base, query + 24);
  {
    const u32 device = GuestU32(base, query);
    const u32 fence_address = GuestU32(base, device + 11024);
    static std::atomic<u32> fence_registered{0};
    if (fence_address && fence_registered.exchange(fence_address) != fence_address) {
      rex::perf::OcclusionFenceSource(reinterpret_cast<const u32*>(base + fence_address));
    }
    if (stamp) {
      const u32 current = GuestU32(base, device + 11036);
      const u32 completed = GuestU32(base, fence_address);
      reached = (current - stamp) >= (current - completed);
    }
  }
  const u64 tag = (static_cast<u64>(static_cast<u32>(ctx.lr)) << 32) | slot;
  // Each use of a query object (one issue, one fence stamp) is registered once: the game may
  // read the same use more than once, and a second registration would take a later use's place
  // in the command processor's queue for the record.
  thread_local std::unordered_map<u32, u32> registered_stamp;
  bool own = false;
  auto seen = registered_stamp.find(query);
  if (seen == registered_stamp.end() || seen->second != stamp || !stamp) {
    if (registered_stamp.size() > 65536) {
      registered_stamp.clear();
    }
    registered_stamp[query] = stamp;
    own = rex::perf::OcclusionQueryRegister(tag, records, count, stamp, reached);
  }
  u32 samples = 0;
  int how = own ? 0 : 1;
#ifdef REX_PERF_OCCLUSION_TIMELY
  // The game reads these queries in the frame it issued them, a few milliseconds later (measured
  // 2026-12-02), so answering from the object's earlier result is one frame late: an object coming
  // out from behind something is missing for a frame, and an object whose last result is from
  // long ago (it left the view while hidden) blinks out when it comes back. The owner saw this as
  // "everything I look at has a split second of pop in"; with EN_GOW3_OCCLUSION=wait it was gone,
  // at a slightly lower frame rate. Two measures, both off unless set (NOT YET MEASURED on the Thor):
  //   EN_GOW3_OCCLUSION_WAIT_US=<n>     wait for the object's own result, at most n microseconds
  //                                     in any 25 ms (results come back in batches, so one wait
  //                                     serves the frame's reads); past it, the earlier result;
  //   EN_GOW3_OCCLUSION_MAX_AGE_MS=<n>  an earlier result produced more than n ms ago does not
  //                                     hide the object (answered visible).
  static const long wait_cap_us = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_WAIT_US");
    return v ? std::atol(v) : 0L;
  }();
  static const bool rules_default_on = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_PRIMS");
    return v && v[0] == 'a';  // auto: when it hides, it hides carefully
  }();
  static const long max_age_us = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_MAX_AGE_MS");
    // No age rule by default, also in auto's fallback state (Gears 2, 2026-12-03: the game asks
    // rarely about a primitive it believes visible, so a result is soon "too old", the object is
    // answered visible and stays drawn for seconds: 5,987 draws a frame against 2,800 with the
    // hold alone, standing at its Sinkhole start).
    return v ? std::atol(v) * 1000L : 0L;
  }();
  //   EN_GOW3_OCCLUSION_RETURN_MS=<n>   an object whose queries were not read for n ms has come
  //                                     back into view: visible until a result from after its
  //                                     return is in. Its result from before says how it left
  //                                     (sliding off the screen its box counts fewer samples, so
  //                                     usually "hidden"), and answering with that made every
  //                                     returning object blink out for a frame or two. Thor,
  //                                     2026-12-03: results come 16 to 33 ms after the read, so a
  //                                     wait cannot be afforded and this rule does the work.
  static const long return_gap_us = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_RETURN_MS");
    const long us = v ? std::atol(v) * 1000L : 0L;
    rex::perf::OcclusionReturnGap(us);
    return us;
  }();
  //   EN_GOW3_OCCLUSION_HOLD_MS=<n>     an object that had a visible result in the last n ms is
  //                                     not hidden by its earlier result while its own is late.
  static const long hold_us = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_HOLD_MS");
    // 3 s by default in auto (Gears 2, PC, Nexus: against 1 s it left 153 wrong "hidden" answers
    // instead of 956, for a quarter of what never hiding costs).
    const long us = v ? std::atol(v) * 1000L : rules_default_on ? 3000000L : 0L;
    rex::perf::OcclusionHoldVisible(us);
    return us;
  }();
  bool known;
  static const bool timely_for_cutscenes = [] {
    const char* v = std::getenv("EN_GOW3_OCCLUSION_CUTSCENES");
    return v && v[0] == 'v';
  }();
  // Only for the two primitive readers. The third (0x827C4AEC, a table of its own, shadows by the
  // look of it) keeps plain by-object answers: a rule that says "do not hide" there makes the game
  // render what the entry stands for (Gears 2, Thor, 2026-12-03: its shadow table under the same
  // rules cost 6 to 8 fps), and a shadow that comes a frame late is not what the owner saw.
  const bool primitive_reader = static_cast<u32>(ctx.lr) != 0x827C4AEC;
  if (primitive_reader &&
      (wait_cap_us > 0 || max_age_us > 0 || return_gap_us > 0 || hold_us > 0 || timely_for_cutscenes)) {
    thread_local std::chrono::steady_clock::time_point window_start{};
    thread_local long window_left_us = 0;
    const auto now = std::chrono::steady_clock::now();
    if (now - window_start > std::chrono::milliseconds(25)) {
      window_start = now;
      window_left_us = wait_cap_us;
    }
    int64_t waited_us = 0;
    known = rex::perf::OcclusionQueryLookupTimely(tag, &samples, own ? 0 : window_left_us, max_age_us,
                                                  &waited_us);
    // EN_GOW3_OCCLUSION_CUTSCENES=visible: while a cinematic plays, an object whose own result is
    // not in is not hidden at all. After a camera cut every earlier result is from the other
    // camera, and neither age nor "seen a moment ago" can tell (Gears 1 does the same).
    static const bool cutscenes_visible = [] {
      const char* v = std::getenv("EN_GOW3_OCCLUSION_CUTSCENES");
      return v && v[0] == 'v';
    }();
#ifdef REX_PERF_CINEMATIC
    if (cutscenes_visible && !own && known && samples == 0 && rex::perf::Cinematic()) {
      known = false;
    }
#endif
    // A rule said "do not hide" (too old, seen a moment ago, a cinematic): the object is drawn,
    // but with one sample when its last result was zero, not with the made-up count of an
    // unknown object, because flares and coronas take their brightness from the count.
    if (!known) {
      u32 earlier = 0;
      if (rex::perf::OcclusionQueryLookup(tag, &earlier)) {
        samples = earlier ? earlier : 1;
        known = true;
      }
    }
    window_left_us = std::max<long>(0, window_left_us - static_cast<long>(waited_us));
  } else {
    known = rex::perf::OcclusionQueryLookup(tag, &samples);
  }
  if (!known) {
#else
  if (!rex::perf::OcclusionQueryLookup(tag, &samples)) {
#endif
    samples = 1000;  // not known yet: visible, as the engine's fake results are
    how = 2;
  }
  if (never_hide && samples == 0) {
    samples = 1;
  }
  rex::perf::OcclusionTagCountRead(how);
#ifdef REX_PERF_OCCLUSION_TIMELY
  rex::perf::OcclusionNoteAnswer(tag, samples, how != 2);
  {
    // For the log: an object answered hidden for one or two reads between visible answers is a
    // blink on the screen. The game reads a use twice, so the run is counted in distinct uses.
    struct Seen {
      u32 stamp = 0;
      u8 hidden_run = 0;
      bool was_visible = false;
    };
    thread_local std::unordered_map<u64, Seen> seen_answers;
    if (seen_answers.size() > 200000) {
      seen_answers.clear();
    }
    Seen& answer = seen_answers[tag];
    if (answer.stamp != stamp || !stamp) {
      answer.stamp = stamp;
      if (samples == 0) {
        if (answer.hidden_run < 255) {
          ++answer.hidden_run;
        }
      } else {
        if (answer.was_visible && answer.hidden_run >= 1 && answer.hidden_run <= 2) {
          rex::perf::OcclusionCountBlink();
        }
        answer.hidden_run = 0;
        answer.was_visible = true;
      }
    }
  }
#endif
  if (std::getenv("EN_GOW3_OCCLUSION_TRACE")) {
    // Debugging aid: per caller totals, and objects that stay unknown read after read.
    thread_local std::unordered_map<u64, u32> unknown_run;
    thread_local u32 per_caller[3][3] = {};
    thread_local u32 total = 0;
    const u32 lr = static_cast<u32>(ctx.lr);
    const int caller = lr == 0x827D38D8 ? 0 : lr == 0x82645DA4 ? 1 : 2;
    ++per_caller[caller][how];
    u32& run = unknown_run[tag];
    run = how == 2 ? run + 1 : 0;
    if (run == 30 || (++total % 20000) == 0) {
      if (std::FILE* f = std::fopen("en_occlusion_trace.txt", "a")) {
        if (run == 30) {
          std::fprintf(f, "UNKNOWN x30 lr %08X slot %08X records %u first %08X reached %d stamp %08X\n", lr, slot,
                       count, records[0], reached ? 1 : 0, stamp);
        } else {
          std::fprintf(f, "TOTALS 0x827D38D8 own %u earlier %u unknown %u | 0x82645DA4 own %u earlier %u unknown %u"
                          " | 0x827C4AEC own %u earlier %u unknown %u | tags %zu\n",
                       per_caller[0][0], per_caller[0][1], per_caller[0][2], per_caller[1][0], per_caller[1][1],
                       per_caller[1][2], per_caller[2][0], per_caller[2][1], per_caller[2][2], unknown_run.size());
        }
        std::fclose(f);
      }
    }
  }
  if (static const char* const stats = std::getenv("EN_GOW3_OCCLUSION_STATS"); stats && *stats) {  // =<file>
    // Diagnosis: what each of the three callers reads (to tell the lights' coronas from the
    // primitives' bounding boxes): reads, hidden answers, mean and largest sample count, records.
    struct PerCaller {
      u32 reads = 0, hidden = 0, max = 0, records = 0;
      u64 sum = 0;
    };
    thread_local PerCaller per[3];
    thread_local std::unordered_map<u64, u8> tags_seen[3];
    thread_local auto last = std::chrono::steady_clock::now();
    const u32 lr = static_cast<u32>(ctx.lr);
    const int c = lr == 0x827D38D8 ? 0 : lr == 0x82645DA4 ? 1 : 2;
    ++per[c].reads;
    per[c].hidden += samples == 0;
    per[c].sum += how == 2 ? 0 : samples;
    per[c].max = std::max(per[c].max, how == 2 ? 0u : samples);
    per[c].records += count;
    tags_seen[c][tag] = 1;
    const auto now = std::chrono::steady_clock::now();
    if (now - last > std::chrono::seconds(5)) {
      last = now;
      std::FILE* const f = std::fopen(stats, "a");
      if (f) {
      std::fprintf(f, "gow3 occlusion callers 5 s:");
      static const char* const names[3] = {"827D38D8", "82645DA4", "827C4AEC"};
      for (int i = 0; i < 3; ++i) {
        std::fprintf(f, " | %s reads %u hidden %u mean %llu max %u records/read %.1f objects %zu", names[i],
                     per[i].reads, per[i].hidden,
                     static_cast<unsigned long long>(per[i].reads ? per[i].sum / per[i].reads : 0), per[i].max,
                     per[i].reads ? static_cast<double>(per[i].records) / per[i].reads : 0.0, tags_seen[i].size());
        per[i] = PerCaller{};
        tags_seen[i].clear();
      }
      std::fprintf(f, "\n");
      std::fclose(f);
      }
    }
  }
  PutGuestU32(base, out, samples);
  ctx.r3.u64 = 1;
}
extern "C" void en_gow3_set_wait_hooks(int enabled) {
  g_wait_hooks.store(enabled ? 1 : 0, std::memory_order_relaxed);
}

// ---- Early shaders (docs/SHADER_PLAN.md M4; ported 2026-12-01 from games/gowj) ---------------
// EN_GOW3_EARLY_SHADERS=1 hands the SDK each pixel shader's microcode when UE3 creates it (at level
// load, long before the first draw) and each bound vertex shader with its pixel shader when UE3
// makes a bound shader state, so their pipeline libraries (SDK 0064, 0067) are compiled before the
// first draw. Addresses and layout from Judgment's instruction-for-instruction match (ratios 0.99
// to 1.00, differing only in global addresses):
//   sub_829751C0  UE3 pixel shader constructor: r3 the shader, r4 its blob. info = blob +
//                 BE32(blob+24); (start, size) at info are the part of the microcode the GPU loads.
//                 Afterwards *(shader+8) is the D3D object and *(object+24) the physical copy.
//   sub_82B0CE28  D3D's bind of a new vertex shader copy to (declaration, strides, pixel shader):
//                 r3 the vertex shader object, r6 the pixel shader object. Afterwards the stream 0
//                 block is what the GPU loads: *(vs+32) + *(entry+872), *(entry+876) bytes, with
//                 entry = vs + *(vs+896).
// EN_GOW3_EARLY_SHADERS=log also writes one line per hand-over to stderr (to check the two rules
// against the hashes the SDK logs at draws).
REX_EXTERN(__imp__sub_829751C0);
REX_EXTERN(__imp__sub_82B0CE28);

namespace {

int EarlyShadersMode() {
  static const int mode = [] {
    const char* v = std::getenv("EN_GOW3_EARLY_SHADERS");
    if (!v) return 0;
    return std::strcmp(v, "log") == 0 ? 2 : (v[0] == '1' ? 1 : 0);
  }();
  return mode;
}

constexpr u32 kEarlyShaderBytesMax = 1u << 20;

struct EarlyPixelShader {
  u32 address, bytes;
  int param_gen_register;
};
std::mutex g_early_pixel_lock;
/** D3D pixel shader object -> its loaded microcode, for the bind hook. */
std::unordered_map<u32, EarlyPixelShader> g_early_pixel;

}  // namespace

REX_HOOK_RAW(sub_829751C0) {
  if (!EarlyShadersMode()) {
    __imp__sub_829751C0(ctx, base);
    return;
  }
  const u32 self = ctx.r3.u32, blob = ctx.r4.u32;
  u32 load_start = 0, load_bytes = 0;
  // The generated parameter's register, or -1: bit 18 of the info block's third word says the
  // shader has one, bits 8-15 of the fourth which register (Judgment: 410 of 410 pipelines).
  int param_gen_register = -1;
  if (blob) {
    const u32 info = blob + GuestU32(base, blob + 24);
    load_start = GuestU32(base, info);
    load_bytes = GuestU32(base, info + 4);
    if ((GuestU32(base, info + 8) >> 18) & 1) {
      param_gen_register = static_cast<int>((GuestU32(base, info + 12) >> 8) & 0xFF);
    }
  }
  __imp__sub_829751C0(ctx, base);
#ifdef REX_PERF_EARLY_SHADERS
  const u32 object = self ? GuestU32(base, self + 8) : 0;
  const u32 physical = object ? GuestU32(base, object + 24) : 0;
  if (!physical || !load_bytes || load_bytes >= kEarlyShaderBytesMax ||
      load_start >= kEarlyShaderBytesMax) {
    return;
  }
  {
    std::lock_guard<std::mutex> hold(g_early_pixel_lock);
    g_early_pixel[object] = {physical + load_start, load_bytes, param_gen_register};
  }
#if REX_PERF_EARLY_SHADERS >= 2
  rex::perf::EarlyPixelShaderPush(
      reinterpret_cast<const uint32_t*>(base + physical + load_start), load_bytes / 4,
      param_gen_register);
#else
  rex::perf::EarlyShaderPush(true, reinterpret_cast<const uint32_t*>(base + physical + load_start),
                             load_bytes / 4);
#endif
  if (EarlyShadersMode() == 2) {
    std::fprintf(stderr, "gow3 early PS object %08X at %08X dwords %u\n", object,
                 physical + load_start, load_bytes / 4);
  }
#else
  (void)self, (void)load_start, (void)load_bytes;
#endif
}

REX_HOOK_RAW(sub_82B0CE28) {
  const u32 vs = ctx.r3.u32, ps = ctx.r6.u32;
  __imp__sub_82B0CE28(ctx, base);
#ifdef REX_PERF_EARLY_SHADERS
  if (!EarlyShadersMode() || !vs) {
    return;
  }
  const u32 entry = vs + GuestU32(base, vs + 896);
  const u32 block = GuestU32(base, vs + 32) + GuestU32(base, entry + 872);
  const u32 block_bytes = GuestU32(base, entry + 876);
  if (!block || !block_bytes || block_bytes >= kEarlyShaderBytesMax) {
    return;
  }
  EarlyPixelShader pixel{0, 0, -1};
  if (ps) {
    std::lock_guard<std::mutex> hold(g_early_pixel_lock);
    auto it = g_early_pixel.find(ps);
    if (it != g_early_pixel.end()) {
      pixel = it->second;
    }
  }
#if REX_PERF_EARLY_SHADERS >= 2
  rex::perf::EarlyShaderPairWithParamGen(
      reinterpret_cast<const uint32_t*>(base + block), block_bytes / 4,
      pixel.address ? reinterpret_cast<const uint32_t*>(base + pixel.address) : nullptr,
      pixel.address ? pixel.bytes / 4 : 0, pixel.param_gen_register);
#else
  rex::perf::EarlyShaderPair(
      reinterpret_cast<const uint32_t*>(base + block), block_bytes / 4,
      pixel.address ? reinterpret_cast<const uint32_t*>(base + pixel.address) : nullptr,
      pixel.address ? pixel.bytes / 4 : 0);
#endif
  if (EarlyShadersMode() == 2) {
    std::fprintf(stderr, "gow3 early VS object %08X at %08X dwords %u with PS object %08X\n", vs,
                 block, block_bytes / 4, ps);
  }
#else
  (void)vs, (void)ps;
#endif
}

// Cinematics (owner, 2026-12-01: pieces of the picture must never be missing in a cutscene).
// UInterpTrackInstDirector is the director track instance of a Matinee that drives a player's
// camera: InitTrackInst (sub_82568310) when the cinematic takes the camera, TermTrackInst
// (sub_825683C8, entry 75 of the vtable) when it gives it back; Matinees without a director group (doors, lifts) never
// pass here. Found by the Judgment session (its sub_82579AB8 / sub_82579B70) and matched here:
// Init stores the saved state at instance + 64, Term reads it back. While at least one is
// active the SDK leaves no draw out (rex::perf::SetCinematic, SDK 0079).
// EN_GOW3_CINEMATIC_LOG=1 logs each change.
namespace {
std::mutex g_cinematics_lock;
std::unordered_map<u32, bool> g_cinematics;  // director track instances that hold a camera

// EN_GOW3_CINEMATIC_LOG=<file>: each change, and at Init the instance's vtable with its
// entries 0 (the destructor), 75 and 76 (Init and Term), appended to that file.
void CinematicLog(const char* what, u32 instance, const uint8_t* base) {
  static const char* const path = std::getenv("EN_GOW3_CINEMATIC_LOG");
  if (!path || !*path) {
    return;
  }
  if (std::FILE* file = std::fopen(path, "a")) {
    const u32 vtable = instance ? GuestU32(base, instance) : 0;
    std::fprintf(file, "gow3 cinematic %s: instance %08X vtable %08X [0] %08X [75] %08X [76] %08X\n",
                 what, instance, vtable, vtable ? GuestU32(base, vtable) : 0,
                 vtable ? GuestU32(base, vtable + 300) : 0, vtable ? GuestU32(base, vtable + 304) : 0);
    std::fclose(file);
  }
}

void CinematicChanged(u32 instance, bool active, const char* what, const uint8_t* base) {
#ifdef REX_PERF_CINEMATIC
  std::lock_guard<std::mutex> hold(g_cinematics_lock);
  const bool was_playing = !g_cinematics.empty();
  if (active) {
    g_cinematics[instance] = true;
  } else if (!g_cinematics.erase(instance)) {
    return;  // a destructor after its Term, or of an instance that never took a camera
  }
  const bool playing = !g_cinematics.empty();
  if (playing != was_playing) {
    rex::perf::SetCinematic(playing);
  }
  CinematicLog(what, instance, base);
#else
  (void)instance, (void)active, (void)what, (void)base;
#endif
}
}  // namespace

REX_EXTERN(__imp__sub_82568310);
REX_EXTERN(__imp__sub_825683C8);

REX_HOOK_RAW(sub_82568310) {
  CinematicChanged(ctx.r3.u32, true, "init", base);
  __imp__sub_82568310(ctx, base);
}

REX_HOOK_RAW(sub_825683C8) {
  const u32 instance = ctx.r3.u32;
  __imp__sub_825683C8(ctx, base);
  CinematicChanged(instance, false, "term", base);
}

// The instance's destructor (entry 0 of its vtable 82151018, read from a running game and
// checked in the generated code: it stores that vtable first). A map change unloads a playing
// cinematic without TermTrackInst, and the garbage collector then destroys the instance
// (found and verified by the Judgment session); a destructor after a normal Term counts nothing.
REX_EXTERN(__imp__sub_825590F8);

REX_HOOK_RAW(sub_825590F8) {
  CinematicChanged(ctx.r3.u32, false, "destroyed", base);
  __imp__sub_825590F8(ctx, base);
}
