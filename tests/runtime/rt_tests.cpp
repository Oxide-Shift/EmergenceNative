// Emergence Native game-free runtime tests (GPL-3.0-only, original).
//
// Exercises the patched rexglue base library on the device, with no game data:
//   platform  Android init interface, API level, host page size
//   memory    shared-memory aliases, fixed views, protection at 4 KiB / 16 KiB / 64 KiB, 4 GiB base
//   fault     access-violation and illegal-instruction recovery, NEON state across a fault
//   fiber     AArch64 fiber switching: callee-saved GPR/FP registers, stack alignment, FPCR,
//             C++ exceptions, unwinding and a fault on a fiber stack
//   atomics   contended counters, big-endian guest-style compare-exchange through two aliases,
//             store-buffer ordering litmus (seq_cst must hold; relaxed is reported)
//   threads   start/stop, exit, create-suspended, suspend/resume, user callbacks, events, churn
//
// Each group runs in its own forked child, so a crash in one group is reported and the
// others still run. Output is plain text: one [PASS]/[FAIL]/[INFO] line per check and a
// summary. Exit code is the number of failed or crashed groups.
//
// Usage: rt_tests [--only GROUP] [--no-fork]

#include <atomic>
#include <chrono>
#include <cinttypes>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <string>
#include <thread>
#include <vector>

#include <fcntl.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <unistd.h>
#include <unwind.h>

#include <rex/memory/virtual_memory.h>
#include <rex/platform.h>
#include <rex/platform/android.h>
#include <rex/platform/exception_handler.h>
#include <rex/platform/sync.h>
#include <rex/platform/thread.h>

using namespace std::chrono_literals;
namespace mem = rex::memory;
namespace plat = rex::platform;

