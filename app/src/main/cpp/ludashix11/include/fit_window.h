#pragma once
#include <algorithm>
#include <array>
#include <cstdint>
#include <iterator>

namespace ludashi::x11 {

struct FitLayer { int32_t x, y, w, h; };

/**
 * A full-screen game in a mode smaller than the X screen: Wine's virtual desktop changes no real mode, the game
 * just gets a borderless window of that size at (0,0) and the picture stays small in the corner. Returns
 * the area of such a game (w = 0: none).
 *
 * [layer(i)] gives the i-th of [count] layers, bottom to top. The first layer from the top that lies exactly at
 * (0,0) with a standard mode size counts. Anything above it that reaches out of its area (a window on the
 * desktop, the taskbar) means the game does not own the screen.
 */
template <class Layer>
std::array<int32_t, 4> FindSmallFullscreen(size_t count, Layer layer, int32_t screenW, int32_t screenH) {
    static constexpr int32_t modes[][2] = {
        {640, 400}, {640, 480}, {800, 600}, {848, 480}, {854, 480}, {960, 540}, {960, 600}, {1024, 576},
        {1024, 600}, {1024, 640}, {1024, 768}, {1152, 864}, {1280, 720}, {1280, 768}, {1280, 800}, {1280, 960},
        {1280, 1024}, {1360, 768}, {1366, 768}, {1440, 900}, {1600, 900}, {1600, 1200}, {1680, 1050}, {1920, 1080}};
    int32_t right = 0, bottom = 0;
    for (size_t i = count; i > 0; --i) {
        const FitLayer l = layer(i - 1);
        if (l.x == 0 && l.y == 0 && l.w <= screenW && l.h <= screenH && (l.w < screenW || l.h < screenH) &&
            std::any_of(std::begin(modes), std::end(modes), [&](const auto& m) { return m[0] == l.w && m[1] == l.h; }))
            return right <= l.w && bottom <= l.h ? std::array<int32_t, 4>{0, 0, l.w, l.h} : std::array<int32_t, 4>{};
        if (l.x < 0 || l.y < 0) return {};
        right = std::max(right, l.x + l.w);
        bottom = std::max(bottom, l.y + l.h);
    }
    return {};
}

}
