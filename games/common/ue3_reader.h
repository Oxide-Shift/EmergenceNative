// Shared UE3 object reader for the Gears recompilations — Emergence Native, GPL-3.0-only.
//
// Finds an Unreal Engine 3 game's own name table (GNames) and object table (GObjObjects) in guest memory and
// looks things up by name: classes, the offset of a property, the live instance of a class. For the launcher's
// collectibles finder and "you are here" (frontend/GAME-CONTRACT.md), so a game needs only its names, not
// addresses that change with every title update. Judgment first; Gears 1-3 are the same engine family.
// The PC-side twin, with the same steps, is tools/gowj-diag/ue3_probe.py; how the layout was found is in its
// notes.
//
// Read only, and a bad address gives a failed lookup, never a crash: a read must pass the SDK's page check
// (GuestMemory::GetReadOnlySpan: in a heap, readable) and is then copied by the operating system's checked copy
// (ReadProcessMemory / process_vm_readv on this process, else /proc/self/mem), which fails on pages that are
// reserved but not committed: the SDK's check reports a reserved page's protection as readable (PC crash,
// 2026-12-09). Only below 0xA0000000: the physical mirror above repeats the same memory and is where mapped GPU
// memory lives. Nothing here runs on the game's threads: the owner calls it from a thread of its own (the
// finding scans most of guest memory once, about a second).
//
// What it learns from the game itself, not from constants:
//   GNames      a block of pointers to name entries; entry 0 is "None" and entry 1 "ByteProperty" (the
//               engine's hard-coded names); the string's place in an entry.
//   GObjObjects a page-aligned block of object pointers, each object holding its own slot number (the Index
//               field); object 1 is the "Object" class.
//   UObject     Index, Name (its FName: index, number), Outer just before Name, Class just after it; checked:
//               object 1's class is "Class" and its outer "Core".
//   UStruct     Children (first field, whose Outer is the class), UField::Next, SuperStruct; UProperty::Offset
//               from Core.Object's own properties ObjectInternalInteger and Outer, whose offsets are known.

#pragma once

#include <cstdint>
#include <cstring>
#include <cstdio>
#include <string>
#include <string_view>
#include <unordered_set>
#include <vector>

#include <rex/kernel/guest_memory.h>
#include <rex/kernel/memory_view.h>

#ifdef _WIN32
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#else
#include <cerrno>
#include <fcntl.h>
#include <sys/uio.h>
#include <unistd.h>
#endif

namespace en::ue3 {

// Copies host memory that may not be committed; false instead of a fault.
inline bool CheckedCopy(void* out, const void* from, size_t n) {
#ifdef _WIN32
  SIZE_T got = 0;
  return ReadProcessMemory(GetCurrentProcess(), from, out, n, &got) && got == n;
#else
  static int mode = 0;  // 0 untried, 1 process_vm_readv, 2 /proc/self/mem
  static int mem_fd = -1;
  if (mode != 2) {
    iovec local{out, n}, remote{const_cast<void*>(from), n};
    const ssize_t got = process_vm_readv(getpid(), &local, 1, &remote, 1, 0);
    if (got == static_cast<ssize_t>(n)) {
      mode = 1;
      return true;
    }
    if (got >= 0 || mode == 1 || (errno != EPERM && errno != ENOSYS)) return false;
    mode = 2;
  }
  if (mem_fd < 0) mem_fd = open("/proc/self/mem", O_RDONLY | O_CLOEXEC);
  return mem_fd >= 0 &&
         pread(mem_fd, out, n, static_cast<off_t>(reinterpret_cast<uintptr_t>(from))) == static_cast<ssize_t>(n);
#endif
}

class Reader {
 public:
  explicit Reader(const rex::kernel::GuestMemory& memory)
      : memory_(memory), membase_(memory.GetView().GetVirtualMembase()) {}

