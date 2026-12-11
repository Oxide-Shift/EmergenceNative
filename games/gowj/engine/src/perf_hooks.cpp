// Gears of War: Judgment (TU4) wait-loop hooks - Emergence Native, GPL-3.0-only.
//
// Copied from games/gow3/engine/src/perf_hooks.cpp on 2026-11-29 with Judgment's addresses. The
// four functions were matched to Gears 3's by identical opcode sequences (61, 54, 216 and 36
// instructions; the step has the same 8 db16cyc) after a PC profile showed the render thread at
// 100% of a core in the first three. The measurements quoted below are Gears 3's on the Thor;
// nothing has been measured for Judgment on a device yet. games/gowj/codegen/ has no hooks
// reference file: the paths in the comments below are Gears 3's.
//
// The Xbox 360 Direct3D library that is linked into the game waits for the GPU by polling in a
// loop whose only delay is a run of `db16cyc` instructions. Those are no-ops in recompiled code,
// so the game's render thread spins on a full CPU core for as long as the GPU thread is busy
// (measured on the Thor: 35% of all CPU samples of the process in sub_82BDCC40 / sub_82BE36C0 /
// sub_82BE44F0).
//
// The generated functions are weak aliases of their __imp__ bodies, so a strong definition here
// replaces them without regenerating code. Each hook runs the original step unchanged and only
// adds a wait in front of it when the step is being called in a tight loop.
//
// The sites are the ones COGBox found (hooks "GowjGpuWaitStep" at 0x82BE36D4 inside sub_82BE36C0
// and "GowjQueryPollYield" in the loop that calls sub_82BE44F0; see
// games/gowj/codegen/gowj_tu6_hooks_reference.toml, MIT, LICENSES/COGBox-MIT.txt). The code is
// this project's own: COGBox waits on an event of its patched runtime, which does not exist here.
//
// Valid ONLY for the TU4 image (0.0.4.3). Off switch for comparison: the host option
// --en.wait_hooks=0 (title_main.cpp), or the environment variable EN_GOWJ_WAIT_HOOKS=0.

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>
#include <unordered_map>
#include <unordered_set>

#include "../../../common/ue3_reader.h"

#include <rex/perf/frame_events.h>
#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_82BDCC40);
REX_EXTERN(__imp__sub_82BE36C0);
REX_EXTERN(__imp__sub_82BE44F0);
REX_EXTERN(__imp__sub_82993380);

