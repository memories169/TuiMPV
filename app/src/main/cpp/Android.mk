# TuiMPV — builds the yt-dlp CPython bridge (libytdl.so).
LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := ytdl
LOCAL_SRC_FILES := libytdl.c
LOCAL_LDLIBS := -llog -ldl
LOCAL_CFLAGS := -O2
include $(BUILD_SHARED_LIBRARY)
