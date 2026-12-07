/* Decompress the LZX chunks of an Unreal Engine 3 Xbox 360 package (owner-run, private output).
 *
 *   xmemlzx <package.xxx> <out.bin>
 *
 * A cooked package keeps its data in chunks, each a header (tag 9E2A83C1, block size, sizes,
 * then one pair of sizes per block) followed by blocks compressed on their own with the
 * console's XMemCompress: LZX with a 128 KB window, in frames that carry a two byte size, or
 * FF, the uncompressed size and the size when a frame is shorter than 32 KB. Every chunk found
 * in the file is decompressed and the results are written one after another, which is the
 * package's data in order. Nothing of the package is interpreted here.
 *
 * Built as shown in tools/ue3x/README.md against the libmspack sources in the SDK tree
 * (sdk/upstream/thirdparty/libmspack, LGPL 2.1: lzxd.c is compiled in unchanged).
 */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include <mspack.h>
#include "system.h"
#include "lzx.h"

struct mem_file {
  const unsigned char* in;   /* compressed block, with frame headers */
  size_t in_left;
  size_t frame_left;         /* bytes of the current frame not yet handed out */
  unsigned char* out;
  size_t out_size, out_pos;
};

static int mem_read(struct mspack_file* file, void* buffer, int bytes) {
  struct mem_file* f = (struct mem_file*)file;
  if (!f->frame_left) {
    if (f->in_left < 2) return 0;
    if (f->in[0] == 0xFF) {
      if (f->in_left < 5) return 0;
      f->frame_left = ((size_t)f->in[3] << 8) | f->in[4];
      f->in += 5;
      f->in_left -= 5;
    } else {
      f->frame_left = ((size_t)f->in[0] << 8) | f->in[1];
      f->in += 2;
      f->in_left -= 2;
    }
    if (f->frame_left > f->in_left) f->frame_left = f->in_left;
    if (!f->frame_left) return 0;
  }
  if ((size_t)bytes > f->frame_left) bytes = (int)f->frame_left;
  memcpy(buffer, f->in, (size_t)bytes);
  f->in += bytes;
  f->in_left -= (size_t)bytes;
  f->frame_left -= (size_t)bytes;
  return bytes;
}

static int mem_write(struct mspack_file* file, void* buffer, int bytes) {
  struct mem_file* f = (struct mem_file*)file;
  if (f->out_pos + (size_t)bytes > f->out_size) bytes = (int)(f->out_size - f->out_pos);
  memcpy(f->out + f->out_pos, buffer, (size_t)bytes);
  f->out_pos += (size_t)bytes;
  return bytes;
}

static void* mem_alloc(struct mspack_system* self, size_t bytes) { (void)self; return malloc(bytes); }
static void mem_free(void* p) { free(p); }
static void mem_copy(void* s, void* d, size_t n) { memcpy(d, s, n); }
static void mem_message(struct mspack_file* f, const char* fmt, ...) { (void)f; (void)fmt; }

static struct mspack_system mem_system = {
    NULL, NULL, mem_read, mem_write, NULL, NULL, mem_message, mem_alloc, mem_free, mem_copy, NULL};

static uint32_t be32(const unsigned char* p) {
  return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) | ((uint32_t)p[2] << 8) | p[3];
}

static int block(const unsigned char* in, size_t in_size, unsigned char* out, size_t out_size) {
  struct mem_file f;
  memset(&f, 0, sizeof(f));
  f.in = in;
  f.in_left = in_size;
  f.out = out;
  f.out_size = out_size;
  struct lzxd_stream* lzx = lzxd_init(&mem_system, (struct mspack_file*)&f, (struct mspack_file*)&f,
                                      17, 0, 64 * 1024, (off_t)out_size, 0);
  if (!lzx) return -1;
  int err = lzxd_decompress(lzx, (off_t)out_size);
  lzxd_free(lzx);
  return (err == MSPACK_ERR_OK && f.out_pos == out_size) ? 0 : -1;
}

int main(int argc, char** argv) {
  if (argc != 3) {
    fprintf(stderr, "xmemlzx <package.xxx> <out.bin>\n");
    return 2;
  }
  FILE* fi = fopen(argv[1], "rb");
  if (!fi) return 2;
  fseek(fi, 0, SEEK_END);
  long size = ftell(fi);
  fseek(fi, 0, SEEK_SET);
  unsigned char* data = (unsigned char*)malloc((size_t)size);
  if (!data || fread(data, 1, (size_t)size, fi) != (size_t)size) return 2;
  fclose(fi);
  FILE* fo = fopen(argv[2], "wb");
  if (!fo) return 2;
  size_t chunks = 0, failed = 0, total = 0;
  for (size_t pos = 0; pos + 16 <= (size_t)size;) {
    if (be32(data + pos) != 0x9E2A83C1u) {
      ++pos;
      continue;
    }
    uint32_t block_size = be32(data + pos + 4), csize = be32(data + pos + 8), usize = be32(data + pos + 12);
    if (!block_size || block_size > 0x100000 || !usize || usize > 0x10000000u || !csize ||
        csize > (uint32_t)size) {
      ++pos;
      continue;
    }
    uint32_t blocks = (usize + block_size - 1) / block_size;
    size_t table = pos + 16, body = table + (size_t)blocks * 8;
    if (body > (size_t)size) {
      ++pos;
      continue;
    }
    uint64_t csum = 0, usum = 0;
    for (uint32_t i = 0; i < blocks; ++i) {
      csum += be32(data + table + i * 8);
      usum += be32(data + table + i * 8 + 4);
    }
    if (csum != csize || usum != usize || body + csum > (size_t)size) {
      ++pos;
      continue;
    }
    unsigned char* out = (unsigned char*)malloc(usize);
    size_t in_at = body, out_at = 0;
    int bad = 0;
    for (uint32_t i = 0; i < blocks; ++i) {
      uint32_t bc = be32(data + table + i * 8), bu = be32(data + table + i * 8 + 4);
      if (block(data + in_at, bc, out + out_at, bu)) {
        bad = 1;
        if (getenv("XMEMLZX_VERBOSE")) fprintf(stderr, "chunk at %zu block %u of %u: %u -> %u failed, first bytes %02X %02X %02X\n", pos, i, blocks, bc, bu, data[in_at], data[in_at + 1], data[in_at + 2]);
        memset(out + out_at, 0, bu);
      }
      in_at += bc;
      out_at += bu;
    }
    fwrite(out, 1, usize, fo);
    free(out);
    ++chunks;
    failed += (size_t)bad;
    total += usize;
    pos = body + csum;
  }
  fclose(fo);
  printf("%zu chunks, %zu with a block that did not decompress, %zu bytes\n", chunks, failed, total);
  return chunks ? 0 : 1;
}
