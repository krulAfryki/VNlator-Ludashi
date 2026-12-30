#pragma once
#include_next <android/log.h>
#include <cstdlib>
#include <cstdarg>
#define ANDROID_LOG_DEBUG 3
#define ANDROID_LOG_VERBOSE 2
inline int __android_log_print(int, const char* tag, const char* format, ...) {
    if (!std::getenv("LUDASHI_VK_LOG")) return 0;
    std::va_list list;
    va_start(list, format);
    std::fprintf(stderr, "%s: ", tag);
    std::vfprintf(stderr, format, list);
    std::fputc('\n', stderr);
    va_end(list);
    return 0;
}
