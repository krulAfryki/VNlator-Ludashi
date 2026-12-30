#include <pthread.h>
#include <cstring>
#include "base/diagnostics.h"
#include "native_screen.h"
#include "native_displayx_visibility.h"
#include "fit_window.h"
#include "core/window_node.h"
#include "core/window_tree.h"
#include "core/client_session.h"
#include "core/display_runtime.h"
#include "core/wire_extensions.h"
#include "core/atom_catalog.h"
#include <string_view>
#include <algorithm>
#include <X11/extensions/presentproto.h>

namespace ludashi::x11 {
namespace {
bool TrackFrameRequests([[maybe_unused]] bool diagnostics) {
#ifdef LUDASHI_HOST_TEST
    // Host renderers use serials to synchronize injected acquire and fence waits.
    return true;
#else
    return diagnostics;
#endif
}
}
NativeScreen::NativeScreen(DisplayRuntime& display) : server(display) {
    worker = std::thread([this] { pthread_setname_np(pthread_self(), "ldx11-scene"); Worker(); });
}
NativeScreen::~NativeScreen() {
    { std::lock_guard lock(state); stop = true; cv.notify_all(); }
    if (worker.joinable()) worker.join();
    if (surface) ANativeWindow_release(surface);
}
sp<NativeDrawable> NativeScreen::CreateDrawable(u16 w, u16 h, u8 d) {
    return std::make_shared<NativeDrawable>(w, h, d);
}
sp<NativeDrawable> NativeScreen::CreateWindowDrawable(u16 w, u16 h, u8 d) {
    const u16 width = std::min<u16>(w, 16384);
    return CreateDrawable(width, std::min<u32>({h, 16384u, 16u * 1024 * 1024 / std::max<u16>(width, 1)}), d);
}
sp<NativeDrawable> NativeScreen::CreateDrawable(u16 w, u16 h, AHardwareBuffer* b) {
    return std::make_shared<NativeDrawable>(w, h, 32, b);
}
void NativeScreen::UpdateSurface(ANativeWindow* window) {
    std::lock_guard lock(state);
    if (surface) ANativeWindow_release(surface);
    surface = window; // Owns the reference supplied by ANativeWindow_fromSurface.
    surfaceDirty = true; dirty = true; cv.notify_one();
}
void NativeScreen::SetFrameTimeline(int64_t id) {
    std::lock_guard lock(state);
    displayXFrameTimeline.store(id, std::memory_order_relaxed);
    if (dirty) cv.notify_one();
}
void NativeScreen::SetOptions(bool fs, bool visible, int limit, float rate) {
    const int bounded = std::clamp(limit, 0, 1000);
    {
        std::lock_guard lock(state);
        fullscreen = fs; cursorVisible = visible; fps = bounded;
        refresh = std::isfinite(rate) ? std::clamp(rate, 24.f, 1000.f) : 60.f;
        producerLimit.store(bounded, std::memory_order_relaxed);
        optionsDirty = true; dirty = true; cv.notify_one();
    }
    // Wake X11 to release deferred IDLEs when the limiter is switched off.
    server.NotifyScreen();
}
void NativeScreen::SetMagnifierZoom(float value) {
    if (!std::isfinite(value)) value = 1.f;
    value = std::clamp(value, 1.f, 3.f);
    std::lock_guard lock(state);
    if (magnifierZoom == value) return;
    magnifierZoom = value;
    optionsDirty = true;
    dirty = true;
    cv.notify_one();
}
void NativeScreen::SetFitWindow(int mode) {
    std::lock_guard lock(state);
    if (fitWindow == mode) return;
    fitWindow = mode;
    optionsDirty = true;
    dirty = true;
    cv.notify_one();
}
bool NativeScreen::FitRect(s32 out[4]) {
    std::lock_guard lock(state);
    const auto rect = FitArea();
    if (rect[2] <= 0) return false;
    for (int i = 0; i < 4; ++i) out[i] = rect[i];
    return true;
}
void NativeScreen::UpdateCursor(const sp<NativeDrawable>& image, s16 x, s16 y) {
    // PointerSprite publishes a new image when recolored. A scene or GPU
    // frame can retain the previous raster without cloning its pixels.
    if (cursor == image && cursorX == x && cursorY == y) return;
    cursor = image;
    cursorX = x; cursorY = y;
    {
        std::lock_guard lock(state);
        if (sceneCurrent) {
            latest.cursor = cursor;
            latest.cursorPixels = cursor ? cursor->Pixels() : nullptr;
            latest.cursorX = x; latest.cursorY = y;
            // Keep input and the next visible snapshot current, without waking
            // the compositor solely for an invisible pointer.
            if (!cursorVisible) return;
            // One pending scene needs one wake, even during a burst of input.
            // Retirement separately wakes the worker when a GPU slot becomes free.
            if (!std::exchange(dirty, true)) cv.notify_one();
            if (DiagnosticsEnabled()) metricCursorPatches.fetch_add(1, std::memory_order_relaxed);
            return;
        }
    }
    PostInvalidate();
}
u64 NativeScreen::SetVisualOptions(NativeVisualOptions options) {
    options.filter = std::clamp(options.filter, 0, 5);
    options.postFX = std::clamp(options.postFX, 0, 20);
    options.stretch = std::clamp(options.stretch, 0, 2);
    options.sharpness = std::isfinite(options.sharpness) ? std::clamp(options.sharpness, 0.f, 1.f) : .5f;
    options.multiplier = std::clamp(options.multiplier, 2, 4);
    options.targetRate = std::clamp(options.targetRate, -1, 1000);
    options.flowScale = std::clamp(options.flowScale, 25, 100);
    options.refresh = std::isfinite(options.refresh) ? std::clamp(options.refresh, 24.f, 240.f) : 60.f;
    options.frameGen = options.frameGen && (options.frameGenEngine == 1 || !options.frameGenCache.empty());
    std::lock_guard lock(state);
    if (options == visualOptions) return visualRevision;
    visualOptions = std::move(options);
    frameGenRequested.store(visualOptions.frameGen, std::memory_order_relaxed);
    ++visualRevision;
    visualDirty = true; dirty = true; cv.notify_one();
    return visualRevision;
}
std::array<u64, 3> NativeScreen::VisualState() {
    std::lock_guard lock(state);
    return {appliedVisualRevision,
        u64(visualState.ready) | (u64(visualState.supported) << 1) | (u64(visualState.enabled) << 2),
        visualState.generatedFrames};
}
void NativeScreen::SetRandrRates(std::vector<u16> rates) {
    std::erase_if(rates, [](u16 hz) { return hz == 0 || hz > 1000; });
    std::sort(rates.begin(), rates.end(), std::greater<u16>());
    rates.erase(std::unique(rates.begin(), rates.end()), rates.end());
    if (rates.empty() || rates == randrRates) return;
    randrRates = std::move(rates);
    // Java RandrExtension also defaults to the highest advertised mode.
    randrRate = randrRates.front();
}
bool NativeScreen::SelectRandrRate(u16 rate) {
    if (std::find(randrRates.begin(), randrRates.end(), rate) == randrRates.end()) return false;
    randrRate = rate;
    return true;
}
void NativeScreen::SetUnviewableWMClasses(std::vector<std::string> classes) {
    std::erase_if(classes, [](const auto& value) { return value.empty(); });
    unviewableWMClasses = std::move(classes);
    PostInvalidate();
}
void NativeScreen::WindowPropertyChanged(WindowNode* window, u32 atom) {
    if (!unviewableWMClasses.empty() && atom == u32(server.Atoms().Find("WM_CLASS"))) PostInvalidate();
    if (!hudEnabled || !window) return;
    // Java's HUD binds its FPS source as soon as Wine/Mesa publishes a
    // _MESA_DRV property, not when the compositor happens to draw a frame.
    const auto name = server.Atoms().Name(atom);
    if (name != "_MESA_DRV_ENGINE_NAME" && name != "_MESA_DRV_GPU_NAME") return;
    if (!window->GetProperty(atom)) return;
    auto* previous = server.GetResource(hudWindow);
    auto* selected = previous && previous->GetType() == ObjectKind::WindowNode
            ? previous->As<WindowNode>() : nullptr;
    if (selected && selected->IsAllAncestorsMapped() && selected != window) {
        const auto engine = server.Atoms().Find("_MESA_DRV_ENGINE_NAME");
        const auto gpu = server.Atoms().Find("_MESA_DRV_GPU_NAME");
        if ((engine >= 0 && selected->GetProperty(engine)) ||
            (gpu >= 0 && selected->GetProperty(gpu))) return;
    }
    if (hudWindow != window->id) {
        hudWindow = window->id;
        hudFrames = 0;
    }
}
bool NativeScreen::IsWindowFiltered(WindowNode* w) const {
    if (unviewableWMClasses.empty()) return false;
    auto* property = w->GetProperty(u32(server.Atoms().Find("WM_CLASS")));
    if (!property || property->format != 8) return false;
    const auto bytes = property->GetData();
    if (bytes.empty()) return false;
    const std::string_view value(reinterpret_cast<const char*>(bytes.data()), bytes.size());
    return std::ranges::any_of(unviewableWMClasses, [&](const auto& name) {
        return value.find(name) != std::string_view::npos;
    });
}
void NativeScreen::UpdateExternal(u32 id, u64 generation, sp<NativeExternalFrame> frame) {
    // Called under DisplayRuntime::Lock, just like PresentPixmap.
    auto* resource = server.GetResource(id);
    if (!resource || resource->GetType() != ObjectKind::WindowNode ||
            resource->As<WindowNode>()->generation != generation) return;
    externalFrames.insert_or_assign(id, External{generation, frame});
    HudFrame(id);
    MeterFrame(id, FrameMeter::Kind::External);
    {
        std::lock_guard lock(state);
        if (sceneCurrent) {
            auto* entry = latest.FindEntry(id);
            if (entry && entry->drawable->GetWidth() == frame->drawable->GetWidth() &&
                    entry->drawable->GetHeight() == frame->drawable->GetHeight()) {
                entry->drawable = frame->drawable; entry->pixels.reset(); entry->revision = frame->drawable->Revision();
                entry->ticket.reset(); entry->external = frame;
                if (!std::exchange(dirty, true)) cv.notify_one();
                return;
            }
        }
    }
    PostInvalidate();
    // Keep an unsubmitted image while its window is hidden. FIFO can resume on
    // MapWindow without losing the last frame; mailbox replacements release it.
}
void NativeScreen::RemoveExternal(u32 id, u64 generation, const sp<NativeExternalFrame>& frame) {
    auto found = externalFrames.find(id);
    if (found != externalFrames.end() && found->second.generation == generation && found->second.frame == frame) {
        externalFrames.erase(found); PostInvalidate();
    }
}
bool NativeScreen::IsWindowTransparent(WindowNode* w) {
    // _NET_WM_WINDOW_OPACITY == 0: compositing managers do not draw such windows.
    // Wine maps its "dummy parent" this way and parks detached (offscreen-rendered)
    // client windows beneath it; drawing them would put stale full-size layers on screen.
    const u32 atomCount = server.Atoms().Count();
    if (atomCount != opacityAtomCount) {
        opacityAtom = server.Atoms().Find("_NET_WM_WINDOW_OPACITY");
        opacityAtomCount = atomCount;
    }
    if (opacityAtom < 0) return false;
    const auto* property = w->GetProperty(u32(opacityAtom));
    if (!property || property->format != 32) return false;
    const auto bytes = property->GetData();
    if (bytes.size() < sizeof(u32)) return false;
    u32 opacity;
    memcpy(&opacity, bytes.data(), sizeof(opacity));
    return opacity == 0;
}
NativeScreen::PresentedImage NativeScreen::FindPresented(WindowNode& w) {
    PresentedImage result;
    auto external = externalFrames.find(w.id);
    if (external != externalFrames.end() && external->second.generation == w.generation &&
            external->second.frame && external->second.frame->drawable) {
        result.drawable = external->second.frame->drawable;
        result.external = external->second.frame;
    } else if (auto i = direct.find(w.id); i != direct.end() && i->second->drawable) {
        result.drawable = i->second->drawable; result.ticket = i->second;
        result.x = i->second->x; result.y = i->second->y;
    } else if (auto* frame = PixmapFrame(w)) {
        result.drawable = frame->drawable;
    }
    return result;
}
NativeScreen::PixmapFrameEntry* NativeScreen::PixmapFrame(const WindowNode& w) {
    auto i = pixmapFrames.find(w.id);
    if (i == pixmapFrames.end()) return nullptr;
    const auto* d = w.GetDrawable();
    if (i->second.generation != w.generation || !d || !i->second.drawable ||
            i->second.drawable->GetWidth() != d->GetWidth() || i->second.drawable->GetHeight() != d->GetHeight())
        return nullptr;
    return &i->second;
}
bool NativeScreen::ShowPixmapFrame(WindowNode& target, const sp<NativeDrawable>& pixmap) {
    if (!pixmap || !pixmap->HardwareBuffer() || !target.GetDrawable() ||
            pixmap->GetWidth() != target.GetDrawable()->GetWidth() ||
            pixmap->GetHeight() != target.GetDrawable()->GetHeight()) return false;
    // A later copy replaces whatever the window showed, including a Present frame.
    direct.erase(target.id);
    auto& frame = pixmapFrames[target.id];
    const bool same = frame.drawable == pixmap && frame.generation == target.generation;
    frame = {target.generation, pixmap};
    metricPixmapFrames.fetch_add(1, std::memory_order_relaxed);
    MeterFrame(target.id, FrameMeter::Kind::Copy);
    if (same) {
        // Same GPU buffer with new contents: the scene is unchanged, just draw again.
        std::lock_guard lock(state);
        if (sceneCurrent) {
            if (!std::exchange(dirty, true)) cv.notify_one();
            return true;
        }
    }
    PostInvalidate();
    return true;
}
bool NativeScreen::MaterializePixmapFramesLocked(NativeDrawable* drawable) {
    bool changed = false;
    for (auto it = pixmapFrames.begin(); it != pixmapFrames.end();) {
        auto* resource = server.GetResource(it->first);
        auto* window = resource && resource->GetType() == ObjectKind::WindowNode ? resource->As<WindowNode>() : nullptr;
        if (!window || window->generation != it->second.generation) { it = pixmapFrames.erase(it); continue; }
        if (window->GetDrawable() != drawable) { ++it; continue; }
        const auto& source = it->second.drawable;
        const u16 w = source->GetWidth(), h = source->GetHeight();
        if (w == drawable->GetWidth() && h == drawable->GetHeight()) {
            auto copy = std::make_unique_for_overwrite<u8[]>(size_t(w) * h * 4);
            source->ReadPixelsTransient(copy.get(), 0, 0, w, h, w);
            drawable->WritePixels(copy.get(), 0, 0, 0, 0, w, h, w);
        }
        it = pixmapFrames.erase(it);
        changed = true;
    }
    return changed;
}
bool NativeScreen::IsComposited(WindowNode* w) {
    for (auto* p = w; p; p = p->GetParent()) {
        if (!p->IsMapped()) return false;
        if (!p->IsRoot() && IsWindowTransparent(p)) return false;
    }
    return true;
}
bool NativeScreen::AliasPresented(WindowNode& source, WindowNode& target, s16 sx, s16 sy,
                                  u16 width, u16 height, s16 dx, s16 dy) {
    if (&source == &target || IsComposited(&source)) return false;
    const auto presented = FindPresented(source);
    if (!presented.drawable) return false;
    const s32 iw = presented.drawable->GetWidth(), ih = presented.drawable->GetHeight();
    // The whole presented image must lie inside the copied rectangle.
    if (sx > presented.x || sy > presented.y ||
            presented.x + iw > s32(sx) + width || presented.y + ih > s32(sy) + height) return false;
    const Alias alias{source.id, source.generation, target.id, target.generation, s32(dx) - sx, s32(dy) - sy};
    for (auto& existing : aliases) if (existing.source == source.id) {
        if (existing.sourceGeneration == alias.sourceGeneration && existing.target == alias.target &&
                existing.targetGeneration == alias.targetGeneration &&
                existing.dx == alias.dx && existing.dy == alias.dy) return true;
        existing = alias;
        PostInvalidate();
        return true;
    }
    aliases.push_back(alias);
    PostInvalidate();
    return true;
}
bool NativeScreen::MaterializeAliasesLocked(NativeDrawable* drawable) {
    bool changed = false;
    for (auto it = aliases.begin(); it != aliases.end();) {
        auto* targetResource = server.GetResource(it->target);
        auto* target = targetResource && targetResource->GetType() == ObjectKind::WindowNode
                ? targetResource->As<WindowNode>() : nullptr;
        if (!target || target->generation != it->targetGeneration || target->GetDrawable() != drawable) { ++it; continue; }
        auto* sourceResource = server.GetResource(it->source);
        auto* source = sourceResource && sourceResource->GetType() == ObjectKind::WindowNode
                ? sourceResource->As<WindowNode>() : nullptr;
        if (source && source->generation == it->sourceGeneration) {
            const auto presented = FindPresented(*source);
            if (presented.drawable) {
                const u16 w = presented.drawable->GetWidth(), h = presented.drawable->GetHeight();
                // Scratch is fully overwritten: skip zero-filling it.
                auto copy = std::make_unique_for_overwrite<u8[]>(size_t(w) * h * 4);
                presented.drawable->ReadPixelsTransient(copy.get(), 0, 0, w, h, w);
                drawable->WritePixels(copy.get(), 0, 0, s16(it->dx + presented.x), s16(it->dy + presented.y), w, h, w);
            }
        }
        it = aliases.erase(it);
        changed = true;
        metricMaterialized.fetch_add(1, std::memory_order_relaxed);
    }
    return changed;
}
void NativeScreen::MaterializeAliases(NativeDrawable* drawable) {
    if (aliases.empty() || !drawable) return;
    for (const auto& alias : aliases) {
        auto* resource = server.GetResource(alias.target);
        if (resource && resource->GetType() == ObjectKind::WindowNode &&
                resource->As<WindowNode>()->GetDrawable() == drawable) {
            MutateDrawable(drawable, [] {});
            return;
        }
    }
}
bool NativeScreen::PrepareCoreWrite(WindowNode& w) {
    auto* d = w.GetDrawable();
    if (!d || d->GetDepth() < 24) return false;
    const auto presented = FindPresented(w);
    if (!presented.drawable) return false;
    const u16 width = d->GetWidth(), height = d->GetHeight();
    auto pixels = std::make_unique_for_overwrite<u8[]>(size_t(width) * height * 4);
    if (ReadPresentedPixels(w, *d, pixels.get(), 0, 0, width, height, width))
        MutateDrawable(d, [&] { d->WritePixels(pixels.get(), 0, 0, 0, 0, width, height, width); });
    // Present already acknowledged IDLE for this pixmap; just stop showing it.
    direct.erase(w.id);
    if (auto e = externalFrames.find(w.id); e != externalFrames.end()) {
        e->second.frame->Discard();
        externalFrames.erase(e);
    }
    { std::lock_guard lock(state); sceneCurrent = false; }
    metricPaintThroughDrops.fetch_add(1, std::memory_order_relaxed);
    PostInvalidate();
    return true;
}
bool NativeScreen::HasMappedChildren(const WindowNode& w) {
    return std::ranges::any_of(w.GetChildren(), [](const WindowNode* child) {
        return child->IsMapped() && !child->IsInputOnly();
    });
}
bool NativeScreen::VisitInferiors(WindowNode& w, std::span<const Rect> areas,
                                  const void* callback, InferiorDraw draw) {
    if (w.GetChildren().empty() || areas.empty()) return false;
    const Rect bounds = w.ContentBounds();
    // Bounding box of the areas inside the window, in screen coordinates.
    Rect area = areas.front();
    for (const auto& r : areas)
        area = {std::min(area.left, r.left), std::min(area.top, r.top),
                std::max(area.right, r.right), std::max(area.bottom, r.bottom)};
    area = Rect{bounds.left + area.left, bounds.top + area.top,
                bounds.left + area.right, bounds.top + area.bottom}.Intersection(bounds);
    if (area.Empty()) return false;
    bool covered = false;
    const auto visit = [&](const auto& self, WindowNode& parent, bool direct) -> void {
        for (auto* child : parent.GetChildren()) {
            if (!child->IsMapped() || child->IsInputOnly() || IsWindowTransparent(child)) continue;
            const Rect childBounds = child->ContentBounds();
            const Rect hit = childBounds.Intersection(area);
            if (hit.Empty()) continue;
            // The areas in this child's coordinates. A child they exclude (Wine clips GL
            // child windows out of GDI flushes) keeps its presented frame.
            inferiorParts.clear();
            for (const auto& r : areas) {
                const Rect part = hit.Intersection({bounds.left + r.left, bounds.top + r.top,
                                                    bounds.left + r.right, bounds.top + r.bottom});
                if (!part.Empty())
                    inferiorParts.push_back({part.left - childBounds.left, part.top - childBounds.top,
                                             part.right - childBounds.left, part.bottom - childBounds.top});
            }
            if (auto* target = child->GetDrawable(); !inferiorParts.empty() && target && target->GetDepth() >= 24) {
                PrepareCoreWrite(*child);
                draw(callback, *target,
                     {hit.left - childBounds.left, hit.top - childBounds.top,
                      hit.right - childBounds.left, hit.bottom - childBounds.top},
                     inferiorParts, childBounds.left - bounds.left, childBounds.top - bounds.top);
                metricPaintThrough.fetch_add(1, std::memory_order_relaxed);
                if (direct && !child->boundingShape && hit.left == area.left && hit.top == area.top &&
                        hit.right == area.right && hit.bottom == area.bottom)
                    covered = true;
            }
            self(self, *child, false);
        }
    };
    visit(visit, w, true);
    return covered;
}
bool NativeScreen::PaintThroughChildren(WindowNode& w, s32 x, s32 y, s32 width, s32 height,
                                        const u8* source, s32 sourceX, s32 sourceY, u32 sourceStride,
                                        const std::vector<Rect>* clip) {
    if (width <= 0 || height <= 0) return false;
    const Rect drawn{x, y, x + width, y + height};
    const auto areas = clip ? std::span<const Rect>(*clip) : std::span<const Rect>(&drawn, 1);
    return DrawThroughChildren(w, areas, [&](NativeDrawable& target, const Rect& hit,
                                             const std::vector<Rect>& parts, s32 childX, s32 childY) {
        // Only the pixels of the image: the areas lie inside it.
        MutateDrawable(&target, [&] {
            target.WritePixels(source, s16(sourceX + hit.left + childX - x), s16(sourceY + hit.top + childY - y),
                               s16(hit.left), s16(hit.top), u16(hit.right - hit.left), u16(hit.bottom - hit.top),
                               u16(sourceStride), clip ? &parts : nullptr);
        });
    });
}
void NativeScreen::ReadWindowImage(WindowNode& w, NativeDrawable& base, u8* dst,
                                   s16 x, s16 y, u16 width, u16 height) {
    const bool children = HasMappedChildren(w);
    // With children, aliased frames belong above them (as composited), not underneath.
    if (!children) MaterializeAliases(&base);
    if (!ReadPresentedPixels(w, base, dst, x, y, width, height, width))
        base.ReadPixels(dst, x, y, width, height, width);
    if (!children) return;
    const Rect request{x, y, s32{x} + width, s32{y} + height};
    const Rect origin = w.ContentBounds();
    // Copies the part of `image`, placed at left/top (window coordinates), inside `clip`.
    const auto overlay = [&](NativeDrawable& image, s32 left, s32 top, const Rect& clip) {
        const Rect r = request.Intersection(clip).Intersection(
            {left, top, left + image.GetWidth(), top + image.GetHeight()});
        if (r.Empty()) return;
        image.ReadPixelsTransient(dst + (size_t(r.top - y) * width + size_t(r.left - x)) * 4,
                                  s16(r.left - left), s16(r.top - top),
                                  u16(r.right - r.left), u16(r.bottom - r.top), width);
    };
    const auto visit = [&](const auto& self, WindowNode& node, const Rect& clip) -> void {
        const Rect bounds = node.ContentBounds();
        const s32 left = bounds.left - origin.left, top = bounds.top - origin.top;
        const Rect inside = clip.Intersection({left, top, left + s32(node.GetWidth()), top + s32(node.GetHeight())});
        if (inside.Empty()) return;
        if (&node != &w) {
            if (const auto presented = FindPresented(node); presented.drawable)
                overlay(*presented.drawable, left + presented.x, top + presented.y, inside);
            else if (auto* d = node.GetDrawable(); d && d->HasContent()) overlay(*d, left, top, inside);
        }
        for (auto* child : node.GetChildren())
            if (child->IsMapped() && !child->IsInputOnly() && !IsWindowTransparent(child))
                self(self, *child, inside);
        for (const auto& alias : aliases) {
            if (alias.target != node.id || alias.targetGeneration != node.generation) continue;
            auto* resource = server.GetResource(alias.source);
            if (!resource || resource->GetType() != ObjectKind::WindowNode) continue;
            auto* source = resource->As<WindowNode>();
            if (source->generation != alias.sourceGeneration || IsComposited(source)) continue;
            if (const auto presented = FindPresented(*source); presented.drawable)
                overlay(*presented.drawable, left + alias.dx + presented.x, top + alias.dy + presented.y, inside);
        }
    };
    visit(visit, w, request);
}
bool NativeScreen::ReadPresentedPixels(WindowNode& w, NativeDrawable& base, u8* dst,
                                       s16 x, s16 y, u16 width, u16 height, u16 dstStride) {
    const auto presented = FindPresented(w);
    sp<NativeDrawable> image = presented.drawable;
    const s32 ox = presented.x, oy = presented.y;
    if (!image) return false;
    // Background and any core drawing first, then the presented image where it overlaps.
    // When the presented image covers the whole request (the usual whole-frame copy), skip
    // the background read: it is overwritten anyway and would CPU-lock the window buffer.
    const bool covered = ox <= x && oy <= y && ox + s32(image->GetWidth()) >= s32(x) + width &&
            oy + s32(image->GetHeight()) >= s32(y) + height;
    if (!covered) base.ReadPixels(dst, x, y, width, height, dstStride);
    else if (x < 0 || y < 0 || u32(x) + width > base.GetWidth() || u32(y) + height > base.GetHeight() ||
            dstStride < width) throw BadMatchError();
    const int left = std::max<int>(x, ox), top = std::max<int>(y, oy);
    const int right = std::min<int>(x + width, ox + image->GetWidth());
    const int bottom = std::min<int>(y + height, oy + image->GetHeight());
    if (right <= left || bottom <= top) return true;
    image->ReadPixelsTransient(dst + (size_t(top - y) * dstStride + size_t(left - x)) * 4,
                      s16(left - ox), s16(top - oy), u16(right - left), u16(bottom - top), dstStride);
    return true;
}
// Wine-drawn window frame (virtual desktop): border columns/rows of one colour each around a
// client area of a standard game resolution below a caption. Returns the client rect relative to
// the window. Black borders of a game's own drawing pass the colour test, so the geometry has to
// match exactly too.
static bool DetectWindowFrame(const u8* px, u32 stride, s32 w, s32 h, s32 out[4]) {
    static constexpr std::pair<s32, s32> sizes[] = {
        {640, 480}, {800, 600}, {1024, 768}, {1280, 720}, {1280, 960}, {1280, 800}, {1280, 1024},
        {1366, 768}, {960, 540}, {1024, 576}, {1152, 864}, {1600, 900}, {1600, 1200}, {1440, 900},
        {1680, 1050}, {1920, 1080}, {1920, 1200}, {2560, 1440}, {848, 480}, {854, 480}};
    if (w < 300 || h < 200) return false;
    auto at = [&](s32 x, s32 y) {
        u32 v; std::memcpy(&v, px + size_t(y) * stride + size_t(x) * 4, 4); return v & 0xffffffu;
    };
    auto column = [&](s32 x, s32 y0, s32 y1) {
        const u32 c = at(x, y0);
        for (s32 y = y0 + 1; y < y1; ++y) if (at(x, y) != c) return false;
        return true;
    };
    auto row = [&](s32 y, s32 x0, s32 x1) {
        const u32 c = at(x0, y);
        for (s32 x = x0 + 1; x < x1; ++x) if (at(x, y) != c) return false;
        return true;
    };
    for (s32 b = 1; b <= 12 && 2 * b < w; ++b) {
        // Columns/rows of this border width (outer ones were checked for smaller b).
        if (!column(b - 1, b, h - b) || !column(w - b, b, h - b) || !row(h - b, b, w - b)) return false;
        for (const auto& [cw, ch] : sizes) {
            if (cw != w - 2 * b) continue;
            const s32 top = h - b - ch;
            if (top < b + 12 || top > b + 48) continue;
            // The caption holds a title, icon or buttons; a game's black border band does not.
            if (row(b + (top - b) / 2, b, w - b)) continue;
            out[0] = b; out[1] = top; out[2] = cw; out[3] = ch;
            return true;
        }
    }
    return false;
}
namespace {
// The boxes of a layer at (x, y) of size width x height that are inside the screen shape;
// null when that is all of it.
RegionRef LayerClip(const Region& shape, int x, int y, int width, int height) {
    Region boxes = TranslateRegion(
        CombineRegions(shape, {{x, y, x + width, y + height}}, RegionOp::Intersect), -x, -y);
    // A shape that leaves the whole layer visible is an ordinary window (fast paths, fit window).
    if (boxes.size() == 1 && boxes[0].x1 <= 0 && boxes[0].y1 <= 0 && boxes[0].x2 >= width && boxes[0].y2 >= height)
        return {};
    return std::make_shared<const Region>(std::move(boxes));
}
} // namespace
void NativeScreen::Collect(WindowNode* w, Scene& frame, bool ancestorsMapped, const Region* ancestorShape) {
    bool viewable = ancestorsMapped && w->IsMapped();
    if (!viewable) return;
    if (!w->IsRoot() && IsWindowTransparent(w)) return;
    // The bounding shapes of this window and its ancestors, in screen coordinates.
    const Region* shape = ancestorShape;
    Region combined;
    if (w->drawShape && !w->IsRoot()) {
        const auto& content = w->ContentBounds();
        combined = TranslateRegion(*w->drawShape, content.left, content.top);
        if (ancestorShape) combined = CombineRegions(combined, *ancestorShape, RegionOp::Intersect);
        shape = &combined;
    }
    if (!w->IsRoot() && !w->IsInputOnly() && w->GetDrawable() &&
        w->GetWidth() > 1 && w->GetHeight() > 1 && !IsWindowFiltered(w)) {
        auto i = direct.find(w->id);
        auto d = i == direct.end() ? w->SharedDrawable() : i->second->drawable;
        if (i == direct.end())
            if (auto* frame = PixmapFrame(*w)) d = frame->drawable;
        auto external = externalFrames.find(w->id);
        if (external != externalFrames.end() && external->second.generation != w->generation) {
            externalFrames.erase(external); external = externalFrames.end();
        }
        if (external != externalFrames.end()) d = external->second.frame->drawable;
        if (i != direct.end() || external != externalFrames.end() || d->HasContent()) {
            const auto& rect = w->ContentBounds();
            // Vulkan window quads force useTexAlpha=0, including depth-32 images.
            // Match that opacity when discarding fully covered layers.
            frame.entries.push_back({d, i == direct.end() ? nullptr : i->second, d->Pixels(), d->Revision(),
                    rect.left, rect.top, true, w->id, int(w->GetWidth()), int(w->GetHeight()), {}});
            if (external != externalFrames.end()) {
                frame.entries.back().ticket.reset();
                frame.entries.back().external = external->second.frame;
            }
            if (i != direct.end() && external == externalFrames.end()) {
                frame.entries.back().x += i->second->x;
                frame.entries.back().y += i->second->y;
            }
            if (auto& entry = frame.entries.back(); shape)
                entry.clip = LayerClip(*shape, entry.x, entry.y, d->GetWidth(), d->GetHeight());
        } else d->AwaitContent();
    }
    // Hiding a window's own content must not hide its mapped children: Wine
    // game windows can be parented beneath the filtered Explorer desktop.
    for (auto* child : w->GetChildren()) Collect(child, frame, viewable, shape);
    if (aliases.empty() || w->IsRoot()) return;
    // Aliased frames of hidden windows (Wine offscreen rendering), above the subtree.
    // Larger layers first: a child's frame (e.g. a movie) belongs above its parent's.
    std::vector<NativeEntry> layers;
    const auto& rect = w->ContentBounds();
    for (const auto& alias : aliases) {
        if (alias.target != w->id || alias.targetGeneration != w->generation) continue;
        auto* resource = server.GetResource(alias.source);
        if (!resource || resource->GetType() != ObjectKind::WindowNode) continue;
        auto* source = resource->As<WindowNode>();
        if (source->generation != alias.sourceGeneration || IsComposited(source)) continue;
        const auto presented = FindPresented(*source);
        if (!presented.drawable) continue;
        const auto& d = presented.drawable;
        NativeEntry entry{d, presented.ticket, d->Pixels(), d->Revision(),
                int(rect.left + alias.dx + presented.x), int(rect.top + alias.dy + presented.y),
                true, source->id, int(d->GetWidth()), int(d->GetHeight()), {}};
        entry.external = presented.external;
        if (shape) entry.clip = LayerClip(*shape, entry.x, entry.y, d->GetWidth(), d->GetHeight());
        layers.push_back(std::move(entry));
    }
    std::ranges::stable_sort(layers, std::greater{}, [](const NativeEntry& e) {
        return u64(e.windowWidth) * u64(e.windowHeight);
    });
    for (auto& layer : layers) frame.entries.push_back(std::move(layer));
}
std::string NativeScreen::TakeTopRequests(size_t count) {
    static constexpr std::pair<u8, const char*> coreNames[] = {
        {1, "CreateWindow"}, {2, "ChangeWindowAttributes"}, {3, "GetWindowAttributes"}, {8, "MapWindow"},
        {12, "ConfigureWindow"}, {14, "GetGeometry"}, {15, "QueryTree"}, {18, "ChangeProperty"},
        {20, "GetProperty"}, {38, "QueryPointer"}, {53, "CreatePixmap"}, {54, "FreePixmap"},
        {55, "CreateGC"}, {56, "ChangeGC"}, {59, "SetClipRectangles"}, {60, "FreeGC"}, {61, "ClearArea"},
        {62, "CopyArea"}, {66, "PolySegment"}, {69, "FillPoly"}, {70, "PolyFillRectangle"},
        {72, "PutImage"}, {73, "GetImage"},
    };
    struct Entry { size_t key; u64 requests, bytes, ns; };
    std::vector<Entry> entries;
    for (size_t key = 0; key < kRequestKeys; ++key) {
        const u64 requests = metricOpcodeCount[key].exchange(0, std::memory_order_relaxed);
        const u64 bytes = metricOpcodeBytes[key].exchange(0, std::memory_order_relaxed);
        const u64 ns = metricOpcodeNs[key].exchange(0, std::memory_order_relaxed);
        if (requests) entries.push_back({key, requests, bytes, ns});
    }
    std::ranges::sort(entries, std::greater{}, [](const Entry& e) { return std::pair{e.bytes, e.requests}; });
    std::string result;
    for (size_t i = 0; i < entries.size() && i < count; ++i) {
        const auto& e = entries[i];
        std::string name;
        if (e.key < 128) {
            for (const auto& [opcode, text] : coreNames) if (opcode == e.key) name = text;
            if (name.empty()) name = fmt::format("core{}", e.key);
        } else {
            const auto major = u8(128 + (e.key - 128) / kExtensionMinors);
            const auto* extension = WireExtensions::ForOpcode(major);
            name = fmt::format("{}:{}", extension ? extension->name : "ext", (e.key - 128) % kExtensionMinors);
        }
        if (!result.empty()) result += ',';
        // name/requests/payload/total dispatch time
        result += fmt::format("{}/{}req/{}KB/{:.1f}ms", name, e.requests, e.bytes / 1024, e.ns / 1e6);
    }
    return result.empty() ? "-" : result;
}
void NativeScreen::MutateDrawable(NativeDrawable* drawable, const void* callback, void (*write)(const void*)) {
    auto* image = drawable;
    const u64 before = image->Revision();
    bool rebuild = false;
    bool materialized = false;
    {
        std::unique_lock lock(state);
        for (auto& entry : latest.entries)
            if (entry.drawable.get() == image) entry.pixels.reset();
        // Restore a valid snapshot even if validation/allocation throws.
        const auto restore = [&] {
            bool visible = false;
            for (auto& entry : latest.entries) if (entry.drawable.get() == image) {
                entry.pixels = image->Pixels();
                entry.revision = image->Revision();
                visible = true;
            }
            return visible;
        };
        try {
            materialized = MaterializeAliasesLocked(image);
            if (!pixmapFrames.empty()) materialized |= MaterializePixmapFramesLocked(image);
            write(callback);
        }
        catch (...) { restore(); throw; }
        if (materialized) sceneCurrent = false;
        const bool visible = restore();
        if (image->Revision() != before) {
            rebuild = image->PublishContent() || !sceneCurrent;
            // Already updated the retained pixels above. Publish the repaint in
            // the same critical section so Draw never sees a half-patched scene.
            if (!rebuild && visible && !std::exchange(dirty, true)) cv.notify_one();
            if (!rebuild && DiagnosticsEnabled()) {
                auto& counter = visible ? metricDrawablePatches : metricOffscreenWrites;
                counter.fetch_add(1, std::memory_order_relaxed);
            }
        }
    }
    StartupDrawableUpdated(drawable);
    if (rebuild || materialized) PostInvalidate();
}
void NativeScreen::Scene::Reindex() {
    if (entries.size() < 2) return;
    entriesByWindow.reserve(entries.size());
    for (size_t index = 0; index < entries.size(); ++index)
        entriesByWindow.emplace_back(entries[index].window, index);
    std::ranges::sort(entriesByWindow);
}
NativeEntry* NativeScreen::Scene::FindEntry(u32 window) {
    if (entries.empty()) return nullptr;
    if (entries.size() == 1) return entries.front().window == window ? &entries.front() : nullptr;
    const auto position = std::ranges::lower_bound(entriesByWindow, window, {}, &std::pair<u32, size_t>::first);
    if (position == entriesByWindow.end() || position->first != window) return nullptr;
    return &entries[position->second];
}
void NativeScreen::PostInvalidate(sp<PresentTicket> present) {
    for (auto it = externalFrames.begin(); it != externalFrames.end();) {
        auto* resource = server.GetResource(it->first);
        if (!resource || resource->GetType() != ObjectKind::WindowNode ||
                resource->As<WindowNode>()->generation != it->second.generation) {
            it->second.frame->Discard(); it = externalFrames.erase(it);
        }
        else ++it;
    }
    const bool trace = DiagnosticsEnabled();
    if (trace) metricSceneBuilds.fetch_add(1, std::memory_order_relaxed);
    Scene frame;
    Collect(server.Windows().GetRootWindow(), frame, true);
    // An opaque fullscreen game makes desktop/background draws unnecessary.
    const auto& info = server.Dimensions();
    const bool displayX = server.RendererConfig().backend == NativeRendererConfig::Backend::DisplayX;
    if (displayX) CullCoveredDisplayXLayers(frame.entries);
    for (size_t i = frame.entries.size(); i > 0; --i) {
        const auto& e = frame.entries[i - 1];
        const int width = displayX && e.windowWidth > 0 ? e.windowWidth : e.drawable->GetWidth();
        const int height = displayX && e.windowHeight > 0 ? e.windowHeight : e.drawable->GetHeight();
        if (e.opaque && !e.clip && e.x <= 0 && e.y <= 0 && e.x + width >= info.width &&
            e.y + height >= info.height) {
            frame.entries.erase(frame.entries.begin(), frame.entries.begin() + i - 1);
            break;
        }
    }
    // Fit game window: the topmost layer covering at least a quarter of the screen, clipped to
    // it. Old games size windowed or borderless windows a few pixels larger or smaller than the
    // screen (Ever17: an 806x632 popup on 800x600) or place them partly off-screen. In a Wine
    // virtual desktop the caption and frame are drawn inside the X window, so a layer drawn by
    // the CPU (GDI) is checked for a window frame around a standard game resolution and cropped
    // to its client area.
    std::array<s32, 4> fit{};
    for (size_t i = frame.entries.size(); i > 0; --i) {
        const auto& e = frame.entries[i - 1];
        if (e.clip) continue; // a splash or message shape is not the game window
        const s32 w = e.windowWidth > 0 ? e.windowWidth : e.drawable->GetWidth();
        const s32 h = e.windowHeight > 0 ? e.windowHeight : e.drawable->GetHeight();
        s32 rx = e.x, ry = e.y, rw = w, rh = h;
        if (s32 client[4]; !e.ticket && !e.external && e.pixels && !e.drawable->HardwareBuffer() &&
                e.drawable->GetWidth() == w && e.drawable->GetHeight() == h &&
                DetectWindowFrame(e.pixels->data(), e.drawable->GetStride(), w, h, client)) {
            rx += client[0]; ry += client[1]; rw = client[2]; rh = client[3];
        }
        const s32 left = std::max<s32>(rx, 0), top = std::max<s32>(ry, 0);
        const s32 right = std::min<s32>(rx + rw, info.width), bottom = std::min<s32>(ry + rh, info.height);
        if (right <= left || bottom <= top) continue;
        const s32 visibleW = std::min<s32>(e.x + w, info.width) - std::max<s32>(e.x, 0);
        const s32 visibleH = std::min<s32>(e.y + h, info.height) - std::max<s32>(e.y, 0);
        if (s64(visibleW) * visibleH * 4 < s64(info.width) * info.height) continue;
        if (left > 0 || top > 0 || right < info.width || bottom < info.height)
            fit = {left, top, right - left, bottom - top};
        break;
    }
    const auto small = FindSmallFullscreen(frame.entries.size(), [&](size_t i) {
        const auto& e = frame.entries[i];
        if (e.clip) return FitLayer{};
        return FitLayer{e.x, e.y, e.windowWidth > 0 ? e.windowWidth : s32(e.drawable->GetWidth()),
                        e.windowHeight > 0 ? e.windowHeight : s32(e.drawable->GetHeight())};
    }, info.width, info.height);
    frame.Reindex();
    frame.cursor = cursor;
    frame.cursorPixels = cursor ? cursor->Pixels() : nullptr;
    frame.cursorX = cursorX; frame.cursorY = cursorY;
    std::lock_guard lock(state);
    // Entries retain their Present tickets independently. This separate list
    // measures queue time and coalescing; it never controls protocol release.
    if (TrackFrameRequests(trace)) {
        for (const auto& old : latest.requests) {
            const auto* next = frame.FindEntry(old->window);
            if (next && next->ticket == old) frame.requests.push_back(old);
            else if (trace) metricCoalesced.fetch_add(1, std::memory_order_relaxed);
        }
        if (present) frame.requests.push_back(std::move(present));
    }
    if (frameGenRequested.load(std::memory_order_relaxed) && visualOptions.frameGenEngine == 1)
        frame.frameGenSourceFrames = frameGenSources.load(std::memory_order_relaxed);
    if (fit != fitCandidate || small != smallFullscreen) {
        fitCandidate = fit;
        smallFullscreen = small;
        if (fitWindow) optionsDirty = true;
    }
    latest = std::move(frame);
    sceneCurrent = true;
    // A pending scene is replaced in place; it needs no additional wake.
    if (!std::exchange(dirty, true)) cv.notify_one();
}
bool NativeScreen::PatchPresent(const sp<PresentTicket>& ticket, const sp<PresentTicket>& previousDirect) {
    std::lock_guard lock(state);
    if (!sceneCurrent) return false;
    auto* entry = latest.FindEntry(ticket->window);
    if (!entry || !entry->ticket) {
        // A hidden/filtered/occluded window has no selected entry. Content-only
        // Presents cannot change visibility when extent and offsets are stable.
        // Retain its newest buffer in direct, acknowledge normally, and avoid a
        // full tree walk/composite that would repaint an unrelated foreground.
        if (!previousDirect || previousDirect->x != ticket->x || previousDirect->y != ticket->y ||
            previousDirect->drawable->GetWidth() != ticket->drawable->GetWidth() ||
            previousDirect->drawable->GetHeight() != ticket->drawable->GetHeight()) return false;
        if (DiagnosticsEnabled()) metricOffscreenPresents.fetch_add(1, std::memory_order_relaxed);
        return true;
    }
    const auto& old = entry->ticket;
    // Size/offset changes can alter fullscreen culling. Rebuild in those cases,
    // and when the window is absent/occluded in the current scene snapshot.
    if (old->x != ticket->x || old->y != ticket->y ||
        old->drawable->GetWidth() != ticket->drawable->GetWidth() ||
        old->drawable->GetHeight() != ticket->drawable->GetHeight()) return false;
    entry->drawable = ticket->drawable;
    entry->ticket = ticket;
    entry->pixels = ticket->drawable->Pixels();
    entry->revision = ticket->drawable->Revision();
    // A frame already claimed by Draw owns its separate request list. Updating
    // this pending snapshot never drops the resource references of that frame.
    const bool trace = DiagnosticsEnabled();
    if (TrackFrameRequests(trace)) {
        const auto superseded = std::erase_if(latest.requests,
            [&](const auto& pending) { return pending->window == ticket->window; });
        if (superseded && trace) metricCoalesced.fetch_add(superseded, std::memory_order_relaxed);
        latest.requests.push_back(ticket);
    } else if (!latest.requests.empty()) {
        latest.requests.clear();
    }
    if (frameGenRequested.load(std::memory_order_relaxed) && visualOptions.frameGenEngine == 1)
        latest.frameGenSourceFrames = frameGenSources.load(std::memory_order_relaxed);
    // Do not wake a slot-blocked worker for every producer Present. It will
    // consume the newest snapshot after retirement notifies cv, or after Draw.
    if (!std::exchange(dirty, true)) cv.notify_one();
    if (trace) metricScenePatches.fetch_add(1, std::memory_order_relaxed);
    return true;
}
// Same condition as Java Window.isApplicationWindow(), evaluated on a content
// notification, not on scene creation, mapping, focus or a startup timer.
void NativeScreen::StartupWindowUpdated(u32 id) {
    if (startupContent.load(std::memory_order_relaxed)) return;
    auto* resource = server.GetResource(id);
    if (!resource || resource->GetType() != ObjectKind::WindowNode) return;
    auto* window = resource->As<WindowNode>();
    if (!window->IsMapped() || window->GetWidth() <= 1 || window->GetHeight() <= 1) return;
    // XA_WM_HINTS, a predefined atom: no name lookup, this runs for every drawing request until the game shows content.
    constexpr u32 wmHints = 35;
    const auto* hints = window->GetProperty(wmHints);
    u32 group{};
    if (hints && hints->format == 32 && hints->GetData().size() >= 9 * sizeof(u32))
        memcpy(&group, hints->GetData().data() + 8 * sizeof(u32), sizeof(group));
    if (group == id) startupContent.store(true, std::memory_order_relaxed);
}
void NativeScreen::StartupDrawableUpdated(NativeDrawable* drawable) {
    if (startupContent.load(std::memory_order_relaxed)) return;
    // A drawable has its own internal ID; it is not the X11 window resource ID.
    // Match its owner, just as Java installs a per-window OnDrawListener.
    const auto visit = [&](const auto& self, WindowNode* window) -> void {
        if (startupContent.load(std::memory_order_relaxed)) return;
        if (window->GetDrawable() == drawable) StartupWindowUpdated(window->id);
        for (auto* child : window->GetChildren()) self(self, child);
    };
    visit(visit, server.Windows().GetRootWindow());
}
void NativeScreen::HudFrame(u32 id) {
    StartupWindowUpdated(id);
    if (!hudEnabled) return;
    auto* resource = server.GetResource(id);
    if (!resource || resource->GetType() != ObjectKind::WindowNode) return;
    auto* window = resource->As<WindowNode>();
    if (window->IsRoot() || window->IsInputOnly() || window->GetWidth() <= 1 ||
        window->GetHeight() <= 1 || IsWindowFiltered(window)) return;
    // A filtered Wine/Explorer desktop may contain the actual game window.
    // Like Collect(), reject only the filtered drawable itself, never a mapped
    // child merely because one of its ancestors has a filtered WM_CLASS.
    const u32 atomCount = server.Atoms().Count();
    if (atomCount != hudAtomCount) {
        hudEngineAtom = server.Atoms().Find("_MESA_DRV_ENGINE_NAME");
        hudGpuAtom = server.Atoms().Find("_MESA_DRV_GPU_NAME");
        hudAtomCount = atomCount;
    }
    const auto tagged = [&](WindowNode* w) {
        return (hudEngineAtom >= 0 && w->GetProperty(hudEngineAtom)) ||
               (hudGpuAtom >= 0 && w->GetProperty(hudGpuAtom));
    };
    WindowNode* anchor = window;
    bool candidateTagged = false;
    for (auto* w = window; w; w = w->GetParent()) {
        if (!w->IsMapped()) return;
        if (!candidateTagged && tagged(w)) { anchor = w; candidateTagged = true; }
    }
    auto* previous = server.GetResource(hudWindow);
    auto* active = previous && previous->GetType() == ObjectKind::WindowNode
            ? previous->As<WindowNode>() : nullptr;
    if (active && (!active->IsAllAncestorsMapped() || IsWindowFiltered(active)))
        active = nullptr;
    if (active && active != anchor) {
        // Never reset the counter because a background or child window also
        // presents. Keep the first active Mesa renderer, just as the Java HUD
        // retains its selected renderer window until it disappears.
        if (tagged(active)) {
            if (active->IsAncestorOf(window)) ++hudFrames;
            return;
        }
        if (!candidateTagged) {
            if (active->IsAncestorOf(window)) ++hudFrames;
            return;
        }
    }
    if (hudWindow != anchor->id) { hudWindow = anchor->id; hudFrames = 0; }
    ++hudFrames;
}
namespace {
std::int64_t MeterNow() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now().time_since_epoch()).count();
}
}
bool NativeScreen::MeterCounts(u32 id) {
    auto* resource = server.GetResource(id);
    if (!resource || resource->GetType() != ObjectKind::WindowNode) return false;
    auto* window = resource->As<WindowNode>();
    if (window->IsRoot() || window->IsInputOnly() || window->GetWidth() <= 1 || window->GetHeight() <= 1 ||
        IsWindowFiltered(window)) return false;
    return window->IsAllAncestorsMapped();
}
void NativeScreen::MeterFrame(u32 window, FrameMeter::Kind kind) {
    if (MeterCounts(window)) frameMeter.Frame(window, kind, MeterNow());
}
void NativeScreen::MeterPaint(u32 window, FrameMeter::Kind kind, const Rect& area) {
    if (MeterCounts(window)) frameMeter.Paint(window, kind, area, MeterNow());
}
std::vector<std::string> NativeScreen::DescribeFrames() {
    static constexpr const char* kinds[] = {"present", "copy", "external", "software"};
    std::vector<std::string> lines;
    const auto now = MeterNow();
    const auto pidAtom = server.Atoms().Find("_NET_WM_PID"), engineAtom = server.Atoms().Find("_MESA_DRV_ENGINE_NAME");
    for (const auto& source : frameMeter.Sources()) {
        if (now - source.Last() > 5'000'000'000) continue;
        auto* resource = server.GetResource(source.window);
        if (!resource || resource->GetType() != ObjectKind::WindowNode) continue;
        auto* window = resource->As<WindowNode>();
        u32 pid = 0;
        std::string engine;
        // Wine's client windows carry the engine, the program's own window the process id.
        for (auto* w = window; w; w = w->GetParent()) {
            if (auto* p = pidAtom >= 0 && !pid ? w->GetProperty(pidAtom) : nullptr; p && p->GetData().size() >= 4)
                std::memcpy(&pid, p->GetData().data(), 4);
            if (auto* p = engineAtom >= 0 && engine.empty() ? w->GetProperty(engineAtom) : nullptr)
                for (u8 c : p->GetData()) {
                    if (!c || engine.size() == 64) break;
                    engine += c >= 32 && c < 127 && c != '|' ? char(c) : '?';
                }
        }
        std::string line = fmt::format("{} {} {} {} {} {} {}|{}|", source.window, pid, kinds[size_t(source.kind)],
                window->GetWidth(), window->GetHeight(), IsComposited(window) ? 1 : 0, source.frames, engine);
        std::vector<std::int64_t> ages;
        source.EachTime([&](std::int64_t time) { if (now - time < 5'000'000'000) ages.push_back((now - time) / 1000); });
        for (auto i = ages.rbegin(); i != ages.rend(); ++i) line += fmt::format("{}{}", i == ages.rbegin() ? "" : " ", *i);
        lines.push_back(std::move(line));
    }
    return lines;
}
void NativeScreen::Present(sp<PresentTicket> ticket) {
    if (!FenceTriggered(ticket->waitFence)) { waiting.push_back(std::move(ticket)); return; }
    if (frameGenRequested.load(std::memory_order_relaxed))
        frameGenSources.fetch_add(1, std::memory_order_relaxed);
    if (DiagnosticsEnabled()) {
        metricPresents.fetch_add(1, std::memory_order_relaxed);
        ticket->diagnosticQueued = std::chrono::steady_clock::now();
    }
    HudFrame(ticket->window);
    MeterFrame(ticket->window, FrameMeter::Kind::Present);
    // Limit producer buffer reuse, not the Vulkan compositor. A compositor-only
    // sleep made the game report unbounded FPS while rendering fewer frames.
    const int limit = producerLimit.load(std::memory_order_relaxed);
    if (limit != lastProducerLimit) {
        limiterDeadlines.clear();
        lastProducerLimit = limit;
    }
    if (limit > 0) {
        const auto now = std::chrono::steady_clock::now();
        auto& deadline = limiterDeadlines[ticket->window];
        deadline = std::max(deadline, now) + std::chrono::nanoseconds(1000000000LL / limit);
        ticket->releaseAfter = deadline;
    }
    if (!aliases.empty()) RetireAliasesUnder(ticket->window);
    pixmapFrames.erase(ticket->window);
    auto& selected = direct[ticket->window];
    auto previousDirect = std::exchange(selected, ticket);
    if (!PatchPresent(ticket, previousDirect)) PostInvalidate(ticket);
    // Match Java PresentExtension: acknowledge the scene update without waiting
    // for Draw, Vulkan submission, presentation, or GPU completion. Only an
    // explicitly configured producer limiter may defer IDLE.
    if (limit == 0) {
        Complete(ticket, true);
    } else {
        Complete(ticket);
        Idle(ticket);
    }
}
// An alias is a whole-frame CopyArea from a hidden (offscreen-rendered) window that the
// compositor shows as a layer above the target's subtree. On X those copied pixels are just the
// target's content: a later Present on the target replaces them, and a Present on a mapped
// window inside the target draws over them. Without this the last copied frame stayed above
// the game (Majikoi: the final movie frame covered the game window after the movie, while the
// game kept presenting to its own client window again).
void NativeScreen::RetireAliasesUnder(u32 windowId) {
    auto* resource = server.GetResource(windowId);
    if (!resource || resource->GetType() != ObjectKind::WindowNode) return;
    auto* window = resource->As<WindowNode>();
    const auto targets = [&](const WindowNode* w) {
        return std::ranges::any_of(aliases, [&](const Alias& a) { return a.target == w->id && a.targetGeneration == w->generation; });
    };
    if (targets(window)) {   // replaced by this Present
        std::erase_if(aliases, [&](const Alias& a) { return a.target == window->id && a.targetGeneration == window->generation; });
        { std::lock_guard lock(state); sceneCurrent = false; }
        PostInvalidate();
    }
    if (!window->IsMapped()) return;
    for (auto* ancestor = window->GetParent(); ancestor && !ancestor->IsRoot(); ancestor = ancestor->GetParent()) {
        if (!ancestor->IsMapped()) return;   // not visible inside that target
        if (!targets(ancestor)) continue;
        // Keep the copied pixels as the target's own content (below its children).
        if (auto* d = ancestor->GetDrawable()) MutateDrawable(d, [] {});
        else std::erase_if(aliases, [&](const Alias& a) { return a.target == ancestor->id; });
    }
}
void NativeScreen::Subscribe(sp<Subscription> sub) {
    auto i = subscriptions.find(sub->window);
    if (i != subscriptions.end()) {
        std::erase_if(i->second, [&](const auto& s) { return s->id == sub->id && s->client == sub->client; });
        if (i->second.empty() && !sub->mask) subscriptions.erase(i);
    }
    if (sub->mask) subscriptions[sub->window].push_back(std::move(sub));
}
void NativeScreen::RemoveClient(ClientSession* client) {
    { std::lock_guard lock(state); sceneCurrent = false; }
    for (auto i = subscriptions.begin(); i != subscriptions.end();) {
        std::erase_if(i->second, [client](const auto& s) { return s->client == client; });
        if (i->second.empty()) i = subscriptions.erase(i); else ++i;
    }
    for (auto i = direct.begin(); i != direct.end();) {
        auto* w = server.GetResource(i->first);
        if (!w || (w->GetType() == ObjectKind::WindowNode && w->As<WindowNode>()->GetClient() == client))
            i = direct.erase(i);
        else ++i;
    }
}
void NativeScreen::WindowGeometryChanged(WindowNode* window, u32 pixmapFlags) {
    // Match Java 40cfb9c8: Mesa DRI3/Freedreno listens to Present's GenericEvent,
    // independently of core StructureNotifyMask/ConfigureNotify subscriptions.
    auto selected = subscriptions.find(window->id);
    if (selected == subscriptions.end()) return;
    const auto* extension = &WireExtensions::At(ExtensionOpcode::Present);
    const auto& rect = window->FrameBounds();
    const auto* parent = window->GetParent();
    for (const auto& sub : selected->second) if (sub->mask & PresentConfigureNotifyMask) {
        xPresentConfigureNotify event{};
        static_assert(sizeof(event) == 40);
        event.type = GenericEvent; event.extension = extension->base;
        event.sequenceNumber = sub->client->Sequence();
        event.length = (sizeof(event) - 32) / 4; event.evtype = PresentConfigureNotify;
        event.eid = sub->id; event.window = window->id;
        event.x = rect.left - (parent ? parent->ContentBounds().left : 0);
        event.y = rect.top - (parent ? parent->ContentBounds().top : 0);
        event.width = event.pixmap_width = window->GetWidth();
        event.height = event.pixmap_height = window->GetHeight();
        event.pixmap_flags = pixmapFlags;
        sub->client->SendPacket(&event, sizeof(event));
    }
}
void NativeScreen::WindowDestroyed(WindowNode& window) {
    const u32 id = window.id;
    WindowGeometryChanged(&window, 1); // Java PIXMAP_FLAG_WINDOW_DESTROYED.
    if (hudWindow == id) { hudWindow = 0; hudFrames = 0; }
    frameMeter.Remove(id);
    { std::lock_guard lock(state); sceneCurrent = false; }
    direct.erase(id);
    pixmapFrames.erase(id);
    std::erase_if(aliases, [id](const Alias& a) { return a.source == id || a.target == id; });
    limiterDeadlines.erase(id);
    waiting.erase(std::remove_if(waiting.begin(), waiting.end(), [id](auto& t) { return t->window == id; }), waiting.end());
    subscriptions.erase(id);
}
bool NativeScreen::FenceTriggered(u32 id) const {
    if (!id) return true;
    auto* r = server.GetResource(id);
    return r && r->GetType() == ObjectKind::Fence && r->As<NativeFence>()->triggered;
}
u64 NativeScreen::MSC() const {
    auto now = std::chrono::steady_clock::now().time_since_epoch();
    return u64(std::chrono::duration_cast<std::chrono::microseconds>(now).count() * double(refresh.load()) / 1000000.0);
}
bool NativeScreen::PrepareIdle(const sp<PresentTicket>& t) {
    if (!t || t->idle) return false;
    if (producerLimit.load(std::memory_order_relaxed) > 0 &&
        std::chrono::steady_clock::now() < t->releaseAfter) {
        if (!t->idleDeferred) {
            deferredIdles.push_back(t);
            t->idleDeferred = true;
            nextIdleDeadline = std::min(nextIdleDeadline, t->releaseAfter);
        }
        return false;
    }
    FinishIdle(t);
    return true;
}
void NativeScreen::FinishIdle(const sp<PresentTicket>& t) {
    t->idleDeferred = false;
    t->idle = true;
    if (DiagnosticsEnabled()) {
        metricIdles.fetch_add(1, std::memory_order_relaxed);
        const auto now = std::chrono::steady_clock::now();
        if (t->diagnosticQueued != decltype(now){})
            metricIdleDelay.Record(std::chrono::duration_cast<std::chrono::nanoseconds>(now - t->diagnosticQueued).count());
    }
    if (auto* f = t->idleFence ? server.GetResource(t->idleFence) : nullptr;
        f && f->GetType() == ObjectKind::Fence) {
        if (!std::exchange(f->As<NativeFence>()->triggered, true)) FenceSignaled();
    }
}
void NativeScreen::FenceSignaled() {
    if (server.HasSyncWaiters() || !waiting.empty()) server.NotifyScreen();
}
void NativeScreen::Idle(const sp<PresentTicket>& t) {
    if (PrepareIdle(t)) SendIdleEvent(t);
}
void NativeScreen::SendIdleEvent(const sp<PresentTicket>& t) {
    auto selected = subscriptions.find(t->window);
    if (selected == subscriptions.end()) return;
    for (auto& sub : selected->second) if (sub->mask & PresentIdleNotifyMask) {
        xPresentIdleNotify e{};
        e.type = GenericEvent; e.extension = t->opcode; e.sequenceNumber = sub->client->Sequence();
        e.length = (sizeof(e) - 32) / 4; e.evtype = PresentIdleNotify;
        e.eid = sub->id; e.window = t->window; e.pixmap = t->pixmap;
        e.serial = t->serial; e.idle_fence = t->idleFence;
        sub->client->SendPacket(&e, sizeof(e));
    }
}
void NativeScreen::FlushDeferredIdles() {
    if (deferredIdles.empty()) return;
    using Clock = std::chrono::steady_clock;
    const auto due = producerLimit.load(std::memory_order_relaxed) > 0
        ? Clock::now() : Clock::time_point::max();
    if (due < nextIdleDeadline) return;

    // Keep the queue intact during delivery, so a socket allocation failure
    // leaves the remaining releases available for the next pass.
    auto next = Clock::time_point::max();
    for (const auto& ticket : deferredIdles) {
        if (ticket->idle) continue;
        if (ticket->releaseAfter > due) {
            next = std::min(next, ticket->releaseAfter);
            continue;
        }
        FinishIdle(ticket);
        SendIdleEvent(ticket);
    }
    std::erase_if(deferredIdles, [](const auto& ticket) { return ticket->idle.load(); });
    nextIdleDeadline = next;
}
int NativeScreen::IdleTimeoutMs() const {
    if (deferredIdles.empty()) return -1;
    if (producerLimit.load(std::memory_order_relaxed) == 0) return 0;
    const auto remaining = nextIdleDeadline - std::chrono::steady_clock::now();
    if (remaining <= decltype(remaining)::zero()) return 0;
    const auto ms = std::chrono::ceil<std::chrono::milliseconds>(remaining).count();
    return static_cast<int>(std::min<int64_t>(ms, std::numeric_limits<int>::max()));
}
void NativeScreen::Complete(const sp<PresentTicket>& t, bool idleFirst) {
    if (t->complete) return;
    const bool sendIdle = idleFirst && PrepareIdle(t);
    t->complete = true;
    auto selected = subscriptions.find(t->window);
    using Clock = std::chrono::steady_clock;
    const bool trace = DiagnosticsEnabled() && t->diagnosticQueued != Clock::time_point{};
    auto now = trace ? Clock::now() : Clock::time_point{};
    if (trace) metricCompleteDelay.Record(std::chrono::duration_cast<std::chrono::nanoseconds>(now - t->diagnosticQueued).count());
    if (selected == subscriptions.end()) return;
    u64 ust{}, msc{};
    for (auto& sub : selected->second) {
        const bool idleEvent = sendIdle && (sub->mask & PresentIdleNotifyMask);
        const bool completeEvent = sub->mask & PresentCompleteNotifyMask;
        if (!idleEvent && !completeEvent) continue;
        struct {
            xPresentIdleNotify idle{};
            xPresentCompleteNotify complete{};
        } packet;
        static_assert(sizeof(packet) == sizeof(packet.idle) + sizeof(packet.complete));
        auto& e = packet.complete;
        e.type = GenericEvent; e.extension = t->opcode; e.sequenceNumber = sub->client->Sequence();
        e.length = (sizeof(e) - 32) / 4; e.evtype = PresentCompleteNotify;
        e.kind = PresentCompleteKindPixmap; e.mode = PresentCompleteModeCopy;
        e.eid = sub->id; e.window = t->window; e.serial = t->serial;
        if (completeEvent) {
            if (ust == 0) {
                if (!trace) now = Clock::now();
                ust = std::chrono::duration_cast<std::chrono::microseconds>(now.time_since_epoch()).count();
                msc = u64(ust * double(refresh.load(std::memory_order_relaxed)) / 1000000.0);
            }
            e.ust = ust; e.msc = msc;
        }
        auto& idle = packet.idle;
        idle.type = GenericEvent; idle.extension = t->opcode; idle.sequenceNumber = e.sequenceNumber;
        idle.length = (sizeof(idle) - 32) / 4; idle.evtype = PresentIdleNotify;
        idle.eid = sub->id; idle.window = t->window; idle.pixmap = t->pixmap;
        idle.serial = t->serial; idle.idle_fence = t->idleFence;
        // Both events become writable in one syscall, without waiting for the
        // next request or changing Java's IDLE-before-COPY event ordering.
        if (idleEvent && completeEvent) sub->client->SendPacket(&packet, sizeof(packet));
        else if (idleEvent) sub->client->SendPacket(&idle, sizeof(idle));
        else sub->client->SendPacket(&e, sizeof(e));
    }
}
void NativeScreen::DispatchCompletions() {
    for (auto i = waiting.begin(); i != waiting.end();) {
        if (FenceTriggered((*i)->waitFence)) { auto ticket = *i; i = waiting.erase(i); Present(std::move(ticket)); }
        else ++i;
    }
    FlushDeferredIdles();
}
void NativeScreen::WaitIdle() {
    std::unique_lock lock(state); cv.wait(lock, [this] { return !drawing && gpuPending == 0; });
}
std::string NativeScreen::LastError() { std::lock_guard lock(state); return error; }
void NativeScreen::SetDiagnostics(bool enabled) {
    diagnostics.store(enabled, std::memory_order_relaxed);
    if (enabled) diagnostics::Write(diagnostics::Severity::Info, "X11Metrics enabled by WINLATOR_X11=1");
}
void NativeScreen::ProtocolError(int client, u8 opcode, u8 minor, u8 code, u32 resource) {
    if (!DiagnosticsEnabled()) return;
    const u64 count = metricErrors.fetch_add(1, std::memory_order_relaxed);
    // Bound diagnostics if a client repeats an unsupported request every frame.
    if (count < 8) diagnostics::Write(diagnostics::Severity::Error, "X11ProtocolError client={} opcode={} minor={} code={} resource={:#x}",
                        client, opcode, minor, code, resource);
}
void NativeScreen::Worker() {
    const auto info = server.Dimensions();
    auto renderer = CreateNativeRenderer(info.width, info.height, server.ValidationEnabled(), server.RendererConfig());
    // Frames retain the AHBs until the corresponding GPU sampling fences signal.
    // Draw owns context changes. A separate worker retires previously published
    // submissions while Draw may be blocked in acquire/present for another slot.
    std::deque<NativeFrame> inFlight;
    std::vector<NativeFrame> recycled;
    recycled.reserve(4);
    auto clearFrame = [](NativeFrame& frame) {
        frame.entries.clear(); frame.requests.clear();
        frame.cursor.reset(); frame.cursorPixels.reset();
        frame.diagnosticSubmit = {}; frame.diagnosticSelected = {};
    };
    std::mutex completionMutex;
    std::condition_variable retirementCv;
    bool retirementStop{};
    bool hasSurface = false;
    using Clock = std::chrono::steady_clock;
    Clock::time_point metricWindow{};
    u64 metricSubmits{}, metricBusy{}, metricDraws{};
    u64 metricDrawNs{}, metricDrawMaxNs{};
    std::atomic<u64> metricRetired{0};
    Timing metricFence, metricWait;
    u64 metricQueueNs{}, metricQueueMaxNs{}, metricQueued{};
    auto nanoseconds = [](auto start, auto end) { return u64(std::chrono::duration_cast<std::chrono::nanoseconds>(end - start).count()); };
    auto retire = [&](size_t ready) {
        while (ready--) {
            NativeFrame retired;
            {
                std::lock_guard lock(state);
                if (inFlight.empty()) break;
                const bool trace = DiagnosticsEnabled();
                const auto now = trace ? Clock::now() : Clock::time_point{};
                if (trace && inFlight.front().diagnosticSubmit != Clock::time_point{}) {
                    metricFence.Record(nanoseconds(inFlight.front().diagnosticSubmit, now));
                    metricRetired.fetch_add(1, std::memory_order_relaxed);
                }
                retired = std::move(inFlight.front());
                inFlight.pop_front();
                gpuPending = inFlight.size();
                cv.notify_all();
            }
            // Destroy retained resources here, outside both the scene state
            // lock and the X11 request lock. No protocol event depends on this.
            clearFrame(retired);
            std::lock_guard lock(state);
            if (recycled.size() < 4) recycled.push_back(std::move(retired));
        }
    };
    std::thread retirement([&] {
        pthread_setname_np(pthread_self(), "ldx11-retire");
        for (;;) {
            {
                std::unique_lock lock(state);
                retirementCv.wait(lock, [&] { return retirementStop || gpuPending != 0; });
                if (retirementStop) break;
            }
            {
                // Serialize the wait+retire pair with rare surface/shutdown
                // drains. Never hold this mutex around Draw or X11 I/O.
                std::lock_guard completionLock(completionMutex);
                size_t registered;
                { std::lock_guard lock(state); registered = inFlight.size(); }
                try {
                    const bool trace = DiagnosticsEnabled();
                    const auto start = trace ? Clock::now() : Clock::time_point{};
                    const size_t ready = renderer->WaitCompleted(registered);
                    if (trace) metricWait.Record(nanoseconds(start, Clock::now()));
                    retire(ready);
                } catch (const std::exception& e) {
                    std::unique_lock lock(state);
                    if (error != e.what()) diagnostics::Write(diagnostics::Severity::Error, "Native GPU fence wait failed: {}", e.what());
                    error = e.what();
                    // Avoid an error spin if the driver cannot wait for a fence.
                    retirementCv.wait_for(lock, std::chrono::milliseconds(10));
                }
            }
        }
    });
    // Reuse the temporary vectors. Never release stale drawable/AHB references
    // while holding state: resource destruction must not block X11 requests.
    NativeFrame refreshed;
    const NativeFrameLatch latch = [&](NativeFrame& frame) {
        // Recover the reusable temporary after an allocation failure as well.
        refreshed.entries.clear(); refreshed.requests.clear();
        refreshed.cursor.reset(); refreshed.cursorPixels.reset();
        bool changed = false;
        {
            std::lock_guard lock(state);
            if (dirty && sceneCurrent && !surfaceDirty && !optionsDirty && !stop) {
                refreshed.frameGenSourceFrames = latest.frameGenSourceFrames;
                refreshed.entries = latest.entries;
                refreshed.requests.swap(latest.requests);
                for (const auto& request : frame.requests) {
                    const auto* entry = latest.FindEntry(request->window);
                    const bool selected = entry && entry->ticket == request;
                    if (selected) {
                        if (std::ranges::find(refreshed.requests, request) == refreshed.requests.end())
                            refreshed.requests.push_back(request);
                    } else if (frame.diagnostics) metricCoalesced.fetch_add(1, std::memory_order_relaxed);
                }
                refreshed.cursor = latest.cursor;
                refreshed.cursorPixels = latest.cursorPixels;
                refreshed.cursorX = latest.cursorX; refreshed.cursorY = latest.cursorY;
                dirty = false;
                changed = true;
            } else {
                // The frame was selected without pixel references (see below). Take them now,
                // right before the upload, for the drawables it already shows.
                for (auto& e : frame.entries) {
                    if (e.pixels || e.drawable->HardwareBuffer()) continue;
                    for (const auto& l : latest.entries)
                        if (l.drawable == e.drawable) { e.pixels = l.pixels; e.revision = l.revision; break; }
                }
            }
        }
        if (changed) {
            frame.frameGenSourceFrames = refreshed.frameGenSourceFrames;
            frame.entries.swap(refreshed.entries);
            frame.requests.swap(refreshed.requests);
            frame.cursor.swap(refreshed.cursor);
            frame.cursorPixels.swap(refreshed.cursorPixels);
            frame.cursorX = refreshed.cursorX; frame.cursorY = refreshed.cursorY;
            refreshed.entries.clear(); refreshed.requests.clear();
            refreshed.cursor.reset(); refreshed.cursorPixels.reset();
        }
        if (frame.diagnostics) frame.diagnosticSelected = Clock::now();
    };
    // DisplayX does not block acquiring a Vulkan/EGL swapchain. Its selected
    // snapshot can go straight to SurfaceControl without a second scene copy
    // and another state-lock round trip inside Draw.
    int64_t lastDisplayXTimeline = -1;
    const bool paceDisplayX = server.RendererConfig().backend == NativeRendererConfig::Backend::DisplayX &&
        server.RendererConfig().presentAtRefreshRate;
    const NativeFrameLatch noLatch;
    const NativeFrameLatch& drawLatch = server.RendererConfig().backend ==
            NativeRendererConfig::Backend::DisplayX ? noLatch : latch;
    for (;;) {
        NativeFrame frame; ANativeWindow* nextSurface{};
        bool changeSurface{}, changeOptions{}, changeVisual{}, fs{}, visible{}, nextHasSurface{};
        NativeVisualOptions nextVisual;
        u64 nextVisualRevision{};
        int limit{}, selectedFrameGenEngine{}; float rate{}, zoom{};
        std::array<s32, 4> crop{};
        {
            std::unique_lock lock(state);
            cv.wait(lock, [&] {
                if (stop || surfaceDirty) return true;
                if (!dirty) return false;
                if (hasSurface && renderer && !renderer->ReadyToDraw()) {
                    if (DiagnosticsEnabled()) ++metricBusy;
                    return false;
                }
                if (!hasSurface || !paceDisplayX) return true;
                const auto timeline = displayXFrameTimeline.load(std::memory_order_relaxed);
                if (timeline < 0 || timeline != lastDisplayXTimeline) return true;
                // FIFO delegates pacing to per-layer backpressure, as in Java.
                return std::ranges::any_of(latest.entries, [](const auto& e) {
                    return e.external && e.external->presentMode == 2;
                });
            });
            if (stop) break;
            if (!dirty) continue;
            // Select the scene under the lock returned by wait. No second slot
            // check or mutex round trip is required before claiming the frame.
            if (!recycled.empty()) { frame = std::move(recycled.back()); recycled.pop_back(); }
            selectedFrameGenEngine = visualOptions.frameGenEngine;
            frame.frameGenSourceFrames = latest.frameGenSourceFrames;
            frame.entries = latest.entries;
            // Renderers that late-latch (Vulkan, EGL) refresh the scene right before uploading.
            // Holding CPU pixel references from here through the slot fence and vsync acquire
            // made every core write to those windows copy the whole buffer (copy-on-write):
            // Grisaia's GDI strips (~100/s on a 1080p window) became ~800 MB/s of copies on the
            // X server thread. The latch takes the references instead.
            if (&drawLatch == &latch)
                for (auto& e : frame.entries) e.pixels.reset();
            frame.requests.swap(latest.requests);
            frame.cursor = latest.cursor;
            frame.cursorPixels = latest.cursorPixels;
            frame.cursorX = latest.cursorX; frame.cursorY = latest.cursorY;
            dirty = false; drawing = true;
            changeSurface = std::exchange(surfaceDirty, false);
            nextHasSurface = surface != nullptr;
            if (changeSurface && surface) { nextSurface = surface; ANativeWindow_acquire(nextSurface); }
            changeOptions = std::exchange(optionsDirty, false);
            changeVisual = std::exchange(visualDirty, false) || changeSurface;
            if (changeVisual) { nextVisual = visualOptions; nextVisualRevision = visualRevision; }
            fs = fullscreen; visible = cursorVisible; limit = fps; rate = refresh;
            zoom = magnifierZoom;
            crop = FitArea();
        }
        bool submitted = false;
        const bool trace = DiagnosticsEnabled();
        frame.diagnostics = trace;
        frame.commandCacheEnabled = commandCacheEnabled.load(std::memory_order_relaxed);
        const auto drawStart = trace ? Clock::now() : Clock::time_point{};
        frame.diagnosticSelected = drawStart;
        try {
            if (changeSurface) {
                renderer->PrepareSurfaceChange();
                // Resizing/detaching is rare. Finish all previous sampling before
                // replacing presentation surface resources and retiring their tickets.
                {
                    std::lock_guard completionLock(completionMutex);
                    retire(renderer->Drain());
                }
                renderer->Surface(std::exchange(nextSurface, nullptr));
                hasSurface = nextHasSurface;
            }
            if (changeOptions) {
                renderer->Options(fs, visible, limit, rate, zoom);
                renderer->Crop(crop[0], crop[1], crop[2], crop[3]);
            }
            if (changeVisual) {
                // Settings can replace samplers, swapchain images and fences.
                // Retire registered frames before invalidating those handles.
                std::lock_guard completionLock(completionMutex);
                retire(renderer->Drain());
                renderer->VisualOptions(nextVisual);
                std::lock_guard lock(state);
                visualState = renderer->VisualState();
                appliedVisualRevision = nextVisualRevision;
            }
            frame.frameTimeline = displayXFrameTimeline.load(std::memory_order_relaxed);
            if (selectedFrameGenEngine != 1)
                frame.frameGenSourceFrames = frameGenSources.load(std::memory_order_relaxed);
            // IDLE is a Java-compatible producer acknowledgement, not an
            // eligibility flag. Already-acknowledged scenes remain drawable.
            if (hasSurface) submitted = renderer->Draw(frame, drawLatch);
        } catch (const std::exception& e) {
            std::lock_guard lock(state);
            error = e.what();
            diagnostics::Write(diagnostics::Severity::Error, "Native presentation failed: {}", error);
        }
        if (nextSurface) ANativeWindow_release(nextSurface);
        if (trace) {
            const auto now = Clock::now();
            const u64 ns = nanoseconds(drawStart, now);
            ++metricDraws;
            metricDrawNs += ns; metricDrawMaxNs = std::max(metricDrawMaxNs, ns);
            if (submitted) {
                ++metricSubmits; frame.diagnosticSubmit = now;
                for (const auto& t : frame.requests) if (t->diagnosticQueued != Clock::time_point{}) {
                    const u64 queued = nanoseconds(t->diagnosticQueued, frame.diagnosticSelected);
                    metricQueueNs += queued; metricQueueMaxNs = std::max(metricQueueMaxNs, queued); ++metricQueued;
                }
            }
        }
        if (submitted) {
            lastDisplayXTimeline = frame.frameTimeline;
            if (!frame.entries.empty()) presentedCount.fetch_add(1);
        }
        {
            std::lock_guard lock(state);
            if (submitted) {
                inFlight.push_back(std::move(frame));
            }
            if (frameGenRequested.load(std::memory_order_relaxed)) visualState = renderer->VisualState();
            gpuPending = inFlight.size();
            drawing = false;
            cv.notify_all();
        }
        if (submitted) retirementCv.notify_one();
        if (!submitted) {
            clearFrame(frame);
            std::lock_guard lock(state);
            if (recycled.size() < 4) recycled.push_back(std::move(frame));
        }
        // Failed/surface-less frames are released by this worker outside locks.
        // GPU retirement wakes only the scene worker, never the X11 socket loop.
        if (trace) {
            const auto now = Clock::now();
            if (metricWindow == Clock::time_point{}) metricWindow = now;
            const double seconds = std::chrono::duration<double>(now - metricWindow).count();
            if (seconds >= 1.0) {
                const auto [fenceAvg, fenceMax] = metricFence.TakeMicroseconds();
                const auto waitAvg = metricWait.TakeMicroseconds().first;
                const auto [completeAvg, completeMax] = metricCompleteDelay.TakeMicroseconds();
                const auto [idleAvg, idleMax] = metricIdleDelay.TakeMicroseconds();
                const auto forks = NativeDrawable::TakeForks();
                diagnostics::Write(diagnostics::Severity::Info, "X11Metrics seconds={:.2f} present={} submit={} retired={} idle={} coalesced={} slot_busy={} "
                     "draw_us(avg/max)={:.1f}/{:.1f} fence_retire_us(avg/max)={:.1f}/{:.1f} fence_wait_us_avg={:.1f} "
                     "queue_us(avg/max)={:.1f}/{:.1f} "
                     "present_to_complete_us(avg/max)={:.1f}/{:.1f} present_to_idle_us(avg/max)={:.1f}/{:.1f} "
                     "scene_patch={} scene_build={} cursor_patch={} drawable_patch={} offscreen_write={} offscreen_present={} "
                     "copy_alias_total={} copy_cpu_total={} copy_cpu_kb_total={} alias_materialize_total={} image_read_total={} "
                     "paint_through_total={} paint_through_frame_drops_total={} pixmap_frames_total={} pixel_forks={}/{}MB/{:.1f}ms/reused={} "
                     "virtual_hz={} panel_hz={:.1f} limiter={} protocol_errors={}",
                     seconds, metricPresents.exchange(0), metricSubmits, metricRetired.exchange(0), metricIdles.exchange(0),
                     metricCoalesced.exchange(0), metricBusy,
                     metricDrawNs / 1000.0 / std::max<u64>(1, metricDraws), metricDrawMaxNs / 1000.0,
                     fenceAvg, fenceMax, waitAvg,
                     metricQueueNs / 1000.0 / std::max<u64>(1, metricQueued), metricQueueMaxNs / 1000.0,
                     completeAvg, completeMax, idleAvg, idleMax,
                     metricScenePatches.exchange(0), metricSceneBuilds.exchange(0), metricCursorPatches.exchange(0),
                     metricDrawablePatches.exchange(0), metricOffscreenWrites.exchange(0),
                     metricOffscreenPresents.exchange(0),
                     metricAliasCopies.load(), metricCpuCopies.load(), metricCpuCopyBytes.load() / 1024,
                     metricMaterialized.load(), metricImageReads.load(),
                     metricPaintThrough.load(), metricPaintThroughDrops.load(), metricPixmapFrames.load(), forks.count, forks.bytes >> 20, forks.ns / 1e6, forks.reused,
                     RandrRate(), refresh.load(),
                     producerLimit.load(), metricErrors.exchange(0));
                const auto [readAvg, readMax] = metricInputRead.TakeMicroseconds();
                const auto [dispatchAvg, dispatchMax] = metricDispatch.TakeMicroseconds();
                const auto [lockAvg, lockMax] = metricServerLock.TakeMicroseconds();
                diagnostics::Write(diagnostics::Severity::Info, "X11RequestMetrics seconds={:.2f} requests={} bytes={} "
                     "input_read_us(avg/max)={:.1f}/{:.1f} dispatch_us(avg/max)={:.1f}/{:.1f} "
                     "event_lock_us(avg/max)={:.1f}/{:.1f} output_blocked={} output_peak_bytes={} top={}",
                     seconds, metricRequests.exchange(0), metricRequestBytes.exchange(0),
                     readAvg, readMax, dispatchAvg, dispatchMax, lockAvg, lockMax,
                     metricOutputBlocked.exchange(0), metricOutputPeak.exchange(0), TakeTopRequests(6));
                const auto ahb = renderer->TakeAHBMetrics();
                diagnostics::Write(diagnostics::Severity::Info, "X11AHBMetrics seconds={:.2f} dri3_received={} vk_import_new={} vk_cache_hit={} "
                     "scene_unchanged_ahb={} cache_entries={} vk_import_us(avg/max)={:.1f}/{:.1f}",
                     seconds, metricDri3Imports.exchange(0), ahb.vkImports, ahb.cacheHits,
                     ahb.unchangedDrawables, ahb.cacheEntries,
                     ahb.importNs / 1000.0 / std::max<u64>(1, ahb.vkImports), ahb.maxImportNs / 1000.0);
                metricWindow = now;
                metricSubmits = metricBusy = metricDrawNs = metricDrawMaxNs = 0;
                metricDraws = 0;
                metricQueueNs = metricQueueMaxNs = metricQueued = 0;
            }
        }
    }
    { std::lock_guard lock(state); retirementStop = true; }
    retirementCv.notify_one();
    retirement.join();
    // The in-flight frames own AHB references; drain the GPU before destruction.
    if (renderer) {
        try { renderer->PrepareSurfaceChange(); retire(renderer->Drain()); }
        catch (const std::exception& e) { diagnostics::Write(diagnostics::Severity::Error, "Native GPU shutdown drain failed: {}", e.what()); }
    }
    renderer.reset();
    {
        std::lock_guard lock(state);
        gpuPending = 0;
        cv.notify_all();
    }
}
}


