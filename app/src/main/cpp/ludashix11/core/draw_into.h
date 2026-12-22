#pragma once

#include "core/client_session.h"
#include "core/paint_state.h"
#include "core/window_node.h"
#include "native_drawable.h"
#include "native_screen.h"

namespace ludashi::x11 {

template<class Draw> void ClientSession::DrawInto(u32 drawable, NativeDrawable& image, const PaintState& context,
                                                  const std::vector<Rect>& visible, const Draw& draw) {
    if (visible.empty()) return;
    auto& screen = server.GetScreen();
    auto* window = context.IncludesInferiors() ? GetResourceAs<WindowNode>(drawable) : nullptr;
    if (window && NativeScreen::HasMappedChildren(*window)) {
        if (screen.DrawThroughChildren(*window, visible, [&](NativeDrawable& target, const Rect&,
                const std::vector<Rect>& parts, s32 x, s32 y) {
            screen.MutateDrawable(&target, [&] { draw(target, parts, x, y); });
        })) return; // A child covers it all: the parent is not visible there.
        screen.PrepareCoreWrite(*window);
    }
    screen.MutateDrawable(&image, [&] { draw(image, visible, 0, 0); });
}

} // namespace ludashi::x11
