#pragma once
#include <algorithm>
#include <array>
#include <cstdint>
#include <vector>
#include "base/rectangle.h"

namespace ludashi::x11 {
// Counts the frames programs draw, per window and per way of drawing (HUD, performance log).
//
// Presented and copied GPU images are whole frames. Core images are not: Wine sends one GDI picture as
// many strips, and counting requests showed 40 "frames" for one. Strips belong to the same frame while
// they follow each other closely and do not draw over what this frame has already drawn.
// Copies from window to window are never counted: they move a frame that was counted at its source.
// Used only under DisplayRuntime::Lock. Times are steady-clock nanoseconds.
class FrameMeter {
public:
    enum class Kind : std::uint8_t { Present, Copy, External, Software };
    static constexpr size_t History = 256;
    static constexpr std::int64_t BurstGap = 8'000'000, SlowBurstGap = 100'000'000;

    struct Source {
        std::uint32_t window{};
        Kind kind{};
        std::uint64_t frames{};
        std::int64_t lastDraw{};
        std::array<std::int64_t, History> times{};   // ring, the newest at frames - 1
        std::vector<Rect> drawn;                     // by the current Software/Copy burst

        // Oldest first.
        template<typename Visit> void EachTime(Visit&& visit) const {
            for (auto i = frames - std::min<std::uint64_t>(frames, History); i < frames; ++i) visit(times[i % History]);
        }
        std::int64_t Last() const { return frames ? times[(frames - 1) % History] : 0; }
    };

    void Frame(std::uint32_t window, Kind kind, std::int64_t now) {
        auto& source = Get(window, kind);
        source.drawn.clear();
        Count(source, now);
    }

    void Paint(std::uint32_t window, Kind kind, const Rect& area, std::int64_t now) {
        if (area.Empty()) return;
        auto& source = Get(window, kind);
        if (!Continues(source, area, now)) {
            source.drawn.clear();
            Count(source, now);
        }
        source.lastDraw = now;
        if (!source.drawn.empty() && Follows(source.drawn.back(), area)) source.drawn.back().bottom = area.bottom;
        else if (source.drawn.size() < 64) source.drawn.push_back(area);
    }

    void Remove(std::uint32_t window) {
        std::erase_if(sources, [window](const Source& s) { return s.window == window; });
    }

    const std::vector<Source>& Sources() const { return sources; }

private:
    static bool Follows(const Rect& above, const Rect& area) {
        return above.left == area.left && above.right == area.right && above.bottom == area.top;
    }
    static bool Continues(const Source& source, const Rect& area, std::int64_t now) {
        if (source.drawn.empty()) return false;
        const auto gap = now - source.lastDraw;
        if (gap > SlowBurstGap) return false;
        // The next strip of the same picture, also when the program is slow at producing it.
        if (Follows(source.drawn.back(), area)) return true;
        return gap <= BurstGap && std::none_of(source.drawn.begin(), source.drawn.end(),
                [&](const Rect& r) { return r.Overlaps(area); });
    }
    static void Count(Source& source, std::int64_t now) { source.times[source.frames++ % History] = now; }

    Source& Get(std::uint32_t window, Kind kind) {
        for (auto& s : sources) if (s.window == window && s.kind == kind) return s;
        if (sources.size() >= 32)   // programs with many windows: forget the one idle for longest
            sources.erase(std::min_element(sources.begin(), sources.end(),
                    [](const Source& a, const Source& b) { return a.Last() < b.Last(); }));
        auto& source = sources.emplace_back();
        source.window = window; source.kind = kind;
        return source;
    }

    std::vector<Source> sources;
};
}