namespace {

int g_failures = 0;
const char* g_group = "";

void Line(const char* tag, const char* name, const char* fmt, va_list args) {
  char detail[512];
  vsnprintf(detail, sizeof(detail), fmt, args);
  printf("[%s] %s.%s%s%s\n", tag, g_group, name, detail[0] ? ": " : "", detail);
  fflush(stdout);
}

__attribute__((format(printf, 3, 4))) bool Check(bool ok, const char* name, const char* fmt, ...) {
  va_list args;
  va_start(args, fmt);
  Line(ok ? "PASS" : "FAIL", name, fmt, args);
  va_end(args);
  if (!ok) {
    ++g_failures;
  }
  return ok;
}

bool Check(bool ok, const char* name) {
  return Check(ok, name, "%s", "");
}

__attribute__((format(printf, 2, 3))) void Info(const char* name, const char* fmt, ...) {
  va_list args;
  va_start(args, fmt);
  Line("INFO", name, fmt, args);
  va_end(args);
}

u8* AsBytes(void* p) {
  return static_cast<u8*>(p);
}

// ---------------------------------------------------------------------------------------------
// platform
// ---------------------------------------------------------------------------------------------

void TestPlatform() {
  const int api = rex::GetAndroidAPILevel();
  Check(api >= 30, "api_level", "device API %d (apps require 30)", api);
  const size_t page = mem::GetPageSize();
  Check(page == static_cast<size_t>(sysconf(_SC_PAGESIZE)), "page_size_agrees", "%zu", page);
  Info("host_page_size", "%zu bytes (%s)", page,
       page == 4096 ? "matches the 4 KiB guest page" : "LARGER than the 4 KiB guest page");
  Check(mem::GetAllocationGranularity() == page, "allocation_granularity", "%zu",
        mem::GetAllocationGranularity());
  Check(!rex::IsAndroidPlatformInitialized(), "not_initialized_at_start");
  Check(rex::InitializeAndroidPlatform(), "initialize");
  Check(rex::InitializeAndroidPlatform(), "initialize_nested");
  rex::ShutdownAndroidPlatform();
  Check(rex::IsAndroidPlatformInitialized(), "still_initialized_after_one_shutdown");
  rex::ShutdownAndroidPlatform();
  Check(!rex::IsAndroidPlatformInitialized(), "shut_down_after_last_user");
  Check(rex::InitializeAndroidPlatform(), "reinitialize");
  rex::ShutdownAndroidPlatform();
  Info("logical_processors", "%u", plat::GetLogicalProcessorCount());
}

// ---------------------------------------------------------------------------------------------
// memory
// ---------------------------------------------------------------------------------------------

void TestMemory() {
  if (!Check(rex::InitializeAndroidPlatform(), "initialize")) {
    return;
  }
  const size_t page = mem::GetPageSize();
  constexpr size_t kSize = size_t{1} << 20;  // a multiple of 4 KiB, 16 KiB and 64 KiB
  const auto name = mem::CreateFileMappingName("en_rt_");
  const auto handle = mem::CreateFileMappingHandle(name, kSize, mem::PageAccess::kReadWrite, true);
  if (!Check(handle != mem::kFileMappingHandleInvalid, "create_shared_memory", "1 MiB")) {
    return;
  }

  // Two views of the same object must alias.
  u8* a = AsBytes(mem::MapFileView(handle, nullptr, kSize, mem::PageAccess::kReadWrite, 0));
  u8* b = AsBytes(mem::MapFileView(handle, nullptr, kSize, mem::PageAccess::kReadWrite, 0));
  if (!Check(a && b && a != b, "two_views", "%p %p", a, b)) {
    return;
  }
  a[0] = 0x5A;
  a[kSize - 1] = 0xA5;
  Check(b[0] == 0x5A && b[kSize - 1] == 0xA5, "alias_whole_view");
  u8* c = AsBytes(mem::MapFileView(handle, nullptr, kSize / 2, mem::PageAccess::kReadWrite, kSize / 2));
  if (Check(c != nullptr, "offset_view")) {
    c[0] = 0x77;
    Check(a[kSize / 2] == 0x77, "alias_offset_view");
  }

  // The guest address space is a reservation with shared views placed inside it at fixed
  // addresses. Reserve, then replace parts of the reservation with views.
  constexpr size_t kReserve = size_t{16} << 20;
  u8* reserved = AsBytes(mem::AllocFixed(nullptr, kReserve, mem::AllocationType::kReserve,
                                         mem::PageAccess::kNoAccess));
  if (!Check(reserved != nullptr, "reserve_16MiB")) {
    return;
  }
  u8* f1 = AsBytes(mem::MapFileView(handle, reserved + (4 << 20), kSize, mem::PageAccess::kReadWrite, 0));
  u8* f2 = AsBytes(mem::MapFileView(handle, reserved + (8 << 20), kSize, mem::PageAccess::kReadOnly, 0));
  if (!Check(f1 == reserved + (4 << 20) && f2 == reserved + (8 << 20), "fixed_views_in_reservation")) {
    return;
  }
  f1[123] = 0x42;
  Check(f2[123] == 0x42, "alias_fixed_views");

  size_t length = 0;
  mem::PageAccess access = mem::PageAccess::kNoAccess;
  Check(mem::QueryProtect(f2, length, access) && access == mem::PageAccess::kReadOnly,
        "query_read_only_view", "access %u length %zu", static_cast<unsigned>(access), length);
  Check(mem::QueryProtect(reserved, length, access) && access == mem::PageAccess::kNoAccess,
        "query_reserved", "access %u length %zu", static_cast<unsigned>(access), length);

  // Protection is per view: making one view read-only leaves its alias writable.
  mem::PageAccess old_access = mem::PageAccess::kNoAccess;
  Check(mem::Protect(f1, 65536, mem::PageAccess::kReadOnly, &old_access) &&
            old_access == mem::PageAccess::kReadWrite,
        "protect_reports_old_access", "old %u", static_cast<unsigned>(old_access));
  a[5] = 0x11;
  Check(f1[5] == 0x11, "alias_still_writable_through_other_view");
  Check(mem::Protect(f1, 65536, mem::PageAccess::kReadWrite), "protect_restore");

  // 64 KiB (Xbox 360 large page) granularity always fits the host page.
  Check(mem::Protect(f1 + 65536, 65536, mem::PageAccess::kNoAccess), "protect_64KiB_block");
  Check(mem::QueryProtect(f1 + 65536, length, access) && access == mem::PageAccess::kNoAccess &&
            length == 65536,
        "query_64KiB_block", "length %zu", length);
  mem::Protect(f1 + 65536, 65536, mem::PageAccess::kReadWrite);

  // 4 KiB guest pages. Exact on a 4 KiB host; impossible on a 16 KiB host.
  const bool sub = mem::Protect(f1 + 4096, 4096, mem::PageAccess::kNoAccess);
  if (page == 4096) {
    Check(sub, "protect_4KiB_guest_page");
    bool q0 = mem::QueryProtect(f1, length, access) && access == mem::PageAccess::kReadWrite && length == 4096;
    bool q1 = mem::QueryProtect(f1 + 4096, length, access) && access == mem::PageAccess::kNoAccess && length == 4096;
    bool q2 = mem::QueryProtect(f1 + 8192, length, access) && access == mem::PageAccess::kReadWrite;
    Check(q0 && q1 && q2, "4KiB_neighbours_unaffected", "%d %d %d", q0, q1, q2);
    f1[4095] = 1;
    f1[8192] = 2;
    Check(a[4095] == 1 && a[8192] == 2, "4KiB_neighbours_writable");
  } else {
    Info("protect_4KiB_guest_page",
         "host page is %zu: a 4 KiB sub-page request returned %s. Guest 4 KiB protection must be "
         "emulated (rounded to the host page) on this device.",
         page, sub ? "true (the kernel widened it)" : "false");
    Check(mem::Protect(f1 + page, page, mem::PageAccess::kNoAccess), "protect_one_host_page");
    mem::Protect(f1 + page, page, mem::PageAccess::kReadWrite);
  }
  mem::Protect(f1, 65536, mem::PageAccess::kReadWrite);

  // Views must also map at offsets that are 4 KiB multiples but not host-page multiples only
  // when the host page is 4 KiB; report the rule on this device.
  u8* odd = AsBytes(mem::MapFileView(handle, nullptr, 4096, mem::PageAccess::kReadWrite, 4096));
  if (page == 4096) {
    Check(odd != nullptr, "view_at_4KiB_file_offset");
  } else {
    Check(odd == nullptr, "view_at_4KiB_file_offset_rejected", "host page %zu", page);
  }
  if (odd) {
    mem::UnmapFileView(handle, odd, 4096);
  }

  // The generated code addresses guest memory from a fixed 4 GiB host base.
  constexpr u64 kGuestBase = UINT64_C(0x100000000);
  constexpr u64 kGuestSpan = UINT64_C(0x100000000);
  void* guest = mem::AllocFixed(reinterpret_cast<void*>(kGuestBase), kGuestSpan,
                                mem::AllocationType::kReserve, mem::PageAccess::kNoAccess);
  Check(guest == reinterpret_cast<void*>(kGuestBase), "reserve_4GiB_at_0x100000000", "got %p", guest);
  if (guest) {
    void* view = mem::MapFileView(handle, AsBytes(guest) + UINT64_C(0x82000000), kSize,
                                  mem::PageAccess::kReadWrite, 0);
    if (Check(view == AsBytes(guest) + UINT64_C(0x82000000), "view_at_guest_0x82000000")) {
      AsBytes(view)[0] = 0x99;
      Check(a[0] == 0x99, "alias_guest_view");
    }
    Check(mem::DeallocFixed(guest, kGuestSpan, mem::DeallocationType::kRelease), "release_4GiB");
  }

  Check(mem::UnmapFileView(handle, a, kSize) && mem::UnmapFileView(handle, b, kSize), "unmap_views");
  mem::DeallocFixed(reserved, kReserve, mem::DeallocationType::kRelease);
  mem::CloseFileMappingHandle(handle, name);
  rex::ShutdownAndroidPlatform();
}

// ---------------------------------------------------------------------------------------------
// fault recovery
// ---------------------------------------------------------------------------------------------

struct FaultState {
  u8* region = nullptr;
  size_t region_size = 0;
  size_t page = 0;
  std::atomic<int> access_faults{0};
  std::atomic<int> illegal_faults{0};
  std::atomic<u64> last_address{0};
  std::atomic<int> last_operation{-1};
  std::atomic<bool> skip_illegal{false};
};
FaultState g_fault;

bool FaultHandler(plat::Exception* ex, void* data) {
  auto* state = static_cast<FaultState*>(data);
  if (ex->GetCode() == plat::Exception::Code::kAccessViolation) {
    const u64 address = ex->GetFaultAddress();
    const u64 begin = reinterpret_cast<u64>(state->region);
    if (address < begin || address >= begin + state->region_size) {
      return false;
    }
    state->last_address.store(address);
    state->last_operation.store(static_cast<int>(ex->GetAccessViolationOperation()));
    state->access_faults.fetch_add(1);
    void* page_start = reinterpret_cast<void*>(address & ~static_cast<u64>(state->page - 1));
    return mem::Protect(page_start, state->page, mem::PageAccess::kReadWrite);
  }
  if (ex->GetCode() == plat::Exception::Code::kIllegalInstruction && state->skip_illegal.load()) {
    state->illegal_faults.fetch_add(1);
    ex->SetResumePC(ex->GetPC() + 4);
    return true;
  }
  return false;
}

__attribute__((noinline)) void FaultingStore(volatile u8* p, u8 value) {
  *p = value;
}
__attribute__((noinline)) u8 FaultingLoad(const volatile u8* p) {
  return *p;
}

// Loads v16-v31, takes a write fault, then stores v16-v31 again: the signal frame must restore
// the whole NEON state when the handler resumes the instruction.
__attribute__((noinline)) void FaultWithNeonState(u8* fault_address, const u8* in, u8* out) {
  __asm__ volatile(
      "ldp q16, q17, [%[in], #0]\n"
      "ldp q18, q19, [%[in], #32]\n"
      "ldp q20, q21, [%[in], #64]\n"
      "ldp q22, q23, [%[in], #96]\n"
      "ldp q24, q25, [%[in], #128]\n"
      "ldp q26, q27, [%[in], #160]\n"
      "ldp q28, q29, [%[in], #192]\n"
      "ldp q30, q31, [%[in], #224]\n"
      "mov w9, #0x3C\n"
      "strb w9, [%[addr]]\n"
      "stp q16, q17, [%[out], #0]\n"
      "stp q18, q19, [%[out], #32]\n"
      "stp q20, q21, [%[out], #64]\n"
      "stp q22, q23, [%[out], #96]\n"
      "stp q24, q25, [%[out], #128]\n"
      "stp q26, q27, [%[out], #160]\n"
      "stp q28, q29, [%[out], #192]\n"
      "stp q30, q31, [%[out], #224]\n"
      :
      : [in] "r"(in), [out] "r"(out), [addr] "r"(fault_address)
      : "x9", "v16", "v17", "v18", "v19", "v20", "v21", "v22", "v23", "v24", "v25", "v26", "v27",
        "v28", "v29", "v30", "v31", "memory");
}

bool SetUpFaultRegion() {
  g_fault.page = mem::GetPageSize();
  g_fault.region_size = g_fault.page * 8;
  g_fault.region = AsBytes(mem::AllocFixed(nullptr, g_fault.region_size,
                                           mem::AllocationType::kReserveCommit,
                                           mem::PageAccess::kNoAccess));
  return g_fault.region != nullptr;
}

void TestFault() {
  if (!Check(rex::InitializeAndroidPlatform(), "initialize") || !Check(SetUpFaultRegion(), "region")) {
    return;
  }
  plat::ExceptionHandler::Install(FaultHandler, &g_fault);
  const size_t page = g_fault.page;

  u8* w = g_fault.region + page + 17;
  FaultingStore(w, 0xAB);
  Check(g_fault.access_faults.load() == 1 && *w == 0xAB, "write_fault_recovered", "faults %d",
        g_fault.access_faults.load());
  Check(g_fault.last_address.load() == reinterpret_cast<u64>(w), "write_fault_address_exact",
        "%#" PRIx64 " expected %p", g_fault.last_address.load(), w);
  Check(g_fault.last_operation.load() == static_cast<int>(plat::Exception::AccessViolationOperation::kWrite),
        "write_fault_classified_as_write", "operation %d", g_fault.last_operation.load());
  FaultingStore(w, 0xCD);
  Check(g_fault.access_faults.load() == 1, "no_second_fault_after_unprotect");

  const u8* r = g_fault.region + 3 * page + 5;
  const u8 value = FaultingLoad(r);
  Check(g_fault.access_faults.load() == 2 && value == 0, "read_fault_recovered", "faults %d value %u",
        g_fault.access_faults.load(), value);
  Check(g_fault.last_operation.load() == static_cast<int>(plat::Exception::AccessViolationOperation::kRead),
        "read_fault_classified_as_read", "operation %d", g_fault.last_operation.load());

  // Re-protect and fault again: write-watch style use (protect, fault, unprotect) must repeat.
  int before = g_fault.access_faults.load();
  bool all = true;
  for (int i = 0; i < 200; ++i) {
    mem::Protect(g_fault.region + 5 * page, page, mem::PageAccess::kReadOnly);
    FaultingStore(g_fault.region + 5 * page + (i % 64), static_cast<u8>(i));
    all = all && g_fault.region[5 * page + (i % 64)] == static_cast<u8>(i);
  }
  Check(all && g_fault.access_faults.load() - before == 200, "repeated_write_watch_faults", "%d of 200",
        g_fault.access_faults.load() - before);

  alignas(16) u8 in[256];
  alignas(16) u8 out[256];
  for (int i = 0; i < 256; ++i) {
    in[i] = static_cast<u8>(i * 7 + 3);
    out[i] = 0;
  }
  before = g_fault.access_faults.load();
  FaultWithNeonState(g_fault.region + 6 * page + 1, in, out);
  Check(g_fault.access_faults.load() == before + 1 && g_fault.region[6 * page + 1] == 0x3C,
        "neon_fault_taken");
  Check(memcmp(in, out, sizeof(in)) == 0, "neon_v16_v31_preserved_across_fault");

  g_fault.skip_illegal.store(true);
  volatile int marker = 1;
  __asm__ volatile(".inst 0x00000000\n");  // udf #0
  marker = 2;
  g_fault.skip_illegal.store(false);
  Check(g_fault.illegal_faults.load() == 1 && marker == 2, "illegal_instruction_skipped");

  // A fault on another thread goes through the same process-wide handler.
  before = g_fault.access_faults.load();
  mem::Protect(g_fault.region + 7 * page, page, mem::PageAccess::kNoAccess);
  std::thread other([page] { FaultingStore(g_fault.region + 7 * page, 0x5E); });
  other.join();
  Check(g_fault.access_faults.load() == before + 1 && g_fault.region[7 * page] == 0x5E,
        "fault_on_second_thread_recovered");

  plat::ExceptionHandler::Uninstall(FaultHandler, &g_fault);
  mem::DeallocFixed(g_fault.region, g_fault.region_size, mem::DeallocationType::kRelease);
  rex::ShutdownAndroidPlatform();
}

// ---------------------------------------------------------------------------------------------
// fibers
// ---------------------------------------------------------------------------------------------

extern "C" {
// Loads x19-x28 and d8-d15 from `in`, calls fn(arg) (which switches fibers), then writes the
// same registers and the stack pointer to `out`. Saves and restores the caller's values, as the
// AAPCS64 requires of any function that uses callee-saved registers.
void en_fiber_probe(void (*fn)(void*), void* arg, const u64* in, u64* out);
}
__asm__(
    ".text\n"
    ".p2align 2\n"
    ".globl en_fiber_probe\n"
    ".type en_fiber_probe, %function\n"
    "en_fiber_probe:\n"
    "  stp x29, x30, [sp, #-176]!\n"
    "  mov x29, sp\n"
    "  stp x19, x20, [sp, #16]\n"
    "  stp x21, x22, [sp, #32]\n"
    "  stp x23, x24, [sp, #48]\n"
    "  stp x25, x26, [sp, #64]\n"
    "  stp x27, x28, [sp, #80]\n"
    "  stp d8, d9, [sp, #96]\n"
    "  stp d10, d11, [sp, #112]\n"
    "  stp d12, d13, [sp, #128]\n"
    "  stp d14, d15, [sp, #144]\n"
    "  str x3, [sp, #160]\n"
    "  mov x9, x0\n"
    "  mov x10, x1\n"
    "  ldp x19, x20, [x2, #0]\n"
    "  ldp x21, x22, [x2, #16]\n"
    "  ldp x23, x24, [x2, #32]\n"
    "  ldp x25, x26, [x2, #48]\n"
    "  ldp x27, x28, [x2, #64]\n"
    "  ldp d8, d9, [x2, #80]\n"
    "  ldp d10, d11, [x2, #96]\n"
    "  ldp d12, d13, [x2, #112]\n"
    "  ldp d14, d15, [x2, #128]\n"
    "  mov x0, x10\n"
    "  blr x9\n"
    "  ldr x3, [sp, #160]\n"
    "  stp x19, x20, [x3, #0]\n"
    "  stp x21, x22, [x3, #16]\n"
    "  stp x23, x24, [x3, #32]\n"
    "  stp x25, x26, [x3, #48]\n"
    "  stp x27, x28, [x3, #64]\n"
    "  stp d8, d9, [x3, #80]\n"
    "  stp d10, d11, [x3, #96]\n"
    "  stp d12, d13, [x3, #112]\n"
    "  stp d14, d15, [x3, #128]\n"
    "  mov x9, sp\n"
    "  str x9, [x3, #144]\n"
    "  ldp x19, x20, [sp, #16]\n"
    "  ldp x21, x22, [sp, #32]\n"
    "  ldp x23, x24, [sp, #48]\n"
    "  ldp x25, x26, [sp, #64]\n"
    "  ldp x27, x28, [sp, #80]\n"
    "  ldp d8, d9, [sp, #96]\n"
    "  ldp d10, d11, [sp, #112]\n"
    "  ldp d12, d13, [sp, #128]\n"
    "  ldp d14, d15, [sp, #144]\n"
    "  ldp x29, x30, [sp], #176\n"
    "  ret\n"
    ".size en_fiber_probe, .-en_fiber_probe\n");

constexpr int kProbeRegisters = 18;  // x19-x28, d8-d15
constexpr int kFiberRounds = 20000;

u64 ReadFpcr() {
  u64 value;
  __asm__ volatile("mrs %0, fpcr" : "=r"(value));
  return value;
}
void WriteFpcr(u64 value) {
  __asm__ volatile("msr fpcr, %0" : : "r"(value));
}
__attribute__((noinline)) u64 ReadSp() {
  u64 value;
  __asm__ volatile("mov %0, sp" : "=r"(value));
  return value;
}

struct FiberSlot {
  int id = 0;
  plat::Fiber* self = nullptr;
  plat::Fiber* next = nullptr;
  plat::Fiber* main = nullptr;
  int rounds = 0;
  int switches = 0;
  int register_mismatches = 0;
  int sp_misaligned = 0;
  int current_mismatches = 0;
  u64 entry_sp = 0;
  bool finished = false;
};

void SwitchThunk(void* target) {
  plat::Fiber::SwitchTo(static_cast<plat::Fiber*>(target));
}

void ProbeSwitch(FiberSlot* slot, plat::Fiber* target, int round) {
  u64 in[kProbeRegisters];
  u64 out[kProbeRegisters + 1] = {};
  for (int i = 0; i < kProbeRegisters; ++i) {
    in[i] = (static_cast<u64>(slot->id) << 56) ^ (static_cast<u64>(round) << 20) ^
            (UINT64_C(0x0123456789ABCDEF) * static_cast<u64>(i + 1));
  }
  en_fiber_probe(SwitchThunk, target, in, out);
  for (int i = 0; i < kProbeRegisters; ++i) {
    if (in[i] != out[i]) {
      ++slot->register_mismatches;
    }
  }
  if (out[kProbeRegisters] & 15) {
    ++slot->sp_misaligned;
  }
  if (plat::Fiber::GetCurrent() != slot->self) {
    ++slot->current_mismatches;
  }
  ++slot->switches;
}

void PingPongBody(void* arg) {
  auto* slot = static_cast<FiberSlot*>(arg);
  slot->entry_sp = ReadSp();
  for (int round = 0; round < slot->rounds; ++round) {
    ProbeSwitch(slot, slot->next, round);
  }
  slot->finished = true;
  for (;;) {
    plat::Fiber::SwitchTo(slot->main);  // a fiber entry must never return
  }
}

struct FiberExtras {
  plat::Fiber* main = nullptr;
  u64 fpcr_seen = 0;
  bool exception_caught = false;
  int unwind_frames = -1;
  bool deep_stack_ok = false;
  bool fault_ok = false;
};

_Unwind_Reason_Code CountFrame(struct _Unwind_Context*, void* argument) {
  int* count = static_cast<int*>(argument);
  return ++*count >= 256 ? _URC_END_OF_STACK : _URC_NO_REASON;
}

__attribute__((noinline)) u32 Recurse(int depth, volatile u8* sink) {
  volatile u8 block[1024];
  block[0] = static_cast<u8>(depth);
  block[1023] = static_cast<u8>(depth >> 8);
  u32 sum = block[0] + block[1023];
  if (depth > 0) {
    sum += Recurse(depth - 1, block);
  }
  *sink = static_cast<u8>(sum);
  return sum;
}

void ExtrasBody(void* arg) {
  auto* extras = static_cast<FiberExtras*>(arg);
  extras->fpcr_seen = ReadFpcr();
  WriteFpcr((ReadFpcr() & ~(UINT64_C(3) << 22)) | (UINT64_C(2) << 22));  // round toward minus infinity
  try {
    throw 42;
  } catch (int value) {
    extras->exception_caught = value == 42;
  }
  int frames = 0;
  _Unwind_Backtrace(CountFrame, &frames);
  extras->unwind_frames = frames;
  volatile u8 sink = 0;
  extras->deep_stack_ok = Recurse(200, &sink) > 0;  // about 256 KiB of a 1 MiB fiber stack
  const int before = g_fault.access_faults.load();
  mem::Protect(g_fault.region, g_fault.page, mem::PageAccess::kNoAccess);
  FaultingStore(g_fault.region + 9, 0x66);
  extras->fault_ok = g_fault.access_faults.load() == before + 1 && g_fault.region[9] == 0x66;
  for (;;) {
    plat::Fiber::SwitchTo(extras->main);
  }
}

void TestFiber() {
  if (!Check(rex::InitializeAndroidPlatform(), "initialize")) {
    return;
  }
  Check(plat::Fiber::GetCurrent() == nullptr, "no_current_fiber_before_convert");
  plat::Fiber* main_fiber = plat::Fiber::ConvertCurrentThread();
  if (!Check(main_fiber != nullptr && plat::Fiber::GetCurrent() == main_fiber, "convert_thread")) {
    return;
  }
  FiberSlot a, b, m;
  a.id = 1;
  b.id = 2;
  m.id = 3;
  a.rounds = b.rounds = kFiberRounds;
  a.main = b.main = main_fiber;
  a.self = plat::Fiber::Create(256 * 1024, PingPongBody, &a);
  b.self = plat::Fiber::Create(256 * 1024, PingPongBody, &b);
  m.self = main_fiber;
  if (!Check(a.self && b.self, "create_fibers")) {
    return;
  }
  a.next = b.self;
  b.next = a.self;

  const auto start = std::chrono::steady_clock::now();
  ProbeSwitch(&m, a.self, 0);  // returns when fiber A has finished its rounds
  const auto elapsed = std::chrono::steady_clock::now() - start;
  const int total = a.switches + b.switches + m.switches;
  Check(a.finished && a.switches == kFiberRounds, "ping_pong_completed", "A %d B %d switches",
        a.switches, b.switches);
  Check(a.register_mismatches == 0 && b.register_mismatches == 0 && m.register_mismatches == 0,
        "x19_x28_d8_d15_preserved", "mismatches A %d B %d main %d over %d switches",
        a.register_mismatches, b.register_mismatches, m.register_mismatches, total);
  Check((a.entry_sp & 15) == 0 && (b.entry_sp & 15) == 0, "entry_stack_16_byte_aligned",
        "A %#" PRIx64 " B %#" PRIx64, a.entry_sp, b.entry_sp);
  Check(a.sp_misaligned == 0 && b.sp_misaligned == 0 && m.sp_misaligned == 0, "stack_aligned_after_switch");
  Check(a.current_mismatches == 0 && b.current_mismatches == 0 && m.current_mismatches == 0,
        "get_current_tracks_switches");
  Info("switch_cost", "%.0f ns per switch",
       std::chrono::duration<double, std::nano>(elapsed).count() / (total ? total : 1));

  // FPCR (rounding mode) is thread state on AArch64. Report whether a switch carries it over.
  FiberExtras extras;
  extras.main = main_fiber;
  bool region = SetUpFaultRegion();
  plat::ExceptionHandler::Install(FaultHandler, &g_fault);
  plat::Fiber* e = plat::Fiber::Create(1024 * 1024, ExtrasBody, &extras);
  const u64 fpcr_before = ReadFpcr();
  WriteFpcr((fpcr_before & ~(UINT64_C(3) << 22)) | (UINT64_C(3) << 22));  // round toward zero
  const u64 fpcr_set = ReadFpcr();
  plat::Fiber::SwitchTo(e);
  const u64 fpcr_after = ReadFpcr();
  WriteFpcr(fpcr_before);
  // Each fiber keeps its own FPCR: the new fiber starts with the mode in effect when it was
  // created (before main changed it), and main gets its own mode back although the fiber
  // changed the rounding mode before switching away.
  Check(extras.fpcr_seen == fpcr_before, "new_fiber_starts_with_creation_fpcr",
        "created under %#" PRIx64 ", saw %#" PRIx64, fpcr_before, extras.fpcr_seen);
  Check(fpcr_after == fpcr_set, "fpcr_restored_after_switch_back", "set %#" PRIx64 ", after %#" PRIx64,
        fpcr_set, fpcr_after);
  Check(extras.exception_caught, "cpp_exception_inside_fiber");
  Check(extras.unwind_frames > 0 && extras.unwind_frames < 256, "unwind_terminates_on_fiber_stack",
        "%d frames", extras.unwind_frames);
  Check(extras.deep_stack_ok, "deep_recursion_on_fiber_stack");
  Check(region && extras.fault_ok, "fault_recovered_on_fiber_stack");
  plat::ExceptionHandler::Uninstall(FaultHandler, &g_fault);

  // The page just below a 256 KiB fiber stack must be inaccessible, so an overflow faults.
  {
    const size_t page = mem::GetPageSize();
    const u64 top = (a.entry_sp + page - 1) & ~static_cast<u64>(page - 1);
    size_t length = 0;
    mem::PageAccess access = mem::PageAccess::kReadWrite;
    const bool queried = mem::QueryProtect(reinterpret_cast<void*>(top - 256 * 1024 - 1), length, access);
    Check(queried && access == mem::PageAccess::kNoAccess, "guard_page_below_fiber_stack", "access %u",
          static_cast<unsigned>(access));
  }

  a.self->Destroy();
  b.self->Destroy();
  e->Destroy();
  main_fiber->Destroy();
  Check(plat::Fiber::GetCurrent() == nullptr, "thread_fiber_destroyed");
  rex::ShutdownAndroidPlatform();
}

// ---------------------------------------------------------------------------------------------
// atomics and ordering
// ---------------------------------------------------------------------------------------------

void TestAtomics() {
  if (!Check(rex::InitializeAndroidPlatform(), "initialize")) {
    return;
  }
  constexpr int kThreads = 8;
  constexpr int kIterations = 200000;

  std::atomic<u64> counter{0};
  {
    std::vector<std::thread> threads;
    for (int t = 0; t < kThreads; ++t) {
      threads.emplace_back([&] {
        for (int i = 0; i < kIterations; ++i) {
          counter.fetch_add(1, std::memory_order_relaxed);
        }
      });
    }
    for (auto& t : threads) {
      t.join();
    }
  }
  Check(counter.load() == static_cast<u64>(kThreads) * kIterations, "contended_fetch_add", "%" PRIu64,
        counter.load());

  // Guest-style update: a big-endian u32 in shared guest memory, changed with compare-exchange
  // (what lwarx/stwcx. become). Half the threads use one alias of the page, half the other.
  const auto name = mem::CreateFileMappingName("en_rt_atomic_");
  const size_t size = 65536;
  const auto handle = mem::CreateFileMappingHandle(name, size, mem::PageAccess::kReadWrite, true);
  u32* alias_a = static_cast<u32*>(mem::MapFileView(handle, nullptr, size, mem::PageAccess::kReadWrite, 0));
  u32* alias_b = static_cast<u32*>(mem::MapFileView(handle, nullptr, size, mem::PageAccess::kReadWrite, 0));
  if (Check(alias_a && alias_b && alias_a != alias_b, "alias_views")) {
    *alias_a = 0;
    std::vector<std::thread> threads;
    for (int t = 0; t < kThreads; ++t) {
      u32* word = (t & 1) ? alias_a : alias_b;
      threads.emplace_back([word] {
        for (int i = 0; i < kIterations / 4; ++i) {
          u32 expected = __atomic_load_n(word, __ATOMIC_RELAXED);
          for (;;) {
            const u32 desired = __builtin_bswap32(__builtin_bswap32(expected) + 1);
            if (__atomic_compare_exchange_n(word, &expected, desired, true, __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST)) {
              break;
            }
          }
        }
      });
    }
    for (auto& t : threads) {
      t.join();
    }
    const u32 total = __builtin_bswap32(*alias_b);
    Check(total == static_cast<u32>(kThreads) * (kIterations / 4), "big_endian_cas_through_two_aliases",
          "%u", total);
    mem::UnmapFileView(handle, alias_a, size);
    mem::UnmapFileView(handle, alias_b, size);
  }
  mem::CloseFileMappingHandle(handle, name);

  // Store-buffer litmus: T1 {x=1; r1=y}  T2 {y=1; r2=x}. r1==0 && r2==0 is forbidden under
  // sequential consistency (and on the Xbox 360's PowerPC only with a sync between store and
  // load); with relaxed ordering ARM64 may show it. Generated code must not rely on it.
  for (int mode = 0; mode < 2; ++mode) {
    const auto order = mode == 0 ? std::memory_order_seq_cst : std::memory_order_relaxed;
    constexpr int kRounds = 30000;
    alignas(64) std::atomic<int> x{0};
    alignas(64) std::atomic<int> y{0};
    alignas(64) std::atomic<int> go{0};
    alignas(64) std::atomic<int> done{0};
    int r1 = 0, r2 = 0, both_zero = 0;
    std::atomic<bool> stop{false};
    auto worker = [&](std::atomic<int>& mine, std::atomic<int>& other, int& result) {
      int seen = 0;
      while (!stop.load(std::memory_order_acquire)) {
        const int round = go.load(std::memory_order_acquire);
        if (round == seen) {
          continue;
        }
        seen = round;
        mine.store(1, order);
        result = other.load(order);
        done.fetch_add(1, std::memory_order_release);
      }
    };
    std::thread t1(worker, std::ref(x), std::ref(y), std::ref(r1));
    std::thread t2(worker, std::ref(y), std::ref(x), std::ref(r2));
    for (int round = 1; round <= kRounds; ++round) {
      x.store(0);
      y.store(0);
      done.store(0);
      go.store(round, std::memory_order_release);
      while (done.load(std::memory_order_acquire) != 2) {
      }
      if (r1 == 0 && r2 == 0) {
        ++both_zero;
      }
    }
    stop.store(true);
    t1.join();
    t2.join();
    if (mode == 0) {
      Check(both_zero == 0, "store_buffer_seq_cst_never_both_zero", "%d of %d rounds", both_zero, kRounds);
    } else {
      Info("store_buffer_relaxed_both_zero", "%d of %d rounds (weak ordering is %s on this device)",
           both_zero, kRounds, both_zero ? "observable" : "allowed but was not observed");
    }
  }
  rex::ShutdownAndroidPlatform();
}

// ---------------------------------------------------------------------------------------------
// threads
// ---------------------------------------------------------------------------------------------

std::string ReadCurrentThreadComm() {
  char path[64];
  snprintf(path, sizeof(path), "/proc/self/task/%d/comm", static_cast<int>(syscall(SYS_gettid)));
  char buffer[32] = {};
  const int fd = open(path, O_RDONLY | O_CLOEXEC);
  if (fd >= 0) {
    const ssize_t n = read(fd, buffer, sizeof(buffer) - 1);
    close(fd);
    if (n > 0 && buffer[n - 1] == '\n') {
      buffer[n - 1] = '\0';
    }
  }
  return buffer;
}

void TestThreads() {
  if (!Check(rex::InitializeAndroidPlatform(), "initialize")) {
    return;
  }
  plat::Thread::CreationParameters params;
  params.stack_size = 256 * 1024;
  const u64 baseline = plat::detail::GetThreadCount();

  {
    std::atomic<bool> ran{false};
    std::string comm;
    auto thread = plat::Thread::Create(params, [&] {
      plat::SetCurrentThreadName("en-rt-named");
      comm = ReadCurrentThreadComm();
      ran.store(true);
    });
    if (Check(thread != nullptr, "create")) {
      Check(plat::Wait(thread.get(), false, 5000ms) == plat::WaitResult::kSuccess && ran.load(),
            "start_and_join");
      Check(comm == "en-rt-named", "thread_name_applied", "comm '%s'", comm.c_str());
    }
  }
  {
    std::atomic<int> stage{0};
    auto thread = plat::Thread::Create(params, [&] {
      stage.store(1);
      plat::Thread::Exit(7);
      stage.store(2);  // must not run
    });
    Check(thread && plat::Wait(thread.get(), false, 5000ms) == plat::WaitResult::kSuccess &&
              stage.load() == 1,
          "thread_exit_stops_the_thread", "stage %d", stage.load());
  }
  {
    std::atomic<bool> ran{false};
    auto suspended = params;
    suspended.create_suspended = true;
    auto thread = plat::Thread::Create(suspended, [&] { ran.store(true); });
    if (Check(thread != nullptr, "create_suspended")) {
      plat::SleepFor(100ms);
      Check(!ran.load(), "suspended_thread_does_not_run");
      Check(thread->Resume(), "resume_created_suspended");
      Check(plat::Wait(thread.get(), false, 5000ms) == plat::WaitResult::kSuccess && ran.load(),
            "runs_after_resume");
    }
  }
  {
    std::atomic<u64> ticks{0};
    std::atomic<bool> stop{false};
    auto thread = plat::Thread::Create(params, [&] {
      while (!stop.load(std::memory_order_relaxed)) {
        ticks.fetch_add(1, std::memory_order_relaxed);
      }
    });
    if (Check(thread != nullptr, "create_spinner")) {
      plat::SleepFor(20ms);
      u32 previous = 99;
      const bool suspended = thread->Suspend(&previous);
      const u64 t0 = ticks.load();
      plat::SleepFor(60ms);
      const u64 t1 = ticks.load();
      Check(suspended && previous == 0 && t0 == t1, "suspend_stops_a_running_thread",
            "previous count %u, ticks moved by %" PRIu64, previous, t1 - t0);
      const bool resumed = thread->Resume(&previous);
      plat::SleepFor(20ms);
      Check(resumed && previous == 1 && ticks.load() > t1, "resume_restarts_it", "previous count %u", previous);
      stop.store(true);
      Check(plat::Wait(thread.get(), false, 5000ms) == plat::WaitResult::kSuccess, "spinner_joined");
    }
  }
  {
    std::atomic<bool> callback_ran{false};
    std::atomic<int> sleep_result{-1};
    std::atomic<bool> sleeping{false};
    auto thread = plat::Thread::Create(params, [&] {
      sleeping.store(true);
      sleep_result.store(static_cast<int>(plat::AlertableSleep(std::chrono::seconds(5))));
    });
    if (Check(thread != nullptr, "create_sleeper")) {
      while (!sleeping.load()) {
        plat::MaybeYield();
      }
      plat::SleepFor(20ms);
      const auto start = std::chrono::steady_clock::now();
      thread->QueueUserCallback([&] { callback_ran.store(true); });
      const bool joined = plat::Wait(thread.get(), false, 4000ms) == plat::WaitResult::kSuccess;
      const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start).count();
      Check(joined && callback_ran.load() &&
                sleep_result.load() == static_cast<int>(plat::SleepResult::kAlerted),
            "user_callback_interrupts_alertable_sleep", "after %lld ms, result %d",
            static_cast<long long>(ms), sleep_result.load());
    }
  }
  {
    auto event = plat::Event::CreateAutoResetEvent(false);
    Check(plat::Wait(event.get(), false, 50ms) == plat::WaitResult::kTimeout, "event_wait_times_out");
    auto thread = plat::Thread::Create(params, [&] {
      plat::SleepFor(30ms);
      event->Set();
    });
    Check(plat::Wait(event.get(), false, 5000ms) == plat::WaitResult::kSuccess, "event_set_from_thread");
    Check(plat::Wait(event.get(), false, 0ms) == plat::WaitResult::kTimeout, "auto_reset_event_resets");
    plat::Wait(thread.get(), false, 5000ms);
  }
  {
    constexpr int kBatches = 25;
    constexpr int kPerBatch = 16;
    std::atomic<int> ran{0};
    bool ok = true;
    const auto start = std::chrono::steady_clock::now();
    for (int batch = 0; batch < kBatches && ok; ++batch) {
      std::vector<std::unique_ptr<plat::Thread>> threads;
      for (int i = 0; i < kPerBatch; ++i) {
        threads.push_back(plat::Thread::Create(params, [&] { ran.fetch_add(1); }));
        ok = ok && threads.back() != nullptr;
      }
      for (auto& t : threads) {
        ok = ok && t && plat::Wait(t.get(), false, 5000ms) == plat::WaitResult::kSuccess;
      }
    }
    const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start).count();
    Check(ok && ran.load() == kBatches * kPerBatch, "start_stop_churn", "%d threads in %lld ms", ran.load(),
          static_cast<long long>(ms));
  }
  plat::SleepFor(50ms);
  const u64 after = plat::detail::GetThreadCount();
  Check(after == baseline, "registered_thread_count_returns_to_baseline",
        "before %" PRIu64 " after %" PRIu64, baseline, after);
  Info("not_covered", "Thread::Redirect and Thread::SuspendIf need recompiled-code filters and are left for the title host");
  rex::ShutdownAndroidPlatform();
}

