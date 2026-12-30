# Speed of 2D/image paths in Wine's PE DLLs (agent gdiperf, 2026-12-30)

Lab: x86, Wine 11.9 with the i386 unix side (`WINEARCH=win32`), so callgrind can count the i386 code of the DLL.
Instruction counts and x86 wall time are not phone times. Nothing was run on a phone or under FEX/Box64.

## Fixed: `gdiplus/0004` (same pixels, faster)

Who: GDI+ is used by KiriKiri's layerExDraw plugin and by tools/launchers (.NET included). Most VN engines do not
draw with it. A container with the native `gdiplus` component is not affected.

Causes: (1) drawing into a `Bitmap` went through `GdipBitmapGetPixel`/`SetPixel` per pixel; (2) `ColorMatrix` fades
multiplied 20 terms per pixel; (3) blending divided by a variable even for opaque pixels; (4) bilinear scaling ran 26
`fldcw` per pixel (x87 `floor`/`ceil`/casts). Fix 4: SSE3 `fisttp` for `graphics.c` only (`#pragma GCC target`, maths
stays x87) and two small floor/ceil helpers.

Instructions, new / before (320x240 sources; counts include the unix side, so the DLL's own gain is larger):

| scenario | ratio | scenario | ratio |
|---|---|---|---|
| sprite onto Bitmap | 0.39 | fade onto Bitmap (alpha matrix) | 0.23 |
| opaque image onto Bitmap | 0.27 | full colour matrix onto Bitmap | 0.43 |
| fade onto window DC | 0.34 | alpha fill / ellipse on Bitmap | 0.48 / 0.49 |
| scaled onto Bitmap / DC | 0.64 / 0.69-0.73 | rotate | 0.65 |
| alpha fill on DC | 1.04 (a little worse) | 24bpp clone, DrawString | 0.96-1.00 |

x86 wall time, 20 repeats, best of 3 on a loaded machine (before -> after): scaled alpha onto DC 1187 -> 292 ms,
scaled opaque 1247 -> 209, rotate 281 -> 131, matrix 72 -> 32. The x87 switches are expensive even natively.

Proof of identical output: 24 bench hashes equal; `gdiperf-fuzz.cpp`, 20000 random draws (formats, wrap, clip,
matrices, gradients, DC and Bitmap), equal; Wine gdiplus tests 22897 checks, 379 todo, 0 failures before and after.
Size: gdiplus.dll 569 KB -> 578 KB (+8 KB). The patch also builds into the arm64ec DLL (pragma is i386 only; that
build was not run here).

## Compiler flags for gdiplus alone: not worth it

`-msse2 -mfpmath=sse`: only colour matrices gain (0.74-0.78), scaling gets 2 % more instructions, and gradient and
rotate pictures CHANGE. `-O3`: at best 0.65 on matrices. Do not add gdiplus to `SSE_MODULES`.

## windowscodecs (WIC, also GDI+ image loading): no change

PNG/JPEG decode and conversion to PBGRA, 640x360, static libpng/jpeg/zlib rebuilt `-O3 -msse2` against `-O2`:
0.88-1.03. Not worth a new 1.5 MB DLL. Wine's libpng has no SSE filter sources.

## Seen, not changed

- **msvcrt `_ftol`** (`dlls/msvcrt/math.c`) does `fnstcw`/`fldcw`/`fistp`/`fldcw`. Old VC programs using
  `msvcrt.dll` call it for every float to int cast. `fisttpll` gives the same result with no control word switch.
  Not done: `msvcrt` is not in `MODULES`, and the runtime's copy has not been compared with vanilla
  (`msvcrt/0001` waits for the same). Effect not measured.
- `msvcrt` memmove is already SSE2 assembly.
- d3dx9/d3dcompiler are Microsoft's by default on the phone (research/night/d3d.md): not looked at.
- Not measured: wined3d CPU blits for DirectDraw system-memory surfaces (plain integer loops by reading), dwrite,
  usp10, gdi32 text, oleaut32 `OleLoadPicture` (goes through WIC).

## Owner: check on the phone

A KiriKiri game with flow charts or other layerExDraw drawing, or a GDI+ tool: pictures as before, fades smoother.

# Round 2: DirectDraw (old 2D games, wined3d on OpenGL)

Settings: with the default DXVK wrapper the app sets no `WINE_D3D_CONFIG` (`XServerDisplayActivity`, only for the
WineD3D wrapper), so DirectDraw runs on wined3d's defaults (CS thread on, GL renderer). Nothing found that another
value would avoid.

## What wined3d does per frame (GL traces, `gdiperf-ddraw.c`, 18 patterns)

- Windowed and full screen, system or video memory, Blt/BltFast/Lock/Flip/GetDC: 16-18 GL calls, 1 texture upload,
  1 framebuffer blit, 1 fence. **No read-backs** in any pattern. 8 bit: 41 calls, 2 uploads, 1 draw (palette shader).
- Blt from system memory uploads only the changed rect. After a partial Lock of the primary or back buffer the
  whole 640x480 surface is uploaded again (a native copy inside Mesa of 0.6-1.2 MB; not worth changing the
  location tracking for).
- Surfaces that have a system memory copy are composed **on the CPU** (emulated code), also "video memory" ones.
  That is upstream's choice and it avoids read-backs. Not changed.
- `ddraw/0001`/`0003` copy the whole primary and present once per Blt/Unlock on the primary. A game drawing many
  small pieces straight to the primary presents once per piece. Seen in the code, not measured; a lead for later.

## Fixed: `wined3d/0002` colour keyed blits on the CPU

Sprites with a source colour key ran a generic loop (fixed-point stepping, destination key test per pixel). The plain
case (same size, one key value, no destination key, no mirroring, other surface) is now an SSE2 loop.

One 640x480 keyed blit, i386 instructions (the two loops copied into a small program, callgrind), and 1000 blits
end to end on x86 (median of 3):

| depth | instructions old -> new | ms old -> new |
|---|---|---|
| 8 bpp | 4.41 M -> 0.26 M (17x) | 1399 -> 96 |
| 16 bpp | 4.17 M -> 0.51 M (8x) | 1906 -> 130 |
| 32 bpp | 4.14 M -> 1.01 M (4x) | 1781 -> 257 |

Same pixels: `gdiperf-ckey.c` (4500 random blits) equal; a deliberately wrong comparison changes all three hashes.
Wine ddraw tests (d3d ddraw1/2/4/7 ddrawmodes dsurface refcount visual): 111590 checks, 644 todo, 169 failures on
both builds, same failure lines (the failures are the lab's missing display modes). `ddraw1` sometimes exits with
code 5 before its first check, seen on the old build (2 of 4 runs), not on the new one (0 of 4).

Who gains: only DirectDraw games that draw keyed sprites with Blt/BltFast. Games that compose frames themselves
(most VN engines) see no change. Not run on a phone or under FEX/Box64; the arm64ec build was not compiled with
llvm-mingw.

# Round 3

## 64-bit colour key check

`gdiperf-ckey` built as a 64-bit program (mirror cases now with equal sizes) against 64-bit `wined3d.dll`: hashes
equal without and with `wined3d/0002`; with `dst_pitch` made unsigned again it crashes (page fault). 1000 keyed
blits: 872/968/984 ms -> 49/32/112 ms (8/16/32 bit).

## Joining presents of small primary updates: built, measured, **left out**

As bad as it reads (`gdiperf-ddraw.c`, x86 llvmpipe; 640x480 windowed, one present per piece), and joining presents
(at once after 16 ms of silence, else by the next update or a timer) fixes it:

| pieces per frame | presents per frame | wall ms | CPU ms |
|---|---|---|---|
| 20 glyphs, 30 frames | 20 -> 0.6 | 2419 -> 75 | 2650 -> 60 |
| 200 glyphs, 10 frames | 200 -> 2.4 | 6228 -> 197 | 8800 -> 220 |
| 60 strips 800x600, 10 frames | 60 -> 1.7 | 6804 -> 50 | 5330 -> 80 |

The screen equalled the primary after every pause (`gdiperf-join.c`, 8/16/32 bit). But GDI drawing on the window
after a burst is painted over by the late present. Kept, of 20, unpatched -> patched, GDI drawn 5 ms after a burst:
32 bit windowed 7 -> 0, 16 bit windowed 4 -> 0, full screen 32/16/8 bit 11/14/9 -> 1/1/0 (100 ms after: 20 both).
ddraw cannot see the game's GDI calls, so a delayed present cannot be ordered against them. Text drawn with GDI over
a DirectDraw picture is common in old games: not worth it. The patch is in `gdiperf-ddraw-join.patch.txt` (not built;
Lock-held, palette fade and focus cases were not worked on). ddraw tests were the same with it (111590 checks).

## Found on the way: GDI text right after a Blt is already lost today

With the current patches (`ddraw/0001`), GDI drawn on the window **immediately** after a Blt to the primary survives
0-8 of 20 times; with `WINE_D3D_CONFIG=csmt=0` 100 of 100. The present is executed later by wined3d's command
thread and paints over the text. Lead: make `ddraw_surface_present_primary` wait until the present is done (costs
the game that wait per Blt), and check vanilla Wine and X++ first (not done; Xvfb only).

## Partial Lock uploads the whole surface: not changed

wined3d tracks validity per whole surface; uploading a rect needs a new "valid except this box" state that every
writer of the surface must clear (core code, stale textures if one is missed). The gain is one native copy of
0.6-1.2 MB inside Mesa per presented frame. Not worth that risk.

## Round 4: GDI text after a DirectDraw update, fixed (`ddraw/0004`)

Windows keeps the text (probe `tools/winref/probes/w7-ddgdi.c`, run 12: 20/20; 16/32 bit full screen had no data).
Lab before (Blt, BltFast, Unlock, Flip; window and desktop DC): our set 0-11 of 20, vanilla 11.9 0-17, X++ 0-14.
The present is now waited for (`wined3d_swapchain_set_palette` with the palette already set = command thread sync).
After: 20/20 in all 56 cases on Xvfb and on X++; with 200 trials 53 of 53 cases 200/200 (run stopped there).
ddraw tests equal (111590 checks, 169 failures, same lines); `eccheck.sh ddraw` EC-OK;
`gdiperf-presentwait.c` (other thread presents while the window thread moves, sleeps, draws): 24 runs, no hang.

Cost, ms per 100 frames, min of 7, today -> fix (csmt=0): one Blt per frame 307 -> 343 (372); the same with 4 ms
of game work 502 -> 789 (755), full screen 424 -> 630 (628): the present no longer overlaps the game's work, about
+2-3 ms per update here. Bursts, per run: 100x1 289 -> 225, 20x20 797 -> 902, 3x200 1673 -> 1352 (noisy, no cost seen).
Flip without game work 218 -> 208; with a real vsync Flip now waits for the swap (not measurable on Xvfb).
Not done: waiting only once the game has taken a window/desktop DC (user32 hook) to spare pure DirectDraw games.

**Decision: not shipped.** The patch is in `tools/vnlab/trial/` (copy it to `wine-patches/ddraw/0004-...` to build it). It makes the game's thread wait for every
present. If a present is held back on the phone (frame limiter, vsync), a game that updates the primary in many small pieces would stall once per piece; nobody has
measured that on a phone, and no game with lost text has been reported. Measure first (Ever17, Majikoi, a game that draws text letter by letter), then ship.

## Round 5: the wait only for games which draw with GDI (`ddraw/0004` + `user32/0010`)

Trigger: `user32` counts DCs from `GetDC`, `GetDCEx`, `GetWindowDC`, `BeginPaint` called by anything but Wine's own
DLLs (MFC and gdiplus count; a `CS_OWNDC`/`CS_CLASSDC` DC stays counted after `ReleaseDC`). While one is held, ddraw
waits right after presenting. Otherwise it waits inside the next `GetDC` (same thread as the present), before the
game gets the DC, so also the first text is safe. A game which never takes a DC never waits.
`w7-ddgdi`: 56/56 cases 20/20 with a kept DC in the window; 42/42 without one (`w7-ddgdi 20 fresh|paint|screen`).
ddraw tests equal (111590 checks, 169 failures), user32 `dce`, `msg` equal; `eccheck.sh ddraw user32` EC-OK.
Pure DirectDraw, ms per 100 frames (min of 7), without -> with: 344 -> 340, with 4 ms game work 538 -> 525, full
screen 428 -> 430, 20 pieces per frame (20 frames) 1072 -> 1006.
Limits: games which keep a window DC, or leak one, pay the wait (+2-3 ms per update in the lab) as do all their
updates; `CreateDC("DISPLAY")` and a DC taken on another thread than the presenting one, after the present, are not
waited for. Xvfb only for this version (the unconditional wait was also right on X++); not run on a phone.

**Decision on round 5: not shipped, kept in `tools/vnlab/trial/` (two patches, used together; `check-arm64ec-dlls.py` then needs `__wine_app_dcs` in `NEW_EXPORTS`).**
To solve first: (1) `called_by_app` uses `RtlPcToFileHeader`/`GetModuleFileNameW`, which take the loader lock in every `GetDC`/`BeginPaint` of every program: a thread
inside `DllMain` which sends a message to a painting thread would hang. `VirtualQuery` and the PE's export name need no lock. (2) The hook takes the ddraw lock inside
`GetDC`: with a second thread in `SetCooperativeLevel`/`SetWindowPos` holding it and waiting for this thread's window, both wait. (3) In 64-bit programs the return address
is in a thunk of user32 itself, so the wait never happens there. Vanilla Wine loses the text as well and no game has been reported: do this when one is.
