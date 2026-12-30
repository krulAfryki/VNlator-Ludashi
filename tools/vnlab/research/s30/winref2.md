# winref2: probes compared with real Windows (2026-12-30)

The 37 `w2-*` probes ran on windows-2022 and windows-2025 (the two agree on every probe that matters) and again in the lab
with our patches (branch s30/batch merged). The six `w3-*` probes ran there too (run 7). Seven `w4-*` probes wait for a run.

## Runner artefacts (not differences)

- The runner is an English system. The probes' manifest asks for `ja-JP`: Microsoft documents locale names for Windows 11 /
  Server 2025 only ([manifests](https://learn.microsoft.com/en-us/windows/win32/sbscs/application-manifests)), so
  **windows-2025 is already a code page 932 pass** (`GetACP` 932) and 2022 stays at 1252. It is only half Japanese: the
  system code page stays 1252. Seen on 2025: kernel32, list boxes, resources use 932; **ANSI edit boxes, window titles and
  `CharNextA` still use 1252** (Japanese text set with `SetWindowTextW` reads back as `?`). No documented way without a
  restart changes that, so there is no evidence for the Japanese edit box.
- Theme and font metrics (`metrics`, window sizes in message logs, `tmMaxCharWidth` of the real MS fonts),
  `.NET`/WMP/file type registry keys, server product type, no 8.3 names, only Xvfb's modes in the lab, lab runs as root.

## Fixed

| Patch | Probe | Before → now (= Windows) |
|---|---|---|
| `user32/0008` | msgbox-loop, w3-cbthook | OK box: Esc/close 2 → IDOK. Yes/No, Abort/Retry/Ignore: closed with IDCANCEL → ignored, close button grey. OK button keeps id 1 for a CBT hook (translation patches relabel it there), 2 afterwards. Failed box returns 0, not -1 |
| `winmm/0006` | timers | `timeSetEvent` with a null callback: crash → nothing |
| `comdlg32/0001` | w2-comdlg | Open dialog with "file must exist": typed `data01` for `data01.sav` said "does not exist" → opens it |
| `shell32/0001` (held back) | w4-launch | `ShellExecuteEx` of a `.lnk` gave no process handle, a launcher could not wait for the game → handle, exit code. A saved "maximised" shortcut opened normal → maximised |

Run 7 confirms `user32/0008`. The first version in s30/batch changed the button id too early; take the later commit.
**`comdlg32` is new in the patch set** (`MODULES`, with its arm64ec reference). `shell32` is held back (decided: about
9 MB for small effects), so `shell32/0001` is not on this branch (commit 0d623b4). The
pinned runtime's `shell32.dll` and `comdlg32.dll` were compared with 11.9 sources (`pe-dwarf-compare.py`): no own changes
(one hit is a macro's variable).
Wine tests before → after: user32 `dialog` 0 failures → 0 (one todo now passes, marked as such in the patch), `msg` 1 → 1;
winmm `timer`, `mmio` 0; comdlg32 `filedlg`, `itemdlg` 0 → 0; shell32 `shelllink` 1 → 0, `shlexec` 3 → 2 (the two left
fail without the patch too).

Run 7, other `w3-*`: `instance`, `display` equal but for trivia; `mci` differs only where the runner has no sound card (an
unknown alias: 263 on Windows, 281 here); `propsheet` did not build there (fixed). Yes/No boxes report default id 1
(Windows 6): tried, `DM_SETDEFID` had no effect, cosmetic.

## Real differences left, by how likely a VN or installer meets them

1. Z-order: `SetForegroundWindow`/`HWND_TOP` on a window can leave its owned popup behind it (`setwindowpos`; Windows keeps
   owned windows on top). `BringWindowToTop` repairs it. A message or settings window could hide. win32u (unix side).
2. Minimising the only window does not deactivate it: no `WM_ACTIVATEAPP(0)`, a full screen DirectDraw/D3D game does not
   lose its device (`msg-showstate`, `ddraw-fullscreen`, `dinput`). win32u (unix side).
3. ANSI multiline edit: Wine counts characters and breaks at a lone `\n` (`controls`, `w4-edit`). The runner's edit box
   works in 1252, where bytes and characters are the same: **no evidence for Japanese Windows, not changed.** Text limits
   already count bytes (`user32/0004`).
4. Key names are X11 names ("Return", "Control"); numpad 5 has no scan code (`keyboard`). winex11.
5. `ShellExecute` with an unknown verb on a program starts it (Windows: error 1155, run 8). Left: failing there could stop
   launchers that pass `runas` or another verb Wine does not know, and nothing gains by it.
6. `SHGetPathFromIDList(Documents)` ends with a backslash (`shfolder`). shell32; harmless in path building.
7. Small: `ScrollDC` reports no update rectangle (unix side); DirectDraw blits while a DC is held instead of
   `DDERR_SURFACEBUSY`; `GetDlgItemInt` accepts trailing text; `GetPrivateProfileString` leaves error 0 where Windows
   sets 2/234; ja-JP short date is `yyyy/M/d` (Windows `yyyy/MM/dd`, locale.nls).

No change needed: message order at window creation, CreateFile/FindFirstFile errors that differ only in the code.

## Third batch (`w4-*`, Windows run 8)

`crt`, `runtime` equal (one error code, 1813/1812). `dib`: all depths and partial scans equal; only ellipse and rounded
region outlines differ by a pixel, `AnimatePalette` on a plain entry returns 1 (Windows 0). `gdifont`: differences follow
from Ume instead of the MS fonts (1 px boxes). `ofnhook`: equal but one hidden control. `propsheet` (now built): Wine sends
no `PSN_QUERYINITIALFOCUS`, and only treats 1 and 2 as "apply failed" (the probe returned -99; Windows stopped). `launch`:
fixed above; Wine has no `.txt` association of its own (the app registers its viewer).

## Run 9 (`w5-*`)

No difference a game could notice. `w5-ofntmpl` matches; the moveable handle **fails on Windows too** (`ret=0`,
`CDERR_DIALOGFAILURE`), Wine hangs: not patched. `w5-ansi`: gdi32 `…A` text calls equal (Shift-JIS charset); the user32
part ran in 1252 and its save dialog timed out there.

## Run 11 (`w6-*`, windows-2025 compared)

Fixed: **`GetSystemMetrics(SM_IMMENABLED)` was 0** (Windows 1) → `user32/0009`, in user32 because win32u cannot be rebuilt.
The new line in Wine's `user32:sysparams` test fails 5 times without it, 0 with it; the 8 other failures are unchanged.

Not changed (all in win32u, winex11 or wineserver, or harmless):

- Mode switch: after 800x600 the work area stays 1024x768; switching back does not resize the full screen popup to the new
  mode (Windows does); minimising does not activate the other window (point 2 above).
- Pacing: Wine waits precisely (`Sleep(16)` 16 ms, 16 ms `WM_TIMER` 62 a second). The Windows runner: 20 ms and 25 ms,
  and a `GetTickCount` busy wait for 16 ms takes 25 ms (16 in Wine). A game paced that way can animate up to 1.5x
  faster than there. Server runner; not measured on a desktop Windows.
- Paint: `RedrawWindow(RDW_UPDATENOW)` without `RDW_ALLCHILDREN` posts the children's paint (Windows paints at once);
  sibling order differs in a few cases.
- Wheel goes to the focus window; Windows 10+ sends it to the window under the pointer (not outside: nothing).
- Folders: `users`/`windows` in lower case. INI: Wine reads a section behind a UTF-8 BOM (Windows does not): kept, it
  only helps. UTF-16 without BOM and trimmed leading spaces on write differ, no known use.
- IME with none open: the same calls give the same results; only default conversion/sentence flags differ (en-US runner).

**`w6-gdi` gave no data**: Windows refused the probe font (`AddFontMemResourceEx` 0 fonts). Its name table is complete
now (`w6-font.py`); it needs one more Windows run.

## Runs 13-15 (2026-12-30, evening)

- `w8-env` (dates, drives, memory, display, folders, rights, version): no difference that a launcher would notice.
- `w6-gdi` with the corrected test font (loaded on both): line heights, average widths, kana widths equal for `lfHeight < 0`. Differences: the advance of proportional glyphs is
  rounded up by Wine and to the nearest by Windows (600/1000 em at 8 px: 6 against 5), so proportional text is up to 6 % wider at small sizes; glyph outlines differ by one
  pixel at the edges (no gridfitting difference in metrics); `GetTextExtentExPoint` leaves `dx` behind the fitting characters 0 on Windows; one pixel less line height at
  `lfHeight` 8 and 40. All in `win32u.so` (unix side): not changed.
