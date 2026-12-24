#pragma once

#include <array>
#include <bit>
#include <memory>
#include <span>
#include <vector>
#include <X11/X.h>
#include <X11/Xprotostr.h>
#include "base/rectangle.h"
#include "core/protocol_object.h"
#include "core/offscreen_image.h"

namespace ludashi::x11 {
class NativeDrawable;

class PaintState final : public ProtocolObject {
public:
    PaintState(u32 id, u8 depth);
    void UpdateValues(u32 mask, const u32* values);
    void CopyValues(const PaintState& source, u32 mask);
    void SetClipRectangles(s16 x, s16 y, const xRectangle* rectangles, size_t count);
    bool ReportsExposures() const { return attributes[std::countr_zero(u32(GCGraphicsExposures))] != 0; }
    u8 GetDepth() const { return depth; }
    u32 GetFunction() const { return attributes[0]; }
    // The bits of a pixel this GC writes on a drawable of its depth (plane mask).
    u32 WriteMask() const { return attributes[1] & (depth >= 32 ? ~0u : (1u << depth) - 1); }
    // GXcopy of every plane: the ordinary (fast) paths apply.
    bool PlainCopy() const {
        return GetFunction() == GXcopy && WriteMask() == (depth >= 32 ? ~0u : (1u << depth) - 1);
    }
    u32 GetForeground() const { return attributes[2]; }
    u32 GetBackground() const { return attributes[3]; }
    u32 GetLineWidth() const { return attributes[4]; }
    u32 GetLineStyle() const { return attributes[std::countr_zero(u32(GCLineStyle))]; }
    u32 GetCapStyle() const { return attributes[std::countr_zero(u32(GCCapStyle))]; }
    u32 GetJoinStyle() const { return attributes[std::countr_zero(u32(GCJoinStyle))]; }
    // SetDashes, or GCDashList/GCDashOffset: lengths in pixels, never empty nor zero.
    void SetDashes(u32 offset, std::span<const u8> lengths);
    std::span<const u8> Dashes() const { return dashes; }
    u32 DashOffset() const { return attributes[std::countr_zero(u32(GCDashOffset))]; }
    // True when the clip lets all of `area` through.
    bool Covers(const Rect& area) const;
    bool WindingFill() const { return attributes[std::countr_zero(u32(GCFillRule))] == WindingRule; }
    bool PieSlice() const { return attributes[std::countr_zero(u32(GCArcMode))] == ArcPieSlice; }
    bool IncludesInferiors() const {
        return attributes[std::countr_zero(u32(GCSubwindowMode))] == IncludeInferiors;
    }
    bool HasClip() const { return rectangleClip != nullptr; }
    // GCTile / GCStipple: the GC keeps the pixmap's pixels alive after FreePixmap.
    void SetTile(sp<NativeDrawable> image) { tile = std::move(image); }
    void SetStipple(sp<NativeDrawable> image) { stipple = std::move(image); }
    // The parts of `area` (drawable coordinates) inside the clip rectangles; all of it
    // without a clip. An empty result means nothing may be drawn.
    void ClipArea(const Rect& area, std::vector<Rect>& parts) const;
    // Fills areas (already Visible) with a pixel value through the raster function.
    // With `styled` the fill style applies (tiled or stippled; its origin is the GC's
    // tile origin moved by originX/originY). Pixmap clip masks are not done.
    void Fill(NativeDrawable& image, std::span<const Rect> areas, u32 pixel, bool styled,
              s32 originX, s32 originY) const;
    // The parts of the areas inside the drawable and the clip.
    std::vector<Rect> Visible(const NativeDrawable& image, std::span<const Rect> areas) const;

private:
    void Solid(NativeDrawable& image, std::span<const Rect> areas, u32 pixel) const;
    const u8 depth;
    std::array<u32, 23> attributes;
    std::vector<u8> dashes{4, 4};
    // Null means no rectangular clip; an empty region clips every pixel.
    // Immutable regions allow CopyGC to share storage without aliasing later edits.
    std::shared_ptr<const std::vector<Rect>> rectangleClip;
    sp<NativeDrawable> tile, stipple;
};
} // namespace ludashi::x11
