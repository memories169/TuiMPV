// TuiMPV — lowers fdsan error level so libmpv's fd double-close warns instead of SIGABRT.
#include <android/log.h>
#include <dlfcn.h>

typedef void (*fdsan_set_level_t)(int);

// init_array runs before any app/libmpv code on this thread.
__attribute__((constructor)) static void tui_fdsan_init(void) {
  // dlsym keeps this buildable on older NDK headers (decl is API 29+).
  void *sym = dlsym(RTLD_DEFAULT, "android_fdsan_set_error_level");
  if (sym != NULL) {
    // 0 = warn-only; libmpv double-closes an fd on Android 14/15 and aborts the process.
    ((fdsan_set_level_t) sym)(0);
  }
}
