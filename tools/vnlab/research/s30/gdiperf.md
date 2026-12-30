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
