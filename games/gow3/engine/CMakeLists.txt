# Gears of War 3 (TU6) native engine library for Android — Emergence Native, GPL-3.0-only.
#
# Compiles the owner's privately generated C++ (never in git) and links it against the patched
# rexglue runtime. Configure through tools/build_title.py, which passes:
#   REXSDK_DIR          sdk/upstream with the patch series applied
#   GOW3_GENERATED_DIR  private/work/gow3-tu6/generated (output of tools/owner_codegen.py)
#
# This does not use rexglue_project(): that macro expects the manifest and the generated folder
# inside the source folder and reruns the code generator as a build step. Here the generator is a
# separate, owner-run Windows tool and its output lives outside the repository's tracked files,
# so the same SDK helper functions are called directly.

cmake_minimum_required(VERSION 3.25)
project(gow3 LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if (NOT REXSDK_DIR OR NOT EXISTS "${REXSDK_DIR}/CMakeLists.txt")
  message(FATAL_ERROR "REXSDK_DIR must point to the patched rexglue SDK source.")
endif ()
if (NOT GOW3_GENERATED_DIR OR NOT EXISTS "${GOW3_GENERATED_DIR}/sources.cmake")
  message(
    FATAL_ERROR
      "No generated code at GOW3_GENERATED_DIR='${GOW3_GENERATED_DIR}'. The owner runs "
      "tools/owner_codegen.py first (docs/OWNER_CODEGEN.md)."
  )
endif ()

if (MINGW)
  # Same as the SDK does for its own binaries (sdk/patches/0008): libc++ must be linked statically
  # so that it uses the operator new/delete forwarders of the binary it is in.
  add_link_options(-static)
endif ()

add_subdirectory("${REXSDK_DIR}" rexglue-sdk)

# What rexglue_project() would set up.
set_property(GLOBAL PROPERTY REXGLUE_PROJECT_NAME gow3)
rexglue_recomp_options(REXGLUE_RECOMP_OPTIONS REXGLUE_RECOMP_OPTIMIZED)
include("${GOW3_GENERATED_DIR}/sources.cmake")

# OBJECT and never STATIC: an archive drops the REX_EXPORT symbols.
add_library(gow3_recompiled OBJECT ${GENERATED_SOURCES})
target_include_directories(
  gow3_recompiled PRIVATE "${GOW3_GENERATED_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/src"
)
target_link_libraries(gow3_recompiled PRIVATE rex::sdk)
rexglue_apply_target_settings(gow3_recompiled)
rexglue_apply_recomp_settings(gow3_recompiled "${GOW3_GENERATED_DIR}/${GENERATED_PREFIX}_pch.h")

# On Android the engine is a shared library that the app loads from Java. Elsewhere (the Windows
# reference build) it is an ordinary executable.
if (ANDROID)
  add_library(gow3 SHARED src/title_main.cpp src/perf_hooks.cpp src/game_fixes.cpp src/tracker.cpp src/script_trace.cpp src/horde_bots.cpp)
else ()
  add_executable(gow3 src/title_main.cpp src/perf_hooks.cpp src/game_fixes.cpp src/tracker.cpp src/script_trace.cpp src/horde_bots.cpp)
endif ()
target_include_directories(gow3 PRIVATE "${GOW3_GENERATED_DIR}" "${CMAKE_CURRENT_SOURCE_DIR}/src")
target_link_libraries(gow3 PRIVATE gow3_recompiled rex::sdk)
if (ANDROID)
  target_link_libraries(gow3 PRIVATE log)
endif ()
if (ANDROID)
  rexglue_configure_target(gow3 NO_COPY)
else ()
  rexglue_configure_target(gow3)
endif ()
