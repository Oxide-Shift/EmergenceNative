// Gears of War (TU5) wait-loop hooks - Emergence Native, GPL-3.0-only.
//
// Copied from games/gowj/engine/src/perf_hooks.cpp (Judgment, itself Gears 3's file) on
// 2026-11-30 with Gears of War's addresses. The functions were matched with
// tools/match_functions.py against Gears 3's (TU6): the GPU wait sub_82234088 (0.71 of Gears 3's
// sub_82B09158), its step sub_82241A80 (0.82 of sub_82B0D078, the same 8 db16cyc, and called from
// the wait as in Gears 3), the query poll sub_82242CC0 (0.75 of sub_82B0DEA8), called only from the
// render-thread loop sub_825BA700. The ratios are lower than Judgment's (Gears of War is built with
// an older XDK), so the match rests on the structure as much as the opcodes. The measurements
// quoted below are Gears 3's and Judgment's; nothing has been measured for Gears of War yet.
//
// The Xbox 360 Direct3D library that is linked into the game waits for the GPU by polling in a
// loop whose only delay is a run of `db16cyc` instructions. Those are no-ops in recompiled code,
// so the game's render thread spins on a full CPU core for as long as the GPU thread is busy.
//
// The generated functions are weak aliases of their __imp__ bodies, so a strong definition here
// replaces them without regenerating code. Each hook runs the original step unchanged and only
// adds a wait in front of it when the step is being called in a tight loop.
//
// The idea is COGBox's (hooks "Gow3GpuWaitStep" and "Gow3QueryPollYield", MIT,
// LICENSES/COGBox-MIT.txt); the code is this project's own.
//
// Valid ONLY for the TU5 image (0.0.5.1). Off switch for comparison: the environment variable
// EN_GOW1_WAIT_HOOKS=0.

#include <algorithm>
#include <atomic>
#include <cctype>
#include <string_view>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <mutex>
#include <thread>
#include <unordered_map>
#include <unordered_set>

#include <filesystem>
#include <fstream>
#include <set>
#include <sstream>
#include <string>
#include <vector>

#include <rex/memory/virtual_memory.h>
#include <rex/path_settings.h>
#include <rex/perf/frame_events.h>
#include <rex/ppc/hook.h>

REX_EXTERN(__imp__sub_82234088);
REX_EXTERN(__imp__sub_82241A80);
REX_EXTERN(__imp__sub_82242CC0);
REX_EXTERN(__imp__sub_825BA700);
REX_EXTERN(__imp__sub_82A9EA68);

// Defined with the cinematic hooks at the end; called from the GPU wait (several times a frame).
void Gow1CinematicWatchdog();

namespace {

using Clock = std::chrono::steady_clock;
using std::chrono::microseconds;

std::atomic<int> g_wait_hooks{-1};

// ---- Tunables (Judgment's defaults, 2026-11-30) -------------------------------------------------------
// The Thor profile of 2026-11-29 (GPU-bound spot, GPU 100%) had the render thread at 96% of the
// prime core, 24% of the process's samples in the kernel and 15% in the clock call against 14%
// in game code: the waits below spending a whole core yielding. The defaults are Gears 3's; the
// environment variables (or the host options in title_main.cpp) change them for measurements:
//   EN_GOW1_WAIT_SPIN_US         GPU wait: polls left alone for this long        (default 300)
//   EN_GOW1_WAIT_SLEEP_AFTER_US  GPU wait: yield until this, then sleep          (default 4000)
//   EN_GOW1_WAIT_SLEEP_US        length of one such sleep                        (default 100)
//   EN_GOW1_QUERY_SLEEP_AFTER_US query poll run: sleep instead of yield after this; 0 = never
//                                (default 0, Gears 3's behaviour)
long EnvMicros(const char* name, long fallback) {
  const char* value = std::getenv(name);
  return value && *value ? std::atol(value) : fallback;
}

struct Tunables {
  microseconds spin{EnvMicros("EN_GOW1_WAIT_SPIN_US", 300)};
  microseconds sleep_after{EnvMicros("EN_GOW1_WAIT_SLEEP_AFTER_US", 4000)};
  microseconds sleep_for{EnvMicros("EN_GOW1_WAIT_SLEEP_US", 100)};
  microseconds query_sleep_after{EnvMicros("EN_GOW1_QUERY_SLEEP_AFTER_US", 0)};
};

const Tunables& Tune() {
  static const Tunables tunables;
  return tunables;
}

// ---- Counters ------------------------------------------------------------------------------
// Where the waiting time goes, written to stderr (logs/stdio.txt on Android) every 10 seconds:
//   gow1 waits 10.0 s: gpu <waits> waits <ms> ms (<yields> yields, <sleeps> sleeps) |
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
               "gow1 waits %.1f s: gpu %llu waits %llu ms (%llu yields, %llu sleeps) | query %llu runs %llu polls %llu ms "
               "(%llu yields, %llu sleeps)\n",
               (now_ms - last) / 1000.0, (unsigned long long)gw, (unsigned long long)(gns / 1000000),
               (unsigned long long)gy, (unsigned long long)gs, (unsigned long long)qr, (unsigned long long)qp,
               (unsigned long long)(qns / 1000000), (unsigned long long)qy, (unsigned long long)qs);
}

