// TuiMPV — lowers fdsan error level so libmpv's fd double-close warns instead of SIGABRT.
#include <android/log.h>
#include <android/fdsan.h>

// init_array runs before any app/libmpv code on this thread.
__attribute__((constructor)) static void tui_fdsan_init(void) {
  // 0 = warn-only; libmpv double-closes an fd on Android 14/15 and aborts the process.
  android_fdsan_set_error_level(ANDROID_FDSAN_ERROR_LEVEL_WARN_ONCE);
}
