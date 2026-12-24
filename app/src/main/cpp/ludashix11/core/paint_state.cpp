#include "core/paint_state.h"

#include <algorithm>
#include <bit>
#include "native_drawable.h"
#include "core/request_error.h"

namespace ludashi::x11 {
namespace {
constexpr u32 allowed = (1u << (GCLastBit + 1)) - 1;
}

PaintState::PaintState(u32 id, u8 imageDepth)
    : ProtocolObject(ObjectKind::GC, id), depth(imageDepth),
      attributes{GXcopy, 0xffffffff, 0, 1, 0, LineSolid, CapButt, JoinMiter,
                 FillSolid, EvenOddRule, 0, 0, 0, 0, 0, ClipByChildren, 1, 0, 0, 0, 0, 4, ArcPieSlice} {}

void PaintState::UpdateValues(u32 mask, const u32* values) {
    if (mask & ~allowed) throw BadValueError(mask);
    if (mask & GCClipMask) rectangleClip.reset();
    if (mask & GCDashList) {
        // The single value means equal on and off dashes.
        const u8 length = u8(values[std::popcount(mask & u32(GCDashList - 1))]);
        if (!length) throw BadValueError(0);
        dashes = {length, length};
    }
    while (mask) {
        const u32 bit = mask & (0u - mask);
        attributes[std::countr_zero(bit)] = *values++;
        mask ^= bit;
    }
}

void PaintState::CopyValues(const PaintState& source, u32 mask) {
    if (mask & ~allowed) throw BadValueError(mask);
    if (depth != source.depth) throw BadMatchError();
    if (mask & GCClipMask) rectangleClip = source.rectangleClip;
    if (mask & GCTile) tile = source.tile;
    if (mask & GCStipple) stipple = source.stipple;
    if (mask & GCDashList) dashes = source.dashes;
    if (mask == allowed) {
        attributes = source.attributes;
        return;
    }
    while (mask) {
        const u32 bit = mask & (0u - mask);
        const auto index = std::countr_zero(bit);
        attributes[index] = source.attributes[index];
        mask ^= bit;
    }
}

void PaintState::SetClipRectangles(s16 x, s16 y, const xRectangle* rectangles, size_t count) {
    auto region = std::make_shared<std::vector<Rect>>();
    region->reserve(count);
    for (size_t index = 0; index < count; ++index) {
        const auto& r = rectangles[index];
        region->push_back({r.x, r.y, s32{r.x} + r.width, s32{r.y} + r.height});
    }
    attributes[std::countr_zero(u32(GCClipXOrigin))] = u32(x);
    attributes[std::countr_zero(u32(GCClipYOrigin))] = u32(y);
    attributes[std::countr_zero(u32(GCClipMask))] = None;
    rectangleClip = std::move(region);
}

void PaintState::SetDashes(u32 offset, std::span<const u8> lengths) {
    if (lengths.empty()) throw BadValueError(0);
    for (const u8 length : lengths)
        if (!length) throw BadValueError(0);
    dashes.assign(lengths.begin(), lengths.end());
    attributes[std::countr_zero(u32(GCDashOffset))] = offset;
}

bool PaintState::Covers(const Rect& area) const {
    if (!rectangleClip) return true;
    const s32 x = static_cast<s16>(attributes[std::countr_zero(u32(GCClipXOrigin))]);
    const s32 y = static_cast<s16>(attributes[std::countr_zero(u32(GCClipYOrigin))]);
    return std::ranges::any_of(*rectangleClip, [&](const Rect& r) {
        return r.left + x <= area.left && r.top + y <= area.top && r.right + x >= area.right && r.bottom + y >= area.bottom;
    });
}

void PaintState::ClipArea(const Rect& area, std::vector<Rect>& parts) const {
    parts.clear();
    if (area.Empty()) return;
    if (!rectangleClip) { parts.push_back(area); return; }
    const s32 x = static_cast<s16>(attributes[std::countr_zero(u32(GCClipXOrigin))]);
    const s32 y = static_cast<s16>(attributes[std::countr_zero(u32(GCClipYOrigin))]);
    for (const auto& r : *rectangleClip) {
        const Rect part = area.Intersection({r.left + x, r.top + y, r.right + x, r.bottom + y});
        if (!part.Empty()) parts.push_back(part);
    }
}

std::vector<Rect> PaintState::Visible(const NativeDrawable& image, std::span<const Rect> areas) const {
    const Rect extent{0, 0, image.GetWidth(), image.GetHeight()};
    std::vector<Rect> visible, parts;
    visible.reserve(areas.size());
    for (const auto& area : areas) {
        const Rect inside = area.Intersection(extent);
        if (inside.Empty()) continue;
        if (!rectangleClip) { visible.push_back(inside); continue; }
        ClipArea(inside, parts);
        visible.insert(visible.end(), parts.begin(), parts.end());
    }
    return visible;
}

void PaintState::Solid(NativeDrawable& image, std::span<const Rect> visible, u32 pixel) const {
    // Copied pixels are opaque; raster functions keep what their mask excludes.
    if (PlainCopy()) image.FillRects(visible, pixel | 0xff000000);
    else image.CombineRects(visible, pixel, GetFunction(), WriteMask());
}

void PaintState::Fill(NativeDrawable& image, std::span<const Rect> visible, u32 pixel, bool styled,
                      s32 originX, s32 originY) const {
    const u32 style = attributes[std::countr_zero(u32(GCFillStyle))];
    // Without a tile (the default one is the foreground) or stipple the fill is solid.
    const auto& pattern = style == FillTiled ? tile : stipple;
    if (!styled || style == FillSolid || !pattern || !pattern->GetWidth() || !pattern->GetHeight()) {
        Solid(image, visible, pixel);
        return;
    }
    const s32 width = pattern->GetWidth(), height = pattern->GetHeight();
    std::vector<u32> cells(size_t(width) * height);
    pattern->ReadPixels(reinterpret_cast<u8*>(cells.data()), 0, 0, width, height, width);
    const s32 left = originX + static_cast<s16>(attributes[std::countr_zero(u32(GCTileStipXOrigin))]);
    const s32 top = originY + static_cast<s16>(attributes[std::countr_zero(u32(GCTileStipYOrigin))]);
    const auto wrap = [](s32 value, s32 size) { const s32 r = value % size; return r < 0 ? r + size : r; };
    if (style == FillStippled) {
        // Only the set bits are drawn: fill their runs.
        std::vector<Rect> runs;
        for (const auto& area : visible)
            for (s32 y = area.top; y < area.bottom; ++y) {
                const u32* row = cells.data() + size_t(wrap(y - top, height)) * width;
                for (s32 x = area.left; x < area.right; ++x) {
                    if (!(row[wrap(x - left, width)] & 1)) continue;
                    s32 end = x + 1;
                    while (end < area.right && (row[wrap(end - left, width)] & 1)) ++end;
                    runs.push_back({x, y, end, y + 1});
                    x = end;
                }
            }
        if (!runs.empty()) Solid(image, runs, pixel);
        return;
    }
    if (style == FillOpaqueStippled)
        for (auto& cell : cells) cell = (cell & 1) ? pixel : GetBackground();
    if (PlainCopy()) for (auto& cell : cells) cell |= 0xff000000;
    std::vector<u32> source;
    for (const auto& area : visible) {
        const s32 columns = area.right - area.left, rows = area.bottom - area.top;
        if (columns <= 0 || rows <= 0) continue;
        source.resize(size_t(columns) * rows);
        for (s32 y = 0; y < rows; ++y) {
            const u32* from = cells.data() + size_t(wrap(area.top + y - top, height)) * width;
            u32* to = source.data() + size_t(y) * columns;
            s32 column = wrap(area.left - left, width);
            for (s32 x = 0; x < columns; ++x) {
                to[x] = from[column];
                if (++column == width) column = 0;
            }
        }
        const Rect one[]{area};
        if (PlainCopy())
            image.WritePixels(reinterpret_cast<const u8*>(source.data()), 0, 0, area.left, area.top,
                              columns, rows, columns);
        else image.CombineImage(one, source.data(), columns, area.left, area.top, GetFunction(), WriteMask());
    }
}
} // namespace ludashi::x11
