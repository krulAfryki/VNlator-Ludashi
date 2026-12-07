#pragma once
#include "native_magnifier.h"

namespace ludashi::x11 {
struct NativeBackendGeometry {
    float sx{}, sy{}, ox{}, oy{};
    int left{}, top{}, right{}, bottom{};
    bool operator==(const NativeBackendGeometry&) const = default;
    // crop (w > 0): show only that screen rect ("fit game window"), scaled like the whole screen.
    void Update(int outerW, int outerH, int innerW, int innerH, bool stretch, float zoom, int cursorX,
                int cursorY, NativeMagnifierPan &pan, int cropX = 0, int cropY = 0, int cropW = 0, int cropH = 0) {
        if (cropW <= 0 || cropH <= 0) { cropX = cropY = 0; cropW = innerW; cropH = innerH; }
        const float fit = std::min(float(outerW) / cropW, float(outerH) / cropH);
        const float baseX = stretch ? float(outerW) / cropW : fit;
        const float baseY = stretch ? float(outerH) / cropH : fit;
        left = stretch ? 0 : int((outerW - cropW * fit) * .5f);
        top = stretch ? 0 : int((outerH - cropH * fit) * .5f);
        right = stretch ? outerW : outerW - left;
        bottom = stretch ? outerH : outerH - top;
        pan.Update(cursorX - cropX, cursorY - cropY, cropW, cropH, zoom);
        sx = baseX * zoom;
        sy = baseY * zoom;
        ox = left - (pan.x + cropX * zoom) * baseX;
        oy = top - (pan.y + cropY * zoom) * baseY;
    }
};
} // namespace ludashi::x11
