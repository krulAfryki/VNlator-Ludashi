#!/usr/bin/env python3
"""Full-screen games in a mode smaller than the X screen are found, everything else is left alone."""
import pathlib
import subprocess
import tempfile

root = pathlib.Path(__file__).resolve().parents[1]
source = r'''
#include "fit_window.h"
#include <cassert>
#include <vector>
using namespace ludashi::x11;
static std::array<int32_t, 4> find(std::vector<FitLayer> l, int w = 1600, int h = 900) {
    return FindSmallFullscreen(l.size(), [&](size_t i) { return l[i]; }, w, h);
}
int main() {
    const std::array<int32_t, 4> none{}, vga{0, 0, 640, 480};
    const FitLayer desktop{0, 0, 1600, 900}, game{0, 0, 640, 480};
    assert(find({desktop, game}) == vga);
    // A movie window or a dialog inside the game's area stays inside the crop.
    assert(find({desktop, game, {100, 100, 300, 200}}) == vga);
    // Something reaching out of it would be cut off.
    assert(find({desktop, game, {500, 300, 400, 300}}) == none);
    assert(find({desktop, game, {0, 870, 1600, 30}}) == none);
    // Window on the desktop, odd size, a game that fills the screen, no game.
    assert(find({desktop, {40, 30, 640, 480}}) == none);
    assert(find({desktop, {0, 0, 646, 505}}) == none);
    assert(find({desktop, desktop}) == none);
    assert(find({desktop}) == none);
    // Same width, lower mode.
    assert((find({{0, 0, 1280, 960}, {0, 0, 1280, 720}}, 1280, 960) == std::array<int32_t, 4>{0, 0, 1280, 720}));
}
'''
with tempfile.TemporaryDirectory(prefix='ludashi-fit-') as folder:
    folder = pathlib.Path(folder)
    (folder / 'test.cpp').write_text(source)
    subprocess.run(['g++', '-std=c++20', '-Wall', '-Wextra', '-Werror', '-I' + str(root / 'include'),
                    str(folder / 'test.cpp'), '-o', str(folder / 'test')], check=True)
    subprocess.run([str(folder / 'test')], check=True)
print('PASS: small full-screen modes')
