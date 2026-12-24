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

namespace {
struct Point { double x, y; };
constexpr double kEpsilon = 1e-7;

// Pixel rows of a polygon (see Polygon); any number of vertices, fractional allowed.
void Scan(std::span<const Point> v, bool winding, const Rect& bounds, std::vector<Rect>& spans) {
    if (v.size() < 3) return;
    double low = v[0].y, high = v[0].y;
    for (const auto& p : v) { low = std::min(low, p.y); high = std::max(high, p.y); }
    const int top = std::max(bounds.top, int(std::ceil(std::max(low, -1e6) - kEpsilon)));
    const int bottom = std::min(bounds.bottom, int(std::ceil(std::min(high, 1e6) - kEpsilon)));
    std::vector<std::pair<double, int>> crossings;
    // The bound on the output only stops absurd requests from exhausting memory.
    for (int y = top; y < bottom && spans.size() < 4'000'000; ++y) {
        const double line = y + kEpsilon;
        crossings.clear();
        for (size_t i = 0; i < v.size(); ++i) {
            const auto& a = v[i];
            const auto& b = v[(i + 1) % v.size()];
            if ((a.y <= line) == (b.y <= line)) continue;
            crossings.push_back({a.x + (y - a.y) * (b.x - a.x) / (b.y - a.y), a.y < b.y ? 1 : -1});
        }
        std::sort(crossings.begin(), crossings.end());
        int count = 0;
        double start = 0;
        for (const auto& [x, direction] : crossings) {
            const bool inside = winding ? count != 0 : (count & 1) != 0;
            count += winding ? direction : 1;
            const bool after = winding ? count != 0 : (count & 1) != 0;
            if (!inside && after) start = x;
            else if (inside && !after)
                Span(int(std::ceil(start - kEpsilon)), int(std::ceil(x - kEpsilon)), y, bounds, spans);
        }
    }
}

// Which dash a pixel (or a length of line) is in; an odd list counts twice.
struct Dasher {
    const LineStyle& style;
    size_t index = 0;
    double left = 0;
    bool odd = false;
    explicit Dasher(const LineStyle& s) : style(s) {
        if (!style.dashed) return;
        unsigned total = 0;
        for (const u8 d : style.dashes) total += d;
        if (style.dashes.size() & 1) total *= 2;
        left = style.dashes[0];
        Advance(style.offset % total);
    }
    void Next() {
        index = (index + 1) % style.dashes.size();
        odd = !odd;
        left = style.dashes[index];
    }
    void Advance(double length) {
        if (!style.dashed) return;
        while (length >= left - kEpsilon) { length -= left; Next(); }
        left -= length;
    }
};

void Pixel(int x, int y, const Rect& bounds, std::vector<Rect>& spans) {
    if (x < bounds.left || x >= bounds.right || y < bounds.top || y >= bounds.bottom) return;
    if (!spans.empty()) {
        Rect& last = spans.back();
        // Only pixels next to the run: a repeated pixel stays separate (XOR).
        if (last.top == y && last.bottom == y + 1 && last.right == x) { ++last.right; return; }
        if (last.top == y && last.bottom == y + 1 && last.left == x + 1) { --last.left; return; }
    }
    spans.push_back({x, y, x + 1, y + 1});
}

void ThinPath(std::span<const xPoint> points, const LineStyle& style, const Rect& bounds,
              std::vector<Rect>& on, std::vector<Rect>& off) {
    Dasher dash(style);
    for (size_t i = 1; i < points.size(); ++i) {
        const int x2 = points[i].x, y2 = points[i].y;
        int x = points[i - 1].x, y = points[i - 1].y;
        const int adx = std::abs(x2 - x), ady = std::abs(y2 - y);
        const int sx = x2 < x ? -1 : 1, sy = y2 < y ? -1 : 1;
        const bool steep = adx <= ady;
        const int major = steep ? ady : adx, minor = steep ? adx : ady;
        // As fb does (no zero-width bias): a line exactly between two pixels leans away
        // from its start.
        int error = 2 * minor - major;
        // Entirely outside: only the dash position moves on.
        if (std::max(x, x2) < bounds.left || std::min(x, x2) >= bounds.right ||
            std::max(y, y2) < bounds.top || std::min(y, y2) >= bounds.bottom) {
            dash.Advance(major);
            continue;
        }
        for (int n = 0; n < major; ++n) {
            Pixel(x, y, bounds, dash.odd ? off : on);
            dash.Advance(1);
            if (error >= 0) {
                if (steep) x += sx; else y += sy;
                error -= 2 * major;
            }
            if (steep) y += sy; else x += sx;
            error += 2 * minor;
        }
    }
    if (points.size() < 2 || style.cap == 0 /* CapNotLast */) return;
    const auto& first = points.front();
    const auto& last = points.back();
    if (first.x != last.x || first.y != last.y || points.size() == 2)
        Pixel(last.x, last.y, bounds, dash.odd ? off : on);
}

void Disk(Point c, double radius, const Rect& bounds, std::vector<Rect>& spans) {
    const int top = std::max(bounds.top, int(std::ceil(c.y - radius)));
    const int bottom = std::min(bounds.bottom, int(std::ceil(c.y + radius - kEpsilon)));
    for (int y = top; y < bottom; ++y) {
        const double half = std::sqrt(std::max(0.0, radius * radius - (y - c.y) * (y - c.y)));
        const int left = int(std::ceil(c.x - half - kEpsilon));
        // X keeps the single pixel at the very top of a round cap, not the one at the bottom.
        const int right = std::max(int(std::ceil(c.x + half - kEpsilon)), half < kEpsilon && y < c.y ? left + 1 : left);
        Span(left, right, y, bounds, spans);
    }
}

// The area at the corner between two segments of directions `a` (incoming) and `b`.
void Join(Point at, Point a, Point b, double half, int join, const Rect& bounds, std::vector<Rect>& spans) {
    const double cross = a.x * b.y - a.y * b.x, dot = a.x * b.x + a.y * b.y;
    if (std::abs(cross) < kEpsilon && dot > 0) return;
    if (join == 1 /* JoinRound */) { Disk(at, half, bounds, spans); return; }
    // The outer side is away from the turn.
    const double side = cross > 0 ? half : -half;
    const Point p{at.x + a.y * side, at.y - a.x * side}, q{at.x + b.y * side, at.y - b.x * side};
    // X bevels miters sharper than 11 degrees.
    if (join == 0 /* JoinMiter */ && 1 + dot > 0.0184) {
        const double k = side / (1 + dot);
        const Point corners[]{at, p, {at.x + (a.y + b.y) * k, at.y - (a.x + b.x) * k}, q};
        Scan(corners, true, bounds, spans);
    } else {
        const Point corners[]{at, p, q};
        Scan(corners, true, bounds, spans);
    }
}

// One straight piece [from, to] along `d` (unit), the ends already extended for caps.
void Stroke(Point from, Point to, Point d, double half, const Rect& bounds, std::vector<Rect>& spans) {
    const double nx = -d.y * half, ny = d.x * half;
    const Point corners[]{{from.x + nx, from.y + ny}, {to.x + nx, to.y + ny},
                          {to.x - nx, to.y - ny}, {from.x - nx, from.y - ny}};
    Scan(corners, true, bounds, spans);
}

void WidePath(std::span<const xPoint> points, const LineStyle& style, const Rect& bounds,
              std::vector<Rect>& on, std::vector<Rect>& off) {
    std::vector<Point> path;
    for (const auto& p : points)
        if (path.empty() || path.back().x != p.x || path.back().y != p.y) path.push_back({double(p.x), double(p.y)});
    const double half = style.width / 2.0;
    const size_t firstOn = on.size(), firstOff = off.size();
    const int cap = style.cap;
    const auto end = [&](Point at, Point outward, std::vector<Rect>& spans) {
        if (cap == 2 /* CapRound */) Disk(at, half, bounds, spans);
        else if (cap == 3 /* CapProjecting */)
            Stroke(at, {at.x + outward.x * half, at.y + outward.y * half}, outward, half, bounds, spans);
    };
    if (path.size() == 1) { // A single point: only round and projecting caps show it.
        if (cap == 2) Disk(path[0], half, bounds, on);
        else if (cap == 3) Stroke({path[0].x - half, path[0].y}, {path[0].x + half, path[0].y}, {1, 0}, half, bounds, on);
    }
    const bool closed = path.size() > 3 && path.front().x == path.back().x && path.front().y == path.back().y;
    const auto direction = [&](size_t i) {
        const double dx = path[i + 1].x - path[i].x, dy = path[i + 1].y - path[i].y;
        const double length = std::hypot(dx, dy);
        return Point{dx / length, dy / length};
    };
    Dasher dash(style);
    for (size_t i = 0; i + 1 < path.size(); ++i) {
        const Point a = path[i], b = path[i + 1], d = direction(i);
        const double length = std::hypot(b.x - a.x, b.y - a.y);
        if (!style.dashed) Stroke(a, b, d, half, bounds, on);
        else for (double done = 0; done < length - kEpsilon && on.size() + off.size() < 400'000;) {
            const double step = std::min(dash.left, length - done);
            const Point from{a.x + d.x * done, a.y + d.y * done}, to{a.x + d.x * (done + step), a.y + d.y * (done + step)};
            auto& spans = dash.odd ? off : on;
            // A dash far outside the drawable only moves the dash position on.
            if (std::max(from.x, to.x) + half < bounds.left || std::min(from.x, to.x) - half >= bounds.right ||
                std::max(from.y, to.y) + half < bounds.top || std::min(from.y, to.y) - half >= bounds.bottom) {
                done += step;
                dash.Advance(step);
                continue;
            }
            Stroke(from, to, d, half, bounds, spans);
            end(from, {-d.x, -d.y}, spans);
            end(to, d, spans);
            done += step;
            dash.Advance(step);
        }
        if (!style.dashed || !dash.odd) {
            if (i + 2 < path.size()) Join(b, d, direction(i + 1), half, style.join, bounds, on);
            else if (closed) Join(b, d, direction(0), half, style.join, bounds, on);
        }
    }
    if (!style.dashed && path.size() > 1 && !closed) {
        const Point first = direction(0);
        end(path.front(), {-first.x, -first.y}, on);
        end(path.back(), direction(path.size() - 2), on);
    }
    Merge(on, firstOn);
    Merge(off, firstOff);
}
} // namespace

