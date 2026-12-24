#pragma once

#include <span>
#include <vector>
#include <X11/Xprotostr.h>
#include "base/rectangle.h"

// Scan conversion for the core drawing requests. Every shape becomes one-row rectangles
// within `bounds` (the target's extent), disjoint within one shape so that raster
// functions such as XOR touch each pixel once.
namespace ludashi::x11::raster {

void Points(std::span<const xPoint> points, bool relative, const Rect& bounds, std::vector<Rect>& spans);
// The pixels of the implicitly closed polygon (even-odd or winding rule), chosen as X does:
// integer coordinates are pixel centres; a pixel on an edge belongs to it when the inside
// is to its right (or below).
void Polygon(std::span<const xPoint> points, bool relative, bool winding, const Rect& bounds,
             std::vector<Rect>& spans);
struct LineStyle {
    unsigned width = 0;          // 0: the one-pixel Bresenham line, whose pixels X defines exactly
    int cap = 1, join = 0;       // X CapNotLast.. and JoinMiter..
    bool dashed = false;
    std::span<const u8> dashes;  // non-empty when dashed
    unsigned offset = 0;
};
// One path (PolyLine, one segment or one rectangle outline). Pixels of the even dashes (all
// of a solid line) go to `on`, those of the odd dashes to `off`. A wide path is disjoint
// within itself; a thin one touches a pixel again where the path crosses itself, as X does.
void Path(std::span<const xPoint> points, const LineStyle& style, const Rect& bounds,
          std::vector<Rect>& on, std::vector<Rect>& off);

// X arcs: angles in 1/64 degree, counter-clockwise, in the ellipse's own coordinates.
void FillArc(const xArc& arc, bool pieSlice, const Rect& bounds, std::vector<Rect>& spans);
void StrokeArc(const xArc& arc, unsigned lineWidth, const Rect& bounds, std::vector<Rect>& spans);

} // namespace ludashi::x11::raster