  bool Read(uint32_t address, void* out, uint32_t n) const {
    if (n == 0 || static_cast<uint64_t>(address) + n > kScanEnd) return false;
    if (!memory_.GetReadOnlySpan(address, n)) return false;
    return CheckedCopy(out, membase_ + address, n);
  }
  uint32_t U32(uint32_t address) const {  // 0 when unreadable; through a one-chunk cache
    const uint32_t chunk = address & ~(kChunk - 1);
    if (address - chunk > kChunk - 4) {
      uint32_t v = 0;
      return Read(address, &v, 4) ? __builtin_bswap32(v) : 0;
    }
    if (!cache_ok_ || cache_at_ != chunk) {
      cache_at_ = chunk;
      cache_ok_ = Read(chunk, cache_.data(), kChunk);
      if (!cache_ok_) {
        uint32_t v = 0;
        return Read(address, &v, 4) ? __builtin_bswap32(v) : 0;
      }
    }
    uint32_t v;
    std::memcpy(&v, cache_.data() + (address - chunk), 4);
    return __builtin_bswap32(v);
  }
  // Forget cached memory: call once per round, as the game changes it.
  void Fresh() const { cache_ok_ = false; }
  std::string CStr(uint32_t address, uint32_t max = 64) const {
    char buf[96] = {};
    max = max < sizeof(buf) - 1 ? max : sizeof(buf) - 1;
    // Name entries can end close to a page that is not mapped: shrink until it reads.
    while (max >= 4 && !Read(address, buf, max)) max /= 2;
    buf[max < 4 ? 0 : max] = 0;
    return std::string(buf, strnlen(buf, max));
  }

  // ---- Finding the tables (once, on a thread of the caller's) ----

  bool Find() {
    if (found_) return true;
    if (!FindNames() || !FindObjects() || !LearnStruct()) return false;
    found_ = true;
    std::fprintf(stderr,
                 "ue3 reader: names %08X (+%u), objects %08X (%u slots), UObject index +%u name +%u class +%u "
                 "outer +%u, struct children +%u next +%u super +%u, property offset +%u\n",
                 names_, name_string_, objects_, slots_, off_index_, off_name_, off_class_, off_outer_, children_,
                 next_, super_, prop_offset_);
    return true;
  }
  bool found() const { return found_; }

  // ---- Lookups ----

  std::string Name(uint32_t index) const {
    if (index >= kMaxNames) return {};
    const uint32_t entry = U32(names_ + 4 * index);
    return entry ? CStr(entry + name_string_) : std::string();
  }
  std::string ObjectName(uint32_t object) const { return object ? Name(U32(object + off_name_)) : std::string(); }
  uint32_t ClassOf(uint32_t object) const { return U32(object + off_class_); }

  // The object in slot i, only if it is live (it still holds its own slot number).
  uint32_t Slot(uint32_t i) const {
    const uint32_t o = U32(objects_ + 4 * i);
    return o && U32(o + off_index_) == i ? o : 0;
  }
  bool StillLive(uint32_t object, uint32_t slot) const { return object && Slot(slot) == object; }

  // A class by its short name ("GearGRI_SP"), 0 when absent.
  uint32_t FindClass(std::string_view name) const {
    for (uint32_t i = 1; i < slots_; ++i) {
      const uint32_t o = Slot(i);
      if (o && ObjectName(o) == name && ObjectName(ClassOf(o)) == "Class") return o;
    }
    return 0;
  }

  bool IsA(uint32_t cls, uint32_t target) const {
    for (int n = 0; cls && n < 64; ++n, cls = U32(cls + super_)) {
      if (cls == target) return true;
    }
    return false;
  }

  // The byte offset of a property (searched through the superclasses), or -1.
  int64_t PropertyOffset(uint32_t cls, std::string_view name) const {
    for (int depth = 0; cls && depth < 64; ++depth, cls = U32(cls + super_)) {
      uint32_t f = U32(cls + children_);
      for (int n = 0; f && n < 4096; ++n, f = U32(f + next_)) {
        if (ObjectName(f) == name) return U32(f + prop_offset_);
      }
    }
    return -1;
  }

  // Every class that is `target` or derives from it.
  std::unordered_set<uint32_t> Subclasses(uint32_t target) const {
    std::unordered_set<uint32_t> out;
    const uint32_t class_class = ClassOf(target);
    for (uint32_t i = 1; i < slots_; ++i) {
      const uint32_t o = Slot(i);
      if (o && ClassOf(o) == class_class && IsA(o, target)) out.insert(o);
    }
    return out;
  }

