# Shaders from the cooked packages (state on 2026-11-30: shelved, and why)

The idea was to read every shader out of a game's Unreal Engine 3 packages offline, so the
shipped shader lists would be complete without playing. Owner-run only: it reads the owner's
game files and its output is private, like the shader lists themselves. Nothing extracted is
committed.

## What works

- `xmemlzx.c`: decompresses a cooked Xbox 360 package (`*.xxx`). Build:
  `toolchain\llvm-mingw\bin\x86_64-w64-mingw32-clang.exe -O2 -I sdk\upstream\thirdparty\libmspack\libmspack\mspack -o build\ue3x\xmemlzx.exe tools\ue3x\xmemlzx.c sdk\upstream\thirdparty\libmspack\libmspack\mspack\lzxd.c`
  then `xmemlzx <package.xxx> <out.bin>`. Both layouts are handled: a file that is one
  compressed chunk from its first byte (`GearGame.xxx`), and a package with a plain header
  followed by compressed chunks (maps). Blocks of data that barely compresses (textures, sound)
  fail in libmspack and come out as zeros; shader code is not in those. `XMEMLZX_VERBOSE=1`
  names them.
- Where shaders are: `GlobalShaderCache-Xbox360.bin` (not compressed) and, inside the packages,
  the shader caches. Each shader is a console shader container starting `10 2A 11 00` (pixel)
  or `10 2A 11 01` (vertex); the four bytes before it are its length. In the container the
  dword at +4 is the offset of the data block and the one at +8 its size; the microcode is the
  last part of the data block (for the shaders looked at: data block offset + 0x40, with the
  length in the header structure the dword at +0x18 points to, second field).
- `find.py <data> <ucode dump>...` finds microcode dumped by the SDK
  (`--gpu.xenos.dump_shaders=<folder>`) in a data file and prints the container around it;
  `vsdiff.py` does the same by pieces and lists the dwords that differ.
- `xpso.py <list.xpso>` splits a pipeline list into shader pairs and state.

## Why it is shelved

1. Pixel shaders are stored exactly as the game uses them. Vertex shaders are not: the
   console's Direct3D fills in every vertex fetch instruction at run time from the vertex
   declaration of the mesh being drawn (in the file the fetch constant, format, stride and
   offset are blank). One stored vertex shader becomes several run-time ones, and our lists
   key shaders by the hash of the run-time microcode. Measured on three vertex shaders of
   Gears of War 3: 2, 2 and 11 dwords differ, all in fetch instructions.
2. What costs time at run time is creating pipelines, not translating shaders (Thor: about
   2 ms per shader, about 110 ms per pipeline). A pipeline is a vertex shader, a pixel shader
   and render state together. In Gears 3's list of 11,005 pipelines there are 8,232 distinct
   shader pairs; state adds little (2,196 of the extra ones differ only in front-face winding).
   So pixel shaders alone buy nothing, and the pairs are not written down anywhere simple.
3. A real harvest would have to parse the material shader maps for the pairs, rebuild the
   vertex declarations per vertex factory to patch the vertex shaders the way the console
   does, and guess the render state per pass. Days of work per engine version, and every wrong
   guess costs start-up time.

## What was done instead

SDK patch 0044: a pipeline met for the first time no longer stalls the frame, so a missing
list entry costs an object appearing a few frames late instead of a hitch. The lists keep
growing from play and from sweeps (`tools/gow3_shader_seed.py`).

## If it is taken up again

Start from the pairs: find the shader cache objects in a decompressed package (the names
`SeekFreeShaderCache` and `ShaderCache` are in the name table), walk the material shader maps
(shader type name, vertex factory type name, shader id), and compare with a recorded list to
learn which run-time vertex shader each stored one became. The front-face bit as dynamic state
(VK_EXT_extended_dynamic_state) would shrink every list by about a fifth and is independent of
all this.