#include "core/raster.h"

#include <algorithm>
#include <cmath>
#include <numbers>

namespace ludashi::x11::raster {
namespace {

constexpr int kFullCircle = 360 * 64;
constexpr double kRadians = std::numbers::pi / (180 * 64);

// CoordModePrevious sums can grow without bound: keep them far outside any drawable but
// far inside int.
int Accumulate(int total, int delta) { return std::clamp(total + delta, -1'000'000, 1'000'000); }

struct Vertex { int x, y; };

std::vector<Vertex> Absolute(std::span<const xPoint> points, bool relative) {
    std::vector<Vertex> result;
    result.reserve(points.size());
    int x = 0, y = 0;
    for (const auto& point : points) {
        x = relative && !result.empty() ? Accumulate(x, point.x) : point.x;
        y = relative && !result.empty() ? Accumulate(y, point.y) : point.y;
        result.push_back({x, y});
    }
    return result;
}

void Span(int left, int right, int y, const Rect& bounds, std::vector<Rect>& spans) {
    const Rect span = Rect{left, y, right, y + 1}.Intersection(bounds);
    if (!span.Empty()) spans.push_back(span);
}

// Sorts and joins the spans appended since `first`.
void Merge(std::vector<Rect>& spans, size_t first) {
    if (spans.size() - first < 2) return;
    std::sort(spans.begin() + first, spans.end(), [](const Rect& a, const Rect& b) {
        return a.top != b.top ? a.top < b.top : a.left < b.left;
    });
    size_t last = first;
    for (size_t i = first + 1; i < spans.size(); ++i) {
        if (spans[i].top == spans[last].top && spans[i].left <= spans[last].right)
            spans[last].right = std::max(spans[last].right, spans[i].right);
        else spans[++last] = spans[i];
    }
    spans.resize(last + 1);
}

} // namespace

void Points(std::span<const xPoint> points, bool relative, const Rect& bounds, std::vector<Rect>& spans) {
    for (const auto& v : Absolute(points, relative)) Span(v.x, v.x + 1, v.y, bounds, spans);
}

void Polygon(std::span<const xPoint> points, bool relative, bool winding, const Rect& bounds,
             std::vector<Rect>& spans) {
    const auto v = Absolute(points, relative);
    if (v.size() < 3) return;
    int top = v[0].y, bottom = v[0].y;
    for (const auto& p : v) { top = std::min(top, p.y); bottom = std::max(bottom, p.y); }
    top = std::max(top, bounds.top);
    bottom = std::min(bottom, bounds.bottom);
    std::vector<std::pair<double, int>> crossings;
    // The bound on the output only stops absurd requests from exhausting memory.
    for (int y = top; y < bottom && spans.size() < 4'000'000; ++y) {
        const double centre = y + .5;
        crossings.clear();
        for (size_t i = 0; i < v.size(); ++i) {
            const auto& a = v[i];
            const auto& b = v[(i + 1) % v.size()];
            if ((a.y <= centre) == (b.y <= centre)) continue;
            crossings.push_back({a.x + (centre - a.y) * (b.x - a.x) / (b.y - a.y), a.y < b.y ? 1 : -1});
        }
        std::sort(crossings.begin(), crossings.end());
        int count = 0;
        double start = 0;
        for (const auto& [x, direction] : crossings) {
            const bool inside = winding ? count != 0 : (count & 1) != 0;
            count += winding ? direction : 1;
            const bool after = winding ? count != 0 : (count & 1) != 0;
            if (!inside && after) start = x;
            else if (inside && !after) Span(int(std::ceil(start - .5)), int(std::ceil(x - .5)), y, bounds, spans);
        }
    }
}

void FillArc(const xArc& arc, bool pieSlice, const Rect& bounds, std::vector<Rect>& spans) {
    const Rect area = Rect{arc.x, arc.y, arc.x + int(arc.width), arc.y + int(arc.height)}.Intersection(bounds);
    int start = arc.angle1, extent = std::clamp<int>(arc.angle2, -kFullCircle, kFullCircle);
    if (area.Empty() || !extent) return;
    if (extent < 0) { start += extent; extent = -extent; }
    const bool whole = extent >= kFullCircle;
    const double rx = arc.width / 2.0, ry = arc.height / 2.0, cx = arc.x + rx, cy = arc.y + ry;
    const double from = start * kRadians, sweep = extent * kRadians;
    // Chord end points on the unit circle (y up).
    const double ax = std::cos(from), ay = std::sin(from);
    const double bx = std::cos(from + sweep), by = std::sin(from + sweep);
    const auto inSector = [&](int x, int y) {
        const double u = (x + .5 - cx) / rx, v = (cy - (y + .5)) / ry;
        if (!pieSlice) return (bx - ax) * (v - ay) - (by - ay) * (u - ax) <= 0;
        double angle = std::fmod(std::atan2(v, u) - from, 2 * std::numbers::pi);
        if (angle < 0) angle += 2 * std::numbers::pi;
        return angle <= sweep;
    };
    for (int y = area.top; y < area.bottom; ++y) {
        const double v = (y + .5 - cy) / ry;
        const double half = rx * std::sqrt(std::max(0.0, 1 - v * v));
        const int left = std::max(area.left, int(std::ceil(cx - half - .5)));
        const int right = std::min(area.right, int(std::floor(cx + half - .5)) + 1);
        if (left >= right) continue;
        if (whole) { Span(left, right, y, bounds, spans); continue; }
        for (int x = left; x < right;) {
            if (!inSector(x, y)) { ++x; continue; }
            int end = x + 1;
            while (end < right && inSector(end, y)) ++end;
            Span(x, end, y, bounds, spans);
            x = end;
        }
    }
}

void StrokeArc(const xArc& arc, unsigned lineWidth, const Rect& bounds, std::vector<Rect>& spans) {
    const int extent = std::clamp<int>(arc.angle2, -kFullCircle, kFullCircle);
    const int radius = std::clamp<int>(lineWidth, 1, 64) / 2;
    const Rect outer{arc.x - radius, arc.y - radius, arc.x + int(arc.width) + radius + 1,
                     arc.y + int(arc.height) + radius + 1};
    if (!extent || !outer.Overlaps(bounds)) return;
    const double rx = arc.width / 2.0, ry = arc.height / 2.0, cx = arc.x + rx, cy = arc.y + ry;
    const double from = arc.angle1 * kRadians, sweep = extent * kRadians;
    const int steps = std::clamp(int(std::abs(sweep) * (rx + ry) / 2) + 1, 4, 4096);
    const size_t first = spans.size();
    const auto stamp = [&](int x, int y) {
        for (int row = y - radius; row <= y + radius; ++row) Span(x - radius, x + radius + 1, row, bounds, spans);
    };
    const auto at = [&](int step) {
        const double angle = from + sweep * step / steps;
        return Vertex{int(std::lround(cx + rx * std::cos(angle))), int(std::lround(cy - ry * std::sin(angle)))};
    };
    Vertex previous = at(0);
    stamp(previous.x, previous.y);
    for (int step = 1; step <= steps; ++step) {
        const Vertex next = at(step);
        // Bresenham between samples (long only for arcs far larger than the screen).
        int x = previous.x, y = previous.y;
        const int dx = std::abs(next.x - x), dy = -std::abs(next.y - y);
        const int sx = x < next.x ? 1 : -1, sy = y < next.y ? 1 : -1;
        int error = dx + dy;
        while (x != next.x || y != next.y) {
            const int twice = 2 * error;
            if (twice >= dy) { error += dy; x += sx; }
            if (twice <= dx) { error += dx; y += sy; }
            stamp(x, y);
        }
        previous = next;
    }
    Merge(spans, first);
}

} // namespace ludashi::x11::raster