namespace {

using Clock = std::chrono::steady_clock;
using std::chrono::microseconds;

std::atomic<int> g_wait_hooks{-1};

// ---- Tunables (Judgment, 2026-11-30) -------------------------------------------------------
// The Thor profile of 2026-11-29 (GPU-bound spot, GPU 100%) had the render thread at 96% of the
// prime core, 24% of the process's samples in the kernel and 15% in the clock call against 14%
// in game code: the waits below spending a whole core yielding. The defaults are Gears 3's; the
// environment variables (or the host options in title_main.cpp) change them for measurements:
//   EN_GOWJ_WAIT_SPIN_US         GPU wait: polls left alone for this long        (default 300)
//   EN_GOWJ_WAIT_SLEEP_AFTER_US  GPU wait: yield until this, then sleep          (default 4000)
//   EN_GOWJ_WAIT_SLEEP_US        length of one such sleep                        (default 100)
//   EN_GOWJ_QUERY_SLEEP_AFTER_US query poll run: sleep instead of yield after this; 0 = never
//                                (default 0, Gears 3's behaviour)
long EnvMicros(const char* name, long fallback) {
  const char* value = std::getenv(name);
  return value && *value ? std::atol(value) : fallback;
}

struct Tunables {
  microseconds spin{EnvMicros("EN_GOWJ_WAIT_SPIN_US", 300)};
  microseconds sleep_after{EnvMicros("EN_GOWJ_WAIT_SLEEP_AFTER_US", 4000)};
  microseconds sleep_for{EnvMicros("EN_GOWJ_WAIT_SLEEP_US", 100)};
  microseconds query_sleep_after{EnvMicros("EN_GOWJ_QUERY_SLEEP_AFTER_US", 0)};
};

const Tunables& Tune() {
  static const Tunables tunables;
  return tunables;
}

// ---- Counters ------------------------------------------------------------------------------
// Where the waiting time goes, written to stderr (logs/stdio.txt on Android) every 10 seconds:
//   gowj waits 10.0 s: gpu <waits> waits <ms> ms (<yields> yields, <sleeps> sleeps) |
//                      query <runs> runs <polls> polls <ms> ms (<yields> yields, <sleeps> sleeps)
// The ms are wall time spent inside the waits on all threads together, so 10,000 ms in 10 s is
// one thread waiting the whole time.
struct Counters {
  std::atomic<uint64_t> gpu_waits{0}, gpu_ns{0}, gpu_yields{0}, gpu_sleeps{0};
  std::atomic<uint64_t> query_runs{0}, query_polls{0}, query_ns{0}, query_yields{0}, query_sleeps{0};
};
Counters g_counters;
std::atomic<int64_t> g_last_report{0};

void MaybeReport(Clock::time_point now) {
  const int64_t now_ms = std::chrono::duration_cast<std::chrono::milliseconds>(now.time_since_epoch()).count();
  int64_t last = g_last_report.load(std::memory_order_relaxed);
  if (last == 0) {
    g_last_report.compare_exchange_strong(last, now_ms, std::memory_order_relaxed);
    return;
  }
  if (now_ms - last < 10000 || !g_last_report.compare_exchange_strong(last, now_ms, std::memory_order_relaxed)) {
    return;
  }
  Counters& c = g_counters;
  auto take = [](std::atomic<uint64_t>& v) { return v.exchange(0, std::memory_order_relaxed); };
  const uint64_t gw = take(c.gpu_waits), gns = take(c.gpu_ns), gy = take(c.gpu_yields), gs = take(c.gpu_sleeps);
  const uint64_t qr = take(c.query_runs), qp = take(c.query_polls), qns = take(c.query_ns), qy = take(c.query_yields),
                 qs = take(c.query_sleeps);
  std::fprintf(stderr,
               "gowj waits %.1f s: gpu %llu waits %llu ms (%llu yields, %llu sleeps) | query %llu runs %llu polls %llu ms "
               "(%llu yields, %llu sleeps)\n",
               (now_ms - last) / 1000.0, (unsigned long long)gw, (unsigned long long)(gns / 1000000),
               (unsigned long long)gy, (unsigned long long)gs, (unsigned long long)qr, (unsigned long long)qp,
               (unsigned long long)(qns / 1000000), (unsigned long long)qy, (unsigned long long)qs);
}

bool WaitHooksEnabled() {
  int state = g_wait_hooks.load(std::memory_order_relaxed);
  if (state < 0) {
    const char* value = std::getenv("EN_GOWJ_WAIT_HOOKS");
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
// from the entry of the function that loops over the steps (sub_82BDCC40).
void PaceWait(Clock::duration waited) {
  const Tunables& t = Tune();
  if (waited > t.sleep_after) {
    std::this_thread::sleep_for(t.sleep_for);
    g_counters.gpu_sleeps.fetch_add(1, std::memory_order_relaxed);
  } else if (waited > t.spin) {
    std::this_thread::yield();
    g_counters.gpu_yields.fetch_add(1, std::memory_order_relaxed);
  }
}

thread_local bool t_in_gpu_wait = false;
thread_local Clock::time_point t_gpu_wait_start{};

// The query poll loop has no function of its own to time, so a run of polls is recognised by
// calls close together; anything slower starts a new run. Gears 3 uses 100 microseconds and only
// yields, because a sleep would make the next poll look like a new run. When sleeping is switched
// on (EN_GOWJ_QUERY_SLEEP_AFTER_US) the gap that still counts as the same run grows by four
// sleep lengths, so a sleeping run stays one run.
struct PollRun {
  Clock::time_point last{};
  Clock::time_point start{};

  void Step() {
    const Tunables& t = Tune();
    const auto now = Clock::now();
    const auto gap = t.query_sleep_after.count() > 0 ? microseconds(100) + 4 * t.sleep_for : microseconds(100);
    if (now - last > gap) {
      start = now;
      g_counters.query_runs.fetch_add(1, std::memory_order_relaxed);
    } else {
      g_counters.query_ns.fetch_add(std::chrono::duration_cast<std::chrono::nanoseconds>(now - last).count(),
                                    std::memory_order_relaxed);
    }
    g_counters.query_polls.fetch_add(1, std::memory_order_relaxed);
    if (t.query_sleep_after.count() > 0 && now - start > t.query_sleep_after) {
      std::this_thread::sleep_for(t.sleep_for);
      g_counters.query_sleeps.fetch_add(1, std::memory_order_relaxed);
    } else if (now - start > microseconds(300)) {
      std::this_thread::yield();
      g_counters.query_yields.fetch_add(1, std::memory_order_relaxed);
    }
    last = Clock::now();
    MaybeReport(last);
  }
};

}  // namespace

void BlurTick(uint8_t* base);  // motion blur switch, near the cinematic hooks below
void CinematicWatchdog();      // ends a cutscene whose director stopped updating
void ProgressTick(uint8_t* base);  // achievement progress for the launcher, near the end

// The D3D library's wait for the GPU: loops over sub_82BE36C0 until the GPU has caught up.
REX_HOOK_RAW(sub_82BDCC40) {
  const bool outer = !t_in_gpu_wait;
  if (outer) {
    CinematicWatchdog();
    BlurTick(base);
    ProgressTick(base);
    t_in_gpu_wait = true;
    t_gpu_wait_start = Clock::now();
  }
  __imp__sub_82BDCC40(ctx, base);
  if (outer) {
    t_in_gpu_wait = false;
    const auto end = Clock::now();
    g_counters.gpu_waits.fetch_add(1, std::memory_order_relaxed);
    g_counters.gpu_ns.fetch_add(std::chrono::duration_cast<std::chrono::nanoseconds>(end - t_gpu_wait_start).count(),
                                std::memory_order_relaxed);
    MaybeReport(end);
  }
}

// One step of that wait.
REX_HOOK_RAW(sub_82BE36C0) {
  if (t_in_gpu_wait && WaitHooksEnabled()) {
    PaceWait(Clock::now() - t_gpu_wait_start);
  }
  __imp__sub_82BE36C0(ctx, base);
}

// One poll of a GPU query result (called in a loop by the render thread, sub_82993380).
REX_HOOK_RAW(sub_82BE44F0) {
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
    // result is answered early. Timing each query on its own instead (the caller, sub_82993380,
    // polls once with return address 0x8299339C and then from its wait loop with 0x829933C0)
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
    // EN_GOWJ_QUERY_WAIT_US changes the limit for tests (0: every poll is overdue, which shows
    // on a fast PC what a slow GPU does to the picture).
    static const std::chrono::microseconds limit = [] {
      const char* value = std::getenv("EN_GOWJ_QUERY_WAIT_US");
      return std::chrono::microseconds(value ? std::atol(value) : 1000);
    }();
    if (now - wait_start >= limit) {
      rex::perf::QueryResultsOverdue().store(true, std::memory_order_relaxed);
    }
  }
  __imp__sub_82BE44F0(ctx, base);
}
// ---- Lights through bodies: occlusion results answered per object ---------------------------
// Ported 2026-11-30 from games/gow3/engine/src/perf_hooks.cpp (REX_HOOK_RAW(sub_82972948), the
// Gears 3 session; needs SDK patch 0036). Judgment's wait-for-result function sub_82993380 and its
// three callers match Gears 3's instruction for instruction, and the D3D poll reads the same
// device and query offsets (+11024, +11036, +24, +28, +148), so only the addresses differ:
//   Gears 3 0x827D38D8 (slot r28+4) = Judgment 0x827EDC48, in sub_827EDAA0
//   Gears 3 0x82645DA4 (slot r29+4) = Judgment 0x82687D84, in sub_82687CB0
//   Gears 3 0x827C4AEC (slot r11)   = Judgment 0x827DDE84, in sub_827DDE00
// What it does: a query the game cannot wait for used to be answered with the last result of the
// same record, which the game reuses for other objects, so lights behind bodies glowed. Here each
// read is answered with this object's own last real result (keyed by the caller and the object's
// slot), and the query being read is registered so its result becomes the object's next one. The
// game never waits; an object seen for the first time counts as visible.
// ON by default since its Thor run (2026-11-30, first checkpoint: 22.4 -> 29.2 fps, draws 3,959 ->
// 1,616, picture right, 0 guessed, 0 lost). EN_GOWJ_OCCLUSION=record (host option
// --en.occlusion=record) is the old behaviour, =wait lets the game wait for every result.
namespace {

enum OcclusionModeKind { kOcclusionByObject = 0, kOcclusionByRecord = 1, kOcclusionWait = 2 };
std::atomic<int> g_occlusion_mode{-1};

int ModeFromText(const char* value) {
  return !value || !value[0] ? kOcclusionByObject : value[0] == 'r' ? kOcclusionByRecord
                                                  : value[0] == 'w' ? kOcclusionWait
                                                                    : kOcclusionByObject;
}

// Diagnosis only (on/off picture comparisons, tools/gowj-diag/pc_lights_sweep.py): when
// EN_GOWJ_OCCLUSION_FILE names a file, its first word (object|record|wait) is re-read about every
// 250 ms, so the answers can be switched in a running game between two pictures of the same view.
const char* g_mode_file = nullptr;
std::atomic<int64_t> g_mode_file_next{0};

int OcclusionMode() {
  int mode = g_occlusion_mode.load(std::memory_order_relaxed);
  if (mode < 0) {
    // Default: per-object answers; "record" is the old behaviour, "wait" waits for every result.
    mode = ModeFromText(std::getenv("EN_GOWJ_OCCLUSION"));
    g_mode_file = std::getenv("EN_GOWJ_OCCLUSION_FILE");
    g_occlusion_mode.store(mode, std::memory_order_relaxed);
  }
  if (g_mode_file) {
    const int64_t now = std::chrono::duration_cast<std::chrono::milliseconds>(
                            std::chrono::steady_clock::now().time_since_epoch()).count();
    int64_t due = g_mode_file_next.load(std::memory_order_relaxed);
    if (now >= due && g_mode_file_next.compare_exchange_strong(due, now + 250)) {
      if (FILE* f = std::fopen(g_mode_file, "rb")) {
        char text[16] = {};
        std::fread(text, 1, sizeof(text) - 1, f);
        std::fclose(f);
        const int next = ModeFromText(text);
        if (next != mode) {
          std::fprintf(stderr, "gowj occlusion mode %s\n",
                       next == kOcclusionByObject ? "object" : next == kOcclusionByRecord ? "record" : "wait");
          g_occlusion_mode.store(next, std::memory_order_relaxed);
          mode = next;
        }
      }
    }
  }
  return mode;
}

uint32_t GuestU32(const uint8_t* base, uint32_t address) {
  uint32_t value;
  std::memcpy(&value, base + address, sizeof(value));
  return __builtin_bswap32(value);
}

void PutGuestU32(uint8_t* base, uint32_t address, uint32_t value) {
  value = __builtin_bswap32(value);
  std::memcpy(base + address, &value, sizeof(value));
}

}  // namespace

REX_HOOK_RAW(sub_82993380) {
  if (OcclusionMode() != kOcclusionByObject) {
    __imp__sub_82993380(ctx, base);
    return;
  }
  uint32_t slot;
  switch (static_cast<uint32_t>(ctx.lr)) {
    case 0x827EDC48:
      slot = ctx.r28.u32 + 4;
      break;
    case 0x82687D84:
      slot = ctx.r29.u32 + 4;
      break;
    case 0x827DDE84:
      slot = ctx.r11.u32;
      break;
    default:
      __imp__sub_82993380(ctx, base);
      return;
  }
  // r3 is the engine's query wrapper; the D3D query object is at +4.
  const uint32_t query = ctx.r3.u32 ? GuestU32(base, ctx.r3.u32 + 4) : 0;
  if (!query) {
    __imp__sub_82993380(ctx, base);
    return;
  }
  const uint32_t out = ctx.r4.u32;
  // The D3D query object: +0 device, +4 type (9 occlusion), +24 the fence stamp of its end,
  // +28 the addresses of its sample count records (one per tile), +148 their number.
  const uint32_t count = GuestU32(base, query + 148);
  if (GuestU32(base, query + 4) != 9 || !count || count > 8) {
    __imp__sub_82993380(ctx, base);
    return;
  }
  uint32_t records[8];
  for (uint32_t i = 0; i < count; ++i) {
    // The 0xE0000000 range maps 4 KB further on in physical memory, where the command
    // processor sees the record.
    const uint32_t va = GuestU32(base, query + 28 + 4 * i);
    records[i] = (va & 0x1FFFFFFF) + (va >= 0xE0000000u ? 0x1000u : 0u);
  }
  bool reached = true;
  const uint32_t stamp = GuestU32(base, query + 24);
  {
    const uint32_t device = GuestU32(base, query);
    const uint32_t fence_address = GuestU32(base, device + 11024);
    static std::atomic<uint32_t> fence_registered{0};
    if (fence_address && fence_registered.exchange(fence_address) != fence_address) {
      rex::perf::OcclusionFenceSource(reinterpret_cast<const uint32_t*>(base + fence_address));
    }
    if (stamp) {
      const uint32_t current = GuestU32(base, device + 11036);
      const uint32_t completed = GuestU32(base, fence_address);
      reached = (current - stamp) >= (current - completed);
    }
  }
  const uint64_t tag = (static_cast<uint64_t>(static_cast<uint32_t>(ctx.lr)) << 32) | slot;
  // Each use of a query object (one issue, one fence stamp) is registered once.
  thread_local std::unordered_map<uint32_t, uint32_t> registered_stamp;
  bool own = false;
  auto seen = registered_stamp.find(query);
  if (seen == registered_stamp.end() || seen->second != stamp || !stamp) {
    if (registered_stamp.size() > 65536) {
      registered_stamp.clear();
    }
    registered_stamp[query] = stamp;
    own = rex::perf::OcclusionQueryRegister(tag, records, count, stamp, reached);
  }
  // Never hidden by a late answer (ported from Gears 3, 2026-12-03, set 202612031815). The GPU's
  // result arrives a frame after the game reads it (Thor: 16 to 33 ms), so by-object answers told
  // visible objects "hidden" about 24 times a second while roaming: the owner's "pop in like
  // wildfire". EN_GOWJ_OCCLUSION_PRIMS = auto (default) | visible | object (the old behaviour):
  //   - the two primitive callers (0x827EDC48, 0x82687D84) are not hidden while the frame rate
  //     holds: the object keeps its own by-object count, and only zero becomes one sample (drawn,
  //     but as good as dark for flares and coronas, which scale with the count);
  //   - when the mean frame time stays above 37 ms (27 fps) for 1.5 s, objects are hidden again,
  //     carefully (a result older than 120 ms, or an object visible within the last second, does
  //     not hide); always-visible is tried again after 6 s, doubling up to 48 s;
  //   - never hidden during a cinematic;
  //   - the third caller (0x827DDE84, a table of its own) keeps by-object answers.
  enum { kPrimsByObject = 0, kPrimsVisible = 1, kPrimsAuto = 2 };
  static const int prims_mode = [] {
    const char* v = std::getenv("EN_GOWJ_OCCLUSION_PRIMS");
    return !v ? kPrimsAuto : v[0] == 'o' ? kPrimsByObject : v[0] == 'v' ? kPrimsVisible : kPrimsAuto;
  }();
  bool auto_hiding = false;
#ifdef REX_PERF_OCCLUSION_TIMELY
  if (prims_mode == kPrimsAuto) {
    // One render thread reads the queries, so plain statics do.
    static bool hiding = false, trial = false;
    static Clock::time_point changed = Clock::now(), checked{}, retry_at{};
    static int backoff_s = 6, slow_checks = 0;
    static const long slow_us = EnvMicros("EN_GOWJ_OCCLUSION_AUTO_SLOW_US", 37000);
    const auto now = Clock::now();
    if (now - checked > std::chrono::milliseconds(100)) {
      checked = now;
      const auto since = now - changed;
      slow_checks = static_cast<long>(rex::perf::FrameTimeUs()) > slow_us ? slow_checks + 1 : 0;
      if (!hiding) {
        if (slow_checks >= 15 && since > std::chrono::milliseconds(1200)) {
          hiding = true;
          changed = now;
          if (trial) {
            backoff_s = backoff_s * 2 > 48 ? 48 : backoff_s * 2;  // always-visible did not hold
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
#endif
  const bool primitive_caller = static_cast<uint32_t>(ctx.lr) != 0x827DDE84;
  // The table reader (0x827DDE84, shadows) on its own (2026-12-05, Thor roams: every wrong "hidden"
  // answer in Mansion 5 and Rooftops 7 came from it; ~75% from a result under 40 ms old, ~20% older
  // than 1 s). EN_GOWJ_OCCLUSION_TABLE = visible (default since 2026-12-06: never hidden, every shadow the
  // game asks about is drawn) | age (a result older than EN_GOWJ_OCCLUSION_TABLE_AGE_US, default 150 ms,
  // does not hide; the SDK's visible hold applies too) | object (the old plain by-object answers).
  // Thor 12-06 (set 1806, which was slowed by Gears 3's 0159), visible vs object on 12-05: Mansion 5 29.1 fps
  // (was 30), wrong "hidden" 15/min (was 182); Rooftops 7 28.4 (30), 36/min (127); the rest are the
  // primitive readers during careful hiding. Framescan of both recordings: only game effects.
  enum { kTableByObject = 0, kTableAge = 1, kTableVisible = 2 };
  static const int table_mode = [] {
    const char* v = std::getenv("EN_GOWJ_OCCLUSION_TABLE");
    return !v || !v[0] ? kTableVisible : v[0] == 'a' ? kTableAge : v[0] == 'o' ? kTableByObject : kTableVisible;
  }();
  const bool never_hide =
      primitive_caller ? (prims_mode == kPrimsVisible || (prims_mode == kPrimsAuto && !auto_hiding))
                       : table_mode == kTableVisible;
  uint32_t samples = 0;
  int how = own ? 0 : 1;
  bool known;
#ifdef REX_PERF_OCCLUSION_TIMELY
  if (prims_mode == kPrimsAuto && primitive_caller) {
    // The careful rules for when auto does hide, on the primitive readers only. The table reader
    // (0x827DDE84, shadows) keeps plain by-object answers: its queries are nearly always "hidden" and
    // rarely re-asked, so under the age rule they aged into "visible" and thousands of hidden shadows
    // were drawn (found by Gears 2: Sinkhole 23-25 -> 16-17 fps).
    static const long max_age_us = EnvMicros("EN_GOWJ_OCCLUSION_MAX_AGE_US", 120000);
    static const long hold_us = [] {
      // 3 s (was 1 s): Gears 2 measured 95% fewer wrong "hidden" answers in the careful state.
      const long us = EnvMicros("EN_GOWJ_OCCLUSION_HOLD_US", 3000000);
      rex::perf::OcclusionHoldVisible(us);
      return us;
    }();
    (void)hold_us;
    int64_t waited_us = 0;
    known = rex::perf::OcclusionQueryLookupTimely(tag, &samples, 0, max_age_us, &waited_us);
    if (!known) {
      // A rule said "do not hide": drawn, with one sample when its last result was zero.
      uint32_t earlier = 0;
      if (rex::perf::OcclusionQueryLookup(tag, &earlier)) {
        samples = earlier ? earlier : 1;
        known = true;
      }
    }
  } else if (!primitive_caller && table_mode == kTableAge) {
    static const long table_age_us = EnvMicros("EN_GOWJ_OCCLUSION_TABLE_AGE_US", 150000);
    int64_t waited_us = 0;
    known = rex::perf::OcclusionQueryLookupTimely(tag, &samples, 0, table_age_us, &waited_us);
    if (!known) {
      uint32_t earlier = 0;
      if (rex::perf::OcclusionQueryLookup(tag, &earlier)) {
        samples = earlier ? earlier : 1;
        known = true;
      }
    }
  } else {
    known = rex::perf::OcclusionQueryLookup(tag, &samples);
  }
#else
  known = rex::perf::OcclusionQueryLookup(tag, &samples);
#endif
  if (!known) {
    // Not known yet: visible. For the primitive readers one sample, never a made-up large count:
    // flares and coronas take their brightness from the count (Gears 3's rule, SHADER_PLAN.md), and
    // 1000 lit them at full strength behind walls (owner, 2026-12-07, mission 1 on the Thor: "the light
    // you can see thru the wall"; that run had 130-500 such reads per 5 s). One sample still draws the
    // object. EN_GOWJ_OCCLUSION_UNKNOWN=<n> sets the count (1000 = the old answer).
    static const uint32_t unknown_samples = [] {
      const char* v = std::getenv("EN_GOWJ_OCCLUSION_UNKNOWN");
      const long n = v && v[0] ? std::strtol(v, nullptr, 10) : 1;
      return static_cast<uint32_t>(n > 0 ? n : 1);
    }();
    samples = primitive_caller ? unknown_samples : 1000;
    how = 2;
  }
  if (never_hide && samples == 0) {
    samples = 1;
  }
  rex::perf::OcclusionTagCountRead(how);
#ifdef REX_PERF_OCCLUSION_TIMELY
  rex::perf::OcclusionNoteAnswer(tag, samples, how != 2);
#endif
  PutGuestU32(base, out, samples);
  ctx.r3.u64 = 1;
}
// ---- Shader creation log (diagnosis, 2026-12-01, for docs/SHADER_PLAN.md M4) ---------------
// UE3's shader constructors (vertex sub_82995B10, pixel sub_82995CF8; matched instruction for
// instruction to Gears 3 TU6's 82974FD8 / 829751C0) take the shader's blob in r4: +4 header size,
// +8 microcode size, microcode at blob + header size. They copy the microcode into physical memory
// and hand that copy to D3D's header setup (vertex sub_82BE3158, object +32; pixel sub_82BE2F60,
// object +24), the address the GPU's IM_LOAD later names. With EN_GOWJ_SHADER_LOG=1 each creation
// is written to stderr (logs/stdio.txt) with local time, the microcode's size and physical copy,
// and XXH3-64 of the microcode as the SDK computes it at draw (GetUcodeDataHash: the raw guest
// bytes), plus the hash of the physical copy after D3D's setup to show whether it is patched.

#define XXH_INLINE_ALL
#include "../../../../sdk/upstream/thirdparty/xxHash/xxhash.h"

#include <ctime>
#include <mutex>
#include <vector>

REX_EXTERN(__imp__sub_82995B10);
REX_EXTERN(__imp__sub_82995CF8);

namespace {

// D3D shader object -> its physical microcode, sizes and creation hash (for the bind check below).
struct ShaderObject {
  uint32_t copy, size, load_start, load_size;
  uint64_t hash;
  std::vector<uint8_t> pristine;  // the physical copy right after creation (vertex shaders only)
  int param_gen = -1;             // pixel shaders: generated-parameter register, or -1 for none
};

// From the compiled shader's program-info block (docs/GOWJ_NOTES.md): word 2 bit 18 enables the
// generated parameter, word 3 bits 8-15 name its register. 410 of 410 stored pipelines matched.
// EN_GOWJ_EARLY_PARAM_GEN=0 passes -1 (none) as the SDK's older calls did, for A/B comparisons.
int ParamGenRegister(const uint8_t* base, uint32_t info) {
  static const bool off = [] {
    const char* v = std::getenv("EN_GOWJ_EARLY_PARAM_GEN");
    return v && v[0] == '0';
  }();
  if (off) return -1;
  const bool enable = (GuestU32(base, info + 8) >> 18) & 1;
  return enable ? static_cast<int>((GuestU32(base, info + 12) >> 8) & 0xFF) : -1;
}
std::mutex g_shader_objects_lock;
std::unordered_map<uint32_t, ShaderObject> g_shader_objects;

bool ShaderLogEnabled() {
  static const bool enabled = [] {
    const char* v = std::getenv("EN_GOWJ_SHADER_LOG");
    return v && v[0] == '1';
  }();
  return enabled;
}

// ---- Early shaders (docs/SHADER_PLAN.md M4) --------------------------------------------------
// EN_GOWJ_EARLY_SHADERS=1 hands the SDK each pixel shader's loaded microcode when UE3 creates it,
// and each bound vertex shader (with its pixel shader) when UE3 creates a bound shader state, so
// their pipeline libraries compile before the first draw. Needs the SDK's rex::perf::EarlyShaderPush
// / EarlyShaderPair (frame_events.h, defining REX_PERF_EARLY_SHADERS); without them, nothing is sent.
bool EarlyShadersEnabled() {
  static const bool enabled = [] {
    const char* v = std::getenv("EN_GOWJ_EARLY_SHADERS");
    return v && v[0] == '1';
  }();
  return enabled;
}

void EarlyPush(bool pixel, const uint8_t* base, uint32_t address, uint32_t bytes, int param_gen = -1) {
#ifdef REX_PERF_EARLY_SHADERS
  if (address && bytes && bytes < (1u << 20)) {
    const uint32_t* dwords = reinterpret_cast<const uint32_t*>(base + address);
#if REX_PERF_EARLY_SHADERS >= 2
    if (pixel) {
      rex::perf::EarlyPixelShaderPush(dwords, bytes / 4, param_gen);
      return;
    }
#endif
    rex::perf::EarlyShaderPush(pixel, dwords, bytes / 4);
  }
#endif
  (void)pixel, (void)base, (void)address, (void)bytes, (void)param_gen;
}

void EarlyPair(const uint8_t* base, uint32_t vs_address, uint32_t vs_bytes, uint32_t ps_address,
               uint32_t ps_bytes, int ps_param_gen = -1) {
#ifdef REX_PERF_EARLY_SHADERS
  if (vs_address && vs_bytes && vs_bytes < (1u << 20) && ps_bytes < (1u << 20)) {
    const uint32_t* vs = reinterpret_cast<const uint32_t*>(base + vs_address);
    const uint32_t* ps = ps_address ? reinterpret_cast<const uint32_t*>(base + ps_address) : nullptr;
#if REX_PERF_EARLY_SHADERS >= 2
    rex::perf::EarlyShaderPairWithParamGen(vs, vs_bytes / 4, ps, ps ? ps_bytes / 4 : 0, ps ? ps_param_gen : -1);
#else
    rex::perf::EarlyShaderPair(vs, vs_bytes / 4, ps, ps ? ps_bytes / 4 : 0);
#endif
  }
#endif
  (void)base, (void)vs_address, (void)vs_bytes, (void)ps_address, (void)ps_bytes, (void)ps_param_gen;
}

void ShaderCreated(const char* kind, PPCContext& ctx, uint8_t* base, uint32_t ucode_field,
                   void (*original)(PPCContext&, uint8_t*)) {
  if (EarlyShadersEnabled() && !ShaderLogEnabled()) {
    // The loaded part: info = blob + BE32(blob+24); (start, size) at info (docs/GOWJ_NOTES.md).
    const uint32_t self = ctx.r3.u32, blob = ctx.r4.u32;
    const uint32_t info = blob + GuestU32(base, blob + 24);
    const uint32_t load_start = GuestU32(base, info), load_size = GuestU32(base, info + 4);
    const int param_gen = kind[0] == 'P' ? ParamGenRegister(base, info) : -1;
    original(ctx, base);
    const uint32_t object = GuestU32(base, self + 8);
    if (!object || kind[0] != 'P') return;
    const uint32_t physical = GuestU32(base, object + ucode_field);
    {
      std::lock_guard<std::mutex> hold(g_shader_objects_lock);
      ShaderObject record{physical, load_start + load_size, load_start, load_size, 0, {}};
      record.param_gen = param_gen;
      g_shader_objects[object] = std::move(record);
    }
    EarlyPush(true, base, physical + load_start, load_size, param_gen);
    return;
  }
  if (!ShaderLogEnabled()) {
    original(ctx, base);
    return;
  }
  const uint32_t self = ctx.r3.u32, blob = ctx.r4.u32, caller = static_cast<uint32_t>(ctx.lr);
  const uint32_t header = GuestU32(base, blob + 4), size = GuestU32(base, blob + 8);
  const uint64_t hash = size && size < (1u << 20) ? XXH3_64bits(base + blob + header, size) : 0;
  // The loaded part (docs/GOWJ_NOTES.md): info = blob + BE32(blob+24); (start, size) at info.
  const uint32_t info = blob + GuestU32(base, blob + 24);
  const uint32_t load_start = GuestU32(base, info), load_size = GuestU32(base, info + 4);
  original(ctx, base);
  const uint32_t object = GuestU32(base, self + 8);
  if (object) {
    const uint32_t physical = GuestU32(base, object + ucode_field);
    ShaderObject record{physical, size, load_start, load_size, hash, {}};
    record.param_gen = kind[0] == 'P' ? ParamGenRegister(base, info) : -1;
    if (kind[0] == 'V' && physical && size < (1u << 20)) {
      record.pristine.assign(base + physical, base + physical + size);
    }
    std::lock_guard<std::mutex> hold(g_shader_objects_lock);
    g_shader_objects[object] = std::move(record);
  }
  if (object && kind[0] == 'P' && EarlyShadersEnabled()) {
    EarlyPush(true, base, GuestU32(base, object + ucode_field) + load_start, load_size, ParamGenRegister(base, info));
  }
  const uint32_t copy = object ? GuestU32(base, object + ucode_field) : 0;
  const uint64_t copy_hash = copy && size && size < (1u << 20) ? XXH3_64bits(base + copy, size) : 0;
  const auto now = std::chrono::system_clock::now();
  const std::time_t secs = std::chrono::system_clock::to_time_t(now);
  const int ms = static_cast<int>(
      std::chrono::duration_cast<std::chrono::milliseconds>(now.time_since_epoch()).count() % 1000);
  std::tm local{};
#ifdef _WIN32
  localtime_s(&local, &secs);
#else
  localtime_r(&secs, &local);
#endif
  char line[200];
  const int n = std::snprintf(line, sizeof(line),
                              "gowj shader %02d:%02d:%02d.%03d %s size %u dwords %u copy %08X hash %016llX copyhash "
                              "%016llX caller %08X\n",
                              local.tm_hour, local.tm_min, local.tm_sec, ms, kind, size, size / 4, copy,
                              (unsigned long long)hash, (unsigned long long)copy_hash, caller);
  static std::mutex out_lock;
  std::lock_guard<std::mutex> hold(out_lock);
  std::fwrite(line, 1, n > 0 ? static_cast<size_t>(n) : 0, stderr);
  std::fflush(stderr);
  // EN_GOWJ_SHADER_DUMP=<folder>: the microcode as created (raw guest bytes), one file per hash.
  static const char* dump = std::getenv("EN_GOWJ_SHADER_DUMP");
  if (dump && hash) {
    char path[512];
    std::snprintf(path, sizeof(path), "%s/%016llX.%s.bin", dump, (unsigned long long)hash, kind);
    if (FILE* f = std::fopen(path, "wb")) {
      std::fwrite(base + blob + header, 1, size, f);
      std::fclose(f);
    }
    std::snprintf(path, sizeof(path), "%s/%016llX.%s.hdr", dump, (unsigned long long)hash, kind);
    if (FILE* f = std::fopen(path, "wb")) {
      std::fwrite(base + blob, 1, header < 65536 ? header : 0, f);
      std::fclose(f);
    }
  }
  // Are physical copies patched in place later (vertex fetch binding)? Every 10 s or so, re-hash
  // every copy made so far and report how many changed since creation.
  struct Copy { uint32_t address, size; uint64_t hash; char kind; };
  static std::vector<Copy> copies;
  static auto next_check = std::chrono::steady_clock::now();
  if (copy && copy_hash) copies.push_back({copy, size, copy_hash, kind[0]});
  if (std::chrono::steady_clock::now() >= next_check) {
    next_check = std::chrono::steady_clock::now() + std::chrono::seconds(10);
    unsigned changed_vs = 0, changed_ps = 0, total_vs = 0, total_ps = 0;
    for (const Copy& c : copies) {
      const bool changed = XXH3_64bits(base + c.address, c.size) != c.hash;
      (c.kind == 'V' ? total_vs : total_ps)++;
      if (changed) (c.kind == 'V' ? changed_vs : changed_ps)++;
    }
    std::fprintf(stderr, "gowj shader recheck %02d:%02d:%02d copies changed since creation: VS %u of %u, PS %u of %u\n",
                 local.tm_hour, local.tm_min, local.tm_sec, changed_vs, total_vs, changed_ps, total_ps);
  }
}

}  // namespace

REX_HOOK_RAW(sub_82995B10) { ShaderCreated("VS", ctx, base, 32, __imp__sub_82995B10); }
REX_HOOK_RAW(sub_82995CF8) { ShaderCreated("PS", ctx, base, 24, __imp__sub_82995CF8); }

// ---- Vertex fetch binding check (diagnosis, 2026-12-01, M4 vertex side) ----------------------
// Every draw path binds a vertex shader to the current declaration through D3D's
// sub_82BE1090(r3 VS object, r4 destination block, r5 declaration, r6 per-stream stride bytes
// (device+12904), r7 stream): in place in the physical copy (sub_82BE1DC0) or in a copy inside the
// command buffer (sub_82BE1BB0). The block is copy + *(entry+872), *(entry+876) bytes, with
// entry = vs + *(vs + (stream+112)*8). With EN_GOWJ_SHADER_LOG=1 this hook patches a scratch copy
// of the block as it was at creation (kept host-side by ShaderCreated) on the guest stack, runs the
// real call, and compares the two; each new (VS, declaration, strides) is logged with the block's
// XXH3 (the SDK's hash at draw) and five return addresses, to find where UE3 makes the pair.
REX_EXTERN(__imp__sub_82BE1090);
REX_EXTERN(__imp__sub_82BE2880);

// D3D's bind of a new vertex shader copy to (declaration, strides, pixel shader), called by UE3's
// bound-state cache sub_82995F60 on a miss: sub_82BE2880(r3 VS object, r4 declaration, r5 strides,
// r6 PS object). Afterwards the VS's stream-0 block is what the GPU loads (212 of 214 drawn vertex
// shaders matched): *(vs+32) + *(entry+872), *(entry+876) bytes, entry = vs + *(vs+896).
REX_HOOK_RAW(sub_82BE2880) {
  const uint32_t vs = ctx.r3.u32, ps = ctx.r6.u32;
  __imp__sub_82BE2880(ctx, base);
  if (!EarlyShadersEnabled() || !vs) return;
  const uint32_t entry = vs + GuestU32(base, vs + 896);
  const uint32_t block = GuestU32(base, vs + 32) + GuestU32(base, entry + 872);
  const uint32_t block_bytes = GuestU32(base, entry + 876);
  uint32_t ps_address = 0, ps_bytes = 0;
  int ps_param_gen = -1;
  if (ps) {
    std::lock_guard<std::mutex> hold(g_shader_objects_lock);
    auto it = g_shader_objects.find(ps);
    if (it != g_shader_objects.end() && it->second.load_size) {
      ps_address = it->second.copy + it->second.load_start;
      ps_bytes = it->second.load_size;
      ps_param_gen = it->second.param_gen;
    }
  }
  EarlyPair(base, block, block_bytes, ps_address, ps_bytes, ps_param_gen);
}

REX_HOOK_RAW(sub_82BE1090) {
  if (!ShaderLogEnabled()) {
    __imp__sub_82BE1090(ctx, base);
    return;
  }
  const uint32_t vs = ctx.r3.u32, dest = ctx.r4.u32, decl = ctx.r5.u32, strides_at = ctx.r6.u32,
                 stream = ctx.r7.u32, ret = static_cast<uint32_t>(ctx.lr), sp = ctx.r1.u32;
  const uint32_t entry = vs + GuestU32(base, vs + (stream + 112) * 8);
  const uint32_t block_offset = GuestU32(base, entry + 872), block_size = GuestU32(base, entry + 876);
  std::vector<uint8_t> pristine;
  uint64_t created = 0;
  {
    std::lock_guard<std::mutex> hold(g_shader_objects_lock);
    auto it = g_shader_objects.find(vs);
    if (it != g_shader_objects.end() && block_offset + block_size <= it->second.pristine.size()) {
      pristine.assign(it->second.pristine.begin() + block_offset,
                      it->second.pristine.begin() + block_offset + block_size);
      created = it->second.hash;
    }
  }
  uint32_t scratch = 0;
  if (!pristine.empty() && block_size <= 0x8000) {
    scratch = (sp - 0x1000 - block_size) & ~0x7Fu;
    std::memcpy(base + scratch, pristine.data(), block_size);
    PPCContext saved = ctx;
    ctx.r1.u64 = scratch - 0x400;
    ctx.r4.u64 = scratch;
    __imp__sub_82BE1090(ctx, base);
    ctx = saved;
  }
  __imp__sub_82BE1090(ctx, base);
  if (!block_size || block_size > 0x8000) return;
  const uint64_t bound = XXH3_64bits(base + dest, block_size);
  const char* verdict = !scratch ? "no-pristine" : std::memcmp(base + scratch, base + dest, block_size) == 0 ? "same" : "DIFFERS";
  uint64_t strides;
  std::memcpy(&strides, base + strides_at, 8);
  static std::mutex lock;
  static std::unordered_map<uint64_t, int> seen;
  std::lock_guard<std::mutex> hold(lock);
  if (!seen.emplace(bound ^ (static_cast<uint64_t>(decl) << 32) ^ verdict[0], 1).second) return;
  uint32_t chain[5] = {};
  uint32_t frame = sp;
  for (int i = 0; i < 5 && frame; ++i) {
    const uint32_t up = GuestU32(base, frame);
    if (!up || up <= frame || up - frame > 0x10000) break;
    chain[i] = GuestU32(base, up - 8);
    frame = up;
  }
  char line[300];
  const int n = std::snprintf(line, sizeof(line),
                              "gowj vsbind vs %016llX decl %08X stream %u strides %016llX bound %016llX size %u "
                              "scratch %s lr %08X %08X %08X %08X %08X %08X\n",
                              (unsigned long long)created, decl, stream, (unsigned long long)strides,
                              (unsigned long long)bound, block_size, verdict, ret, chain[0], chain[1], chain[2],
                              chain[3], chain[4]);
  std::fwrite(line, 1, n > 0 ? static_cast<size_t>(n) : 0, stderr);
  std::fflush(stderr);
}

// ---- Cinematics (docs/SHADER_PLAN.md: no draw left out during a cutscene) ------------------------
// UInterpTrackInstDirector, the director track of a Matinee that drives a player's camera, i.e. a
// cinematic: InitTrackInst sub_82579AB8 (vtable 0x8210D4F0 entry 75) when the cinematic takes the
// camera, TermTrackInst sub_82579B70 (entry 76) when it gives it back. Found through the class name's
// static-class setup sub_824EC568 -> internal constructor sub_8256A400 -> vtable. Matinees without a
// director (doors, lifts) do not pass here. Counted, so overlapping cinematics end at the last Term.
// EN_GOWJ_CINEMATIC_LOG=1 writes each change to stderr with the time.
// A map change unloads a playing cinematic without TermTrackInst (seen on the PC: the title screen's
// Matinee), but the garbage collector then destroys its director instance: the destructor (vtable entry 0,
// sub_8256A418) ends it too. Instances are tracked by address so Term followed by the destructor counts once.
// Two signals (2026-12-03). Every level starts a director instance at load (University, the opening of Halvo
// Bay) that gets one update and no Term until the map unloads, so presence stays on through play. That put
// blur in play on the Thor (set 202612040143). Judgment's in-level cutscenes (the Halvo Bay opening, PC
// shots 21:18:13-21:19:12) do not run through the director's per-frame update at all. Only the title's
// Matinees do. So:
//   - motion blur and (since 2026-12-04) rex::perf::SetCinematic follow the CAMERA:
//     UInterpTrackDirector::UpdateTrack, sub_825794D0 (entry 88 of the track vtable 0x8210E128, r5 the
//     instance), keeps the player's old view target at instance+60 while the director holds the camera and
//     clears it when it cuts back (Gears 1's signal). With no update for a second, nobody holds it.
// Judgment's story cutscenes are Bink videos (GearGame\Movies\Cine_*.bik), not Matinee: PC, 2026-12-04,
// Aftermath's opening, 100 s of video with no Matinee track of any of the 19 track types updating and no
// pipeline made. A video needs neither blur (it is in the frames) nor the no-draw-left-out wait. So the only
// in-engine cinematics are Matinees whose director takes the camera (the title's), and SetCinematic no longer
// follows presence: a level-start director that never takes the camera used to keep the 2-s pipeline wait
// on through play, where one shader miss could then hold a frame for up to 2 s.
REX_EXTERN(__imp__sub_82579AB8);
REX_EXTERN(__imp__sub_82579B70);
REX_EXTERN(__imp__sub_8256A418);
REX_EXTERN(__imp__sub_825794D0);

namespace {
std::mutex g_cinematic_lock;
std::unordered_map<uint32_t, bool> g_cinematic_instances;  // live director instances -> holds the camera
int g_cinematic_holders = 0;                                 // instances holding the camera
std::atomic<bool> g_blur_cinematic{false};                   // a director holds the camera (blur follows this)
std::atomic<int64_t> g_cinematic_last_update{0};

int64_t CinematicNowNs() {
  return std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now().time_since_epoch()).count();
}

// state: 1 holds the camera, 0 live without it, -1 gone; instance 0 with 0 releases every camera (no updates).
void CinematicChanged(uint32_t instance, int state, const char* why) {
  int before, now;
  size_t live_before, live_now;
  {
    std::lock_guard<std::mutex> hold(g_cinematic_lock);
    before = g_cinematic_holders;
    live_before = g_cinematic_instances.size();
    if (instance == 0) {
      for (auto& kv : g_cinematic_instances) kv.second = false;
    } else if (state < 0) {
      g_cinematic_instances.erase(instance);
    } else {
      g_cinematic_instances[instance] = state > 0;
    }
    now = 0;
    for (const auto& kv : g_cinematic_instances) now += kv.second ? 1 : 0;
    g_cinematic_holders = now;
    live_now = g_cinematic_instances.size();
  }
  if ((before > 0) != (now > 0)) {
#ifdef REX_PERF_CINEMATIC
    rex::perf::SetCinematic(now > 0);
#endif
  }
  g_blur_cinematic.store(now > 0, std::memory_order_relaxed);
  if ((before > 0) == (now > 0) && (live_before > 0) == (live_now > 0)) return;
  static const bool log = [] {
    const char* v = std::getenv("EN_GOWJ_CINEMATIC_LOG");
    return v && v[0] == '1';
  }();
  if (log) {
    const auto t = std::chrono::system_clock::to_time_t(std::chrono::system_clock::now());
    std::tm local{};
#ifdef _WIN32
    localtime_s(&local, &t);
#else
    localtime_r(&t, &local);
#endif
    std::fprintf(stderr, "gowj cinematic %02d:%02d:%02d %s: directors live %zu, holding the camera %d\n",
                 local.tm_hour, local.tm_min, local.tm_sec, why, live_now, now);
    std::fflush(stderr);
  }
}
}  // namespace

// Called at every GPU wait: a cutscene with no director update for a second is over.
void CinematicWatchdog() {
  if (g_cinematic_holders > 0 && CinematicNowNs() - g_cinematic_last_update.load(std::memory_order_relaxed) > 1000000000) {
    CinematicChanged(0, 0, "no director update for 1 s");
  }
}

bool CinematicDiag() {
  static const bool on = [] {
    const char* v = std::getenv("EN_GOWJ_CINEMATIC_LOG");
    return v && v[0] == '2';
  }();
  return on;
}

// Gears' cinematic mode: the C++ event wrappers for the script events StartCinematicMode (sub_82B1AF48, name
// global 0x8356E358) and StopCinematicMode (sub_82B1B080, 0x8356E3B8 - 8 = name at -7224); r3 the object.
REX_EXTERN(__imp__sub_82B1AF48);
REX_EXTERN(__imp__sub_82B1B080);
REX_HOOK_RAW(sub_82B1AF48) {
  if (CinematicDiag()) std::fprintf(stderr, "gowj cinematic mode START on %08X\n", ctx.r3.u32);
  __imp__sub_82B1AF48(ctx, base);
}
REX_HOOK_RAW(sub_82B1B080) {
  if (CinematicDiag()) std::fprintf(stderr, "gowj cinematic mode STOP on %08X\n", ctx.r3.u32);
  __imp__sub_82B1B080(ctx, base);
}

REX_HOOK_RAW(sub_82579AB8) {
  if (CinematicDiag()) {
    std::fprintf(stderr, "gowj director init %08X (vt %08X) track %08X (vt %08X)\n", ctx.r3.u32,
                 GuestU32(base, ctx.r3.u32), ctx.r4.u32, ctx.r4.u32 ? GuestU32(base, ctx.r4.u32) : 0);
  }
  CinematicChanged(ctx.r3.u32, 0, "init");
  __imp__sub_82579AB8(ctx, base);
}
REX_HOOK_RAW(sub_825794D0) {
  const uint32_t instance = ctx.r5.u32;
  const uint32_t track = ctx.r3.u32;
  __imp__sub_825794D0(ctx, base);
  if (!instance) return;
  g_cinematic_last_update.store(CinematicNowNs(), std::memory_order_relaxed);
  const bool camera = GuestU32(base, instance + 60) != 0;
  bool known_same;
  {
    std::lock_guard<std::mutex> hold(g_cinematic_lock);
    auto it = g_cinematic_instances.find(instance);
    known_same = it != g_cinematic_instances.end() && it->second == camera;
  }
  if (CinematicDiag()) {
    // Each second: every (track, instance) updated in it, with counts, the track's vtable and instance+60.
    static std::mutex diag_lock;
    static std::unordered_map<uint64_t, int> diag_updates;
    static int64_t diag_last = 0;
    std::lock_guard<std::mutex> hold(diag_lock);
    ++diag_updates[(static_cast<uint64_t>(track) << 32) | instance];
    const int64_t now = CinematicNowNs();
    if (now - diag_last > 1000000000) {
      diag_last = now;
      const auto t = std::chrono::system_clock::to_time_t(std::chrono::system_clock::now());
      std::tm local{};
#ifdef _WIN32
      localtime_s(&local, &t);
#else
      localtime_r(&t, &local);
#endif
      for (const auto& kv : diag_updates) {
        const uint32_t tr = static_cast<uint32_t>(kv.first >> 32), in = static_cast<uint32_t>(kv.first);
        std::fprintf(stderr, "gowj director diag %02d:%02d:%02d track %08X (vt %08X) inst %08X (vt %08X) x%d +60=%08X\n",
                     local.tm_hour, local.tm_min, local.tm_sec, tr, tr ? GuestU32(base, tr) : 0, in,
                     GuestU32(base, in), kv.second, GuestU32(base, in + 60));
      }
      diag_updates.clear();
    }
  }
  if (!known_same) {
    CinematicChanged(instance, camera ? 1 : 0, camera ? "director took the camera" : "director gave the camera back");
  }
}
REX_HOOK_RAW(sub_82579B70) {
  const uint32_t instance = ctx.r3.u32;
  __imp__sub_82579B70(ctx, base);
  if (CinematicDiag()) std::fprintf(stderr, "gowj director term %08X\n", instance);
  CinematicChanged(instance, -1, "term");
}
REX_HOOK_RAW(sub_8256A418) {
  if (CinematicDiag()) std::fprintf(stderr, "gowj director destroyed %08X\n", ctx.r3.u32);
  CinematicChanged(ctx.r3.u32, -1, "destroyed");
  __imp__sub_8256A418(ctx, base);
}

// Motion blur (owner, 2026-12-02): off in play, the game's own setting in cutscenes, as in Gears 3 and
// Gears 2. UE3's FSystemSettings is filled from a table of [SystemSettings] key names and field addresses
// (sub_82427AD8 and sub_82427050); "MotionBlur" (UTF-16 at 820C3990, next to MotionBlurPause and
// DepthOfField) maps to object + 52 in both, a 32-bit UBOOL the renderer reads live. sub_8242AE08 loads the
// settings into its own object + 4 (the settings object in use) through sub_82427050. The field is held at 0
// while no cinematic plays and given back the game's value while one does, checked at every GPU wait.
// EN_GOWJ_MOTION_BLUR = off (default since 2026-12-04) | play-off (blur only while a director holds the camera:
// the launcher's optional "Cinematic motion blur") | game (untouched).
REX_EXTERN(__imp__sub_8242AE08);

namespace {
std::atomic<uint32_t> g_settings{0};
uint32_t g_blur_game_value = 0;  // the game's own MotionBlur value, once it has written one
int64_t g_blur_written = -1;     // what this hook last wrote

int BlurMode() {
  static const int mode = [] {
    const char* v = std::getenv("EN_GOWJ_MOTION_BLUR");
    if (v && std::strcmp(v, "game") == 0) return 0;
    if (v && std::strcmp(v, "off") == 0) return 2;
    if (v && std::strcmp(v, "force1") == 0) return 3;  // test only: 1 in cutscenes whatever the game started with
    if (v && std::strcmp(v, "play-off") == 0) return 1;  // the launcher's optional "Cinematic motion blur"
    // Owner, 2026-12-04: motion blur off everywhere by default, in-engine cinematics included (the story
    // cutscenes are Bink videos with their blur in the frames, untouched).
    return 2;  // off
  }();
  return mode;
}

// Right after the settings load, a MotionBlur of 0 is made 1, so the game starts as if its ini had blur on (as a
// fresh install does) and builds what blur needs; play still holds it at 0. For installs whose Set up baked
// MotionBlur=False, which otherwise could never have cutscene blur. PC proof (2026-12-03, blur baked off):
// forcing 1 in a cutscene crashed (fault 0x100000008, as the Thor); with this, forced and normal switch both
// played every cinematic. On with the play-off switch; EN_GOWJ_BLUR_LOAD1=0 turns it off.
bool BlurLoad1() {
  static const bool on = [] {
    const char* v = std::getenv("EN_GOWJ_BLUR_LOAD1");
    return (BlurMode() == 1 || BlurMode() == 3) && !(v && v[0] == '0');
  }();
  return on;
}

void BlurLog(const char* what, uint32_t value) {
  static const bool log = [] {
    const char* v = std::getenv("EN_GOWJ_CINEMATIC_LOG");
    return v && v[0] == '1';
  }();
  if (log) {
    std::fprintf(stderr, "gowj motion blur %s %u\n", what, value);
    std::fflush(stderr);
  }
}
}  // namespace

void BlurTick(uint8_t* base) {
  const uint32_t settings = g_settings.load(std::memory_order_relaxed);
  if (!settings || BlurMode() == 0) {
    return;
  }
  const uint32_t field = settings + 52;
  const uint32_t now = GuestU32(base, field);
  if (static_cast<int64_t>(now) != g_blur_written) {
    // Written by the game since our last write (start-up, or a settings change): its value.
    g_blur_game_value = now;
    BlurLog("game value", now);
  }
  const bool cinematic = g_blur_cinematic.load(std::memory_order_relaxed);  // a director holds the camera
  // Cutscenes get the game's own value, never more: writing 1 when the game started with 0 (installs set up
  // before the launcher dropped MotionBlur=False) crashed the Thor at the first cinematic (SIGSEGV at guest
  // address 8, set 202612032346, 2026-12-03), most likely blur resources never created. Those installs get
  // no cutscene blur until a new Set up.
  const uint32_t want = (BlurMode() == 2 || !cinematic) ? 0 : BlurMode() == 3 ? 1 : g_blur_game_value;
  if (now != want) {
    PutGuestU32(base, field, want);
    BlurLog(cinematic ? "-> cutscene" : "-> play", want);
  }
  g_blur_written = want;
}

REX_HOOK_RAW(sub_8242AE08) {
  g_settings.store(ctx.r3.u32 + 4, std::memory_order_relaxed);
  const uint32_t settings = ctx.r3.u32 + 4;
  BlurLog("settings object at", settings);
  __imp__sub_8242AE08(ctx, base);
  if (BlurLoad1() && GuestU32(base, settings + 52) == 0) {
    PutGuestU32(base, settings + 52, 1);
    BlurLog("load: 0 made 1", 1);
  }
}

// ---- Where the player is, for the SDK's "EN frames 5 s" line (SDK 0106, rex::perf::SetPlace) ------------
// UEngine::LoadMap, sub_8255A9F8: Gears 3's sub_8254AEF8 matched at 0.987 (tools/match_functions.py,
// 2026-12-04). r4 is the FURL being loaded: Protocol, Host, Port, then Map (an FString) at +28 and the
// options array (FString, 12 bytes each) at +40, count at +44. The place is the map name, plus the campaign's
// "chapter=N" option when there is one; file names only, no game data. Called from the LoadMap hook in
// game_fixes.cpp (one hook per function).

namespace {
// FString in guest memory: data pointer, count (with the terminator), capacity, all big-endian; 16-bit
// big-endian characters.
std::string GuestFString(const uint8_t* base, uint32_t address) {
  std::string text;
  if (!address) return text;
  const uint32_t data = GuestU32(base, address), count = GuestU32(base, address + 4);
  if (!data || count == 0 || count > 128) return text;
  for (uint32_t i = 0; i + 1 < count; ++i) {
    const uint8_t hi = base[data + i * 2], lo = base[data + i * 2 + 1];
    text += (hi == 0 && lo >= 0x20 && lo < 0x7F) ? static_cast<char>(lo) : '_';
  }
  return text;
}
}  // namespace

void GowjSetPlaceFromUrl(const uint8_t* base, uint32_t url) {
  if (url) {
    std::string place = GuestFString(base, url + 28);
    const uint32_t options = GuestU32(base, url + 40), option_count = GuestU32(base, url + 44);
    for (uint32_t i = 0; options && i < option_count && i < 32; ++i) {
      const std::string option = GuestFString(base, options + i * 12);
      if (option.rfind("chapter=", 0) == 0) place += " " + option;
    }
    if (!place.empty()) {
      if (place.size() > 48) place.resize(48);
      rex::perf::SetPlace(place);
    }
  }
}

// ---- Achievement progress for the launcher (frontend/GAME-CONTRACT.md: achievements/<TITLEID>/progress.json) ----
// The counters are the game's own profile settings, plain in memory (PlayerStorage.dat on disk is encrypted).
// UOnlinePlayerStorage::GetProfileSettingValueInt is sub_828A3310 (vtable entry 85 of both storage classes,
// found through its exec sub_82538128 in the native table at 834B1B40): ProfileSettings at object + 72 (data)
// / + 76 (count), 24 bytes each: + 4 id, + 8 type (1 = int), + 12 value. Two objects call it: the game's
// GearProfileSettings (vtable 8222E738) and the player storage with XP and Level (vtable 8222EBA8). Names
// read on the PC (2026-12-04) from the objects' mappings (+ 84, 64 bytes each, + 4 the FName) and the name
// table (TArray at 8355A328): CompletedChapters{Casual,Normal,Hard,Insane}{1,2} 66-73, the Declassified
// ("Arcade") masks 74-81, DiscoverFound1/2 61-62 (COG tags), Level 434 and PrestigeLevel 435.
// The chapter masks are indexed by EChapterPoint, 48 values (name table, PC 2026-12-04: CHAP_Museum_01-09,
// CHAP_SP_Academy_00-06, _Mansion_00-07, _Island_00-07, _Rooftops_00-07, _Courthouse_00-07: each act's
// sections plus one opening entry), so "all chapters" is counted out of 48 bits. ChaptersScore (427, type 6)
// is a blob: a 32-bit count, then one byte per chapter point with four 2-bit star counts (sub_82B5A338, the
// element read of DecodeChapterScores), taken as Casual, Normal, Hardcore, Insane.
// Written every 5 s at most, only when it changes; temp file then rename. EN_GOWJ_PROGRESS=0 turns it off.
REX_EXTERN(__imp__sub_828A3310);

namespace {
constexpr uint32_t kGearProfileVtable = 0x8222E738;
constexpr uint32_t kPlayerStorageVtable = 0x8222EBA8;
std::atomic<uint32_t> g_gear_profile{0};
std::atomic<uint32_t> g_player_storage{0};

bool ProgressOn() {
  static const bool on = [] {
    const char* v = std::getenv("EN_GOWJ_PROGRESS");
    return !(v && v[0] == '0');
  }();
  return on;
}

bool SettingInt(const uint8_t* base, uint32_t object, uint32_t id, uint32_t* value) {
  if (!object) return false;
  const uint32_t data = GuestU32(base, object + 72), count = GuestU32(base, object + 76);
  for (uint32_t i = 0; data && i < count && i < 4096; ++i) {
    const uint32_t e = data + i * 24;
    if (GuestU32(base, e + 4) == id) {
      if (base[e + 8] != 1) return false;
      *value = GuestU32(base, e + 12);
      return true;
    }
  }
  return false;
}

int Bits(uint64_t v) { return __builtin_popcountll(v); }

// The 48 EChapterPoint bits of a pair of 32-bit masks (ids first, first + 1).
uint64_t Sections(const uint8_t* base, uint32_t object, uint32_t first, bool* ok) {
  uint32_t lo = 0, hi = 0;
  *ok = SettingInt(base, object, first, &lo) && SettingInt(base, object, first + 1, &hi) && *ok;
  return (static_cast<uint64_t>(hi) << 32 | lo) & ((1ull << 48) - 1);
}

// The ChaptersScore blob (setting 427, type 6: + 12 size, + 16 guest pointer): 32-bit big-endian count, then a
// byte per chapter point, four 2-bit star counts. Sums the best of difficulties `from`..3 per chapter point.
bool Stars(const uint8_t* base, uint32_t object, int sums[4], int* points) {
  if (!object) return false;
  const uint32_t data = GuestU32(base, object + 72), count = GuestU32(base, object + 76);
  for (uint32_t i = 0; data && i < count && i < 4096; ++i) {
    const uint32_t e = data + i * 24;
    if (GuestU32(base, e + 4) != 427) continue;
    if (base[e + 8] != 6) return false;
    const uint32_t size = GuestU32(base, e + 12), blob = GuestU32(base, e + 16);
    for (int k = 0; k < 4; ++k) sums[k] = 0;
    *points = 0;
    if (size < 4 || !blob) return true;  // no scores yet
    const uint32_t n = GuestU32(base, blob);
    if (n > 64 || 4 + n > size) return false;
    for (uint32_t j = 0; j < n; ++j) {
      const uint8_t b = base[blob + 4 + j];
      const int s[4] = {b & 3, (b >> 2) & 3, (b >> 4) & 3, (b >> 6) & 3};
      for (int from = 0; from < 4; ++from) {
        int best = 0;
        for (int k = from; k < 4; ++k) best = std::max(best, s[k]);
        sums[from] += best;
      }
    }
    *points = static_cast<int>(n);
    return true;
  }
  return false;
}

std::string ProgressPath() {
  const char* root = std::getenv("EN_GOWJ_APP_ROOT");
  return std::string(root && root[0] ? root : ".") + "/achievements/4D530A26/progress.json";
}
}  // namespace

void ProgressTick(uint8_t* base) {
  static int64_t last_ns = 0;
  static std::string last_json;
  const uint32_t profile = g_gear_profile.load(std::memory_order_relaxed);
  if (!ProgressOn() || !profile) return;
  const int64_t now = CinematicNowNs();
  if (now - last_ns < 5000000000ll) return;
  last_ns = now;
  bool ok = true;
  // At least a difficulty: that difficulty's mask or any harder one.
  const uint64_t casual = Sections(base, profile, 66, &ok), normal = Sections(base, profile, 68, &ok),
                 hard = Sections(base, profile, 70, &ok), insane = Sections(base, profile, 72, &ok);
  const uint64_t declassified = Sections(base, profile, 74, &ok) | Sections(base, profile, 76, &ok) |
                                Sections(base, profile, 78, &ok) | Sections(base, profile, 80, &ok);
  uint32_t tags1 = 0, tags2 = 0;
  ok = SettingInt(base, profile, 61, &tags1) && SettingInt(base, profile, 62, &tags2) && ok;
  if (!ok) return;  // the profile has not been read yet
  std::string json = "{";
  auto add = [&](int id, int have, int need) {
    if (have >= need) return;  // done: the launcher shows the unlock, not a bar
    if (json.size() > 1) json += ", ";
    json += "\"" + std::to_string(id) + "\": {\"have\": " + std::to_string(have) + ", \"need\": " +
            std::to_string(need) + "}";
  };
  add(8, Bits(casual | normal | hard | insane), 48);
  add(9, Bits(normal | hard | insane), 48);
  add(10, Bits(hard | insane), 48);
  add(11, Bits(insane), 48);
  add(15, Bits(declassified), 20);
  const int tags = std::min(48, Bits(tags1) + Bits(tags2));
  add(23, tags, 10);
  add(24, tags, 25);
  add(25, tags, 48);
  int stars[4], points = 0;
  if (Stars(base, profile, stars, &points)) {
    add(19, stars[0], 50);
    add(20, stars[1], 75);
    add(21, stars[2], 100);
    if (points > 0) add(22, stars[3], 3 * points);  // the total is known once the blob has its chapter points
  }
  uint32_t level = 0, prestige = 0;
  const uint32_t storage = g_player_storage.load(std::memory_order_relaxed);
  if (SettingInt(base, storage, 434, &level)) {
    if (SettingInt(base, storage, 435, &prestige) && prestige > 0) level = 50;
    const int needs[] = {5, 10, 20, 30, 40, 50};
    for (int k = 0; k < 6; ++k) add(31 + k, static_cast<int>(level), needs[k]);
  }
  json += "}\n";
  if (json == last_json) return;
  const std::string path = ProgressPath(), temp = path + ".tmp";
  if (FILE* f = std::fopen(temp.c_str(), "wb")) {
    const bool written = std::fwrite(json.data(), 1, json.size(), f) == json.size();
#ifdef _WIN32
    std::remove(path.c_str());  // Windows' rename does not replace (Android's does)
#endif
    if (std::fclose(f) == 0 && written && std::rename(temp.c_str(), path.c_str()) == 0) {
      last_json = json;
      std::fprintf(stderr, "gowj progress written: %s", json.c_str());
      std::fflush(stderr);
    }
  }
}

// Notes which objects are the game's profile settings and the player storage as the game reads them.
REX_HOOK_RAW(sub_828A3310) {
  const uint32_t self = ctx.r3.u32;
  if (self) {
    const uint32_t vt = GuestU32(base, self);
    // Only objects that hold settings: the game may also ask an empty instance.
    const bool filled = GuestU32(base, self + 76) != 0;
    if (filled && vt == kGearProfileVtable) g_gear_profile.store(self, std::memory_order_relaxed);
    if (filled && vt == kPlayerStorageVtable) g_player_storage.store(self, std::memory_order_relaxed);
  }
  __imp__sub_828A3310(ctx, base);
}

extern "C" void en_gowj_set_wait_hooks(int enabled) {
  g_wait_hooks.store(enabled ? 1 : 0, std::memory_order_relaxed);
}

// ---- Collectibles and where the player is, for the launcher's finder (frontend/GAME-CONTRACT.md) ----
// collectibles.json {"found": ["1", ...]}: the COG tags this profile has, from the game's own record, so tags found
// before count too. The record is the profile settings DiscoverFound1/2 (61/62, the same object the progress
// above reads); GearProfileSettings.HasDiscoverableBeenFound (its script, read on the PC 2026-12-09) takes tag N
// (EGearDiscoverableType, 1 Museum_A_CogTag .. 48 Epilogue_F_CogTag: the launcher list's own numbers) as bit N % 32
// of DiscoverFound1 when N < 32, else of DiscoverFound2.
// status.json {"act": A, "chapter": C}: GearGRI_SP.ChapterNum of the live game replication info, the section id of
// GearCampaignChapterData (act - 1) * 10 + section - 1, 0..65, acts 1-6 and Aftermath as act 7 as in the list;
// {} when there is none (menus, Versus, Survival). Found by name through the shared UE3 reader
// (games/common/ue3_reader.h).
// Both on a thread of their own every 2 s, written only when they change, temp file then rename, in the game folder
// (EN_GOWJ_APP_ROOT; the working directory on the PC). EN_GOWJ_COLLECTIBLES=0 turns it off: no thread then.
namespace {
std::string GameFolderFile(const char* name) {
  const char* root = std::getenv("EN_GOWJ_APP_ROOT");
  return std::string(root && root[0] ? root : ".") + "/" + name;
}

bool ReaderSettingInt(const en::ue3::Reader& r, uint32_t object, uint32_t id, uint32_t* value) {
  const uint32_t data = r.U32(object + 72), count = r.U32(object + 76);
  for (uint32_t i = 0; data && i < count && i < 4096; ++i) {
    uint8_t e[16];
    if (!r.Read(data + i * 24, e, sizeof(e))) return false;
    if ((uint32_t(e[4]) << 24 | uint32_t(e[5]) << 16 | uint32_t(e[6]) << 8 | e[7]) != id) continue;
    if (e[8] != 1) return false;
    *value = uint32_t(e[12]) << 24 | uint32_t(e[13]) << 16 | uint32_t(e[14]) << 8 | e[15];
    return true;
  }
  return false;
}

void CollectiblesLoop(const rex::kernel::GuestMemory* memory) {
  en::ue3::Reader reader(*memory);
  std::string last_found, last_status;
  bool tables_tried = false;
  uint32_t gri_class = 0;
  int64_t chapter_offset = -1;
  std::unordered_set<uint32_t> gri_classes;
  uint32_t gri = 0, gri_slot = 0;
  int idle_scans = 0;
  for (;;) {
    std::this_thread::sleep_for(std::chrono::seconds(2));
    reader.Fresh();
    const uint32_t profile = g_gear_profile.load(std::memory_order_relaxed);
    if (!profile) continue;  // the engine has not read the profile yet
    uint32_t f1 = 0, f2 = 0;
    if (ReaderSettingInt(reader, profile, 61, &f1) && ReaderSettingInt(reader, profile, 62, &f2)) {
      std::string json = "{\"found\": [";
      bool first = true;
      for (int n = 1; n <= 48; ++n) {
        if (((n < 32 ? f1 : f2) >> (n % 32)) & 1) {
          json += (first ? "\"" : ", \"") + std::to_string(n) + "\"";
          first = false;
        }
      }
      json += "]}\n";
      if (json != last_found && en::ue3::WriteFileAtomic(GameFolderFile("collectibles.json"), json)) {
        last_found = json;
        std::fprintf(stderr, "gowj collectibles written: %s", json.c_str());
      }
    }
    if (!tables_tried) {
      tables_tried = true;  // one search per run: it scans most of guest memory
      if (reader.Find()) {
        gri_class = reader.FindClass("GearGRI_SP");
        if (gri_class) {
          chapter_offset = reader.PropertyOffset(gri_class, "ChapterNum");
          gri_classes = reader.Subclasses(gri_class);
        }
      }
      std::fprintf(stderr, "gowj status: GearGRI_SP %08X, ChapterNum at %lld, %zu classes\n", gri_class,
                   static_cast<long long>(chapter_offset), gri_classes.size());
    }
    if (chapter_offset < 0) continue;
    if (!reader.StillLive(gri, gri_slot)) {
      gri = 0;
      // Looking for a new one walks the whole object table; when there is none (menus), not every round.
      if (idle_scans > 0) {
        --idle_scans;
      } else {
        gri = reader.FindInstance(gri_classes, &gri_slot);
        if (!gri) idle_scans = 2;
      }
    }
    std::string status = "{}\n";
    if (gri) {
      const uint32_t id = reader.U32(gri + static_cast<uint32_t>(chapter_offset));
      if (id <= 65 && id % 10 <= 7) {
        status = "{\"act\": " + std::to_string(id / 10 + 1) + ", \"chapter\": " + std::to_string(id % 10 + 1) + "}\n";
      }
    }
    if (status != last_status && en::ue3::WriteFileAtomic(GameFolderFile("status.json"), status)) {
      last_status = status;
      std::fprintf(stderr, "gowj status written: %s", status.c_str());
    }
  }
}
}  // namespace

// Called once from the title's launch (title_main.cpp).
void StartCollectibles(const rex::kernel::GuestMemory& memory) {
  const char* v = std::getenv("EN_GOWJ_COLLECTIBLES");
  if (v && v[0] == '0') return;
  std::thread(CollectiblesLoop, &memory).detach();
}
