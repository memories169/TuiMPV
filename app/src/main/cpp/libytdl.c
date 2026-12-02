/*
 * TuiMPV — libytdl.c
 *
 * Minimal CPython embedding bridge for mpv's ytdl_hook: mpv executes
 * "<nativeLibraryDir>/libytdl.so <script> <args...>" (an executable lookup by path),
 * this library dlopen()s the bundled libpython.so, resolves Py_BytesMain and runs
 * the yt-dlp zipimport script inside that interpreter. Nothing here is exec'd from
 * app data — Android loads this .so directly from the APK's nativeLibraryDir.
 *
 * Build (CI): clang -shared -o libytdl.so libytdl.c -llog -ldl
 */
#include <dlfcn.h>
#include <jni.h>
#include <android/log.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define LOG_TAG "ytdl"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef int (*Py_BytesMain_t)(int, char **);

int main(int argc, char **argv) {
  // PYTHONHOME / PYTHONPATH are exported by PlayerActivity before mpv starts so the
  // interpreter finds the bundled stdlib zip and lib-dynload extensions.
  const char *pythonHome = getenv("PYTHONHOME");
  if (pythonHome == NULL) {
    LOGE("PYTHONHOME is not set");
    return 2;
  }

  void *handle = dlopen("libpython3.13.so", RTLD_NOW | RTLD_GLOBAL);
  if (handle == NULL) {
    // Fall back to the renamed copy some packaging layouts use.
    handle = dlopen("libpython.so", RTLD_NOW | RTLD_GLOBAL);
  }
  if (handle == NULL) {
    LOGE("dlopen libpython failed: %s", dlerror());
    return 2;
  }

  dlerror();
  Py_BytesMain_t bytesMain = (Py_BytesMain_t)dlsym(handle, "Py_BytesMain");
  if (bytesMain == NULL) {
    LOGE("dlsym Py_BytesMain failed: %s", dlerror());
    return 2;
  }

  LOGI("launching yt-dlp via embedded CPython (argc=%d)", argc);
  int rc = bytesMain(argc, argv);
  LOGI("yt-dlp exited rc=%d", rc);
  return rc;
}

/* Unused JNI stub keeps some linkers happy when loaded as a plain .so. */
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
  (void)vm; (void)reserved;
  return JNI_VERSION_1_6;
}
