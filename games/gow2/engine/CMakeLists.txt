# Gears of War 2 (TU6) native engine library for Android — Emergence Native, GPL-3.0-only.
#
# Compiles the owner's privately generated C++ (never in git) and links it against the patched
# rexglue runtime. Configure through tools/gow2_build_title.py, which passes:
#   REXSDK_DIR          sdk/upstream with the patch series applied
#   GOW2_GENERATED_DIR  private/work/gow2/generated (output of tools/gow2_codegen.py)
#
# This does not use rexglue_project(): that macro expects the manifest and the generated folder
# inside the source folder and reruns the code generator as a build step. Here the generator is a
# separate, owner-run Windows tool and its output lives outside the repository's tracked files,
# so the same SDK helper functions are called directly.

cmake_minimum_required(VERSION 3.25)
project(gow2 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if (NOT REXSDK_DIR OR NOT EXISTS "${REXSDK_DIR}/CMakeLists.txt")
  message(FATAL_ERROR "REXSDK_DIR must point to the patched rexglue SDK source.")
endif ()
if (NOT GOW2_GENERATED_DIR OR NOT EXISTS "${GOW2_GENERATED_DIR}/sources.cmake")
  message(
    FATAL_ERROR
      "No generated code at GOW2_GENERATED_DIR='${GOW2_GENERATED_DIR}'. The owner runs "
      "tools/gow2_codegen.py first (docs/OWNER_CODEGEN_GOW2.md)."
  )
endif ()

if (MINGW)
  # Same as the SDK does for its own binaries (sdk/patches/0008): libc++ must be linked statically
  # so that it uses the operator new/delete forwarders of the binary it is in.
  add_link_options(-static)
endif ()

add_subdirectory("${REXSDK_DIR}" rexglue-sdk)

# What rexglue_project() would set up.
set_property(GLOBAL PROPERTY REXGLUE_PROJECT_NAME gow2)
rexglue_recomp_options(REXGLUE_RECOMP_OPTIONS REXGLUE_RECOMP_OPTIMIZED)
include("${GOW2_GENERATED_DIR}/sources.cmake")

# OBJECT and never STATIC: an archive drops the REX_EXPORT symbols.
add_library(gow2_recompiled OBJECT ${GENERATED_SOURCES})
target_include_directories(
  gow2_recompiled PRIVATE "${GOW2_GENERATED_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/src"
)
target_link_libraries(gow2_recompiled PRIVATE rex::sdk)
rexglue_apply_target_settings(gow2_recompiled)
rexglue_apply_recomp_settings(gow2_recompiled "${GOW2_GENERATED_DIR}/${GENERATED_PREFIX}_pch.h")

# On Android the engine is a shared library that the app loads from Java. Elsewhere (the Windows
# reference build) it is an ordinary executable.
if (ANDROID)
  add_library(gow2 SHARED src/title_main.cpp src/perf_hooks.cpp src/game_fixes.cpp src/tracker.cpp src/horde_bots.cpp)
else ()
  add_executable(gow2 src/title_main.cpp src/perf_hooks.cpp src/game_fixes.cpp src/tracker.cpp src/horde_bots.cpp)
endif ()
# perf_hooks.cpp: the GPU wait loops; game_fixes.cpp: the listen-socket fix. Gears 3's files with
# the functions matched in Gears 2's TU6 image by opcode sequence (see each file's header); tracker.cpp:
# collectibles.json and status.json for the launcher.
target_include_directories(gow2 PRIVATE "${GOW2_GENERATED_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/src")
target_link_libraries(gow2 PRIVATE gow2_recompiled rex::sdk)
if (ANDROID)
  target_link_libraries(gow2 PRIVATE log)
endif ()
if (ANDROID)
  rexglue_configure_target(gow2 NO_COPY)
else ()
  rexglue_configure_target(gow2)
endif ()
