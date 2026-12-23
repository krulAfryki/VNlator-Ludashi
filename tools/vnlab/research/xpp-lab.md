# X++ (the app's X server) in the Linux lab

2026-12-23. Claims: [tested], [source], [guess].

## Fixed in `app/src/main/cpp/ludashix11`

| Bug (both reach the phone) | Fix | Test (fails before, passes after) |
|---|---|---|
| "Type text into the game": Japanese characters dropped, doubled or swapped after a few dozen distinct ones. Each new character stayed bound to another spare keycode; Wine gives every bound keycode a virtual key from a small pool [source]. In Notepad: missing こ, 冬, 。, ト [tested] | at most 10 spare keycodes, reused in turn (`core/key_state.cpp`). About 90 kana/kanji then arrive exactly, load 9 [tested] | `tests/test_keysym_injection.py` |
| GC fill style ignored: tiled, stippled and opaque stippled fills drew solid foreground. Visible as a **black** desktop (blue on Xvfb); hatch and pattern brushes drawn by core requests too [tested] | `GCTile`/`GCStipple`/origin in `core/paint_state.cpp`; solid fills take the old path | `tests/test_gc_fill_style.py` |

The Java X server types through 15 spare keycodes (`XServer.injectKeysym`); not tested.

## Open: no SHAPE extension [tested]

Wine then prints `extension "SHAPE" missing` and these are not cut out: `SetWindowRgn` windows,
colour-key layered windows (magenta stays), per-pixel-alpha layered windows (black box).
The phone's `winex11.so` imports `XShapeCombineMask/Rectangles/OffsetShape` [tested with a local
copy], so the phone has the same [guess]. None of the 9 trials below needed it [tested].
Not done: the three renderers draw whole window quads, so it needs either a source rectangle per
scene entry (split a shaped window into rectangles) or alpha blending for shaped windows, plus
input shape in pointer hit testing. Advertising the extension without the drawing is useless.

## Trial games, same script on X++ and Xvfb [tested]

Japanese locale. Screenshots compared side by side and looked at.

| Engine / trial | Checked | Result |
|---|---|---|
| Artemis (Harmonica no Yoru) | title, start, text, Alt+Enter full screen | same |
| QLIE (Osanazuma, 1366x768) | message box, title, popup menu bar, exit dialog | same |
| Softpal (Chinkamo) | settings dialog, full screen and back | same |
| YU-RIS (Elf no Kuni) | title, exit dialog | same |
| minori BSF | title, right-click menu | same |
| AliceSoft System 4 | window with menu bar, error boxes (same on both) | same; game itself not reached |
| KiriKiri 2 (SDK, KAG3 template) | dialogs, Japanese text, menu bar and drop-down | same |
| Notepad | keysym text, Japanese | X++ right (Xvfb's `xdotool type` is its own path) |
| `repro/xpp-scenes.c` | GDI, regions, layered, menu, message box, 800x600, move/scroll | differences: SHAPE, desktop colour (fixed) |

VNprobe full run (ja): Xvfb 172 pass / 13 warn / 5 fail; X++ 172 / 11 / 7. The differences were
hangs under load; the MPEG loop tests pass alone on X++. One `engine.hsp.mmplay_wait.mpeg` run
on X++ ended "process died", 3 reruns passed: unexplained.
(This run was before the two fixes.)

Not reached: BGI, CatSystem2 (installer), LiveMaker, Majiro, NScripter, window dragging by the
title bar, movies, GL/Vulkan/DRI3 paths (no GPU).

## Setup

`tools/vnlab/xpp.sh` (see `../README.md`).

| Part | How |
|---|---|
| Server | `ludashix11_host`; `tools/vnlab/xpp/server.py` listens on `/tmp/.X11-unix/Xn` and passes each client socket on |
| Picture | the test renderer (`tests/host_backend.cpp`, `LUDASHI_HOST_SCREEN`, `LUDASHI_HOST_SIZE`) |
| Input | the server's own injection (the app's `nativeInput`) |
| Shared memory | `tools/vnlab/xpp/shm.c` (LD_PRELOAD) |
| As on the phone | GLX, `ClientSideWithRender=N`, XRandR/XComposite hidden |
