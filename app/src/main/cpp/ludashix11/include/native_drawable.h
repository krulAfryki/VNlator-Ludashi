#pragma once
#include <android/hardware_buffer.h>
#include <array>
#include <memory>
#include <mutex>
#include <span>
#include <vector>
#include <X11/Xmd.h>
#include <X11/Xprotostr.h>
#include "base/native_types.h"
#include "base/rectangle.h"

namespace ludashi::x11 {
class NativeDrawable final {
public:
    NativeDrawable(u16 w, u16 h, u8 depth, AHardwareBuffer* buffer = nullptr);
    ~NativeDrawable();
    NativeDrawable(const NativeDrawable&) = delete;
    NativeDrawable& operator=(const NativeDrawable&) = delete;

    u16 GetWidth() const { return width; }
    u16 GetHeight() const { return height; }
    u8 GetDepth() const { return depth; }
    void ReadPixels(u8*, s16, s16, u16, u16, u16);
    // Like ReadPixels, but never leaves a hardware buffer CPU-locked afterwards
    // (for GPU-owned images such as presented swapchain buffers).
    void ReadPixelsTransient(u8*, s16, s16, u16, u16, u16);
    // With `clip` (drawable coordinates), only the parts of the image inside it are written,
    // as one revision.
    void WritePixels(const u8*, s16, s16, s16, s16, u16, u16, u16, const std::vector<Rect>* clip = nullptr);
    // X bitmap (32-bit scanline pad, least significant bit first) of w x h pixels placed
    // at dx/dy, skipping leftPad bits of each scanline; set bits write fg, clear ones bg.
    void WriteBinaryPixels(const u8*, u16 w, u16 h, u32 fg, u32 bg, s16 dx = 0, s16 dy = 0,
                           u8 leftPad = 0, const std::vector<Rect>* clip = nullptr);
    void CopyAreaFrom(NativeDrawable& source, s16 sx, s16 sy, s16 dx, s16 dy, u16 w, u16 h);
    void FillRect(s32, s32, u32, u32, u32);
    // Fills rectangles already clipped to the drawable, as one revision.
    void FillRects(std::span<const Rect> areas, u32 color);
    // GC raster functions other than a plain copy: dst = f(src, dst) in the bits of `mask`.
    // Areas are already clipped to the drawable. The source is a constant pixel, or an
    // image (stride in pixels, not this drawable's storage) whose origin lands on x/y.
    void CombineRects(std::span<const Rect> areas, u32 color, u32 function, u32 mask);
    void CombineImage(std::span<const Rect> areas, const u32* source, u32 stride, s32 x, s32 y,
                      u32 function, u32 mask);
    void DrawLines(const xPoint*, u32, u32, u32);
    void DrawPolySegments(const xSegment*, u32, u32, u32);
    void* Map();
    u32 GetStride() const { return stride; }
    AHardwareBuffer* HardwareBuffer() const { return buffer; }
    sp<const std::vector<u8>> Pixels() const { return pixels; }
    bool HasContent() const { return contentReady || buffer != nullptr; }
    void AwaitContent() { scenePending = true; }
    bool PublishContent() {
        const bool changed = scenePending && !HasContent();
        contentReady = true; scenePending = false;
        return changed;
    }
    u64 Revision() const { return revision; }
    // CPU-backed drawables: union of the rows changed after revision `since` up to `upTo`, so
    // the renderer can upload only those rows. Returns false when the history does not
    // cover that span (upload everything).
    bool DirtyRowsSince(u64 since, u64 upTo, int& top, int& bottom) const;
    // Whole-buffer copies made because a frame still referenced the pixels (copy-on-write).
    struct ForkStats { u64 count, bytes, ns, reused; };
    static ForkStats TakeForks();
    u64 ID() const { return id; }
private:
    // Starts a new revision; top/bottom are the rows it changes (default: all).
    void Writable(int top = 0, int bottom = -1);
    template<class Source> void Combine(std::span<const Rect>, u32 function, u32 mask, const Source&);
    void FillClipped(s32 left, s32 top, s32 right, s32 bottom, u32 color, u8*& destination);
    void Line(xPoint a, xPoint b, u32 color, u32 width, u8*& destination);
    const u16 width, height;
    const u8 depth;
    AHardwareBuffer* buffer{};
    sp<std::vector<u8>> pixels;
    // The buffer a fork left behind for a frame that still read it; reused for the next fork
    // once that frame released it (avoids a fresh 8 MB allocation + page faults per fork).
    sp<std::vector<u8>> spare;
    u32 stride{};
    u64 revision{1}, id{};
    void* mapped{};
    bool locked{}, contentReady{}, scenePending{};
    struct DirtyRows { u64 revision; u16 top, bottom; };
    static constexpr size_t kDirtyHistory = 64;
    std::array<DirtyRows, kDirtyHistory> dirtyHistory{};
    size_t dirtyCount{};
    mutable std::mutex dirtyLock;
};
}

