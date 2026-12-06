// Emergence Native load check (GPL-3.0-only, original).
//
// Answers one question on the device: does a title engine library load? dlopen() with RTLD_NOW
// makes the Android linker resolve every dependency and every symbol, and runs the static
// initializers of the library and of the runtime libraries it pulls in. Nothing in the library
// is called: no guest memory is created and no game code runs.
//
// The load happens in a forked child so that a crash in a static initializer is reported
// instead of taking the report down with it.
//
// Usage: load_check <library.so> [symbol ...]

#include <chrono>
#include <cstdio>
#include <cstring>

#include <dlfcn.h>
#include <sys/wait.h>
#include <unistd.h>

int main(int argc, char** argv) {
  if (argc < 2) {
    fprintf(stderr, "usage: load_check <library.so> [symbol ...]\n");
    return 2;
  }
  printf("Emergence Native load check v1\nlibrary: %s\npage size: %ld\n", argv[1], sysconf(_SC_PAGESIZE));
  fflush(stdout);
  const pid_t child = fork();
  if (child == 0) {
    const auto start = std::chrono::steady_clock::now();
    void* handle = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start).count();
    if (!handle) {
      printf("[FAIL] dlopen: %s\n", dlerror());
      fflush(stdout);
      _exit(1);
    }
    printf("[PASS] dlopen: loaded in %lld ms (dependencies resolved, static initializers ran)\n",
           static_cast<long long>(ms));
    int missing = 0;
    for (int i = 2; i < argc; ++i) {
      void* address = dlsym(handle, argv[i]);
      printf("[%s] dlsym %s%s\n", address ? "PASS" : "FAIL", argv[i], address ? "" : ": not found");
      missing += address ? 0 : 1;
    }
    fflush(stdout);
    // _exit: static destructors and dlclose are deliberately not exercised here.
    _exit(missing ? 1 : 0);
  }
  int status = 0;
  waitpid(child, &status, 0);
  if (WIFSIGNALED(status)) {
    printf("[FAIL] CRASHED while loading, signal %d\n", WTERMSIG(status));
    printf("SUMMARY: load check failed\n");
    return 1;
  }
  const int code = WEXITSTATUS(status);
  printf("SUMMARY: load check %s\n", code == 0 ? "passed" : "failed");
  return code;
}