bool WaitHooksEnabled() {
  int state = g_wait_hooks.load(std::memory_order_relaxed);
  if (state < 0) {
    const char* value = std::getenv("EN_GOW1_WAIT_HOOKS");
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
// from the entry of the function that loops over the steps (sub_82234088).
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
// on (EN_GOW1_QUERY_SLEEP_AFTER_US) the gap that still counts as the same run grows by four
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

// The D3D library's wait for the GPU: loops over sub_82241A80 until the GPU has caught up.
REX_HOOK_RAW(sub_82234088) {
  const bool outer = !t_in_gpu_wait;
  if (outer) {
    t_in_gpu_wait = true;
    t_gpu_wait_start = Clock::now();
  }
  __imp__sub_82234088(ctx, base);
  Gow1CinematicWatchdog();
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
REX_HOOK_RAW(sub_82241A80) {
  if (t_in_gpu_wait && WaitHooksEnabled()) {
    PaceWait(Clock::now() - t_gpu_wait_start);
  }
  __imp__sub_82241A80(ctx, base);
}

// One poll of a GPU query result (called in a loop by the render thread, sub_825BA700).
REX_HOOK_RAW(sub_82242CC0) {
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
    // result is answered early. Timing each query on its own instead (the caller, sub_825BA700 here,
    // polls once and then from its wait loop; the return addresses quoted were Judgment's)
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
    // EN_GOW1_QUERY_WAIT_US changes the limit for tests (0: every poll is overdue, which shows
    // on a fast PC what a slow GPU does to the picture).
    static const std::chrono::microseconds limit = [] {
      const char* value = std::getenv("EN_GOW1_QUERY_WAIT_US");
      return std::chrono::microseconds(value ? std::atol(value) : 1000);
    }();
    if (now - wait_start >= limit) {
      rex::perf::QueryResultsOverdue().store(true, std::memory_order_relaxed);
    }
  }
  __imp__sub_82242CC0(ctx, base);
}

// ---- Occlusion results answered per object ----------------------------------------------------
// Ported 2026-11-30 from games/gow2/engine/src/perf_hooks.cpp (itself Judgment's, commit 215c033;
// needs SDK patch 0036). In Judgment and Gears 2 a query the game could not wait for was answered
// with the last result of a reused record, so objects the 360 culled were drawn anyway (Judgment
// 3,959 -> 1,616 draws, Gears 2 4,075 -> 1,351; both to 30 fps on the Thor).
//
// Gears of War's wait-for-result function is sub_825BA700 (r3 = the D3D query object, r4 = where the
// sample count goes; it polls sub_82242CC0 in a loop until the result is in). The query object of
// this older XDK is Gears 2's shifted by four bytes: +0 device, +4 type (9 = occlusion), +20 fence
// stamp of its end, +24 its sample count records, +144 their number; the device holds the fence
// address at +10768 and the current fence at +10780 (Gears 2 +10896/+10908); all read from
// sub_82242CC0. All six callers are in sub_824A8638 (return address: where the query pointer was
// loaded from, which names the object's slot):
//   0x824A879C : r3 = *(r11)              slot r11
//   0x824A88F8 : r3 = *(r11)              slot r11
//   0x824A8B58 : r3 = *(r11 + r31)        slot r11 + r31  (r11 = *(r18 + 560))
//   0x824A8BD4 : r3 = *(r11 + r10)        slot r11 + r10  (r10 = *(r18 + 572))
//   0x824A8C64 : r3 = *(r30 + r11)        slot r30 + r11  (r11 = *(r18 + 560))
//   0x824A8D48 : r3 = *(r11 + r31)        slot r11 + r31  (r11 = *(r18 + 572))
// Each read is answered with this object's own last real result (keyed by caller and slot), and the
// query read now is registered so its result becomes the object's next one; an object seen for the
// first time counts as visible. Off by default since 2026-11-30 (Dom vanished on the Thor):
// EN_GOW1_OCCLUSION=object turns it on, =record (default) keeps the game's own behaviour,
// =wait lets it wait for every result; EN_GOW1_OCCLUSION_FILE names a file whose first
// word (object|record|wait) is re-read about every 250 ms, to switch in a running game.
namespace {

enum OcclusionModeKind { kOcclusionByObject = 0, kOcclusionByRecord = 1, kOcclusionWait = 2 };

int ModeFromText(const char* value) {
  // Default record (the game's own behaviour): with answers by object, Dom vanished and objects
  // popped in and out on the Thor (owner report 2026-11-30); EN_GOW1_OCCLUSION=object to test.
  return !value || !value[0] ? kOcclusionByRecord : value[0] == 'o' ? kOcclusionByObject
                                                  : value[0] == 'w' ? kOcclusionWait
                                                                    : kOcclusionByRecord;
}

std::atomic<int> g_occlusion_mode{-1};
const char* g_mode_file = nullptr;
std::atomic<int64_t> g_mode_file_next{0};

int OcclusionMode() {
  int mode = g_occlusion_mode.load(std::memory_order_relaxed);
  if (mode < 0) {
    mode = ModeFromText(std::getenv("EN_GOW1_OCCLUSION"));
    g_mode_file = std::getenv("EN_GOW1_OCCLUSION_FILE");
    g_occlusion_mode.store(mode, std::memory_order_relaxed);
    std::fprintf(stderr, "gow1 occlusion mode %s\n",
                 mode == kOcclusionByObject ? "object" : mode == kOcclusionByRecord ? "record" : "wait");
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
          std::fprintf(stderr, "gow1 occlusion mode %s\n",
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

// Diagnosis: per caller, reads / answered with their own result / with the object's earlier one /
// unknown / not reached when read, printed to stderr every 5 s (to find a caller whose uses get lost).
constexpr uint32_t kOcclusionCallers[6] = {0x824A879C, 0x824A88F8, 0x824A8B58, 0x824A8BD4, 0x824A8C64, 0x824A8D48};
std::atomic<uint32_t> g_caller_counts[6][5];

void CountCaller(uint32_t lr, int how, bool reached) {
  for (int i = 0; i < 6; ++i) {
    if (kOcclusionCallers[i] == lr) {
      g_caller_counts[i][0].fetch_add(1, std::memory_order_relaxed);
      g_caller_counts[i][1 + how].fetch_add(1, std::memory_order_relaxed);
      if (!reached) g_caller_counts[i][4].fetch_add(1, std::memory_order_relaxed);
    }
  }
  static std::atomic<int64_t> next{0};
  const int64_t now = std::chrono::duration_cast<std::chrono::milliseconds>(
                          std::chrono::steady_clock::now().time_since_epoch()).count();
  int64_t due = next.load(std::memory_order_relaxed);
  if (now >= due && next.compare_exchange_strong(due, now + 5000) && due) {
    for (int i = 0; i < 6; ++i) {
      uint32_t c[5];
      for (int j = 0; j < 5; ++j) c[j] = g_caller_counts[i][j].exchange(0, std::memory_order_relaxed);
      if (c[0]) {
        std::fprintf(stderr, "gow1 occlusion caller %08X: %u reads, %u own, %u earlier, %u unknown, %u not reached\n",
                     kOcclusionCallers[i], c[0], c[1], c[2], c[3], c[4]);
      }
    }
  }
}

// Diagnosis for the 0036 registry's stamp matching (EN_GOW1_OCCL_TRACE=<lines>, off by default):
// per use of a query object (query, stamp), the current and completed fence at its first read,
// the completed fence at its last read before the stamp was reached, and at the first read after.
// "end gap" = stamp - completed fence at the last unreached read: roughly the fence value the
// registry sees when the use's end goes by (StampMatches wants 1..2).
void TraceFenceGap(uint32_t query, uint32_t stamp, uint32_t current, uint32_t completed, bool reached) {
  static const int limit = [] {
    const char* v = std::getenv("EN_GOW1_OCCL_TRACE");
    return v ? std::atoi(v) : 0;
  }();
  if (limit <= 0) return;
  static std::atomic<int> printed{0};
  if (printed.load(std::memory_order_relaxed) >= limit) return;
  struct Use { uint32_t stamp, first_current, first_completed, last_unreached, reads; bool done; };
  thread_local std::unordered_map<uint32_t, Use> uses;
  auto it = uses.find(query);
  if (it == uses.end() || it->second.stamp != stamp) {
    if (it != uses.end() && !it->second.done && printed.fetch_add(1) < limit) {
      const Use& o = it->second;
      std::fprintf(stderr,
                   "gow1 occl trace q %08X stamp %u: never seen reached; first read current %u (stamp-current %d) "
                   "completed %u (stamp-completed %d); last unreached completed %u (gap %d); %u reads; next stamp %u, "
                   "completed now %u\n",
                   query, o.stamp, o.first_current, static_cast<int>(o.stamp - o.first_current), o.first_completed,
                   static_cast<int>(o.stamp - o.first_completed), o.last_unreached,
                   static_cast<int>(o.stamp - o.last_unreached), o.reads, stamp, completed);
    }
    if (uses.size() > 4096) uses.clear();
    uses[query] = {stamp, current, completed, reached ? 0u : completed, 0, false};
    it = uses.find(query);
    if (reached) {
      it->second.done = true;
      if (printed.fetch_add(1) < limit)
        std::fprintf(stderr, "gow1 occl trace q %08X stamp %u: reached at first read (current %u, completed %u)\n",
                     query, stamp, current, completed);
      return;
    }
  }
  Use& u = it->second;
  ++u.reads;
  if (u.done) return;
  if (!reached) {
    u.last_unreached = completed;
    return;
  }
  u.done = true;
  if (printed.fetch_add(1) < limit)
    std::fprintf(stderr,
                 "gow1 occl trace q %08X stamp %u: first read current %u (stamp-current %d) completed %u (stamp-completed %d); "
                 "last unreached completed %u (end gap %d); reached with completed %u after %u reads\n",
                 query, stamp, u.first_current, static_cast<int>(stamp - u.first_current), u.first_completed,
                 static_cast<int>(stamp - u.first_completed), u.last_unreached,
                 static_cast<int>(stamp - u.last_unreached), completed, u.reads);
}

bool Gow1TurnActive();  // the turn-aware rule, defined with the view hook (sub_824A8638)
REX_HOOK_RAW(sub_825BA700) {
  if (OcclusionMode() != kOcclusionByObject) {
    __imp__sub_825BA700(ctx, base);
    return;
  }
  uint32_t slot;
  switch (static_cast<uint32_t>(ctx.lr)) {
    case 0x824A879C:
    case 0x824A88F8:
      slot = ctx.r11.u32;
      break;
    case 0x824A8B58:
    case 0x824A8D48:
      slot = ctx.r11.u32 + ctx.r31.u32;
      break;
    case 0x824A8BD4:
      slot = ctx.r11.u32 + ctx.r10.u32;
      break;
    case 0x824A8C64:
      slot = ctx.r30.u32 + ctx.r11.u32;
      break;
    default: {
      // For the log (EN_GOW1_OCCLUSION_MOVES): reads from callers this hook does not take get the game's own
      // answer (the GPU record as it stands). Counted per caller, to find a reader behind the Thor-only one-frame
      // light dropouts in the ch39 cutscene (2026-12-05).
      static const bool count_other = std::getenv("EN_GOW1_OCCLUSION_OTHER") != nullptr;
      if (count_other) {
        static std::mutex m;
        static std::unordered_map<uint32_t, uint32_t> other;
        static Clock::time_point next = Clock::now() + std::chrono::seconds(5);
        std::lock_guard lock(m);
        ++other[static_cast<uint32_t>(ctx.lr)];
        if (Clock::now() >= next) {
          for (const auto& [lr, n] : other) std::fprintf(stderr, "gow1 occlusion other caller %08X: %u reads in 5 s\n", lr, n);
          other.clear();
          next = Clock::now() + std::chrono::seconds(5);
        }
      }
      __imp__sub_825BA700(ctx, base);
      return;
    }
  }
  const uint32_t query = ctx.r3.u32;
  if (!query) {
    __imp__sub_825BA700(ctx, base);
    return;
  }
  const uint32_t out = ctx.r4.u32;
#ifdef REX_PERF_CINEMATIC
  // In a cutscene every object counts as visible (the owner's rule: cutscenes have to be spot on). An answer
  // carried over from the previous camera skips objects for a frame or two after a cut (Gears 2's two
  // cutscene faults, 360 clean there); cutscenes have the frame-rate headroom to draw everything.
  if (rex::perf::Cinematic()) {
    PutGuestU32(base, out, 1000);
    ctx.r3.u64 = 1;
    return;
  }
#endif
  const uint32_t count = GuestU32(base, query + 144);
  if (GuestU32(base, query + 4) != 9 || !count || count > 8) {
    __imp__sub_825BA700(ctx, base);
    return;
  }
  uint32_t records[8];
  {
    // Diagnosis (with EN_GOW1_OCCL_TRACE): the raw record addresses and the keys made from them,
    // to check the alias (0xA/0xC: no offset; 0xE: +0x1000) against the command processor's side.
    static const int trace = [] { const char* v = std::getenv("EN_GOW1_OCCL_TRACE"); return v ? std::atoi(v) : 0; }();
    static std::atomic<int> shown{0};
    if (trace > 0 && shown.fetch_add(1) < 100) {
      char text[256];
      int n = std::snprintf(text, sizeof(text), "gow1 occl records q %08X lr %08X count %u:", query,
                            static_cast<uint32_t>(ctx.lr), count);
      for (uint32_t i = 0; i < count && n < 200; ++i) {
        const uint32_t va = GuestU32(base, query + 24 + 4 * i);
        n += std::snprintf(text + n, sizeof(text) - n, " %08X->%08X", va,
                           (va & 0x1FFFFFFF) + (va >= 0xE0000000u ? 0x1000u : 0u));
      }
      std::fprintf(stderr, "%s\n", text);
    }
  }
  for (uint32_t i = 0; i < count; ++i) {
    // The 0xE0000000 range maps 4 KB further on in physical memory, where the command
    // processor sees the record.
    const uint32_t va = GuestU32(base, query + 24 + 4 * i);
    records[i] = (va & 0x1FFFFFFF) + (va >= 0xE0000000u ? 0x1000u : 0u);
  }
  bool reached = true;
  const uint32_t stamp = GuestU32(base, query + 20);
  {
    const uint32_t device = GuestU32(base, query);
    const uint32_t fence_address = GuestU32(base, device + 10768);
    static std::atomic<uint32_t> fence_registered{0};
    if (fence_address && fence_registered.exchange(fence_address) != fence_address) {
      rex::perf::OcclusionFenceSource(reinterpret_cast<const uint32_t*>(base + fence_address));
    }
    if (stamp && fence_address) {
      const uint32_t current = GuestU32(base, device + 10780);
      const uint32_t completed = GuestU32(base, fence_address);
      reached = (current - stamp) >= (current - completed);
      TraceFenceGap(query, stamp, current, completed, reached);
    }
  }
  // The two busy callers keep their queries in pooled hash-table entries (0x824A88F8: 12-byte entries,
  // query at +8, the object's key at +4; 0x824A879C: 20-byte entries, query at +16, keys at +4..+12).
  // A freed entry is reused for another object, so the entry's address alone hands one object's old
  // answer to the next (2026-11-30: Dom vanished in the prologue). The object's key is part of the tag,
  // so a reused entry starts as "not known yet" (visible) instead (2026-12-02).
  uint32_t object_key = 0;
  if (static_cast<uint32_t>(ctx.lr) == 0x824A88F8) {
    object_key = GuestU32(base, slot - 4);
  } else if (static_cast<uint32_t>(ctx.lr) == 0x824A879C) {
    object_key = GuestU32(base, slot - 12) ^ (GuestU32(base, slot - 8) * 0x9E3779B1u) ^
                 (GuestU32(base, slot - 4) * 0x85EBCA77u);
  }
  // EN_GOW1_OCCLUSION_TAG=key (test, 2026-12-04): the tag of the two keyed readers leaves the entry's address
  // out. The entries are pooled, so an object's entry moves; with the address in the tag an object that moved
  // is "not known yet", and one that moves back is answered with whatever it had when it was last there
  // (owner's play 2026-12-04: over half the reads unknown, and wrong "hidden" answers mostly from results
  // over a second old). "slot" (default) is the tag as before.
  static const bool tag_by_key = [] {
    const char* v = std::getenv("EN_GOW1_OCCLUSION_TAG");
    const bool by_key = v && v[0] == 'k';
    std::fprintf(stderr, "gow1 occlusion tag: %s\n", by_key ? "key" : "key and slot");
    return by_key;
  }();
  {
    // For the log: how often a key is read at another entry address than the time before.
    static const bool count_moves = std::getenv("EN_GOW1_OCCLUSION_MOVES") != nullptr;
    if (count_moves && object_key) {
      // Per key: the entry and the fence stamp of its last read. A key read at another entry with the SAME stamp
      // means two entries (two objects) carry that key in one frame: with TAG=key they would share answers.
      struct Last { uint32_t slot, stamp; };
      thread_local std::unordered_map<uint64_t, Last> last_slot;
      thread_local uint32_t reads = 0, moved = 0, fresh = 0, shared = 0;
      thread_local Clock::time_point next = Clock::now() + std::chrono::seconds(5);
      const uint64_t key = (static_cast<uint64_t>(static_cast<uint32_t>(ctx.lr)) << 32) | object_key;
      const uint32_t now_stamp = GuestU32(base, query + 20);
      if (last_slot.size() > 400000) last_slot.clear();
      auto [it, inserted] = last_slot.try_emplace(key, Last{slot, now_stamp});
      ++reads;
      if (inserted) ++fresh;
      else if (it->second.slot != slot) {
        ++moved;
        if (now_stamp && it->second.stamp == now_stamp) ++shared;
        it->second = Last{slot, now_stamp};
      } else {
        it->second.stamp = now_stamp;
      }
      if (Clock::now() >= next) {
        std::fprintf(stderr, "gow1 occlusion keys 5 s: %u reads, %u at another entry than last time, %u keys new, "
                     "%u at two entries in one frame\n", reads, moved, fresh, shared);
        reads = moved = fresh = shared = 0;
        next = Clock::now() + std::chrono::seconds(5);
      }
    }
  }
  const bool keyed = tag_by_key && object_key != 0;
  const uint64_t tag = (static_cast<uint64_t>(static_cast<uint32_t>(ctx.lr) ^ (keyed ? 0u : object_key)) << 32) |
                       (keyed ? object_key : slot);
  // Each use of a query object (one issue, one fence stamp) is registered once.
  thread_local std::unordered_map<uint32_t, uint32_t> registered_stamp;
  bool own = false;
  auto seen = registered_stamp.find(query);
  {
    // For the log (EN_GOW1_OCCLUSION_MOVES): the size of this map and how often it is cleared, since a clear
    // lets a re-read of a use already registered through as a new read (2026-12-04, the "lost" rise with TAG=key).
    static const bool count_map = std::getenv("EN_GOW1_OCCLUSION_MAPCOUNT") != nullptr;
    thread_local uint32_t clears = 0, repeats = 0;
    thread_local Clock::time_point next = Clock::now() + std::chrono::seconds(5);
    if (count_map) {
      if (seen != registered_stamp.end() && seen->second == stamp && stamp) ++repeats;
      if (registered_stamp.size() > 65536) ++clears;
      if (Clock::now() >= next) {
        std::fprintf(stderr, "gow1 occlusion register map 5 s: %zu query objects, %u clears, %u re-reads of a registered use\n",
                     registered_stamp.size(), clears, repeats);
        clears = repeats = 0;
        next = Clock::now() + std::chrono::seconds(5);
      }
    }
  }
  if (seen == registered_stamp.end() || seen->second != stamp || !stamp) {
    if (registered_stamp.size() > 65536) {
      registered_stamp.clear();
    }
    registered_stamp[query] = stamp;
    own = rex::perf::OcclusionQueryRegister(tag, records, count, stamp, reached);
  }
  uint32_t samples = 0;
  int how = own ? 0 : 1;
#ifdef REX_PERF_OCCLUSION_TIMELY
  // Late answers (ported from Gears 3, 2026-12-03). The game reads a query in the frame it issued it,
  // before the GPU has the result: on the Thor 85 of 19,529 reads per 5 s had their own result and
  // 14,147 were answered with the object's result of the frame before (chapter 39, 2026-12-02). An
  // object that comes into view is therefore told "hidden" for a frame or more: pop-in on whatever
  // the camera turns to. EN_GOW1_OCCLUSION_PRIMS:
  //   object  (default) answers by object as before;
  //   visible a late answer never hides: the object keeps its real count, zero becomes one sample
  //           (drawn, but dark for anything that scales with the count);
  //   auto    "visible" while the frame rate holds; when the mean frame time stays over 37 ms
  //           (27 fps) for 1.5 s, hiding comes back, carefully: a result older than 120 ms does
  //           not hide, nor does an earlier result within 3 s of a visible one. Always-visible is
  //           tried again after 6 s, doubling up to 48 s while it does not hold.
  //   careful  always hide by object, but only with a result that is fresh (under 120 ms old), never
  //           for an object seen visible in the last 3 s, and never for one coming back into view
  //           (not read for 200 ms: visible until a result from after its return is in). Thor,
  //           2026-12-03, ch54: never hiding costs 25 -> 18.6 fps roaming and 20.6 -> 17.4 standing
  //           (gow1's heavy rooms need the hidden objects culled), and auto, which drops to it
  //           above 27 fps, toggled constantly there (hiding on in 40% of the frames, 53,553 blinks).
  //   hold     careful without the return rule: an object seen visible in the last 3 s is not hidden
  //           by a late answer, nothing else changes. Gears 2 (PC, Sinkhole, draws per frame): old
  //           2,796, never-hide 6,762, hold + return 5,887, hold only 2,800, and wrongly hidden
  //           3,319 -> 458 with hold only: the game rarely re-asks about objects it believes
  //           visible, so the return rule kept hidden ones drawn for seconds.
  enum { kPrimsByObject = 0, kPrimsVisible = 1, kPrimsAuto = 2, kPrimsCareful = 3, kPrimsHold = 4 };
  static const int prims_mode = [] {
    const char* v = std::getenv("EN_GOW1_OCCLUSION_PRIMS");
    int mode = !v ? kPrimsByObject : v[0] == 'v' ? kPrimsVisible : v[0] == 'a' ? kPrimsAuto
                   : v[0] == 'c' ? kPrimsCareful : v[0] == 'h' ? kPrimsHold : kPrimsByObject;
    if (mode == kPrimsHold) {
      rex::perf::OcclusionHoldVisible(3000000);
      std::fprintf(stderr, "gow1 occlusion late answers: hold\n");
      return mode;  // careful's code path below, without the return gap
    }
    // EN_GOW1_OCCLUSION_HOLD_MS / EN_GOW1_OCCLUSION_RETURN_MS (2026-12-06, for the owner's "unhide more
    // within 28-30 fps" line search): the hold (default 3000 ms) and careful's return gap (default 200 ms).
    // A longer hold keeps recently seen objects drawn longer; a shorter gap treats more objects as coming
    // back into view (visible until a result from after their return).
    auto ms_env = [](const char* name, int64_t fallback_us) {
      const char* v = std::getenv(name);
      return v && v[0] ? static_cast<int64_t>(std::atoll(v)) * 1000 : fallback_us;
    };
    if (mode == kPrimsAuto || mode == kPrimsCareful) {
      rex::perf::OcclusionHoldVisible(ms_env("EN_GOW1_OCCLUSION_HOLD_MS", 3000000));  // 3 s, as Gears 2 and 3 use since 2026-12-03
    }
    if (mode == kPrimsCareful) {
      rex::perf::OcclusionReturnGap(ms_env("EN_GOW1_OCCLUSION_RETURN_MS", 200000));
    }
    if (mode == kPrimsAuto || mode == kPrimsCareful) {
      std::fprintf(stderr, "gow1 occlusion hold %lld ms, return gap %lld ms\n",
                   static_cast<long long>(ms_env("EN_GOW1_OCCLUSION_HOLD_MS", 3000000) / 1000),
                   static_cast<long long>(mode == kPrimsCareful ? ms_env("EN_GOW1_OCCLUSION_RETURN_MS", 200000) / 1000 : 0));
    }
    std::fprintf(stderr, "gow1 occlusion late answers: %s\n",
                 mode == kPrimsVisible ? "never hide" : mode == kPrimsAuto ? "auto"
                 : mode == kPrimsCareful ? "careful" : "by object");
    return mode;
  }();
  // Only the primitive reader gets the rules: 0x824A88F8 (one key per entry, ~27,000 reads per 5 s on
  // the Thor). 0x824A879C keys its entries by three values and sets a bit in a mask at +464 of the
  // scene object (a pair of things, light and primitive by the look of it: Gears 2/3's shadow table),
  // and the four table readers (0x824A8B58/8BD4/8C64/8D48, tables at +560 and +572) were never read in
  // any gow1 log; they all keep plain by-object answers. Such queries are nearly always "hidden" and
  // rarely re-asked, so an age rule turned them visible and drew thousands of hidden shadows (Gears 2's
  // Sinkhole: 23-25 fps down to 16-17, 2026-12-03).
  const bool primitive_reader = static_cast<uint32_t>(ctx.lr) == 0x824A88F8;
  const bool careful_rules = prims_mode == kPrimsCareful || prims_mode == kPrimsHold;
  bool hiding = prims_mode == kPrimsByObject || careful_rules || !primitive_reader;
  if (prims_mode == kPrimsAuto && primitive_reader) {
    // One render thread reads the queries, so plain statics do.
    // Reworked 2026-12-04 the way Gears 2's is (games/gow2 perf_hooks.cpp): start hiding; try "hide nothing"
    // only once the frame time has been at the 30 fps cap for 2 s (never on the timer alone); give a try up
    // after 0.6 s of slow frames; back off up to 5 min after a failed one. The first version tried on a
    // timer and toggled on 40% of the frames in chapter 54.
    static bool auto_hiding = true, trial = false;
    static Clock::time_point changed = Clock::now(), checked{}, retry_at{};
    static int backoff_s = 6, slow_checks = 0, fast_checks = 0;
    static const long slow_us = EnvMicros("EN_GOW1_OCCLUSION_AUTO_SLOW_US", 37000);
    static const long fast_us = EnvMicros("EN_GOW1_OCCLUSION_AUTO_FAST_US", 33700);
    const auto now = Clock::now();
    if (now - checked > std::chrono::milliseconds(100)) {
      checked = now;
      const auto since = now - changed;
      const long frame_us = static_cast<long>(rex::perf::FrameTimeUs());
      slow_checks = frame_us > slow_us ? slow_checks + 1 : 0;
      fast_checks = frame_us <= fast_us ? fast_checks + 1 : 0;
      if (!auto_hiding) {
        if (slow_checks >= (trial ? 6 : 15) && since > std::chrono::milliseconds(trial ? 500 : 1200)) {
          auto_hiding = true;
          changed = now;
          if (trial) {
            backoff_s = std::min(backoff_s * 2, 300);  // always-visible did not hold: try later
          }
          trial = false;
          retry_at = now + std::chrono::seconds(backoff_s);
        } else if (trial && since > std::chrono::seconds(8)) {
          trial = false;
          backoff_s = 6;
        }
      } else if (now >= retry_at && fast_checks >= 20) {
        auto_hiding = false;
        changed = now;
        trial = true;
      }
      rex::perf::OcclusionNoteHiding(auto_hiding);
    }
    hiding = auto_hiding;
  }
  bool known;
  if ((prims_mode == kPrimsAuto || careful_rules) && hiding && primitive_reader) {
    int64_t waited_us = 0;
    // Hold only: no age rule either (an old "hidden" stays hidden unless the object was seen in the
    // last 3 s); the age rule, like the return rule, kept hidden objects drawn (Gears 2/3, 2026-12-03).
    // EN_GOW1_OCCLUSION_MAX_AGE_MS (test, 2026-12-04): a result older than this does not hide, in hold and
    // in auto while it hides. Off (0) for those two; careful keeps its 120 ms.
    static const long max_age_us = EnvMicros("EN_GOW1_OCCLUSION_MAX_AGE_MS", 0) * 1000L;
    // EN_GOW1_OCCLUSION_CAREFUL_AGE_MS (test, 2026-12-07): careful's age limit, 120 ms unless set. The owner's 0509
    // play: the pop-in left is all from results under 150 ms (Prison S06: 376 under 40, 234 at 40-80, 62 at 80-150).
    static const long careful_age_us = EnvMicros("EN_GOW1_OCCLUSION_CAREFUL_AGE_MS", 120) * 1000L;
    known = rex::perf::OcclusionQueryLookupTimely(tag, &samples, 0,
                                                  prims_mode == kPrimsCareful ? careful_age_us : max_age_us, &waited_us);
    if (!known) {
      // A rule said "do not hide": drawn, with one sample when its last result was zero.
      uint32_t earlier = 0;
      if (rex::perf::OcclusionQueryLookup(tag, &earlier)) {
        samples = earlier ? earlier : 1;
        known = true;
      }
    }
  } else {
    known = rex::perf::OcclusionQueryLookup(tag, &samples);
  }
  if (!known) {
    samples = 1000;  // not known yet: visible
    how = 2;
  }
  if (primitive_reader && samples == 0 && Gow1TurnActive()) {
    samples = 1;  // turning: not hidden on the word of a late result
  }
  // EN_GOW1_OCCLUSION_PAIR_VISIBLE=1 (2026-12-06, after Judgment's per-caller finding: its shadow-table
  // reader gave nearly all wrong hides; never-hide for that caller alone cut pop-in 72-92% for ~1 fps):
  // the second reader, 0x824A879C (20-byte entries keyed by three values, a mask bit at +464; ~600 reads
  // per 5 s on the Thor against ~185,000 for the primitive reader), gets no hold or return rules, so its
  // objects are answered from 1-2-frame-late results. With this it never hides.
  static const bool pair_visible = [] { const char* v = std::getenv("EN_GOW1_OCCLUSION_PAIR_VISIBLE"); return v && v[0] == '1'; }();
  if (pair_visible && samples == 0 && static_cast<uint32_t>(ctx.lr) == 0x824A879C) {
    samples = 1;
  }
  if (!hiding && samples == 0) {
    samples = 1;
  }
  rex::perf::OcclusionNoteAnswer(tag, samples, how != 2);
  {
    // For the log: an object answered hidden for one or two uses between visible answers is a blink.
    struct Seen {
      uint32_t stamp = 0;
      uint8_t hidden_run = 0;
      bool was_visible = false;
    };
    thread_local std::unordered_map<uint64_t, Seen> seen_answers;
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
#else
  if (!rex::perf::OcclusionQueryLookup(tag, &samples)) {
    samples = 1000;  // not known yet: visible
    how = 2;
  }
#endif
  rex::perf::OcclusionTagCountRead(how);
  CountCaller(static_cast<uint32_t>(ctx.lr), how, reached);
  PutGuestU32(base, out, samples);
  ctx.r3.u64 = 1;
}

// The C runtime's exit routine (doexit: r3 exit code, r4 "quick", r5 "return to the caller").
// When it does not return to its caller it ends in KeBugCheck(0), which the host shows as "the
// title stopped with a system error" with nothing in the log saying why (seen once on the Thor
// at the prologue's loading screen, 2026-12-01). This names who asked for the exit: the caller
// and the chain of return addresses up the guest stack (back chain at the stack pointer, saved
// link register 8 bytes below the caller's frame, as in the SDK's invalid-call trap). Always on:
// it runs once, when the game is ending anyway.
REX_HOOK_RAW(sub_82A9EA68) {
  if (ctx.r5.u32 == 0) {
    char chain[16 * 9 + 1];
    size_t used = 0;
    chain[0] = 0;
    uint32_t sp = ctx.r1.u32;
    for (int frame = 0; frame < 16; ++frame) {
      if (sp < 0x10000 || sp > 0xFFFF0000u || (sp & 3)) {
        break;
      }
      const uint32_t back = GuestU32(base, sp);
      if (back <= sp || back - sp > 0x100000 || (back & 3)) {
        break;
      }
      used += static_cast<size_t>(
          std::snprintf(chain + used, sizeof(chain) - used, " %08X", GuestU32(base, back - 8)));
      sp = back;
    }
    std::fprintf(stderr,
                 "gow1 EXIT: the game called its exit routine: code %d, quick %u, called from %08X, "
                 "return addresses up the stack:%s\n",
                 static_cast<int>(ctx.r3.u32), ctx.r4.u32, static_cast<uint32_t>(ctx.lr), chain);
    std::fflush(stderr);
  }
  __imp__sub_82A9EA68(ctx, base);
}

extern "C" void en_gow1_set_wait_hooks(int enabled) {
  g_wait_hooks.store(enabled ? 1 : 0, std::memory_order_relaxed);
}

// ---- Early shaders (docs/SHADER_PLAN.md M4; ported 2026-12-01 from games/gow2) ---------------
// EN_GOW1_EARLY_SHADERS=1 hands the SDK each pixel shader's microcode when UE3 creates it (at level
// load, long before the first draw) and each bound vertex shader with its pixel shader when D3D
// binds a new vertex shader copy, so their pipeline libraries (SDK 0064, 0067, 0072) are compiled
// before the first draw. Off by default. Addresses from tools/match_functions.py against Gears 2,
// checked instruction by instruction (2026-12-01):
//   sub_825BA8C8  UE3 pixel shader constructor (Gears 2 82819608, ratio 0.84). As in Gears 2 it
//                 inlines D3D's CreatePixelShader: r3 the shader, r4 its blob; the microcode data is
//                 at blob + BE32(blob+4), BE32(blob+8) bytes, copied to physical memory; afterwards
//                 *(shader+8) is the D3D object and *(object+24) the physical copy.
//                 info = blob + BE32(blob+24); (start, size) at info are the part the GPU loads
//                 (Judgment's rule; Gears of War links an older D3D library, so this is the part to
//                 confirm with EN_GOW1_EARLY_SHADERS=log before trusting it).
//   sub_82247390  D3D's bind of a new vertex shader copy (Gears 2 829A9E30, ratio 0.90): r3 the
//                 vertex shader object, r7 the pixel shader object. Afterwards the stream 0 block is
//                 *(vs+32) + *(entry+872), *(entry+876) bytes, entry = vs + *(vs+896) (the offsets
//                 in the code are Gears 2's).
// EN_GOW1_EARLY_SHADERS=log also writes one line per hand-over to stderr.
REX_EXTERN(__imp__sub_825BA8C8);
REX_EXTERN(__imp__sub_82247390);

namespace {

int EarlyShadersMode() {
  static const int mode = [] {
    const char* v = std::getenv("EN_GOW1_EARLY_SHADERS");
    if (!v) return 0;
    return std::strcmp(v, "log") == 0 ? 2 : (v[0] == '1' ? 1 : 0);
  }();
  return mode;
}

constexpr uint32_t kEarlyShaderBytesMax = 1u << 20;

/** Seconds since the first early-shader log line (log mode only: tells boot from level loads). */
double EarlyLogSeconds() {
  static const auto t0 = std::chrono::steady_clock::now();
  return std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
}

struct EarlyPixelShader {
  uint32_t address, bytes;
  int param_gen_register;
};
std::mutex g_early_pixel_lock;
/** D3D pixel shader object -> its loaded microcode, for the bind hook. */
std::unordered_map<uint32_t, EarlyPixelShader> g_early_pixel;

}  // namespace

// --- View probe (2026-12-06, diagnostic, off unless EN_GOW1_VIEW_PROBE=<file>) -----------------------
// sub_824A8638 is the visibility pass that asks the occlusion questions (it calls the primitive reader,
// return address 0x824A88F8); r4 is its view (UE3 FViewInfo: 1288(r4) is read there). For the turn-aware
// occlusion rule the view's rotation is needed: twice a second this writes the first 2 KiB of r3's and
// r4's structs as big-endian floats to the file, so the rotation's offset can be found from a turning run.
REX_EXTERN(__imp__sub_824A8638);
// The turn-aware rule (EN_GOW1_OCCLUSION_TURN_DEG_S=<deg/s>, off unless set; 2026-12-06): what careful
// leaves is objects hidden all along that come into view as the camera turns, answered hidden for 1-2
// frames from late results. While the view rotates faster than the threshold (and EN_GOW1_OCCLUSION_
// TURN_MS after, default 300), the primitive reader answers "visible" for them. The view's rotation is
// r4+0x40 (rows of three floats at +0x40, +0x50, +0x60; found with the view probe below, PC ch45).
std::atomic<int64_t> g_turn_until_us{0};
int64_t SteadyUs() {
  return std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}
bool Gow1TurnActive() { return SteadyUs() < g_turn_until_us.load(std::memory_order_relaxed); }
void NoteViewTurn(uint8_t* base, uint32_t view) {
  static const double deg_s = [] { const char* v = std::getenv("EN_GOW1_OCCLUSION_TURN_DEG_S"); return v && v[0] ? std::atof(v) : 0.0; }();
  static const int64_t tail_us = [] { const char* v = std::getenv("EN_GOW1_OCCLUSION_TURN_MS"); return (v && v[0] ? std::atoll(v) : 300) * 1000LL; }();
  if (deg_s <= 0 || view < 0x40000000u || view >= 0xA0000000u) {
    return;
  }
  static float prev[9];
  static int64_t prev_us = 0, window_us = 0;
  static uint32_t calls = 0, turning = 0, short_gaps = 0;
  static double max_deg_s = 0;
  float r[9];
  for (int i = 0; i < 3; ++i) {
    for (int j = 0; j < 3; ++j) {
      const uint32_t w = GuestU32(base, view + 0x40 + i * 16 + j * 4);
      std::memcpy(&r[i * 3 + j], &w, 4);
    }
  }
  const int64_t now = SteadyUs();
  ++calls;
  const int64_t dt = now - prev_us;
  if (prev_us && dt < 10000) {
    ++short_gaps;  // a second view in the same frame: compare frame to frame only
  } else {
    if (prev_us && dt < 500000) {
      double tr = 0;  // trace(prev^T r) = 1 + 2 cos(angle)
      for (int k = 0; k < 9; ++k) {
        tr += static_cast<double>(prev[k]) * r[k];
      }
      const double c = std::max(-1.0, std::min(1.0, (tr - 1.0) / 2.0));
      const double speed = std::acos(c) * 57.29577951308232 * 1e6 / static_cast<double>(dt);
      max_deg_s = std::max(max_deg_s, speed);
      if (speed > deg_s) {
        ++turning;
        g_turn_until_us.store(now + tail_us, std::memory_order_relaxed);
      }
    }
    std::memcpy(prev, r, sizeof(prev));
    prev_us = now;
  }
  if (!window_us) {
    window_us = now;
  } else if (now - window_us > 5000000) {
    std::fprintf(stderr, "gow1 turn 5 s: views %u (same-frame %u), turning %u, fastest %.0f deg/s, threshold %.0f\n",
                 calls, short_gaps, turning, max_deg_s, deg_s);
    window_us = now;
    calls = turning = short_gaps = 0;
    max_deg_s = 0;
  }
}
REX_HOOK_RAW(sub_824A8638) {
  NoteViewTurn(base, ctx.r4.u32);
  static const char* probe = std::getenv("EN_GOW1_VIEW_PROBE");
  if (probe && probe[0]) {
    static std::mutex m;
    static auto last = std::chrono::steady_clock::time_point{};
    const auto now = std::chrono::steady_clock::now();
    std::lock_guard<std::mutex> hold(m);
    if (now - last > std::chrono::milliseconds(500)) {
      last = now;
      if (FILE* f = std::fopen(probe, "a")) {
        const uint32_t ptrs[2] = {ctx.r3.u32, ctx.r4.u32};
        for (int which = 0; which < 2; ++which) {
          std::fprintf(f, "%lld r%d %08X", static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(now.time_since_epoch()).count()), which + 3, ptrs[which]);
          if (ptrs[which] >= 0x40000000u && ptrs[which] < 0xA0000000u) {
            for (uint32_t off = 0; off < 2048; off += 4) {
              const uint32_t w = GuestU32(base, ptrs[which] + off);
              float v;
              std::memcpy(&v, &w, 4);
              std::fprintf(f, " %g", static_cast<double>(v));
            }
          }
          std::fprintf(f, "\n");
        }
        std::fclose(f);
      }
    }
  }
  __imp__sub_824A8638(ctx, base);
}

REX_HOOK_RAW(sub_825BA8C8) {
  if (!EarlyShadersMode()) {
    __imp__sub_825BA8C8(ctx, base);
    return;
  }
  const uint32_t self = ctx.r3.u32, blob = ctx.r4.u32;
  uint32_t load_start = 0, load_bytes = 0, magic = 0, data_offset = 0, data_bytes = 0, word24 = 0;
  // The generated parameter's register, or -1: bit 18 of the info block's third word says the
  // shader has one, bits 8-15 of the fourth which register (Judgment's rule).
  int param_gen_register = -1;
  if (blob) {
    magic = GuestU32(base, blob);
    data_offset = GuestU32(base, blob + 4);
    data_bytes = GuestU32(base, blob + 8);
    word24 = GuestU32(base, blob + 24);
    // The info block lies in the header, before the data; anything else is not this layout.
    if (word24 && word24 + 16 <= data_offset) {
      const uint32_t info = blob + word24;
      load_start = GuestU32(base, info);
      load_bytes = GuestU32(base, info + 4);
      if ((GuestU32(base, info + 8) >> 18) & 1) {
        param_gen_register = static_cast<int>((GuestU32(base, info + 12) >> 8) & 0xFF);
      }
    }
  }
  __imp__sub_825BA8C8(ctx, base);
#ifdef REX_PERF_EARLY_SHADERS
  const uint32_t object = self ? GuestU32(base, self + 8) : 0;
  const uint32_t physical = object ? GuestU32(base, object + 24) : 0;
  if (EarlyShadersMode() == 2) {
    std::fprintf(stderr,
                 "gow1 early PS t=%.1f blob %08X magic %08X data +%u %u bytes info +%u object %08X "
                 "physical %08X start %u dwords %u pg %d\n",
                 EarlyLogSeconds(), blob, magic, data_offset, data_bytes, word24, object, physical,
                 load_start, load_bytes / 4, param_gen_register);
  }
  // The loaded part must lie inside the data the constructor copied.
  if (!physical || !load_bytes || (load_bytes & 3) || load_bytes >= kEarlyShaderBytesMax ||
      load_start >= kEarlyShaderBytesMax || load_start + load_bytes > data_bytes) {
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
#else
  (void)self, (void)load_start, (void)load_bytes, (void)magic, (void)data_bytes;
#endif
}

REX_HOOK_RAW(sub_82247390) {
  const uint32_t vs = ctx.r3.u32, ps = ctx.r7.u32;
  __imp__sub_82247390(ctx, base);
#ifdef REX_PERF_EARLY_SHADERS
  if (!EarlyShadersMode() || !vs) {
    return;
  }
  const uint32_t entry = vs + GuestU32(base, vs + 896);
  const uint32_t block = GuestU32(base, vs + 32) + GuestU32(base, entry + 872);
  const uint32_t block_bytes = GuestU32(base, entry + 876);
  if (!block || !block_bytes || (block_bytes & 3) || block_bytes >= kEarlyShaderBytesMax) {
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
    std::fprintf(stderr, "gow1 early VS t=%.1f object %08X at %08X dwords %u with PS object %08X%s\n",
                 EarlyLogSeconds(), vs, block, block_bytes / 4, ps, pixel.address ? "" : " (PS not known)");
  }
#else
  (void)vs, (void)ps;
#endif
}

// ---- Cinematic signal (docs/SHADER_PLAN.md "never in cutscenes", 2026-12-02) -------------------
// A Matinee's director track taking the player's camera marks a cutscene (doors and lifts have no
// director track). Found by Judgment's string route (UInterpTrackInstDirector's vtable 820FFC40):
//   sub_8241EB20  UInterpTrackDirector::UpdateTrack (in the track vtable at 820FE928); r5 the track
//                 instance. The first update that switches the camera stores the old view target at
//                 instance+60, so a non-zero +60 after the call means "this director has the camera".
//   sub_8241EE08  UInterpTrackInstDirector::TermTrackInst (vtable entry 53, the director's only own
//                 one in this older UE3; InitTrackInst is the shared empty default); r3 the instance.
// The cutscene is on while any such instance is live. Transitions are logged ("gow1 cinematic on/off");
// with an SDK that has rex::perf::SetCinematic (REX_PERF_CINEMATIC) they are also passed on.
REX_EXTERN(__imp__sub_8241EB20);
REX_EXTERN(__imp__sub_8241EE08);
REX_EXTERN(__imp__sub_829F3B10);
REX_EXTERN(__imp__sub_825494D0);
REX_EXTERN(__imp__sub_82458A88);

// sub_82458A88 is not an error function, as first thought (2026-12-05): it runs the queue of pending game
// commands (list at 0x82FED778), calling each one's virtual slot 1 and then slot 0 with r4 = 0 (execute, then
// release). The game calls it routinely; the line below is printed in every run. Before calling through, print
// what its first arguments point at. Only pointers into the heap or the image are read.
namespace {
std::string GuestText(const uint8_t* base, uint32_t address) {
  const bool readable = (address >= 0x40000000u && address < 0x80000000u) || (address >= 0x82000000u && address < 0x84000000u);
  if (!readable) return {};
  // A heap-range value need not be committed memory (2026-12-05, PC: r7 = 0x45525800 at a start-up call faulted
  // here and took the game down): ask the host which bytes can be read before touching any.
  size_t length = 0;
  rex::memory::PageAccess access = rex::memory::PageAccess::kNoAccess;
  if (!rex::memory::QueryProtect(const_cast<uint8_t*>(base + address), length, access) ||
      (static_cast<uint8_t>(access) & static_cast<uint8_t>(rex::memory::PageAccess::kReadOnly)) == 0) {
    return {};
  }
  const uint32_t limit = static_cast<uint32_t>(std::min<size_t>(length, 480));
  std::string wide, narrow;
  for (uint32_t i = 0; 2 * i + 1 < limit; ++i) {  // UTF-16 BE
    const uint16_t c = static_cast<uint16_t>(base[address + 2 * i] << 8 | base[address + 2 * i + 1]);
    if (!c) break;
    wide += (c >= 32 && c < 127) ? static_cast<char>(c) : '?';
  }
  for (uint32_t i = 0; i < limit && i < 240; ++i) {  // or plain 8-bit
    const uint8_t c = base[address + i];
    if (!c) break;
    narrow += (c >= 32 && c < 127) ? static_cast<char>(c) : '?';
  }
  return wide.size() >= narrow.size() ? wide : narrow;
}
}  // namespace

// It is in fact the rendering thread's whole loop (guest thread F800007C; called once, from 82458BD0, and
// returns only at shutdown): the game thread writes commands into a ring buffer (0x82FED778: +0 start,
// +8 write pointer, +12 end, +20 read pointer) and this loop executes each one through its vtable slot 1
// (returns the command's size), releases it through slot 0, and moves the read pointer on.
//
// The crash "Invalid call to <x> from lr 0x82458B14" on F800007C (Thor 2026-12-07 x = 0x41201880,
// 2026-12-10 x = 0x49018880, a player's Adreno 750 on 0.6.3 packs 1211 x = 0x82104344; frames always
// 82458BD0 / 8244EA60 / 82C05474; never on the PC) is that execute call reading a "vtable" that is data:
// the slot's bytes from the ring's previous lap. The Xbox loop reads the write pointer and then the
// command with no barrier between them, which an in-order Xenon core and an x86 never reorder but an ARM
// core may: it sees the new write pointer and the old command bytes. Likewise the read pointer is stored
// with nothing ordering it after the command's reads, so the writer may reuse the slot too early.
//
// This replaces the loop with the same steps in C++ (same calls, same return addresses for the logs)
// plus an acquire fence after the write pointer is read and a release fence before the read pointer is
// stored. Nothing else changes.
REX_EXTERN(sub_82C02F30);
REX_EXTERN(sub_829F4538);
REX_EXTERN(sub_82458948);
REX_EXTERN(sub_825665E8);
REX_EXTERN(sub_82C03D80);

REX_HOOK_RAW(sub_82458A88) {
  constexpr uint32_t kRunning = 0x82FDAF9C;   // lwz -20580(lis -32002): loop while non-zero
  constexpr uint32_t kRing = 0x82FED778;      // lis -32001, addi -10376
  constexpr uint32_t kCheck = 0x82FD86C8;     // lwz -31032(lis -32002)
  constexpr uint32_t kCheckObj = 0x82FDAFA8;  // lwz -20568(lis -32002)
  std::fprintf(stderr, "gow1 render loop: started from %08X (ring with ordering fences)\n",
               static_cast<uint32_t>(ctx.lr));
  std::fflush(stderr);

  const uint32_t caller_sp = ctx.r1.u32;  // stwu r1,-144(r1)
  ctx.r1.u32 = caller_sp - 144;
  PutGuestU32(base, ctx.r1.u32, caller_sp);
  const auto leave = [&] { ctx.r1.u32 = caller_sp; };
  const auto call_slot = [&](uint32_t object, uint32_t offset, uint32_t return_to) {
    const uint32_t target = GuestU32(base, GuestU32(base, object) + offset);
    ctx.ctr.u64 = target;
    ctx.lr = return_to;
    rex::ppc::ResolveFunction(target)(ctx, base);
  };

  if (GuestU32(base, kRunning) == 0) return leave();
  for (;;) {
    // loc_82458AB8: execute what the game thread has written.
    for (;;) {
      const uint32_t write = GuestU32(base, kRing + 8);
      const uint32_t end = GuestU32(base, kRing + 12);
      std::atomic_thread_fence(std::memory_order_acquire);  // added: command bytes no older than `write`
      if (!(write > end) && GuestU32(base, kRing + 20) == end) {
        if (write >= end) break;
        PutGuestU32(base, kRing + 20, GuestU32(base, kRing + 0));  // wrap
      }
      const uint32_t command = GuestU32(base, kRing + 20);  // loc_82458AE4
      if (command == write) break;
      ctx.r3.u64 = command;
      call_slot(command, 4, 0x82458B14);  // execute; r3 = size
      const uint32_t size = ctx.r3.u32;
      ctx.r3.u64 = command;
      ctx.r4.u64 = 0;
      call_slot(command, 0, 0x82458B30);  // release
      std::atomic_thread_fence(std::memory_order_release);  // added: done with the slot before handing it back
      PutGuestU32(base, kRing + 20, GuestU32(base, kRing + 20) + size);
    }
    // loc_82458B40
    bool fail = false;
    if (GuestU32(base, kCheck) != 0) {
      PutGuestU32(base, kCheck, 1);
      const uint32_t object = GuestU32(base, kCheckObj);
      if (object == 0) {
        fail = true;
      } else {
        ctx.lr = 0x82458B64;
        sub_82C02F30(ctx, base);
        const uint32_t first = ctx.r3.u32;
        ctx.r3.u64 = GuestU32(base, kCheckObj);
        call_slot(ctx.r3.u32, 20, 0x82458B80);
        if (first == ctx.r3.u32) {
          fail = true;
        } else {
          ctx.r3.s64 = -1;
          ctx.lr = 0x82458B90;
          sub_829F4538(ctx, base);
        }
      }
    }
    if (fail) {  // loc_82458BB0
      ctx.lr = 0x82458BB4;
      sub_825665E8(ctx, base);
      ctx.r3.s64 = 0;
      ctx.lr = 0x82458BBC;
      sub_82C03D80(ctx, base);
      return leave();
    }
    ctx.r3.s64 = 0;  // loc_82458B90
    ctx.lr = 0x82458B98;
    sub_829F4538(ctx, base);
    ctx.lr = 0x82458B9C;
    sub_82458948(ctx, base);
    if (GuestU32(base, kRunning) == 0) return leave();
  }
}

// Bink's open (sub_82EA9F20: r3 a file name or, with BINKFROMMEMORY 0x04000000 in the flags r4, the movie's data;
// it reads the 44-byte header from r3 first). A movie texture whose data is empty reaches it from the command
// queue (sub_8222E6D0 -> sub_8222D250, mode 2, flags 0x04004400) with r3 = 0, and the header copy reads guest
// address 0: a player's 0.6.2 Thor, New Campaign on a first run, SIGSEGV every time (2026-12-10). Return 0, Bink's
// own "could not open" answer, which sub_8222D250 already handles (it tidies up and reports failure): that movie
// does not play instead of the game ending. Logged once per call site.
REX_EXTERN(__imp__sub_82EA9F20);
REX_HOOK_RAW(sub_82EA9F20) {
  const uint32_t data = ctx.r3.u32;
  const uint32_t flags = ctx.r4.u32;
  if ((flags & 0x04000000u) && data < 0x10000u) {
    static std::mutex lock;
    static std::unordered_set<uint32_t> told;
    std::lock_guard<std::mutex> hold(lock);
    if (told.insert(static_cast<uint32_t>(ctx.lr)).second) {
      std::fprintf(stderr, "gow1 movie: open from memory with no data (%08X, flags %08X) from %08X; not played\n",
                   data, flags, static_cast<uint32_t>(ctx.lr));
      std::fflush(stderr);
    }
    ctx.r3.u64 = 0;
    return;
  }
  __imp__sub_82EA9F20(ctx, base);
}

namespace {
std::mutex g_cinematic_lock;
std::unordered_map<uint32_t, int> g_cinematic_instances;
// A map change can tear a Matinee down without TermTrackInst (Judgment saw it at the title screen):
// while on, the GPU wait checks that some director still updates; after a second without one the
// set is cleared and the cutscene is off (it comes back on at the next update if it still runs).
std::atomic<bool> g_cinematic_on{false};
std::atomic<int64_t> g_cinematic_last_update{0};
constexpr int64_t kCinematicStaleNs = 1000000000;

int64_t NowNs() {
  return std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now().time_since_epoch()).count();
}

void CinematicChanged(bool on, uint32_t instance) {
  const std::time_t now = std::time(nullptr);
  char stamp[16] = "";
  std::strftime(stamp, sizeof(stamp), "%H:%M:%S", std::localtime(&now));
  std::fprintf(stderr, "%s gow1 cinematic %s (director instance %08X%s)\n", stamp, on ? "on" : "off",
               instance, !on && !instance ? ", no director update for 1 s" : "");
  g_cinematic_on.store(on, std::memory_order_relaxed);
#ifdef REX_PERF_CINEMATIC
  rex::perf::SetCinematic(on);
#endif
}
}  // namespace

REX_HOOK_RAW(sub_8241EB20) {
  const uint32_t instance = ctx.r5.u32;
  __imp__sub_8241EB20(ctx, base);
  if (!instance || !GuestU32(base, instance + 60)) {
    return;
  }
  g_cinematic_last_update.store(NowNs(), std::memory_order_relaxed);
  bool first = false;
  {
    std::lock_guard<std::mutex> hold(g_cinematic_lock);
    if (g_cinematic_instances.emplace(instance, 1).second) {
      first = g_cinematic_instances.size() == 1;
    }
  }
  if (first) {
    CinematicChanged(true, instance);
  }
}

REX_HOOK_RAW(sub_8241EE08) {
  const uint32_t instance = ctx.r3.u32;
  __imp__sub_8241EE08(ctx, base);
  bool last = false;
  {
    std::lock_guard<std::mutex> hold(g_cinematic_lock);
    last = g_cinematic_instances.erase(instance) && g_cinematic_instances.empty();
  }
  if (last) {
    CinematicChanged(false, instance);
  }
}

// --- Motion blur (owner, 2026-12-04: off everywhere, cutscenes included: "yep go for it") -------------
//
// Gears of War's motion blur is the MotionBlurEffect in its post-process chain (WarfarePostProcessEffects:
// MaxVelocity 0.8, MotionBlurAmount 0.3, CameraRotationThreshold 45; class table 0x8212CA78). Its last
// virtual, sub_825494D0, is CreateSceneProxy(this = r3, post-process settings = r4): the game itself
// returns no proxy (r3 = 0) when the settings' motion blur flag is clear, and then the blur pass is not
// drawn. Doing the same here turns the blur off without touching any other pass. PC check 2026-12-04
// (chapter 45, turning): MotionBlurAmount 3 smears the picture, 0 leaves it sharp.
// EN_GOW1_MOTION_BLUR: "off" (default), "cinematic" (the game's blur while a cutscene plays, by the
// director-track signal above: the launcher's optional "Cinematic motion blur"), "game" (untouched).
namespace {
enum class Gow1Blur { kOff, kCinematic, kGame };
Gow1Blur Gow1BlurMode() {
  static const Gow1Blur mode = [] {
    const char* v = std::getenv("EN_GOW1_MOTION_BLUR");
    const Gow1Blur m = v && std::strcmp(v, "game") == 0        ? Gow1Blur::kGame
                       : v && std::strcmp(v, "cinematic") == 0 ? Gow1Blur::kCinematic
                                                               : Gow1Blur::kOff;
    std::fprintf(stderr, "gow1 motion blur: %s\n",
                 m == Gow1Blur::kGame ? "game" : m == Gow1Blur::kCinematic ? "cutscenes only" : "off");
    return m;
  }();
  return mode;
}
}  // namespace

REX_HOOK_RAW(sub_825494D0) {
  const Gow1Blur mode = Gow1BlurMode();
  if (mode == Gow1Blur::kOff ||
      (mode == Gow1Blur::kCinematic && !g_cinematic_on.load(std::memory_order_relaxed))) {
    ctx.r3.u64 = 0;  // no motion blur proxy: the pass is not drawn this frame
    return;
  }
  __imp__sub_825494D0(ctx, base);
}

void Gow1CinematicWatchdog() {
  if (!g_cinematic_on.load(std::memory_order_relaxed) ||
      NowNs() - g_cinematic_last_update.load(std::memory_order_relaxed) < kCinematicStaleNs) {
    return;
  }
  bool was = false;
  {
    std::lock_guard<std::mutex> hold(g_cinematic_lock);
    was = !g_cinematic_instances.empty();
    g_cinematic_instances.clear();
  }
  if (was) {
    CinematicChanged(false, 0);
  }
}

// --- Where the player is, for the SDK's "EN frames 5 s" line (rex::perf::SetPlace) ---------------
//
// Gears of War's shipping build keeps no LoadMap text to find its LoadMap by, so the place comes
// from the files it opens: sub_829F3B10 is the game's CreateFileA (path in r3, the call to
// RtlInitAnsiString then NtCreateFile). Every map change opens the map's persistent package
// ("...\sp_factoryinterior_p.xxx"; streamed sections such as SP_Factory_Drill_Script have no "_p"),
// and that name becomes the place. The SDK adds the last package opened of any kind, so the line
// reads "sp_factoryinterior_p / SP_Factory_Drill_Script". The checkpoint number and chapter name
// follow from the map and section (docs/GOW1_NOTES.md, checkpoint table).
// --- Achievement progress for the launcher (frontend/GAME-CONTRACT.md: achievements/<TITLEID>/progress.json) ---
//
// Gears of War keeps its counters in the profile's title settings, which the runtime stores in
// <user_root>/4D5307D5/profile/User/63E83FFF (first 1000 bytes) and 63E83FFE (the rest): a big-endian
// count, then per entry the byte 2, the id, the byte 1 and the value (host Gow1Profile.java). The ids
// are the constants of the game's WarProfileSettings class (WarfareGame.xxx): 80-91 the COG tags
// found per area (Prison, Embry, House, Tomb, Ephyra, Kryll, Viaducts, Factory, Caves, EBA, Drive,
// Tyro; the ECogTag list has three tags in each of ten areas, 30 in all, Viaducts and Drive are
// obsolete), 396 ActiveReloadCounts, 398 ClusterLuckCount. The "all acts on a difficulty"
// achievements count the act achievements of that difficulty already unlocked (the runtime's
// <user_root>/achievements/4D5307D5.toml). Co-op and ranked versus counters are left out: they cannot
// move without online play. A thread looks at the three files every 3 s (a stat each) and rewrites
// progress.json, through a temporary file, only when its text changes.
namespace {
struct ProgressRule {
  int achievement;
  int need;
};

std::vector<int32_t> ReadProfileValue(const std::filesystem::path& folder, std::unordered_map<int32_t, int32_t>& out) {
  std::string blob;
  for (const char* name : {"63E83FFF", "63E83FFE"}) {
    std::ifstream in(folder / name, std::ios::binary);
    if (!in) return {};
    blob.append(std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>());
  }
  const auto be32 = [&](size_t at) {
    return static_cast<int32_t>((uint32_t(uint8_t(blob[at])) << 24) | (uint32_t(uint8_t(blob[at + 1])) << 16) |
                                (uint32_t(uint8_t(blob[at + 2])) << 8) | uint32_t(uint8_t(blob[at + 3])));
  };
  if (blob.size() < 4) return {};
  const int32_t count = be32(0);
  if (count < 0 || 4 + size_t(count) * 10 > blob.size()) return {};
  for (int32_t i = 0; i < count; ++i) {
    const size_t at = 4 + size_t(i) * 10;
    out[be32(at + 1)] = be32(at + 6);
  }
  return {count};
}

std::set<int> ReadUnlocked(const std::filesystem::path& toml) {
  // [unlocked] keys are achievement ids: `12 = { filetime = ... }`, `"12" = ...` or `[unlocked.12]`.
  std::set<int> ids;
  std::ifstream in(toml);
  std::string line;
  bool in_table = false;
  while (std::getline(in, line)) {
    const size_t s = line.find_first_not_of(" \t");
    if (s == std::string::npos) continue;
    std::string_view v(line);
    v.remove_prefix(s);
    if (v.front() == '[') {
      in_table = v.rfind("[unlocked]", 0) == 0;
      if (v.rfind("[unlocked.", 0) == 0) {
        v.remove_prefix(10);
        if (!v.empty() && v.front() == '"') v.remove_prefix(1);
        if (!v.empty() && std::isdigit(static_cast<unsigned char>(v.front()))) ids.insert(std::atoi(std::string(v).c_str()));
      }
      continue;
    }
    if (!in_table) continue;
    if (v.front() == '"') v.remove_prefix(1);
    if (!v.empty() && std::isdigit(static_cast<unsigned char>(v.front()))) ids.insert(std::atoi(std::string(v).c_str()));
  }
  return ids;
}

// --- Collectibles and where the player is, for the launcher's finder (frontend/GAME-CONTRACT.md) ---
//
// collectibles.json: the COG tags this profile has, numbered as the launcher's list
// (frontend/assets/collectibles/gow1.json). The game's ECogTag list (WarfareGame.xxx) runs Prison,
// Embry, House, Tomb, Ephyra, Kryll, three obsolete Viaducts slots, Factory, Caves, EBA, three
// obsolete Drive slots, Tyro, three tags each; GiveCogTag keeps tag n as bit n % 3 of profile setting
// 80 + n / 3. The launcher's 30 are that list without the obsolete slots, in the same order: each map's
// WarCrimsonOmenPickupFactory TagIDs (disc, 2026-12-09) follow the levels' order (Factory_P 21 then
// FactoryInterior 22-23; EBA 27, EBA_RiverWalk 28, Adams 29) and the path through each map.
//
// status.json: act and chapter from the checkpoint save (user/B13EBABEBABEBABE/4D5307D5/00000001/
// default_checkpoint.sav/<profile>), which names its level and WarCheckpoint actor. The disc's
// WarGame/Checkpoints/chapter37..69.sav name the checkpoint each chapter starts at (table below); any
// other checkpoint save carries its chapter number itself (CheckpointOf). What was seen is kept in
// cache/gow1-checkpoint-chapters.txt so a later session's Continue finds it. "{}" while the map open is
// not a campaign map (title, menus).
namespace {
const int kTagAreaId[] = {80, 81, 82, 83, 84, 85, 87, 88, 89, 91};  // the ten areas with tags, list order

std::atomic<int> g_in_campaign{-1};  // -1 unknown, 0 menus, 1 an SP_ map; set by the place hook

struct ChapterStart {
  const char* checkpoint;  // "<level lowercase>/<checkpoint actor>"
  int number;              // the game's chapter number, 37..69
};
const ChapterStart kChapterStarts[] = {
    {"sp_prison_p/WarCheckpoint_0", 37},           {"sp_embry_p/WarCheckpoint_0", 38},
    {"sp_embry_scripting_03/WarCheckpoint_2", 39}, {"sp_embry_scripting_05/WarCheckpoint_0", 40},
    {"sp_hos_p/WarCheckpoint_21", 41},             {"sp_hos_p/WarCheckpoint_12", 42},
    {"sp_hos_p/WarCheckpoint_5", 43},              {"sp_tomb_p/WarCheckpoint_0", 44},
    {"sp_ephyrastreets_p/WarCheckpoint_8", 45},    {"sp_ephyrastreets_p/WarCheckpoint_2", 46},
    {"sp_ephyrastreets_p/WarCheckpoint_0", 47},    {"sp_oldephyra_p/WarCheckpoint_1", 48},
    {"sp_oldephyra_s02river_s/WarCheckpoint_3", 49}, {"sp_oldephyra_s04spotlight_s3/WarCheckpoint_0", 50},
    {"sp_oldephyra_s06gasstation_s/WarCheckpoint_1", 51}, {"sp_viaducts_p/WarCheckpoint_1", 52},
    {"sp_factory_p/WarCheckpoint_0", 53},          {"sp_factoryinterior_p/WarCheckpoint_3", 54},
    {"sp_factoryinterior_p/WarCheckpoint_5", 55},  {"sp_factoryinterior_p/WarCheckpoint_9", 56},
    {"sp_caves_p/WarCheckpoint_4", 57},            {"sp_caves_scripting_3/WarCheckpoint_0", 58},
    {"sp_caves_p/WarCheckpoint_1", 59},            {"sp_eba_p/WarCheckpoint_0", 60},
    {"sp_eba_riverwalk_p/WarCheckpoint_1", 61},    {"sp_eba_riverwalk_p/WarCheckpoint_2", 62},
    {"sp_eba_riverwalk_p/WarCheckpoint_4", 63},    {"sp_adams_p/WarCheckpoint_8", 64},
    {"sp_adams_p/WarCheckpoint_7", 65},            {"sp_station_p/WarCheckpoint_1", 66},
    {"sp_tyro_p/WarCheckpoint_0", 67},             {"sp_tyro_p/WarCheckpoint_9", 68},
    {"sp_alamo_p/WarCheckpoint_0", 69},
};

// The game's chapter number (37..69) as the launcher's act and chapter.
std::pair<int, int> ActChapter(int n) {
  static const int first[] = {37, 45, 53, 60, 67, 70};
  for (int a = 0; a < 5; ++a) {
    if (n >= first[a] && n < first[a + 1]) return {a + 1, n - first[a] + 1};
  }
  return {0, 0};
}

bool WriteFileAtomically(const std::filesystem::path& file, const std::string& text) {
  std::error_code ec;
  std::filesystem::create_directories(file.parent_path(), ec);
  const auto temp = file.parent_path() / (file.filename().string() + ".part");
  {
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out) return false;
    out << text;
    if (!out) return false;
  }
  std::filesystem::rename(temp, file, ec);
  return !ec;
}

std::string CollectiblesText(std::unordered_map<int32_t, int32_t>& v) {
  std::ostringstream json;
  json << "{\"found\": [";
  bool first = true;
  for (int a = 0; a < 10; ++a) {
    const uint32_t bits = static_cast<uint32_t>(v.count(kTagAreaId[a]) ? v[kTagAreaId[a]] : 0);
    for (int b = 0; b < 3; ++b) {
      if (bits & (1u << b)) {
        json << (first ? "" : ", ") << "\"" << a * 3 + b + 1 << "\"";
        first = false;
      }
    }
  }
  json << "]}\n";
  return json.str();
}

// "<level lowercase>/<checkpoint actor>" from a checkpoint save, or "" (the level is the length-prefixed
// string "<level>.TheWorld.PersistentLevel.WarCheckpoint_<n>").
std::string CheckpointOf(const std::filesystem::path& save, int* chapter_word = nullptr) {
  std::ifstream in(save, std::ios::binary);
  const std::string blob((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
  // The save's second big-endian word is the game's chapter number (37..69): equal to NN in every disc
  // chapterNN.sav, and 37/38/45 in mid-chapter saves of the Prison, Embry Scripting_01 and Ephyra
  // streets. At a chapter's own start checkpoint reached in play it still names the chapter before
  // (sp_embry_p WarCheckpoint_0 saved with 37), so the chapter-start table wins over it.
  if (chapter_word) {
    *chapter_word = 0;
    if (blob.size() >= 8) {
      const int n = (uint8_t(blob[4]) << 24) | (uint8_t(blob[5]) << 16) | (uint8_t(blob[6]) << 8) | uint8_t(blob[7]);
      if (n >= 37 && n <= 69) *chapter_word = n;
    }
  }
  static const std::string kMid = ".TheWorld.PersistentLevel.";
  const size_t mid = blob.find(kMid);
  if (mid == std::string::npos) return {};
  size_t end = mid + kMid.size();
  while (end < blob.size() && blob[end] != 0) ++end;
  for (size_t s = mid; s >= 4 && mid - s < 64; --s) {  // the level starts where the length before it fits
    const uint32_t len = (uint32_t(uint8_t(blob[s - 4])) << 24) | (uint32_t(uint8_t(blob[s - 3])) << 16) |
                         (uint32_t(uint8_t(blob[s - 2])) << 8) | uint32_t(uint8_t(blob[s - 1]));
    if (len == end - s + 1) {
      std::string level = blob.substr(s, mid - s);
      for (char& c : level) c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
      return level + "/" + blob.substr(mid + kMid.size(), end - mid - kMid.size());
    }
  }
  return {};
}

struct WhereState {
  std::unordered_map<std::string, int> seen;  // checkpoint -> chapter, kept in the cache file
  std::string checkpoint;                     // the last checkpoint read
  int chapter = 0;                            // 37..69, 0 unknown
  std::string last_text;
  bool loaded = false;
};

void WriteWhereOnce(const std::filesystem::path& user_root, WhereState& st) {
  const auto game = user_root.parent_path();
  const auto memo = game / "cache" / "gow1-checkpoint-chapters.txt";
  if (!st.loaded) {
    st.loaded = true;
    std::ifstream in(memo);
    std::string key;
    int n = 0;
    while (in >> key >> n) st.seen[key] = n;
  }
  const int campaign = g_in_campaign.load(std::memory_order_relaxed);
  if (campaign == 1) {
    std::error_code ec;
    const auto folder = user_root / "B13EBABEBABEBABE" / "4D5307D5" / "00000001" / "default_checkpoint.sav";
    std::filesystem::path newest;
    std::filesystem::file_time_type newest_t{};
    for (const auto& e : std::filesystem::directory_iterator(folder, ec)) {
      if (e.is_regular_file(ec) && (newest.empty() || e.last_write_time(ec) > newest_t)) {
        newest = e.path();
        newest_t = e.last_write_time(ec);
      }
    }
    int word = 0;
    const std::string cp = newest.empty() ? std::string() : CheckpointOf(newest, &word);
    if (!cp.empty() && cp != st.checkpoint) {
      const bool follows = !st.checkpoint.empty() && st.chapter;  // reached in play after a known one
      st.checkpoint = cp;
      int n = 0;
      for (const auto& s : kChapterStarts) {
        if (cp == s.checkpoint) n = s.number;
      }
      if (!n) n = word;  // the save's own chapter number: any mid-chapter checkpoint, first time seen
      if (!n && st.seen.count(cp)) n = st.seen[cp];
      if (!n && follows) n = st.chapter;
      if (n) {
        st.chapter = n;
        if (!st.seen.count(cp) || st.seen[cp] != n) {
          st.seen[cp] = n;
          std::ostringstream out;
          for (const auto& [k, c] : st.seen) out << k << " " << c << "\n";
          WriteFileAtomically(memo, out.str());
        }
      }
    }
  }
  std::string text = "{}\n";
  if (campaign == 1 && st.chapter) {
    const auto [act, chapter] = ActChapter(st.chapter);
    text = "{\"act\": " + std::to_string(act) + ", \"chapter\": " + std::to_string(chapter) + "}\n";
  }
  if (campaign == -1 || text == st.last_text) return;
  if (WriteFileAtomically(game / "status.json", text)) {
    st.last_text = text;
    std::fprintf(stderr, "gow1 status: %s", text.c_str());
  }
}
}  // namespace

std::filesystem::file_time_type StampOf(const std::filesystem::path& p) {
  std::error_code ec;
  const auto t = std::filesystem::last_write_time(p, ec);
  return ec ? std::filesystem::file_time_type{} : t;
}

void WriteProgressOnce(const std::filesystem::path& user_root, std::string& last_text, std::string& last_found) {
  const auto profile = user_root / "4D5307D5" / "profile" / "User";
  const auto unlocked = ReadUnlocked(user_root / "achievements" / "4D5307D5.toml");
  std::unordered_map<int32_t, int32_t> v;
  if (ReadProfileValue(profile, v).empty()) return;  // no profile yet (first start before any save)
  if (const std::string found = CollectiblesText(v); found != last_found &&
      WriteFileAtomically(std::filesystem::absolute(user_root).parent_path() / "collectibles.json", found)) {
    last_found = found;
    std::fprintf(stderr, "gow1 collectibles: %s", found.c_str());
  }
  int tags = 0;
  for (int id = 80; id <= 91; ++id) {
    const uint32_t bits = static_cast<uint32_t>(v.count(id) ? v[id] : 0) & 7u;  // three tags per area
    tags += (bits & 1) + ((bits >> 1) & 1) + ((bits >> 2) & 1);
  }
  const auto counter = [&](int32_t id) { return v.count(id) ? std::max<int32_t>(0, v[id]) : 0; };
  const auto acts = [&](int first) {
    int n = 0;
    for (int a = first; a < first + 5; ++a) n += unlocked.count(a) ? 1 : 0;
    return n;
  };
  const std::pair<ProgressRule, int> rows[] = {
      {{22, 30}, std::min(tags, 30)},           // For the Fallen: all COG tags
      // Zen and the Art of Reloading: 25 perfect active reloads. ActiveReloadCounts packs two counts in 16-bit
      // halves (a real profile on the Thor, 2026-12-04: 0x00010002). The total is taken as the low half, the
      // larger of the two; the high half, presumably the best run for "5 in a row", is not shown.
      {{26, 25}, std::min(counter(396) & 0xFFFF, 25)},
      {{28, 10}, std::min(counter(398), 10)},   // Clusterluck: 3 at once, 10 times
      {{7, 5}, acts(2)},                        // Mercenary: acts 1-5 on Casual (achievements 2-6)
      {{13, 5}, acts(8)},                       // Soldier: Hardcore (8-12)
      {{19, 5}, acts(14)},                      // Commando: Insane (14-18)
  };
  std::ostringstream json;
  json << "{";
  bool first = true;
  for (const auto& [rule, have] : rows) {
    if (unlocked.count(rule.achievement)) continue;  // only locked achievements get a bar
    json << (first ? "" : ", ") << "\"" << rule.achievement << "\": {\"have\": " << have << ", \"need\": " << rule.need << "}";
    first = false;
  }
  json << "}\n";
  if (json.str() == last_text) return;
  const auto folder = std::filesystem::absolute(user_root).parent_path() / "achievements" / "4D5307D5";
  std::error_code ec;
  std::filesystem::create_directories(folder, ec);
  const auto temp = folder / "progress.json.part";
  {
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out) return;
    out << json.str();
  }
  std::filesystem::rename(temp, folder / "progress.json", ec);
  if (!ec) {
    last_text = json.str();
    std::fprintf(stderr, "gow1 achievement progress: %s", last_text.c_str());
  }
}

void StartProgressWatch() {
  static std::once_flag once;
  std::call_once(once, [] {
    std::thread([] {
      const std::filesystem::path user_root = std::filesystem::absolute(REX_PATHS().user_root.Get());
      const std::filesystem::path watched[] = {user_root / "4D5307D5" / "profile" / "User" / "63E83FFF",
                                               user_root / "4D5307D5" / "profile" / "User" / "63E83FFE",
                                               user_root / "achievements" / "4D5307D5.toml"};
      std::filesystem::file_time_type seen[3] = {};
      std::string last_text, last_found;
      WhereState where;
      bool started = false;
      for (;;) {
        bool changed = !started;
        for (int i = 0; i < 3; ++i) {
          const auto t = StampOf(watched[i]);
          if (t != seen[i]) {
            seen[i] = t;
            changed = true;
          }
        }
        if (changed) {
          started = true;
          WriteProgressOnce(user_root, last_text, last_found);
        }
        WriteWhereOnce(user_root, where);
        std::this_thread::sleep_for(std::chrono::seconds(3));
      }
    }).detach();
  });
}
}  // namespace

REX_HOOK_RAW(sub_829F3B10) {
  StartProgressWatch();
  if (const uint32_t path = ctx.r3.u32) {
    char name[64];  // the file name after the last separator
    size_t n = 0;
    for (size_t i = 0; i < 260; ++i) {
      const char c = static_cast<char>(base[path + i]);
      if (!c) {
        break;
      }
      if (c == '\\' || c == '/' || c == ':') {
        n = 0;
      } else if (n < sizeof(name) - 1) {
        name[n++] = c;
      }
    }
    name[n] = 0;
    const std::string_view file(name, n);
    const auto ends_with = [&](std::string_view tail) {
      if (file.size() < tail.size()) return false;
      for (size_t i = 0; i < tail.size(); ++i) {
        if (std::tolower(static_cast<unsigned char>(file[file.size() - tail.size() + i])) != tail[i]) return false;
      }
      return true;
    };
    if (file.size() > 6 && file.size() <= 48 + 4 && ends_with("_p.xxx")) {
      rex::perf::SetPlace(file.substr(0, file.size() - 4));
      const bool sp = (file[0] == 's' || file[0] == 'S') && (file[1] == 'p' || file[1] == 'P') && file[2] == '_';
      g_in_campaign.store(sp ? 1 : 0, std::memory_order_relaxed);  // campaign maps are SP_*_P; title, menus, versus are not
    }
  }
  __imp__sub_829F3B10(ctx, base);
}


// --- Second local player switch (off by default; 2026-12-22, renamed 2026-12-23) ------------------------
// Gears of War's Versus > Local (split-screen) refuses to start unless two players are signed in, and the
// SDK signs in only user index 0. EN_GOW1_SECOND_PLAYER=1 makes the game's sign-in-state wrapper
// (sub_829F3860, a tail call to XamUserGetSigninState) also answer "signed in locally" for user index 1.
// The host is meant to set it only when the launcher's Split-screen setting is on for Gears 1. With it on
// a local Versus match starts and plays on the PC (Raven Down, 2026-12-23). Only this check is faked:
// user 1 has no XUID, name or profile, and co-op campaign with it on is not checked yet.
REX_EXTERN(__imp__sub_829F3860);
REX_HOOK_RAW(sub_829F3860) {
  static const bool fake = [] {
    const char* v = std::getenv("EN_GOW1_SECOND_PLAYER");
    const bool on = v && v[0] == '1';
    if (on) std::fprintf(stderr, "gow1: second player switch on: user 1 reported as signed in\n");
    return on;
  }();
  if (fake && ctx.r3.u32 == 1) {
    ctx.r3.u64 = 1;  // eXUserSigninState_SignedInLocally
    return;
  }
  __imp__sub_829F3860(ctx, base);
}