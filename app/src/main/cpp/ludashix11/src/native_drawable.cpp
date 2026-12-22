#include "native_drawable.h"
#include <algorithm>
#include <chrono>
#include <cstring>
#include "core/request_error.h"

namespace ludashi::x11 {
static std::atomic<u64> next_drawable{1};
static std::atomic<u64> pixel_forks{0}, pixel_fork_bytes{0}, pixel_fork_ns{0}, pixel_fork_reused{0};
NativeDrawable::ForkStats NativeDrawable::TakeForks() {
    return {pixel_forks.exchange(0, std::memory_order_relaxed), pixel_fork_bytes.exchange(0, std::memory_order_relaxed),
            pixel_fork_ns.exchange(0, std::memory_order_relaxed), pixel_fork_reused.exchange(0, std::memory_order_relaxed)};
}
NativeDrawable::NativeDrawable(u16 w, u16 h, u8 d, AHardwareBuffer* ahb)
    : width(w), height(h), depth(d), stride(u32(w) * 4), id(next_drawable.fetch_add(1, std::memory_order_relaxed)) {
    if (!w || !h || w > 16384 || h > 16384 || u64(w) * h > 64 * 1024 * 1024)
        throw BadAllocError();
    if (ahb) {
        AHardwareBuffer_Desc desc{};
        AHardwareBuffer_describe(ahb, &desc);
        // Android gralloc may pad an AHB allocation beyond the X11 pixmap extent.
        // Keep the logical X11 size and sample only that region, without CPU copies.
        if (desc.width < w || desc.height < h || desc.stride < w || desc.layers != 1 ||
            desc.stride > UINT32_MAX / 4u)
            throw BadMatchError();
        stride = desc.stride * 4;
        AHardwareBuffer_acquire(ahb); buffer = ahb;
    } else pixels = std::make_shared<std::vector<u8>>(size_t(stride) * h);
}
NativeDrawable::~NativeDrawable() {
    if (!buffer) return;
    if (locked) AHardwareBuffer_unlock(buffer, nullptr);
    AHardwareBuffer_release(buffer);
}
void NativeDrawable::Writable(int top, int bottom) {
    if (buffer) { Map(); ++revision; return; }
    if (pixels.use_count() != 1) {
        // A frame still reads the current buffer: write into a copy (copy-on-write).
        const auto start = std::chrono::steady_clock::now();
        sp<std::vector<u8>> next;
        if (spare && spare.use_count() == 1 && spare->size() == pixels->size()) {
            next = std::move(spare);
            std::memcpy(next->data(), pixels->data(), pixels->size());
            pixel_fork_reused.fetch_add(1, std::memory_order_relaxed);
        } else next = std::make_shared<std::vector<u8>>(*pixels);
        spare = std::exchange(pixels, std::move(next));
        pixel_forks.fetch_add(1, std::memory_order_relaxed);
        pixel_fork_bytes.fetch_add(pixels->size(), std::memory_order_relaxed);
        pixel_fork_ns.fetch_add(u64(std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now() - start).count()), std::memory_order_relaxed);
    }
    ++revision;
    if (bottom < 0) { top = 0; bottom = height; }
    std::lock_guard lock(dirtyLock);
    dirtyHistory[dirtyCount++ % kDirtyHistory] = {revision, u16(std::clamp(top, 0, int(height))),
                                                  u16(std::clamp(bottom, 0, int(height)))};
}
bool NativeDrawable::DirtyRowsSince(u64 since, u64 upTo, int& top, int& bottom) const {
    if (buffer || upTo <= since) return false;
    std::lock_guard lock(dirtyLock);
    // Every CPU revision is recorded, so the span is covered if all of it is still in the ring.
    if (upTo - since > std::min<size_t>(dirtyCount, kDirtyHistory)) return false;
    int low = height, high = 0;
    u64 found = 0;
    for (size_t i = 0; i < std::min<size_t>(dirtyCount, kDirtyHistory); ++i) {
        const auto& entry = dirtyHistory[i];
        if (entry.revision <= since || entry.revision > upTo) continue;
        low = std::min(low, int(entry.top)); high = std::max(high, int(entry.bottom));
        ++found;
    }
    if (found != upTo - since) return false;
    top = low; bottom = std::max(low, high);
    return true;
}
void* NativeDrawable::Map() {
    if (buffer && !locked) {
        if (AHardwareBuffer_lock(buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN |
                AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr, &mapped) != 0)
            throw BadAccessError();
        locked = true;
    }
    return buffer ? mapped : pixels->data();
}
void NativeDrawable::ReadPixels(u8* dst, s16 x, s16 y, u16 w, u16 h, u16 dst_stride) {
    if (x < 0 || y < 0 || u32(x) + w > width || u32(y) + h > height || dst_stride < w)
        throw BadMatchError();
    const auto* src = static_cast<const u8*>(Map());
    for (u32 row = 0; row < h; ++row)
        memcpy(dst + size_t(row) * dst_stride * 4, src + size_t(y + row) * stride + x * 4, size_t(w) * 4);
}
void NativeDrawable::ReadPixelsTransient(u8* dst, s16 x, s16 y, u16 w, u16 h, u16 dst_stride) {
    if (!buffer || locked) { ReadPixels(dst, x, y, w, h, dst_stride); return; }
    if (x < 0 || y < 0 || u32(x) + w > width || u32(y) + h > height || dst_stride < w)
        throw BadMatchError();
    void* data{};
    if (AHardwareBuffer_lock(buffer, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, nullptr, &data) != 0)
        throw BadAccessError();
    const auto* src = static_cast<const u8*>(data);
    for (u32 row = 0; row < h; ++row)
        memcpy(dst + size_t(row) * dst_stride * 4, src + size_t(y + row) * stride + x * 4, size_t(w) * 4);
    AHardwareBuffer_unlock(buffer, nullptr);
}
void NativeDrawable::WritePixels(const u8* src, s16 sx, s16 sy, s16 dx, s16 dy,
                                  u16 w, u16 h, u16 src_stride, const std::vector<Rect>* clip) {
    if (!src || sx < 0 || sy < 0 || u32(sx) + w > src_stride) throw BadMatchError();
    int left = std::max(0, int(dx)), top = std::max(0, int(dy));
    int right = std::min(int(width), int(dx) + w), bottom = std::min(int(height), int(dy) + h);
    if (right <= left || bottom <= top) return;
    const Rect image{left, top, right, bottom};
    if (clip) {
        // Rows touched by the clipped parts, for the dirty-row upload.
        top = image.bottom; bottom = image.top;
        for (const auto& r : *clip) {
            const Rect part = r.Intersection(image);
            if (!part.Empty()) { top = std::min<int>(top, part.top); bottom = std::max<int>(bottom, part.bottom); }
        }
        if (bottom <= top) return;
    }
    // CopyArea can read from the same drawable. Preserve source on overlaps.
    std::vector<u8> copy;
    auto* old = static_cast<u8*>(Map());
    if (src == old) { copy.assign(src, src + size_t(stride) * height); src = copy.data(); }
    Writable(top, bottom); auto* dst = static_cast<u8*>(Map());
    const auto write = [&](const Rect& area) {
        for (int y = area.top; y < area.bottom; ++y)
            memcpy(dst + size_t(y) * stride + size_t(area.left) * 4,
                   src + (size_t(sy + y - dy) * src_stride + sx + area.left - dx) * 4,
                   size_t(area.right - area.left) * 4);
    };
    if (!clip) { write(image); return; }
    for (const auto& r : *clip)
        if (const Rect part = r.Intersection(image); !part.Empty()) write(part);
}
void NativeDrawable::CopyAreaFrom(NativeDrawable& source, s16 sx, s16 sy, s16 dx, s16 dy, u16 w, u16 h) {
    // Keep the source validation and destination clipping of ReadPixels + WritePixels.
    if (sx < 0 || sy < 0 || u32(sx) + w > source.width || u32(sy) + h > source.height)
        throw BadMatchError();
    if (!w || !h) throw BadMatchError(); // Preserve the previous zero-size request result.
    if (buffer || source.buffer) {
        // Preserve the existing AHB mapping/synchronization path. The fast path
        // is strictly for CPU storage; no new mapping or GPU wait is introduced.
        std::vector<u8> copy(size_t(w) * h * 4);
        source.ReadPixels(copy.data(), sx, sy, w, h, w);
        WritePixels(copy.data(), 0, 0, dx, dy, w, h, w);
        return;
    }
    const int left = std::max(0, int(dx)), top = std::max(0, int(dy));
    const int right = std::min(int(width), int(dx) + w), bottom = std::min(int(height), int(dy) + h);
    if (right <= left || bottom <= top) return;
    Writable(top, bottom); // Fork once if a scene/GPU frame still owns the old snapshot.
    const int sourceX = int(sx) + left - dx, sourceY = int(sy) + top - dy;
    const int rows = bottom - top;
    const bool backwards = &source == this && top > sourceY && top < sourceY + rows;
    const size_t bytes = size_t(right - left) * 4;
    for (int n = 0; n < rows; ++n) {
        const int row = backwards ? rows - n - 1 : n;
        std::memmove(pixels->data() + size_t(top + row) * stride + size_t(left) * 4,
                     source.pixels->data() + size_t(sourceY + row) * source.stride + size_t(sourceX) * 4, bytes);
    }
}
void NativeDrawable::FillRect(s32 x, s32 y, u32 w, u32 h, u32 color) {
    const auto left = std::max(0, x), top = std::max(0, y);
    const auto right = std::min<int64_t>(width, int64_t{x} + w);
    const auto bottom = std::min<int64_t>(height, int64_t{y} + h);
    // Clip wide intermediate coordinates before COW, mapping or revision changes.
    if (left >= right || top >= bottom) return;
    u8* destination = nullptr;
    FillClipped(left, top, right, bottom, color, destination);
}

