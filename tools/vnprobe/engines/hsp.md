# HSP3 (Hot Soup Processor)

Very common for doujin/freeware VNs. Movie and BGM playback is `mmload`/`mmplay`, implemented in
`src/hsp3/win32gui/mmman.cpp` of OpenHSP
(https://github.com/onitama/OpenHSP/blob/master/src/hsp3/win32gui/mmman.cpp, read 2026-12-14). Verified sequence:

```
GetShortPathName(file)
open <short path> alias myid                 (.avi/.wmv/.mid: no type; .mpg: "type MPEGVIDEO")
where myid source                            -> "0 0 w h", HSP keeps "w h"
window myid handle <hwnd>
put myid destination at <x> <y> <w> <h>       (x/y from the `pos`-style setting, w/h from `where`)
play myid from 0  [notify | wait]            (mmplay opt 1 = loop: notify; opt 2 = wait)
setaudio myid volume to <0..1000>            (mmvol)
```
Loop mode: on MM_MCINOTIFY the window procedure calls `stop myid`, `close myid` and plays again
(re-open). The callback window is the `hwndCallback` argument of every `mciSendString`.
`.wav` < 2 MB plays through `sndPlaySound(SND_MEMORY)`; CD audio through `cdaudio`.

Wine paths: `.mpg`/`.wmv` → winmm → `mciqtz32` (DirectShow `RenderFile`); `.avi` → `mciavi32`.

Findings (Wine 11.9 + our patches, Linux lab):
- `play myid from 0 wait` on mpegvideo returned after 0.00 s (`mciqtz32` ignored MCI_WAIT;
  `dlls/mciqtz32/mciqtz.c` `MCIQTZ_mciPlay`): the script continues and closes the movie at once.
  Fixed by `wine-patches/mciqtz32/0001`. mciavi32 (`.avi`) already waited correctly.
- `put destination`: mciqtz32 computes width as `rc.right - rc.left` (`MCIQTZ_mciPut`), while
  mciavi32 treats MCI rects as x, y, width, height (`dlls/mciavi32/wnd.c:175`, comment "In MCI, RECT
  structure is used differently"), as does `MCI_DGV_WHERE_WINDOW` in mciqtz32 itself. HSP passes
  "x y w h", so a movie at a non-zero offset was shrunk by the offset. Fixed by
  `wine-patches/mciqtz32/0002` (x, y, width, height). YU-RIS puts at 0,0 with right/bottom = size,
  which is the same under both conventions. Native mciqtz32 behaviour not checked on Windows; the
  MCI string docs describe `at X1 Y1 X2 Y2` with X2 Y2 as width and height.

- Movie window invisible with our patch set (regression, lab 2026-12-15): `quartz/0002` makes
  cross-thread `put_Visible` a `ShowWindowAsync`; mciqtz32 calls `put_Visible` (open) and then
  `put_Owner` (`window myid handle`), whose style read-modify-write cleared WS_VISIBLE again. Stock
  quartz showed the window. Fixed by `wine-patches/quartz/0009`.

Tests: `engine.hsp.mmplay_wait.*`, `engine.hsp.mmplay_loop.*`, `engine.hsp.put_destination.*`.
