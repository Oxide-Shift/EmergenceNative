# Gears of War (TU5) native engine library for Android — Emergence Native, GPL-3.0-only.
#
# Compiles the owner's privately generated C++ (never in git) and links it against the patched
# rexglue runtime. Configure through tools/gow1_build_title.py, which passes:
#   REXSDK_DIR          sdk/upstream with the patch series applied
#   GOW1_GENERATED_DIR  private/work/gow1/generated (output of tools/gow1_codegen.py)
#
# This does not use rexglue_project(): that macro expects the manifest and the generated folder
# inside the source folder and reruns the code generator as a build step. Here the generator is a
# separate, owner-run Windows tool and its output lives outside the repository's tracked files,
# so the same SDK helper functions are called directly.

cmake_minimum_required(VERSION 3.25)
project(gow1 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if (NOT REXSDK_DIR OR NOT EXISTS "${REXSDK_DIR}/CMakeLists.txt")
  message(FATAL_ERROR "REXSDK_DIR must point to the patched rexglue SDK source.")
endif ()
if (NOT GOW1_GENERATED_DIR OR NOT EXISTS "${GOW1_GENERATED_DIR}/sources.cmake")
  message(
    FATAL_ERROR
      "No generated code at GOW1_GENERATED_DIR='${GOW1_GENERATED_DIR}'. The owner runs "
      "tools/gow1_codegen.py first (docs/OWNER_CODEGEN_GOW1.md)."
  )
endif ()

if (MINGW)
  # Same as the SDK does for its own binaries (sdk/patches/0008): libc++ must be linked statically
  # so that it uses the operator new/delete forwarders of the binary it is in.
  add_link_options(-static)
endif ()

add_subdirectory("${REXSDK_DIR}" rexglue-sdk)

# What rexglue_project() would set up.
set_property(GLOBAL PROPERTY REXGLUE_PROJECT_NAME gow1)
rexglue_recomp_options(REXGLUE_RECOMP_OPTIONS REXGLUE_RECOMP_OPTIMIZED)
include("${GOW1_GENERATED_DIR}/sources.cmake")

# OBJECT and never STATIC: an archive drops the REX_EXPORT symbols.
add_library(gow1_recompiled OBJECT ${GENERATED_SOURCES})
target_include_directories(
  gow1_recompiled PRIVATE "${GOW1_GENERATED_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/src"
)
target_link_libraries(gow1_recompiled PRIVATE rex::sdk)
rexglue_apply_target_settings(gow1_recompiled)
rexglue_apply_recomp_settings(gow1_recompiled "${GOW1_GENERATED_DIR}/${GENERATED_PREFIX}_pch.h")

# On Android the engine is a shared library that the app loads from Java. Elsewhere (the Windows
# reference build) it is an ordinary executable.
if (ANDROID)
  add_library(gow1 SHARED src/title_main.cpp src/perf_hooks.cpp)
else ()
  add_executable(gow1 src/title_main.cpp src/perf_hooks.cpp)
endif ()
# perf_hooks.cpp: the D3D library's GPU wait loops at Gears of War's TU5 addresses (2026-11-30).
# Judgment's game_fixes.cpp (listen-socket fix) is not copied: Gears of War starts its listen
# server differently (docs/GOW1_NOTES.md).
target_include_directories(gow1 PRIVATE "${GOW1_GENERATED_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/src")
target_link_libraries(gow1 PRIVATE gow1_recompiled rex::sdk)
if (ANDROID)
  target_link_libraries(gow1 PRIVATE log)
endif ()
if (ANDROID)
  rexglue_configure_target(gow1 NO_COPY)
else ()
  rexglue_configure_target(gow1)
endif ()
