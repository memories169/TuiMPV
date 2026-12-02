# TuiMPV — builds the yt-dlp CPython bridge (libytdl.so) + the fdsan mitigation shim.
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
# ytdl_hook exec()s this file directly, so it must be an ELF *executable*; the .so
# suffix + lib prefix are only there so AGP packages it into nativeLibraryDir.
LOCAL_MODULE := libytdl
LOCAL_MODULE_SUFFIX := .so
LOCAL_SRC_FILES := libytdl.c
LOCAL_LDLIBS := -llog -ldl
# $ORIGIN = nativeLibraryDir at runtime, where libpython.so lives.
LOCAL_LDFLAGS := -Wl,-rpath,$$ORIGIN -Wl,--enable-new-dtags
LOCAL_CFLAGS := -O2
include $(BUILD_EXECUTABLE)

include $(CLEAR_VARS)
# Lower fdsan error level: libmpv double-closes an fd on Android 14/15 (RenderThread
# SIGABRT during start-file); abort → warning keeps playback alive.
LOCAL_MODULE := fdsanfix
LOCAL_SRC_FILES := fdsanfix.c
LOCAL_LDLIBS := -llog -ldl
LOCAL_CFLAGS := -O2
include $(BUILD_SHARED_LIBRARY)