void Path(std::span<const xPoint> points, const LineStyle& style, const Rect& bounds,
          std::vector<Rect>& on, std::vector<Rect>& off) {
    if (style.width == 0) ThinPath(points, style, bounds, on, off);
    else WidePath(points, style, bounds, on, off);
}

void Polygon(std::span<const xPoint> points, bool relative, bool winding, const Rect& bounds,
             std::vector<Rect>& spans) {
    std::vector<Point> corners;
    for (const auto& v : Absolute(points, relative)) corners.push_back({double(v.x), double(v.y)});
    Scan(corners, winding, bounds, spans);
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
        const double u = (x - cx) / rx, v = (cy - y) / ry;
        if (!pieSlice) return (bx - ax) * (v - ay) - (by - ay) * (u - ax) <= 0;
        double angle = std::fmod(std::atan2(v, u) - from, 2 * std::numbers::pi);
        if (angle < 0) angle += 2 * std::numbers::pi;
        return angle <= sweep;
    };
    for (int y = area.top; y < area.bottom; ++y) {
        const double v = (y - cy) / ry;
        const double half = rx * std::sqrt(std::max(0.0, 1 - v * v));
        const int left = std::max(area.left, int(std::ceil(cx - half - kEpsilon)));
        int right = std::min(area.right, int(std::ceil(cx + half - kEpsilon)));
        // The tangent pixel at the top belongs to the ellipse, as on X.
        if (half < kEpsilon && y < cy && left - cx < kEpsilon && left < area.right) right = left + 1;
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