void NativeDrawable::FillRects(std::span<const Rect> areas, u32 color) {
    if (areas.empty()) return;
    int top = height, bottom = 0;
    for (const auto& area : areas) { top = std::min<int>(top, area.top); bottom = std::max<int>(bottom, area.bottom); }
    Writable(top, bottom);
    auto* destination = static_cast<u8*>(Map());
    for (const auto& area : areas) FillClipped(area.left, area.top, area.right, area.bottom, color, destination);
}

namespace {
// An X raster function is a truth table: bit 0 = src&dst, 1 = src&~dst, 2 = ~src&dst, 3 = neither.
struct Raster {
    u32 both, source, destination, neither, mask;
    Raster(u32 f, u32 writeMask)
        : both(0u - (f & 1)), source(0u - (f >> 1 & 1)), destination(0u - (f >> 2 & 1)),
          neither(0u - (f >> 3 & 1)), mask(writeMask) {}
    u32 operator()(u32 s, u32 d) const {
        const u32 result = (both & s & d) | (source & s & ~d) | (destination & ~s & d) | (neither & ~s & ~d);
        return (d & ~mask) | (result & mask);
    }
};
}
template<class Source> void NativeDrawable::Combine(std::span<const Rect> areas, u32 function, u32 mask,
                                                    const Source& pixel) {
    if (areas.empty()) return;
    int top = height, bottom = 0;
    for (const auto& area : areas) { top = std::min<int>(top, area.top); bottom = std::max<int>(bottom, area.bottom); }
    Writable(top, bottom);
    auto* destination = static_cast<u8*>(Map());
    const Raster raster(function, mask);
    for (const auto& area : areas)
        for (int y = area.top; y < area.bottom; ++y) {
            auto* line = reinterpret_cast<u32*>(destination + size_t(y) * stride);
            for (int x = area.left; x < area.right; ++x) line[x] = raster(pixel(x, y), line[x]);
        }
}
void NativeDrawable::CombineRects(std::span<const Rect> areas, u32 color, u32 function, u32 mask) {
    Combine(areas, function, mask, [color](int, int) { return color; });
}
void NativeDrawable::CombineImage(std::span<const Rect> areas, const u32* source, u32 sourceStride, s32 x, s32 y,
                                  u32 function, u32 mask) {
    Combine(areas, function, mask, [=](int column, int row) {
        return source[size_t(row - y) * sourceStride + size_t(column - x)];
    });
}

