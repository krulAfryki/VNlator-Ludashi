# X++ (our X server): stress, events against Xvfb, speed (2026-12-30, agent xpp2)

All [tested] on the x86 host build (`ludashix11_host`) unless marked. Nothing was run on a phone.

## Fixed (found by the new differential event test against Xvfb)

| Bug | Now, as on X | Where |
|---|---|---|
| Resizing a parent sent GravityNotify to every child, even one that did not move | only for a child that moved | `core/window_state.cpp` |
| Destroying a window also sent UnmapNotify for all its inferiors | only for the destroyed window | `core/window_lifecycle.cpp` |
| Focus reverting to PointerRoot reset revert-to to None | revert-to is kept | `core/window_focus.cpp` |
| XWarpPointer could put the pointer off the screen | clamped to the screen (touch input may still overshoot) | `core/pointer_input.cpp` |

GravityNotify matters for Wine: winex11 has a handler that turns it into a window position update [source], so a spurious one is extra
work and a position report for a window that did not move. No game symptom is known to come from any of the four.

`tests/test_xvfb_events.py` (CI runs it like every `test_*.py`; skips without Xvfb): the same random window, focus, grab,
pointer and keyboard scenes on both servers. Scenes differing, seed 1, 100 per group: tree 20 -> 0, focus 20 -> 0, pointer 13 -> 0;
input (new: XTEST against our injection) 0..3 of 300 (only a FocusIn detail after a revert to the root window).
Not compared (listed in the file): CreateNotify (never sent), extra/missing Expose, MotionNotify after EnterNotify, grab-related
crossing events, events of the window being unmapped, confine windows, order of sibling DestroyNotify. winex11 ignores or does
not need these [source: its handler table and `X11DRV_EnterNotify`].

## Stress under sanitizers: no finding

`tests/test_stress_clients.py`: 5 parallel clients (windows, Wine-style hidden client windows, DRI3 and core pixmaps, Present,
CopyArea aliases, pixmap frames, MIT-SHM, fences, destroying each other's resources, dying mid-request) plus the input thread and
the calls the app's UI/HUD threads make (surface lost/regained, fit window, options, HUD snapshot, timeline; `app` command of the
host). About 0.13-0.2 million steps and 600-1000 connections per run: ASan+UBSan (8 runs, one with leak detection, one DisplayX),
TSan (4 runs, one DisplayX): 0 reports, server always stayed up. All other host tests pass under ASan and TSan too.
Not covered: the real Vulkan/EGL/DisplayX renderers and their threads under sanitizers (the stress host has a fake renderer), real AHardwareBuffers.

## Second round: SHAPE, the Vulkan renderer off device, requests per frame

### SHAPE (was the largest compatibility gap): added [tested on the host, not on a phone]
Before, on X++: a `SetWindowRgn` rounded window had white corners, a colour-key window showed its magenta box, a per-pixel-alpha
layered window (`UpdateLayeredWindow`) a black box, and clicks in a cut-off corner went to that window. After: the lab screenshot
equals Xvfb's except the cursor, and the click log is identical.
- Wine sends all of these as SHAPE masks; the server now keeps them per window (`core/region.h`, `core/shape.cpp`). Input follows
  bounding and input shape. Vulkan and EGL draw one scissored quad per rectangle; a window without a shape takes the old code path.
- A shape that cuts nothing off counts as no shape (fast paths, fit game window). Shapes of more than 1024 boxes are drawn a few
  pixels wider (boxes snapped to a 2/4/8… px grid), input stays exact. Box counts of 800x600 test shapes: rounded rectangle 29, ellipse
  401, character cut-out 968, lettering 1980, 1500 holes 13430, 1 px dither 40000 per 100 rows. Per box: one scissor and one draw;
  what that costs on an Adreno was not measured [guess: under 1 ms for 1024].
- Not done: DisplayX still draws such windows as full rectangles (input is right); the clip shape is stored but not applied to
  drawing; ShapeNotify/SelectInput are not implemented (Wine does not ask).
- `tests/test_shape.py`: pixels and hits, plus random SHAPE requests compared with Xvfb.

