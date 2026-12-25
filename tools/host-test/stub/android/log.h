/* Declarations only, for syntax-checking android_glue.cpp off-device. */
#pragma once
#define ANDROID_LOG_INFO 4
#define ANDROID_LOG_WARN 5
extern "C" int __android_log_write(int prio, const char* tag, const char* text);