  // The first live instance of any of these classes that is not a class default object; its slot in *slot.
  uint32_t FindInstance(const std::unordered_set<uint32_t>& classes, uint32_t* slot) const {
    for (uint32_t i = 1; i < slots_; ++i) {
      const uint32_t o = Slot(i);
      if (o && classes.count(ClassOf(o)) && ObjectName(o).rfind("Default__", 0) != 0) {
        *slot = i;
        return o;
      }
    }
    return 0;
  }

 private:
  static constexpr uint32_t kMaxNames = 0x200000;
  static constexpr uint32_t kMaxSlots = 0x100000;
  static constexpr uint32_t kChunk = 0x10000;
  static constexpr uint32_t kScanEnd = 0xA0000000;  // the physical mirror above repeats the same memory

  // Calls fn(address, bytes, size) for each readable 64 KiB chunk below kScanEnd, with `overlap` bytes more
  // when the next chunk reads too.
  template <typename Fn>
  void Chunks(uint32_t from, uint32_t to, uint32_t overlap, Fn&& fn) const {
    std::vector<uint8_t> buf(kChunk + overlap);
    for (uint64_t a = from; a < to; a += kChunk) {
      uint32_t n = kChunk + overlap;
      if (!Read(static_cast<uint32_t>(a), buf.data(), n)) {
        n = kChunk;
        if (!Read(static_cast<uint32_t>(a), buf.data(), n)) continue;
      }
      if (!fn(static_cast<uint32_t>(a), buf.data(), n)) return;
    }
  }

  bool FindNames() {
    static constexpr std::string_view kNeedle{"\0ByteProperty\0", 14};
    std::vector<uint32_t> hits;
    Chunks(0, kScanEnd, 16, [&](uint32_t at, const uint8_t* p, uint32_t n) {
      const std::string_view view(reinterpret_cast<const char*>(p), n);
      for (size_t off = view.find(kNeedle); off != std::string_view::npos; off = view.find(kNeedle, off + 1)) {
        if (off < kChunk) hits.push_back(at + static_cast<uint32_t>(off) + 1);
      }
      return hits.size() < 64;
    });
    // The pointer to entry 1 sits right after the pointer to entry 0 ("None", string at the same place).
    std::vector<std::pair<uint32_t, uint32_t>> keys;  // entry address, string offset
    for (uint32_t h : hits) {
      for (uint32_t k = 4; k <= 32; k += 4) keys.emplace_back(h - k, k);
    }
    bool done = false;
    Chunks(0, kScanEnd, 0, [&](uint32_t at, const uint8_t* p, uint32_t n) {
      for (uint32_t i = 4; i + 4 <= n && i < kChunk; i += 4) {
        uint32_t w;
        std::memcpy(&w, p + i, 4);
        w = __builtin_bswap32(w);
        for (const auto& [entry, k] : keys) {
          if (w != entry) continue;
          uint32_t p0;
          std::memcpy(&p0, p + i - 4, 4);
          p0 = __builtin_bswap32(p0);
          if (CStr(p0 + k, 8) == "None") {
            names_ = at + i - 4;
            name_string_ = k;
            done = true;
            return false;
          }
        }
      }
      return true;
    });
    return done;
  }

