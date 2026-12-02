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

  // mpv invokes "<ytdl_path> [yt-dlp flags...] <url>", but Py_BytesMain expects
  // interpreter argv. Insert the yt-dlp script after interpreter-only flags so CPython
  // runs the zipimport script and passes the rest as sys.argv.
  const char *script = getenv("YTDL_SCRIPT");
  if (script == NULL) {
    LOGE("YTDL_SCRIPT is not set");
    return 2;
  }
  // No user site-packages; avoid .pyc writes in the read-only native lib dir.
  setenv("PYTHONNOUSERSITE", "1", 0);
  setenv("PYTHONDONTWRITEBYTECODE", "1", 0);

  char **pyArgv = (char **)malloc(sizeof(char *) * (size_t)(argc + 3));
  if (pyArgv == NULL) return 2;
  int n = 0;
  pyArgv[n++] = argv[0];
  pyArgv[n++] = (char *)"-s";
  pyArgv[n++] = (char *)script;
  for (int i = 1; i < argc; i++) pyArgv[n++] = argv[i];
  pyArgv[n] = NULL;

  LOGI("launching yt-dlp via embedded CPython (%d args)", n - 1);
  int rc = bytesMain(n, pyArgv);
  free(pyArgv);
  LOGI("yt-dlp exited rc=%d", rc);
  return rc;
}

/* Unused JNI stub keeps some linkers happy when loaded as a plain .so. */
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
  (void)vm; (void)reserved;
  return JNI_VERSION_1_6;
}
