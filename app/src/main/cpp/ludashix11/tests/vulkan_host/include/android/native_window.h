#pragma once
// The host stub plus the two size calls the Vulkan renderer makes: the output size is
// LUDASHI_VK_OUTPUT=WxH, else the screen size (LUDASHI_HOST_SIZE, 1280x720).
#include_next <android/native_window.h>
#include <cstdio>
#include <cstdlib>
inline int ANativeWindow_extent(int axis) {
    int size[2] = {1280, 720};
    const char* text = std::getenv("LUDASHI_VK_OUTPUT");
    if (!text) text = std::getenv("LUDASHI_HOST_SIZE");
    if (text) std::sscanf(text, "%dx%d", &size[0], &size[1]);
    return size[axis];
}
inline int ANativeWindow_getWidth(ANativeWindow*) { return ANativeWindow_extent(0); }
inline int ANativeWindow_getHeight(ANativeWindow*) { return ANativeWindow_extent(1); }
