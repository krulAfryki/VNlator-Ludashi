#include "core/client_session.h"

#include <X11/extensions/shmproto.h>
#include "native_drawable.h"
#include "core/wire_extensions.h"
#include "core/paint_state.h"
#include "core/sysv_segments.h"
#include "core/display_runtime.h"
#include "native_screen.h"
#include "core/window_node.h"
#include <algorithm>
#include <cstring>
#include <bit>
#include <vector>
#include "core/raster.h"
#include "core/draw_into.h"

namespace ludashi::x11 {
namespace {
raster::LineStyle StyleOf(const PaintState& context) {
    raster::LineStyle style;
    style.width = context.GetLineWidth() & 0xffff;
    style.cap = context.GetCapStyle();
    style.join = context.GetJoinStyle();
    style.dashed = context.GetLineStyle() != LineSolid;
    style.dashes = context.Dashes();
    style.offset = context.DashOffset() & 0xffff;
    return style;
}
} // namespace

// Draws stroked pixels: the odd dashes show only with LineDoubleDash, in the background.
void ClientSession::PaintStroke(u32 drawable, NativeDrawable& image, const PaintState& context,
                                std::span<const Rect> on, std::span<const Rect> off) {
    if (context.GetLineStyle() == LineDoubleDash)
        Paint(drawable, image, context, off, context.GetBackground());
    Paint(drawable, image, context, on, context.GetForeground());
}

std::pair<NativeDrawable*, const PaintState*> ClientSession::PaintTarget(u32 drawable, u32 gc,
                                                                        bool sameDepth) const {
    auto* image = GetDrawable(drawable);
    if (!image) throw BadDrawableError(drawable);
    const auto* context = GetResourceAs<PaintState>(gc);
    if (!context) throw BadGCError(gc);
    if (sameDepth && context->GetDepth() != image->GetDepth()) throw BadMatchError();
    return {image, context};
}

void ClientSession::Paint(u32 drawable, NativeDrawable& image, const PaintState& context,
                          std::span<const Rect> areas, u32 pixel, bool styled) {
    DrawInto(drawable, image, context, context.Visible(image, areas),
             [&](NativeDrawable& target, const std::vector<Rect>& parts, s32 x, s32 y) {
        // x/y: the offset of a child drawn through, for the tile origin.
        context.Fill(target, parts, pixel, styled, -x, -y);
    });
}

void ClientSession::Combine(u32 drawable, NativeDrawable& image, const PaintState& context, const u32* source,
                            u32 stride, s32 x, s32 y, s32 width, s32 height) {
    const Rect area{x, y, x + width, y + height};
    DrawInto(drawable, image, context, context.Visible(image, {&area, 1}),
             [&](NativeDrawable& target, const std::vector<Rect>& parts, s32 childX, s32 childY) {
        target.CombineImage(parts, source, stride, x - childX, y - childY, context.GetFunction(), context.WriteMask());
    });
}

void ClientSession::ApplyRasterCommand(u8 opcode) {
    switch (opcode) {
    case X_PolyFillRectangle: {
        const auto& request = *GetRequestData<xPolyFillRectangleReq>();
        const size_t bytes = request_size - sizeof(request);
        if (bytes % sizeof(xRectangle)) throw BadLengthError();
        const auto [image, context] = PaintTarget(request.drawable, request.gc);
        const auto rectangles = std::span(reinterpret_cast<const xRectangle*>(&request + 1), bytes / sizeof(xRectangle));
        std::vector<Rect> areas;
        areas.reserve(rectangles.size());
        for (const auto& r : rectangles)
            areas.push_back({r.x, r.y, s32{r.x} + r.width, s32{r.y} + r.height});
        Paint(request.drawable, *image, *context, areas, context->GetForeground());
        return;
    }
    case X_PolyRectangle: {
        const auto& request = *GetRequestData<xPolyRectangleReq>();
        const size_t bytes = request_size - sizeof(request);
        if (bytes % sizeof(xRectangle)) throw BadLengthError();
        const auto [image, context] = PaintTarget(request.drawable, request.gc);
        const auto rectangles = std::span(reinterpret_cast<const xRectangle*>(&request + 1), bytes / sizeof(xRectangle));
        const Rect bounds{0, 0, image->GetWidth(), image->GetHeight()};
        const auto style = StyleOf(*context);
        const s32 stroke = style.width, half = stroke / 2;
        std::vector<Rect> on, off;
        for (const auto& r : rectangles) {
            // Solid mitred outlines, the common wide case: four bars, exact and cheap.
            if (stroke && !style.dashed && style.join == JoinMiter) {
                const Rect outer{r.x - half, r.y - half, s32{r.x} + r.width + stroke - half,
                                 s32{r.y} + r.height + stroke - half};
                if (r.width <= stroke || r.height <= stroke) { on.push_back(outer); continue; }
                on.push_back({outer.left, outer.top, outer.right, outer.top + stroke});
                on.push_back({outer.left, outer.bottom - stroke, outer.right, outer.bottom});
                on.push_back({outer.left, outer.top + stroke, outer.left + stroke, outer.bottom - stroke});
                on.push_back({outer.right - stroke, outer.top + stroke, outer.right, outer.bottom - stroke});
                continue;
            }
            const s16 right = s16(r.x + r.width), bottom = s16(r.y + r.height);
            const xPoint outline[]{{r.x, r.y}, {right, r.y}, {right, bottom}, {r.x, bottom}, {r.x, r.y}};
            raster::Path(outline, style, bounds, on, off);
            if (on.size() + off.size() > 4'000'000) throw BadAllocError();
        }
        PaintStroke(request.drawable, *image, *context, on, off);
        return;
    }
    case X_PolyPoint: {
        const auto& request = *GetRequestData<xPolyPointReq>();
        const size_t bytes = request_size - sizeof(request);
        if (bytes % sizeof(xPoint)) throw BadLengthError();
        if (request.coordMode > CoordModePrevious) throw BadValueError(request.coordMode);
        const auto [image, context] = PaintTarget(request.drawable, request.gc);
        std::vector<Rect> areas;
        raster::Points({reinterpret_cast<const xPoint*>(&request + 1), bytes / sizeof(xPoint)},
                       request.coordMode == CoordModePrevious, {0, 0, image->GetWidth(), image->GetHeight()}, areas);
        Paint(request.drawable, *image, *context, areas, context->GetForeground(), false); // no fill style
        return;
    }
    case X_FillPoly: {
        const auto& request = *GetRequestData<xFillPolyReq>();
        const size_t bytes = request_size - sizeof(request);
        if (bytes % sizeof(xPoint)) throw BadLengthError();
        if (request.coordMode > CoordModePrevious) throw BadValueError(request.coordMode);
        const auto [image, context] = PaintTarget(request.drawable, request.gc);
        std::vector<Rect> areas;
        raster::Polygon({reinterpret_cast<const xPoint*>(&request + 1), bytes / sizeof(xPoint)},
                        request.coordMode == CoordModePrevious, context->WindingFill(),
                        {0, 0, image->GetWidth(), image->GetHeight()}, areas);
        Paint(request.drawable, *image, *context, areas, context->GetForeground());
        return;
    }
    case X_PolyArc:
    case X_PolyFillArc: {
        const auto& request = *GetRequestData<xPolyArcReq>(); // Same layout as PolyFillArc.
        const size_t bytes = request_size - sizeof(request);
        if (bytes % sizeof(xArc)) throw BadLengthError();
        const auto [image, context] = PaintTarget(request.drawable, request.gc);
        const Rect bounds{0, 0, image->GetWidth(), image->GetHeight()};
        std::vector<Rect> areas;
        for (const auto& arc : std::span(reinterpret_cast<const xArc*>(&request + 1), bytes / sizeof(xArc))) {
            if (opcode == X_PolyFillArc) raster::FillArc(arc, context->PieSlice(), bounds, areas);
            else raster::StrokeArc(arc, context->GetLineWidth() & 0xffff, bounds, areas);
            // Arcs far outnumbering the screen's pixels are not a real drawing.
            if (areas.size() > 4'000'000) throw BadAllocError();
        }
        Paint(request.drawable, *image, *context, areas, context->GetForeground());
        return;
    }
    case X_CopyPlane: {
        const auto& request = *GetRequestData<xCopyPlaneReq>();
        auto* source = GetDrawable(request.srcDrawable);
        if (!source) throw BadDrawableError(request.srcDrawable);
        const auto [image, context] = PaintTarget(request.dstDrawable, request.gc, false);
        if (!std::has_single_bit(u32(request.bitPlane))) throw BadValueError(request.bitPlane);
        // Source clipped as for CopyArea; a set bit draws foreground, a clear one background.
        int sx = request.srcX, sy = request.srcY, dx = request.dstX, dy = request.dstY;
        int width = request.width, height = request.height;
        if (sx < 0) { dx -= sx; width += sx; sx = 0; }
        if (sy < 0) { dy -= sy; height += sy; sy = 0; }
        width = std::min({width, int(source->GetWidth()) - sx, int(image->GetWidth()) - dx});
        height = std::min({height, int(source->GetHeight()) - sy, int(image->GetHeight()) - dy});
        if (width > 0 && height > 0) {
            std::vector<u32> pixels(size_t(width) * height);
            auto& screen = server.GetScreen();
            screen.MaterializeAliases(source);
            auto* bytes = reinterpret_cast<u8*>(pixels.data());
            auto* window = GetResourceAs<WindowNode>(request.srcDrawable);
            if (!window || !screen.ReadPresentedPixels(*window, *source, bytes, sx, sy, width, height, width))
                source->ReadPixels(bytes, sx, sy, width, height, width);
            std::vector<Rect> set, clear;
            for (int y = 0; y < height; ++y) {
                const u32* row = pixels.data() + size_t(y) * width;
                for (int x = 0; x < width;) {
                    const bool bit = row[x] & request.bitPlane;
                    int end = x + 1;
                    while (end < width && bool(row[end] & request.bitPlane) == bit) ++end;
                    (bit ? set : clear).push_back({dx + x, dy + y, dx + end, dy + y + 1});
                    x = end;
                }
            }
            Paint(request.dstDrawable, *image, *context, set, context->GetForeground(), false);
            Paint(request.dstDrawable, *image, *context, clear, context->GetBackground(), false);
        }
        if (context->ReportsExposures()) {
            xEvent event{}; event.u.u.type = NoExpose; event.u.noExposure.drawable = request.dstDrawable;
            event.u.noExposure.majorEvent = X_CopyPlane; DeliverEvent(event);
        }
        return;
    }
    case X_SetDashes: {
        const auto& request = *GetRequestData<xSetDashesReq>();
        if (request.nDashes > request_size - sizeof(request)) throw BadLengthError();
        auto* context = GetResourceAs<PaintState>(request.gc);
        if (!context) throw BadGCError(request.gc);
        context->SetDashes(request.dashOffset, {reinterpret_cast<const u8*>(&request + 1), request.nDashes});
        return;
    }
    // Not implemented, and silently so: Xlib's default error handler exits the game.
    // There are no core fonts for the text requests (Wine draws its text itself).
    case X_PolyText8: case X_PolyText16: case X_ImageText8: case X_ImageText16:
        return;
    case X_PolyLine: {
        const auto& request = *GetRequestData<xPolyLineReq>();
        const size_t bytes = request_size - sizeof(request);
        if (bytes % sizeof(xPoint)) throw BadLengthError();
        if (request.coordMode > CoordModePrevious) throw BadValueError(request.coordMode);
        const auto [image, context] = PaintTarget(request.drawable, request.gc);
        auto points = std::span(reinterpret_cast<const xPoint*>(&request + 1), bytes / sizeof(xPoint));
        std::vector<xPoint> absolute;
        if (request.coordMode == CoordModePrevious && !points.empty()) {
            absolute.assign(points.begin(), points.end());
            for (size_t index = 1; index < absolute.size(); ++index) {
                absolute[index].x += absolute[index - 1].x;
                absolute[index].y += absolute[index - 1].y;
            }
            points = absolute;
        }
        std::vector<Rect> on, off;
        raster::Path(points, StyleOf(*context), {0, 0, image->GetWidth(), image->GetHeight()}, on, off);
        PaintStroke(request.drawable, *image, *context, on, off);
        return;
    }
    case X_PolySegment: {
        const auto& request = *GetRequestData<xPolySegmentReq>();
        const size_t bytes = request_size - sizeof(request);
        if (bytes % sizeof(xSegment)) throw BadLengthError();
        const auto [image, context] = PaintTarget(request.drawable, request.gc);
        const Rect bounds{0, 0, image->GetWidth(), image->GetHeight()};
        const auto style = StyleOf(*context);
        std::vector<Rect> on, off;
        for (const auto& s : std::span(reinterpret_cast<const xSegment*>(&request + 1), bytes / sizeof(xSegment))) {
            const xPoint ends[]{{s.x1, s.y1}, {s.x2, s.y2}};
            raster::Path(ends, style, bounds, on, off);
            if (on.size() + off.size() > 4'000'000) throw BadAllocError();
        }
        PaintStroke(request.drawable, *image, *context, on, off);
        return;
    }
    default:
        throw BadRequestError();
    }
}

void ClientSession::UploadImage(u8) {
    const auto& request = *GetRequestData<xPutImageReq>();
    auto* image = GetDrawable(request.drawable);
    if (!image) throw BadDrawableError(request.drawable);
    const auto* context = GetResourceAs<PaintState>(request.gc);
    if (!context) throw BadGCError(request.gc);
    if (request.format > ZPixmap) throw BadValueError(request.format);
    if (request.format == XYBitmap && request.depth != 1) throw BadMatchError();
    // A bitmap (depth 1, XY formats) may be drawn on a drawable of any depth.
    if ((request.format != XYBitmap && request.depth != image->GetDepth()) ||
            (request.format == ZPixmap && request.leftPad) || request.leftPad >= 32)
        throw BadMatchError();
    const bool binary = request.depth == 1;
    if (image->GetDepth() != 1 && image->GetDepth() != 24 && image->GetDepth() != 32) throw BadMatchError();
    const uint64_t rowBytes = binary ? (u32{request.width} + request.leftPad + 31) / 32 * 4
                                     : u32{request.width} * 4;
    if (rowBytes * request.height > request_size - sizeof(request)) throw BadLengthError();
    const auto* pixels = request_buffer.data() + sizeof(request);
    auto& screen = server.GetScreen();
    auto* window = GetResourceAs<WindowNode>(request.drawable);
    // GC clip rectangles (Wine clips a window surface flush to the region it may draw).
    std::vector<Rect> clip;
    if (context->HasClip()) {
        const Rect drawn{request.dstX, request.dstY, request.dstX + s32{request.width},
                         request.dstY + s32{request.height}};
        context->ClipArea(drawn.Intersection({0, 0, image->GetWidth(), image->GetHeight()}), clip);
        if (clip.empty()) { screen.HudFrame(request.drawable); return; }
    }
    const auto* region = context->HasClip() ? &clip : nullptr;
    if (!context->PlainCopy()) {
        // Raster functions and plane masks: expand to pixels, then combine (with the clip).
        std::vector<u32> source;
        if (binary) {
            const bool colors = request.format == XYBitmap;
            const u32 fg = colors ? context->GetForeground() : 1, bg = colors ? context->GetBackground() : 0;
            source.resize(size_t{request.width} * request.height);
            for (u32 y = 0; y < request.height; ++y)
                for (u32 x = 0; x < request.width; ++x) {
                    const u32 bit = x + request.leftPad;
                    source[size_t(y) * request.width + x] = (pixels[y * rowBytes + bit / 8] >> (bit % 8) & 1) ? fg : bg;
                }
        }
        if (request.width && request.height)
            Combine(request.drawable, *image, *context, binary ? source.data() : reinterpret_cast<const u32*>(pixels),
                    request.width, request.dstX, request.dstY, request.width, request.height);
        screen.HudFrame(request.drawable);
        return;
    }
    // IncludeInferiors (Wine GDI on a window): children get the pixels; a parent area fully
    // covered by a mapped child is not visible on X, so it is not written at all.
    const bool covered = window && !binary && context->IncludesInferiors() &&
        screen.PaintThroughChildren(*window, request.dstX, request.dstY, request.width, request.height,
                                    pixels, 0, 0, request.width, region);
    if (!covered) {
        if (window) screen.PrepareCoreWrite(*window);
        screen.MutateDrawable(image, [&] {
            if (binary) {
                // XYPixmap/ZPixmap bits are the pixel values; XYBitmap uses the GC colours.
                const bool colors = request.format == XYBitmap;
                const u32 alpha = image->GetDepth() == 1 ? 0 : 0xff000000;
                image->WriteBinaryPixels(pixels, request.width, request.height,
                    (colors ? context->GetForeground() : 1) | alpha,
                    (colors ? context->GetBackground() : 0) | alpha,
                    request.dstX, request.dstY, request.leftPad, region);
            } else {
                image->WritePixels(pixels, 0, 0, request.dstX, request.dstY,
                                   request.width, request.height, request.width, region);
            }
        });
    }
    screen.HudFrame(request.drawable);
    if (window) screen.MeterPaint(request.drawable, FrameMeter::Kind::Software, Rect{request.dstX, request.dstY,
            request.dstX + s32{request.width}, request.dstY + s32{request.height}});
}

namespace {
// Depth-1 images travel as bitmaps (32-bit scanline pad, least significant bit first).
size_t ImageBytes(u8 depth, u32 width, u32 height) {
    return size_t{depth == 1 ? (width + 31) / 32 * 4 : width * 4} * height;
}
void PackBitmap(const u32* pixels, u32 width, u32 height, u8* out) {
    const size_t stride = (width + 31) / 32 * 4;
    std::memset(out, 0, stride * height);
    for (u32 y = 0; y < height; ++y)
        for (u32 x = 0; x < width; ++x)
            if (pixels[size_t(y) * width + x] & 1) out[y * stride + x / 8] |= u8(1u << (x % 8));
}
} // namespace

void ClientSession::DownloadImage(u8) {
    const auto& request = *GetRequestData<xGetImageReq>();
    auto* image = GetDrawable(request.drawable);
    if (!image) throw BadDrawableError(request.drawable);
    // One plane: XYPixmap and ZPixmap have the same layout.
    if (request.format != ZPixmap && !(request.format == XYPixmap && image->GetDepth() == 1))
        throw BadValueError(request.format);
    const size_t bytes = size_t{request.width} * request.height * 4;
    // Match the transport output bound before allocating the readback.
    if (bytes > 16 * 1024 * 1024 - sizeof(xGetImageReply)) throw BadAllocError();
    std::vector<u8> pixels(bytes);
    if (auto* window = GetResourceAs<WindowNode>(request.drawable)) {
        server.GetScreen().ReadWindowImage(*window, *image, pixels.data(),
                                           request.x, request.y, request.width, request.height);
    } else {
        server.GetScreen().MaterializeAliases(image);
        image->ReadPixels(pixels.data(), request.x, request.y, request.width, request.height, request.width);
    }
    server.GetScreen().metricImageReads.fetch_add(1, std::memory_order_relaxed);
    if (image->GetDepth() == 1) {
        std::vector<u8> packed(ImageBytes(1, request.width, request.height));
        PackBitmap(reinterpret_cast<const u32*>(pixels.data()), request.width, request.height, packed.data());
        pixels = std::move(packed);
    }
    xGetImageReply reply{};
    reply.type = X_Reply;
    reply.sequenceNumber = sequence;
    reply.depth = image->GetDepth();
    reply.visual = ServerID::RootVisual;
    reply.length = pixels.size() / 4;
    Write(&reply, sizeof(reply));
    Write(pixels.data(), pixels.size());
    Flush();
}

void ClientSession::ProcShmRequest() {
    const auto minor = GetRequestData<xReq>()->data;
    switch (minor) {
    case X_ShmQueryVersion: {
        xShmQueryVersionReply reply{};
        reply.type = X_Reply;
        reply.sequenceNumber = sequence;
        reply.majorVersion = 1;
        reply.minorVersion = 2;
        reply.pixmapFormat = ZPixmap;
        WriteImmediately(&reply, sizeof(reply));
        return;
    }
    case X_ShmAttach: {
        const auto& request = *GetRequestData<xShmAttachReq>();
        CheckResourceID(request.shmseg);
        if (GetResource(request.shmseg)) throw BadIdChoiceError(request.shmseg);
        const auto [entry, inserted] = shmSegments.insert(request.shmseg);
        if (!server.Segments().Attach(request.shmseg, request.shmid)) {
            if (inserted) shmSegments.erase(entry);
            throw BadAccessError();
        }
        return;
    }
    case X_ShmDetach: {
        const auto id = GetRequestData<xShmDetachReq>()->shmseg;
        if (!server.Segments().Detach(id))
            throw XRequestError(WireExtensions::At(ExtensionOpcode::SharedMemory).error_base, id);
        shmSegments.erase(id);
        return;
    }
    case X_ShmPutImage: {
        const auto& request = *GetRequestData<xShmPutImageReq>();
        const auto region = server.Segments().Get(request.shmseg);
        if (!region) throw XRequestError(WireExtensions::At(ExtensionOpcode::SharedMemory).error_base, request.shmseg);
        auto* image = GetDrawable(request.drawable);
        if (!image) throw BadDrawableError(request.drawable);
        const auto* context = GetResourceAs<PaintState>(request.gc);
        if (!context) throw BadGCError(request.gc);
        if ((request.depth != 24 && request.depth != 32) || request.format != ZPixmap)
            throw BadMatchError();
        const uint64_t bytes = uint64_t{request.totalWidth} * request.totalHeight * 4;
        if (uint64_t{request.offset} + bytes > region->size ||
            u32{request.srcX} + request.srcWidth > request.totalWidth ||
            u32{request.srcY} + request.srcHeight > request.totalHeight)
            throw BadMatchError();
        const auto* pixels = static_cast<const u8*>(region->addr) + request.offset;
        auto& screen = server.GetScreen();
        auto* window = GetResourceAs<WindowNode>(request.drawable);
        std::vector<Rect> clip;
        if (context->HasClip()) {
            const Rect drawn{request.dstX, request.dstY, request.dstX + s32{request.srcWidth},
                             request.dstY + s32{request.srcHeight}};
            context->ClipArea(drawn.Intersection({0, 0, image->GetWidth(), image->GetHeight()}), clip);
        }
        const auto* area = context->HasClip() ? &clip : nullptr;
        // A clip with nothing to draw still gets the completion event below.
        const bool combine = !context->PlainCopy() && request.srcWidth && request.srcHeight;
        if (combine)
            Combine(request.drawable, *image, *context,
                    reinterpret_cast<const u32*>(pixels) + size_t{request.srcY} * request.totalWidth + request.srcX,
                    request.totalWidth, request.dstX, request.dstY, request.srcWidth, request.srcHeight);
        const bool covered = combine || (area && area->empty()) || (window && context->IncludesInferiors() &&
            screen.PaintThroughChildren(*window, request.dstX, request.dstY, request.srcWidth, request.srcHeight,
                                        pixels, request.srcX, request.srcY, request.totalWidth, area));
        if (!covered) {
            if (window) screen.PrepareCoreWrite(*window);
            screen.MutateDrawable(image, [&] {
                image->WritePixels(pixels, request.srcX, request.srcY, request.dstX, request.dstY,
                                   request.srcWidth, request.srcHeight, request.totalWidth, area);
            });
        }
        screen.HudFrame(request.drawable);
        if (window && !(area && area->empty())) screen.MeterPaint(request.drawable, FrameMeter::Kind::Software,
                Rect{request.dstX, request.dstY, request.dstX + s32{request.srcWidth}, request.dstY + s32{request.srcHeight}});
        if (request.sendEvent) {
            xShmCompletionEvent event{};
            event.type = WireExtensions::At(ExtensionOpcode::SharedMemory).event_base;
            event.sequenceNumber = sequence;
            event.drawable = request.drawable;
            event.majorEvent = request_buffer[0];
            event.minorEvent = X_ShmPutImage;
            event.shmseg = request.shmseg;
            event.offset = request.offset;
            WriteImmediately(&event, sizeof(event));
        }
        return;
    }
    case X_ShmGetImage: {
        const auto& request = *GetRequestData<xShmGetImageReq>();
        const auto region = server.Segments().Get(request.shmseg);
        if (!region) throw XRequestError(WireExtensions::At(ExtensionOpcode::SharedMemory).error_base, request.shmseg);
        auto* image = GetDrawable(request.drawable);
        if (!image) throw BadDrawableError(request.drawable);
        const bool binary = image->GetDepth() == 1;
        const uint64_t bytes = ImageBytes(image->GetDepth(), request.width, request.height);
        if ((request.format != ZPixmap && !(binary && request.format == XYPixmap)) ||
                uint64_t{request.offset} + bytes > region->size ||
                uint64_t{request.width} * request.height > 64 * 1024 * 1024)
            throw BadMatchError();
        auto* target = static_cast<u8*>(region->addr) + request.offset;
        std::vector<u32> plane; // Depth 1 is read as 32-bit pixels, then packed.
        if (binary) {
            plane.resize(size_t{request.width} * request.height);
            target = reinterpret_cast<u8*>(plane.data());
        }
        if (auto* window = GetResourceAs<WindowNode>(request.drawable)) {
            server.GetScreen().ReadWindowImage(*window, *image, target,
                                               request.x, request.y, request.width, request.height);
        } else {
            server.GetScreen().MaterializeAliases(image);
            image->ReadPixels(target, request.x, request.y, request.width, request.height, request.width);
        }
        server.GetScreen().metricImageReads.fetch_add(1, std::memory_order_relaxed);
        if (binary) PackBitmap(plane.data(), request.width, request.height,
                               static_cast<u8*>(region->addr) + request.offset);
        xShmGetImageReply reply{};
        reply.type = X_Reply;
        reply.sequenceNumber = sequence;
        reply.depth = image->GetDepth();
        reply.visual = ServerID::RootVisual;
        reply.size = bytes;
        WriteImmediately(&reply, sizeof(reply));
        return;
    }
    default:
        throw BadRequestError();
    }
}

} // namespace ludashi::x11
