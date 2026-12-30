// SHAPE extension 1.1: bounding and input shapes of windows. Wine uses it for SetWindowRgn,
// colour-key and per-pixel-alpha layered windows (a 1-bit mask pixmap) and click-through windows.
// The scene draws a shaped window only inside its bounding shape and pointer hit testing uses
// both shapes. A clip shape is stored and reported but does not restrict drawing requests, and
// ShapeSelectInput is not implemented (Wine does not use either).
#include "core/client_session.h"
#include "core/display_runtime.h"
#include "core/window_tree.h"
#include "core/request_error.h"
#include "native_drawable.h"
#include "native_screen.h"

#include <algorithm>
#include <memory>

namespace ludashi::x11 {
namespace {

enum Minor : u8 { ShapeQueryVersion, ShapeRects, ShapeBits, ShapeMerge, ShapeMove, ShapeExtents, ShapeSelect,
                  ShapeSelected, ShapeGetRects };
enum Kind : u8 { Bounding, Clip, Input };
enum Operation : u8 { Set, Union, Intersect, Subtract, Invert };
constexpr size_t kMaxBoxes = 1u << 18;

RegionRef& Slot(WindowNode& window, u8 kind) {
    if (kind > Input) throw BadValueError(kind);
    return kind == Bounding ? window.boundingShape : kind == Clip ? window.clipShape : window.inputShape;
}

// The region an unshaped window has.
Box DefaultBox(const WindowNode& window, u8 kind) {
    const s32 border = kind == Clip ? 0 : window.GetBorderWidth();
    return {-border, -border, s32(window.GetWidth()) + border, s32(window.GetHeight()) + border};
}

Region CurrentRegion(WindowNode& window, u8 kind) {
    const auto& slot = Slot(window, kind);
    return slot ? *slot : Region{DefaultBox(window, kind)};
}

// A depth-1 pixmap as boxes: the set bits.
Region FromBitmap(NativeDrawable& bitmap) {
    const u32 width = bitmap.GetWidth(), height = bitmap.GetHeight();
    std::vector<u32> pixels(size_t(width) * height);
    bitmap.ReadPixels(reinterpret_cast<u8*>(pixels.data()), 0, 0, u16(width), u16(height), u16(width));
    Region out;
    size_t previous = 0, previousCount = 0;
    for (u32 y = 0; y < height; ++y) {
        const u32* row = pixels.data() + size_t(y) * width;
        const size_t start = out.size();
        for (u32 x = 0; x < width;) {
            if (!(row[x] & 1)) { ++x; continue; }
            u32 end = x + 1;
            while (end < width && (row[end] & 1)) ++end;
            out.push_back({s32(x), s32(y), s32(end), s32(y + 1)});
            x = end;
        }
        const size_t count = out.size() - start;
        bool same = count && count == previousCount && out[previous].y2 == s32(y);
        for (size_t i = 0; same && i < count; ++i)
            same = out[previous + i].x1 == out[start + i].x1 && out[previous + i].x2 == out[start + i].x2;
        if (same) {
            for (size_t i = 0; i < count; ++i) out[previous + i].y2 = s32(y + 1);
            out.resize(start);
        } else if (count) {
            previous = start;
            previousCount = count;
        }
        if (out.size() > kMaxBoxes) throw BadAllocError();
    }
    return out;
}

struct Rectangle16 { s16 x, y; u16 width, height; };

} // namespace

// `source` is null for "no shape" (ShapeMask with None, ShapeCombine of an unshaped window).
void ClientSession::ApplyShape(WindowNode& window, u8 kind, u8 operation, const Region* source, s32 x, s32 y) {
    if (operation > Invert) throw BadValueError(operation);
    auto& slot = Slot(window, kind);
    RegionRef next;
    if (source) {
        Region moved = TranslateRegion(*source, x, y);
        // As the X server does it: on a window without a shape, Union changes nothing,
        // Intersect takes the source and Invert gives an empty region.
        if (operation == Set || (operation == Intersect && !slot)) {
            next = std::make_shared<const Region>(CombineRegions(moved, {}, RegionOp::Union));
        } else if (operation == Union) {
            if (!slot) return;
            next = std::make_shared<const Region>(CombineRegions(*slot, moved, RegionOp::Union));
        } else if (operation == Invert) {
            next = std::make_shared<const Region>(
                slot ? CombineRegions(moved, *slot, RegionOp::Subtract) : Region{});
        } else {
            next = std::make_shared<const Region>(CombineRegions(CurrentRegion(window, kind), moved,
                operation == Intersect ? RegionOp::Intersect : RegionOp::Subtract));
        }
    } else if (operation != Set) {
        return;
    }
    if (next && next->size() > kMaxBoxes) throw BadAllocError();
    if (slot == next || (slot && next && *slot == *next)) return;
    slot = std::move(next);
    if (kind == Clip) return;
    if (kind == Bounding) {
        window.drawShape = slot && slot->size() > kMaxDrawBoxes
            ? std::make_shared<const Region>(CoarsenRegion(*slot)) : slot;
        server.GetScreen().PostInvalidate();
    }
    server.Windows().UpdatePointer(NotifyNormal);
}

void ClientSession::ProcShape() {
    const u8 minor = GetRequestData<xReq>()->data;
    const auto window = [&](u32 id) -> WindowNode& {
        auto* found = GetResourceAs<WindowNode>(id);
        if (!found) throw BadWindowError(id);
        return *found;
    };
    switch (minor) {
    case ShapeQueryVersion: {
        RequireExactRequest<xReq>();
        struct Reply { u8 type{}, pad{}; u16 sequence{}; u32 length{}; u16 major{}, minor{}; u32 rest[5]{}; } reply;
        static_assert(sizeof(Reply) == 32);
        reply.type = X_Reply; reply.sequence = sequence; reply.major = 1; reply.minor = 1;
        WriteImmediately(&reply, sizeof(reply));
        return;
    }
    case ShapeRects: {
        struct Request { xReq header; u8 operation, kind, ordering, pad; u32 window; s16 x, y; };
        static_assert(sizeof(Request) == 16);
        const auto& request = *GetRequestData<Request>();
        if ((request_size - sizeof(Request)) % sizeof(Rectangle16)) throw BadLengthError();
        const size_t count = (request_size - sizeof(Request)) / sizeof(Rectangle16);
        if (count > kMaxBoxes) throw BadAllocError();
        const auto* rectangles = reinterpret_cast<const Rectangle16*>(&request + 1);
        Region source;
        source.reserve(count);
        for (size_t i = 0; i < count; ++i) {
            const auto& r = rectangles[i];
            source.push_back({r.x, r.y, r.x + s32(r.width), r.y + s32(r.height)});
        }
        ApplyShape(window(request.window), request.kind, request.operation, &source, request.x, request.y);
        return;
    }
    case ShapeBits: {
        struct Request { xReq header; u8 operation, kind; u16 pad; u32 window; s16 x, y; u32 bitmap; };
        static_assert(sizeof(Request) == 20);
        RequireExactRequest<Request>();
        const auto& request = *GetRequestData<Request>();
        auto& target = window(request.window);
        if (!request.bitmap) {
            ApplyShape(target, request.kind, request.operation, nullptr, 0, 0);
            return;
        }
        auto* bitmap = GetDrawable(request.bitmap);
        if (!bitmap) throw BadPixmapError(request.bitmap);
        if (bitmap->GetDepth() != 1) throw BadMatchError();
        const Region source = FromBitmap(*bitmap);
        ApplyShape(target, request.kind, request.operation, &source, request.x, request.y);
        return;
    }
    case ShapeMerge: {
        struct Request { xReq header; u8 operation, kind, sourceKind, pad; u32 window; s16 x, y; u32 source; };
        static_assert(sizeof(Request) == 20);
        RequireExactRequest<Request>();
        const auto& request = *GetRequestData<Request>();
        auto& from = window(request.source);
        const Region source = CurrentRegion(from, request.sourceKind);
        ApplyShape(window(request.window), request.kind, request.operation, &source, request.x, request.y);
        return;
    }
    case ShapeMove: {
        struct Request { xReq header; u8 kind, pad[3]; u32 window; s16 x, y; };
        static_assert(sizeof(Request) == 16);
        RequireExactRequest<Request>();
        const auto& request = *GetRequestData<Request>();
        auto& target = window(request.window);
        auto& slot = Slot(target, request.kind);
        if (!slot) return;
        const Region moved = TranslateRegion(*slot, request.x, request.y);
        ApplyShape(target, request.kind, Set, &moved, 0, 0);
        return;
    }
    case ShapeExtents: {
        struct Request { xReq header; u32 window; };
        RequireExactRequest<Request>();
        auto& target = window(GetRequestData<Request>()->window);
        struct Reply {
            u8 type{}, pad{}; u16 sequence{}; u32 length{};
            u8 boundingShaped{}, clipShaped{}; u16 pad2{};
            Rectangle16 bounding{}, clip{}; u32 pad3{};
        } reply;
        static_assert(sizeof(Reply) == 32);
        reply.type = X_Reply; reply.sequence = sequence;
        const auto extents = [&](u8 kind) {
            const Box e = RegionExtents(CurrentRegion(target, kind));
            return Rectangle16{s16(e.x1), s16(e.y1), u16(e.x2 - e.x1), u16(e.y2 - e.y1)};
        };
        reply.boundingShaped = bool(target.boundingShape);
        reply.clipShaped = bool(target.clipShape);
        reply.bounding = extents(Bounding);
        reply.clip = extents(Clip);
        WriteImmediately(&reply, sizeof(reply));
        return;
    }
    case ShapeGetRects: {
        struct Request { xReq header; u32 window; u8 kind, pad[3]; };
        static_assert(sizeof(Request) == 12);
        RequireExactRequest<Request>();
        const auto& request = *GetRequestData<Request>();
        const Region region = CurrentRegion(window(request.window), request.kind);
        struct Reply { u8 type{}, ordering{}; u16 sequence{}; u32 length{}, count{}; u32 rest[5]{}; } reply;
        static_assert(sizeof(Reply) == 32);
        reply.type = X_Reply; reply.sequence = sequence;
        reply.ordering = 3; // YXBanded
        reply.count = u32(region.size());
        reply.length = u32(region.size() * 2);
        std::vector<Rectangle16> rectangles;
        rectangles.reserve(region.size());
        for (const auto& b : region)
            rectangles.push_back({s16(b.x1), s16(b.y1), u16(b.x2 - b.x1), u16(b.y2 - b.y1)});
        Write(&reply, sizeof(reply));
        if (!rectangles.empty()) Write(rectangles.data(), rectangles.size() * sizeof(Rectangle16));
        Flush();
        return;
    }
    default:
        throw XRequestError(BadImplementation, 0);
    }
}

} // namespace ludashi::x11