  bool FindObjects() {
    auto ptr = [](uint32_t p) { return p >= 0x30000000 && p < 0xA0000000; };
    bool done = false;
    Chunks(0, 0x82000000, 0, [&](uint32_t at, const uint8_t* p, uint32_t n) {
      for (uint32_t page = 0; page + 64 <= n && page < kChunk; page += 0x1000) {
        uint32_t w[6];
        for (int j = 0; j < 6; ++j) {
          std::memcpy(&w[j], p + page + 4 * j, 4);
          w[j] = __builtin_bswap32(w[j]);
        }
        if (!ptr(w[1]) || !ptr(w[2]) || !ptr(w[3]) || !ptr(w[4]) || !ptr(w[5])) continue;
        for (uint32_t oi = 4; oi < 0x40; oi += 4) {
          bool ok = true;
          for (uint32_t j = 1; j <= 5 && ok; ++j) ok = U32(w[j] + oi) == j;
          if (!ok) continue;
          for (uint32_t on = oi + 4; on < 0x60; on += 4) {
            if (Name(U32(w[1] + on)) != "Object") continue;
            const uint32_t cls = U32(w[1] + on + 8), outer = U32(w[1] + on - 4);
            if (Name(U32(cls + on)) != "Class" || Name(U32(outer + on)) != "Core") continue;
            objects_ = at + page;
            off_index_ = oi;
            off_name_ = on;
            off_class_ = on + 8;
            off_outer_ = on - 4;
            done = true;
            return false;
          }
        }
      }
      return true;
    });
    if (!done) return false;
    // Slots in use: up to the last non-zero pointer; the block may end where the name block starts.
    uint32_t limit = kMaxSlots;
    if (names_ > objects_ && (names_ - objects_) / 4 < limit) limit = (names_ - objects_) / 4;
    slots_ = 0;
    for (uint32_t i = 0; i < limit; i += 1024) {
      uint32_t block[1024];
      if (!Read(objects_ + 4 * i, block, sizeof(block))) break;
      for (uint32_t j = 0; j < 1024; ++j) {
        if (block[j]) slots_ = i + j + 1;
      }
    }
    return slots_ > 1000;
  }

  bool LearnStruct() {
    const uint32_t object_class = Slot(1);  // Core.Object, a class
    const uint32_t actor = FindClass("Actor");
    if (!object_class || !actor) return false;
    for (uint32_t oc = 0x3c; oc < 0x100 && !children_; oc += 4) {
      const uint32_t c = U32(actor + oc);
      if (c >= 0x30000000 && c < 0xA0000000 && U32(c + off_outer_) == actor && U32(c + off_index_)) children_ = oc;
    }
    if (!children_) return false;
    const uint32_t first = U32(actor + children_);
    for (uint32_t on = 0x3c; on < 0x60 && !next_; on += 4) {
      const uint32_t n = U32(first + on);
      if (n >= 0x30000000 && n < 0xA0000000 && U32(n + off_outer_) == actor) next_ = on;
    }
    for (uint32_t os = 0x3c; os < children_ && !super_; os += 4) {
      const uint32_t s = U32(actor + os);
      if (s && ObjectName(ClassOf(s)) == "Class" && s != actor) super_ = os;
    }
    if (!next_ || !super_) return false;
    uint32_t index_prop = 0, outer_prop = 0;
    for (uint32_t f = U32(object_class + children_), n = 0; f && n < 4096; f = U32(f + next_), ++n) {
      const std::string name = ObjectName(f);
      if (name == "ObjectInternalInteger") index_prop = f;
      if (name == "Outer") outer_prop = f;
    }
    for (uint32_t oo = 0x40; oo < 0x90 && index_prop && outer_prop; oo += 4) {
      if (U32(index_prop + oo) == off_index_ && U32(outer_prop + oo) == off_outer_) {
        prop_offset_ = oo;
        return true;
      }
    }
    return false;
  }

  const rex::kernel::GuestMemory& memory_;
  const uint8_t* membase_;
  mutable std::vector<uint8_t> cache_ = std::vector<uint8_t>(kChunk);
  mutable uint32_t cache_at_ = 0;
  mutable bool cache_ok_ = false;
  bool found_ = false;
  uint32_t names_ = 0, name_string_ = 0, objects_ = 0, slots_ = 0;
  uint32_t off_index_ = 0, off_name_ = 0, off_class_ = 0, off_outer_ = 0;
  uint32_t children_ = 0, next_ = 0, super_ = 0, prop_offset_ = 0;
};

// Writes a small file so a reader never sees half of it: a temporary file, then rename.
inline bool WriteFileAtomic(const std::string& path, const std::string& text) {
  const std::string temp = path + ".tmp";
  FILE* f = std::fopen(temp.c_str(), "wb");
  if (!f) return false;
  const bool written = std::fwrite(text.data(), 1, text.size(), f) == text.size();
  if (std::fclose(f) != 0 || !written) return false;
#ifdef _WIN32
  std::remove(path.c_str());  // Windows' rename does not replace (Android's does)
#endif
  return std::rename(temp.c_str(), path.c_str()) == 0;
}

}  // namespace en::ue3
