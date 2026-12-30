#pragma once

// Window shapes (SHAPE extension): a region is a list of boxes that do not overlap, sorted by
// y then x, with the same rows for all boxes of one band ("YXBanded"). Coordinates are pixels.

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

namespace ludashi::x11 {

struct Box {
    int32_t x1{}, y1{}, x2{}, y2{};
    bool operator==(const Box&) const = default;
};
using Region = std::vector<Box>;
using RegionRef = std::shared_ptr<const Region>;

inline bool RegionContains(const Region& region, int32_t x, int32_t y) {
    for (const auto& b : region) {
        if (b.y1 > y) break;
        if (x >= b.x1 && x < b.x2 && y < b.y2) return true;
    }
    return false;
}

enum class RegionOp { Union, Intersect, Subtract };

// Combines any two box lists (overlaps allowed in the input) into a banded region.
inline Region CombineRegions(const Region& a, const Region& b, RegionOp op) {
    struct Item { Box box; bool second; };
    std::vector<Item> items;
    std::vector<int32_t> edges;
    items.reserve(a.size() + b.size());
    edges.reserve((a.size() + b.size()) * 2);
    for (const auto* list : {&a, &b})
        for (const auto& box : *list) {
            if (box.x2 <= box.x1 || box.y2 <= box.y1) continue;
            items.push_back({box, list == &b});
            edges.push_back(box.y1);
            edges.push_back(box.y2);
        }
    std::sort(edges.begin(), edges.end());
    edges.erase(std::unique(edges.begin(), edges.end()), edges.end());
    std::sort(items.begin(), items.end(), [](const Item& l, const Item& r) { return l.box.y1 < r.box.y1; });

    Region out;
    std::vector<Item> active;
    std::vector<std::pair<int32_t, int32_t>> marks[2];  // x, +1 or -1
    size_t next = 0, previous = 0, previousCount = 0;
    for (size_t e = 0; e + 1 < edges.size(); ++e) {
        const int32_t top = edges[e], bottom = edges[e + 1];
        std::erase_if(active, [&](const Item& item) { return item.box.y2 <= top; });
        while (next < items.size() && items[next].box.y1 <= top) active.push_back(items[next++]);
        marks[0].clear();
        for (const auto& item : active) {
            marks[0].push_back({item.box.x1, item.second ? 2 : 1});
            marks[0].push_back({item.box.x2, item.second ? -2 : -1});
        }
        std::sort(marks[0].begin(), marks[0].end(),
                  [](const auto& l, const auto& r) { return l.first < r.first; });
        const size_t start = out.size();
        int inA = 0, inB = 0;
        int32_t from = 0;
        bool open = false;
        for (size_t i = 0; i < marks[0].size();) {
            const int32_t x = marks[0][i].first;
            for (; i < marks[0].size() && marks[0][i].first == x; ++i) {
                const int mark = marks[0][i].second;
                if (mark == 1) ++inA; else if (mark == -1) --inA; else if (mark == 2) ++inB; else --inB;
            }
            const bool inside = op == RegionOp::Union ? inA > 0 || inB > 0
                : op == RegionOp::Intersect ? inA > 0 && inB > 0 : inA > 0 && inB == 0;
            if (inside && !open) { from = x; open = true; }
            else if (!inside && open) { out.push_back({from, top, x, bottom}); open = false; }
        }
        const size_t count = out.size() - start;
        // Join with the band above when both have the same columns.
        bool same = count && count == previousCount && out[previous].y2 == top;
        for (size_t i = 0; same && i < count; ++i)
            same = out[previous + i].x1 == out[start + i].x1 && out[previous + i].x2 == out[start + i].x2;
        if (same) {
            for (size_t i = 0; i < count; ++i) out[previous + i].y2 = bottom;
            out.resize(start);
        } else if (count) {
            previous = start;
            previousCount = count;
        }
    }
    return out;
}

inline Region TranslateRegion(Region region, int32_t dx, int32_t dy) {
    for (auto& b : region) b = {b.x1 + dx, b.y1 + dy, b.x2 + dx, b.y2 + dy};
    return region;
}

// A renderer draws a shape box by box, so a shape of thousands of boxes (lettering or holes in a
// colour-keyed picture, a dither) would cost milliseconds every frame. Such a shape is drawn a few
// pixels wider instead: boxes are snapped outwards to a grid until at most `limit` remain.
inline constexpr size_t kMaxDrawBoxes = 1024;
inline Region CoarsenRegion(Region region, size_t limit = kMaxDrawBoxes) {
    for (int32_t grid = 2; region.size() > limit; grid *= 2) {
        for (auto& b : region)
            b = {b.x1 & -grid, b.y1 & -grid, (b.x2 + grid - 1) & -grid, (b.y2 + grid - 1) & -grid};
        region = CombineRegions(region, {}, RegionOp::Union);
    }
    return region;
}

inline Box RegionExtents(const Region& region) {
    if (region.empty()) return {};
    Box e = region.front();
    for (const auto& b : region)
        e = {std::min(e.x1, b.x1), std::min(e.y1, b.y1), std::max(e.x2, b.x2), std::max(e.y2, b.y2)};
    return e;
}

// The first output pixel whose centre is at or after `edge`: neighbouring boxes of a region that
// are scaled to the output share their edges exactly, with no gap and no overlap.
inline int32_t PixelEdge(float edge) { return static_cast<int32_t>(std::ceil(edge - .5f)); }

} // namespace ludashi::x11
