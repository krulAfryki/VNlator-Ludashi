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
Not covered: the real Vulkan/EGL/DisplayX renderers and their threads (the host has a fake renderer), real AHardwareBuffers.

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

- **SHAPE extension still missing** (known since `xpp-lab.md`): `SetWindowRgn`, colour-key and per-pixel-alpha layered windows are
  drawn as full rectangles. Fixing it needs source rectangles or alpha blending in all three renderers, which cannot be tested
  without a device. This is the largest compatibility gap seen; it affects shaped launchers/splash screens [guess].
- **1024x768 in the mode list:** Wine drops modes larger than the desktop itself; the server only reports the screen. Nothing to add here.
- `_NET_WM_STATE` full screen/minimise: the app has no window manager, neither has the lab's Xvfb; the requests are ignored on both.

## Check on the phone

Nothing specific. After the next APK: a windowed game with child windows (CatSystem2 settings, KiriKiri menus), Alt+Enter and
back, app switch and back. VNprobe `gdi. display. window. layered. dialog.` on X++: 10 pass, 1 warn (`display.modes`), same as before.
