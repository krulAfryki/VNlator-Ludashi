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
// Pixels whose centre is inside the implicitly closed polygon (even-odd or winding rule).
void Polygon(std::span<const xPoint> points, bool relative, bool winding, const Rect& bounds,
             std::vector<Rect>& spans);
// X arcs: angles in 1/64 degree, counter-clockwise, in the ellipse's own coordinates.
void FillArc(const xArc& arc, bool pieSlice, const Rect& bounds, std::vector<Rect>& spans);
void StrokeArc(const xArc& arc, unsigned lineWidth, const Rect& bounds, std::vector<Rect>& spans);

} // namespace ludashi::x11::raster
