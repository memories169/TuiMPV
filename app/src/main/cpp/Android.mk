# TuiMPV — builds the fdsan mitigation shim. libytdl is compiled as a PIE executable by
# the prepareYtdlRuntime Gradle task (AGP ndkBuild doesn't package BUILD_EXECUTABLE).
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
# Lower fdsan error level: libmpv double-closes an fd on Android 14/15 (RenderThread
# SIGABRT during start-file); abort → warning keeps playback alive.
LOCAL_MODULE := fdsanfix
LOCAL_SRC_FILES := fdsanfix.c
LOCAL_LDLIBS := -llog -ldl
LOCAL_CFLAGS := -O2
include $(BUILD_SHARED_LIBRARY)