void NativeDrawable::FillClipped(s32 left, s32 top, s32 right, s32 bottom, u32 color, u8*& destination) {
    if (!destination) {
        Writable();
        destination = static_cast<u8*>(Map());
    }
    for (auto row = top; row < bottom; ++row) {
        auto* line = reinterpret_cast<u32*>(destination + size_t(row) * stride);
        std::fill(line + left, line + right, color);
    }
}
void NativeDrawable::WriteBinaryPixels(const u8* src, u16 w, u16 h, u32 fg, u32 bg, s16 dx, s16 dy,
                                       u8 leftPad, const std::vector<Rect>* clip) {
    const Rect image = Rect{dx, dy, dx + s32{w}, dy + s32{h}}.Intersection({0, 0, width, height});
    if (image.Empty()) return;
    Writable(image.top, image.bottom); auto* dst = static_cast<u8*>(Map());
    // X11 bitmaps use a 32-bit scanline pad.
    const size_t row_bytes = ((size_t(w) + leftPad + 31) / 32) * 4;
    const auto write = [&](const Rect& area) {
        for (int y = area.top; y < area.bottom; ++y) {
            const u8* row = src + size_t(y - dy) * row_bytes;
            auto* line = reinterpret_cast<u32*>(dst + size_t(y) * stride);
            for (int x = area.left; x < area.right; ++x) {
                const u32 bit = u32(x - dx) + leftPad;
                line[x] = (row[bit / 8] & (1u << (bit % 8))) ? fg : bg;
            }
        }
    };
    if (!clip) { write(image); return; }
    for (const auto& r : *clip)
        if (const Rect part = r.Intersection(image); !part.Empty()) write(part);
}
void NativeDrawable::Line(xPoint a, xPoint b, u32 color, u32 line_width, u8*& destination) {
    const int radius = std::clamp<int>(line_width, 1, 64) / 2;
    const int left = std::max(0, std::min(a.x, b.x) - radius);
    const int top = std::max(0, std::min(a.y, b.y) - radius);
    const int right = std::min(int(width), std::max(a.x, b.x) + radius + 1);
    const int bottom = std::min(int(height), std::max(a.y, b.y) + radius + 1);
    if (left >= right || top >= bottom) return;
    if (a.x == b.x || a.y == b.y) {
        FillClipped(left, top, right, bottom, color, destination);
        return;
    }

    int x = a.x, y = a.y, dx = std::abs(int(b.x) - x), sx = x < b.x ? 1 : -1;
    int dy = -std::abs(int(b.y) - y), sy = y < b.y ? 1 : -1, error = dx + dy;
    for (;;) {
        const int stampLeft = std::max(left, x - radius), stampTop = std::max(top, y - radius);
        const int stampRight = std::min(right, x + radius + 1), stampBottom = std::min(bottom, y + radius + 1);
        if (stampLeft < stampRight && stampTop < stampBottom)
            FillClipped(stampLeft, stampTop, stampRight, stampBottom, color, destination);
        if (x == b.x && y == b.y) break;
        int twice = 2 * error;
        if (twice >= dy) { error += dy; x += sx; }
        if (twice <= dx) { error += dx; y += sy; }
    }
}
void NativeDrawable::DrawLines(const xPoint* p, u32 n, u32 color, u32 width) {
    u8* destination = nullptr;
    for (u32 i = 1; i < n; ++i) Line(p[i - 1], p[i], color, width, destination);
}
void NativeDrawable::DrawPolySegments(const xSegment* p, u32 n, u32 color, u32 width) {
    u8* destination = nullptr;
    for (u32 i = 0; i < n; ++i) Line({p[i].x1, p[i].y1}, {p[i].x2, p[i].y2}, color, width, destination);
}
}

