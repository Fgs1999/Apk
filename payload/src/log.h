// Microdroid Linux Lab - guest logging helpers.
#pragma once

#include <android/log.h>

// Opens optional extra log sinks (/dev/kmsg). Safe to call once at startup.
void lab_log_open(void);

// Writes to logcat (tag MICROLAB), optional /dev/kmsg and stdout/stderr.
// microdroid_manager starts the payload with stdout/stderr redirected to
// /dev/null, so logcat (captured by "vm run-app --log <file>") is the
// primary channel.
void lab_log(int prio, const char* fmt, ...) __attribute__((format(printf, 2, 3)));

#define LAB_LOGI(...) lab_log(ANDROID_LOG_INFO, __VA_ARGS__)
#define LAB_LOGW(...) lab_log(ANDROID_LOG_WARN, __VA_ARGS__)
#define LAB_LOGE(...) lab_log(ANDROID_LOG_ERROR, __VA_ARGS__)
