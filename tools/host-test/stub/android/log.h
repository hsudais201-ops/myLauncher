/* Declarations only, for syntax-checking android_glue.cpp off-device. */
#pragma once
#define ANDROID_LOG_INFO, ANDROID_LOG_WARN 4
extern "C" int __android_log_write(int prio, const char* tag, const char* text);