### The app's Vulkan renderer runs on the PC: two bugs found and fixed [tested on lavapipe]
`tests/test_vulkan_renderer.py` builds the real `VulkanRendererContext` + Filters + `native_renderer.cpp` (with the app CMakeLists'
edits) behind a small `libvulkan.so` shim (headless surface, presented image copied out) and compares its pictures with the host
composer: overlap, partial uploads, shapes, cursor, new surface, fit-window crop with scaling. Run by hand; skips without
glslangValidator and `VK_EXT_headless_surface`. It builds two servers on the first run (minutes): no short timeout around it,
or set `LUDASHI_VK_BUILD=<dir>`. 30 of 30 runs passed beside 4 busy loops (load 12-24, 18-78 s per run); the
earlier failures were the test comparing two equal but old pictures, and the earlier timeouts were its own build.
| Bug | Effect | Fix |
|---|---|---|
| The first `renderFrame` after a surface change only rebuilds the swapchain, and the frame was dropped | a still picture can stay black after switching back to the app, until something changes [guess for the phone: nothing in X++ retries] | `native_renderer.cpp` calls it again |
| Cursor position clamped at 0 (`VulkanRendererFilters.cpp`) | near the left/top edge the pointer is drawn away from where it clicks | no clamp (also the Java X server, same renderer) |
A phone with DisplayX does not have the first bug: the new surface gets new layers and the first `Draw` publishes them [source].
The two renderer fixes alone went into app build 127.
Not testable there: AHardwareBuffer frames (DRI3/Present, so no alias layers), Adreno driver behaviour, EGL and DisplayX.

### Requests per frame (VNprobe on X++, lab): nothing to remove
- GDI movie frames (`ds.play.default`, 640x360, 30 fps): exactly one full frame per frame as 4 `PutImage` strips, no round trip.
- VMR9, D3D9, GL (`ds.play.vmr9`, `timing.*`): per frame MIT-SHM PutImage, XSync, GetGeometry: that is the lab's Mesa software
  driver. The phone's Zink/Turnip path (DRI3) and DXVK cannot be reproduced here, so this says nothing about them.

## Third round: what winex11 really sends for GDI calls (stopped early, no code change)
[tested in the lab] A Win32 program (InvertRect, DrawFocusRect, PatBlt invert, BitBlt AND/OR/XOR, ScrollWindowEx, dashed and
R2_NOT/XOR pens, Rectangle/Ellipse, StretchBlt, clipped ExtTextOut and BitBlt) drawn on a plain window and on a parent's DC over a
D3D9 child (wined3d): X++ and Xvfb screenshots are equal except the cursor (fit window off). Wine sends for this only PutImage,
CopyArea, SetClipRectangles and two PolyFillRectangle per run: no line, arc or text requests (it draws into its own surface).
Not finished: drawing into the D3D child's own DC, a movie child, StretchBlt on a clipped DC, the hot-path timings.
The first entry of CLAUDE.md's key findings is out of date (those gaps were closed by 660e7f2, see below).

## Core drawing gaps from the earlier notes

Already closed on 2026-12-24 (660e7f2): PolyLine/PolySegment clip and raster function, PutImage raster function, CopyArea clip,
dashes, fills through children. Re-run with seeds 2-4, 300 scenes: exact for segments, rectangles, fills, polygons, points,
PutImage, bitmaps, CopyArea, CopyPlane. Left: thin dashed lines a few pixels, wide dashed lines and arcs approximate,
1 px in a closed two-point XOR line. Not worth code. With all groups in one process Xvfb itself once stopped answering (the
script then times out on the Xvfb side).

## Speed

| Measured | Result |
|---|---|
| Wake-ups with a still picture, 5 s | `ldx11-scene`, `-retire`, `-server`: 0 per second (before and after Presents) |
| 320 PutImage of 1280x45 (74 MB), callgrind | 35 M instructions, 89% memcpy/memset |
| 20000 x (CopyArea + ChangeGC + FillRectangle), 8x8 | 215 M instructions, half of them copy-on-write window copies; 3.7% was an atom name lookup per drawing request, removed |
| Input to MotionNotify while a client floods PutImage (x86, load 7, noisy) | median 0.2-1 ms, p95 2-7 ms, max 41 ms; idle 0.07 ms |

No server hot spot worth a change was found; pixel traffic is copying. Frame-level cost (requests per frame of real games, locks
held during present on the real renderers) was not measured here: that needs a phone perf log.

## Not done, and why

- **1024x768 in the mode list:** Wine drops modes larger than the desktop itself; the server only reports the screen. Nothing to add here.
- `_NET_WM_STATE` full screen/minimise: the app has no window manager, neither has the lab's Xvfb; the requests are ignored on both.

## Check on the phone

After the next APK: a launcher or splash screen with a non-rectangular shape; switch to another app and back on a still VN
screen; the mouse pointer in the top-left corner. Also a windowed game with child windows (CatSystem2 settings, KiriKiri menus), Alt+Enter and
back, app switch and back. VNprobe `gdi. display. window. layered. dialog.` on X++: 10 pass, 1 warn (`display.modes`), same as before.