// ---------------------------------------------------------------------------------------------

struct Group {
  const char* name;
  void (*run)();
};
const Group kGroups[] = {
    {"platform", TestPlatform}, {"memory", TestMemory},   {"fault", TestFault},
    {"fiber", TestFiber},       {"atomics", TestAtomics}, {"threads", TestThreads},
};

int RunGroup(const Group& group) {
  g_group = group.name;
  g_failures = 0;
  group.run();
  return g_failures;
}

}  // namespace

int main(int argc, char** argv) {
  const char* only = nullptr;
  bool use_fork = true;
  for (int i = 1; i < argc; ++i) {
    if (!strcmp(argv[i], "--only") && i + 1 < argc) {
      only = argv[++i];
    } else if (!strcmp(argv[i], "--no-fork")) {
      use_fork = false;
    }
  }
  printf("Emergence Native runtime tests v1\n");
  printf("device API %d, host page %ld bytes, pid %d\n", rex::GetAndroidAPILevel(), sysconf(_SC_PAGESIZE),
         static_cast<int>(getpid()));
  fflush(stdout);
  int bad_groups = 0;
  int ran = 0;
  for (const Group& group : kGroups) {
    if (only && strcmp(only, group.name) != 0) {
      continue;
    }
    ++ran;
    int failures = 0;
    bool crashed = false;
    if (use_fork) {
      const pid_t child = fork();
      if (child == 0) {
        _exit(RunGroup(group) > 250 ? 250 : g_failures);
      }
      int status = 0;
      waitpid(child, &status, 0);
      if (WIFSIGNALED(status)) {
        crashed = true;
        printf("[FAIL] %s: CRASHED with signal %d\n", group.name, WTERMSIG(status));
      } else {
        failures = WEXITSTATUS(status);
      }
    } else {
      failures = RunGroup(group);
    }
    printf("GROUP %s: %s\n", group.name, crashed ? "CRASHED" : failures ? "FAILED" : "passed");
    fflush(stdout);
    bad_groups += (crashed || failures) ? 1 : 0;
  }
  printf("SUMMARY: %d group(s) run, %d failed or crashed\n", ran, bad_groups);
  return bad_groups;
}
