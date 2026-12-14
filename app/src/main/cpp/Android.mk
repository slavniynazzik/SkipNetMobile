# SkipNetMobile native build (ndk-build).
#
# Builds:
#   libskipnetdpi.so  shared library: JNI bridge + hev-socks5-tunnel + lwip
#   libciadpi.so      PIE executable (byedpi) shipped under jniLibs so that it
#                     is extracted to the app native library directory and can
#                     be executed without a shell.

LOCAL_PATH := $(call my-dir)
SKIPNET_CPP := $(LOCAL_PATH)
THIRD_PARTY := $(abspath $(LOCAL_PATH)/../../../../third_party)
HEV := $(THIRD_PARTY)/hev-socks5-tunnel
BYEDPI := $(THIRD_PARTY)/byedpi

# --- hev-socks5-tunnel third-party static libraries -------------------------
include $(HEV)/third-part/yaml/Android.mk
include $(HEV)/third-part/lwip/Android.mk
ENABLE_MEMALLOC_SLICE := 0
include $(HEV)/third-part/hev-task-system/Android.mk

# --- hev-socks5-tunnel static core ------------------------------------------
include $(CLEAR_VARS)
LOCAL_PATH := $(HEV)
SRCDIR := $(LOCAL_PATH)/src
include $(LOCAL_PATH)/build.mk
LOCAL_MODULE := libhev-socks5-tunnel
LOCAL_SRC_FILES := $(patsubst $(LOCAL_PATH)/%,%,$(filter-out $(SRCDIR)/hev-jni.c,$(SRCFILES)))
LOCAL_C_INCLUDES := \
    $(LOCAL_PATH)/src \
    $(LOCAL_PATH)/src/misc \
    $(LOCAL_PATH)/src/core/include \
    $(HEV)/third-part/yaml/include \
    $(HEV)/third-part/lwip/src/include \
    $(HEV)/third-part/lwip/src/ports/include \
    $(HEV)/third-part/hev-task-system/include
LOCAL_CFLAGS += -fno-stack-clash-protection -DFD_SET_DEFINED -DSOCKLEN_T_DEFINED -DENABLE_LIBRARY
ifeq ($(TARGET_ARCH_ABI),armeabi-v7a)
LOCAL_CFLAGS += -mfpu=neon
endif
LOCAL_STATIC_LIBRARIES := libyaml liblwip libhev-task-system
include $(BUILD_STATIC_LIBRARY)

# --- SkipNetMobile JNI bridge ----------------------------------------------
include $(CLEAR_VARS)
LOCAL_PATH := $(SKIPNET_CPP)
LOCAL_MODULE := skipnetdpi
LOCAL_SRC_FILES := skipnet_hev_jni.c
LOCAL_C_INCLUDES := \
    $(HEV)/src \
    $(HEV)/src/misc \
    $(HEV)/src/core/include
LOCAL_CFLAGS += -O3
LOCAL_LDLIBS := -llog
LOCAL_STATIC_LIBRARIES := libhev-socks5-tunnel libyaml liblwip libhev-task-system
include $(BUILD_SHARED_LIBRARY)

# --- byedpi (ciadpi) executable --------------------------------------------
include $(CLEAR_VARS)
LOCAL_PATH := $(BYEDPI)
LOCAL_MODULE := ciadpi
LOCAL_SRC_FILES := packets.c main.c conev.c proxy.c desync.c mpool.c extend.c
LOCAL_CFLAGS := -D_DEFAULT_SOURCE -std=c99 -O2 -Wall -Wno-unused -Wextra -Wno-unused-parameter
LOCAL_LDLIBS := -llog
include $(BUILD_EXECUTABLE)
