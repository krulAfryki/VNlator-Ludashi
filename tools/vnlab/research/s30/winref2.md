# winref2: probes compared with real Windows (2026-12-30)

The 37 `w2-*` probes ran on windows-2022 and windows-2025 (the two agree on every probe that matters) and again in the lab
with our patches (branch s30/batch merged). The six `w3-*` probes ran there too (run 7). Seven `w4-*` probes wait for a run.

## Runner artefacts (not differences)

- The runner is an English system. The probes' manifest asks for code page 932, but `user32`/`shlwapi` A calls there
  still behave as code page 1252 (`PathFindFileName` splits at a 0x5C trail byte, window titles become `?`). So the
  Japanese results of `paths`, `menu`, `controls`, `cp932`, `process` say nothing about a Japanese Windows.
- Theme and font metrics (`metrics`, window sizes in every message log), `.NET`/WMP/file type registry keys, server
  product type, no 8.3 names on the runner's drive, lab-only things (only Xvfb's modes, root may write read-only files).

## Fixed

| Patch | Probe | Before → now (= Windows) |
|---|---|---|
| `user32/0008` | msgbox-loop, w3-cbthook | OK box: Esc/close 2 → IDOK. Yes/No, Abort/Retry/Ignore: closed with IDCANCEL → ignored, close button grey. OK button keeps id 1 for a CBT hook (translation patches relabel it there), 2 afterwards. Failed box returns 0, not -1 |
| `winmm/0006` | timers | `timeSetEvent` with a null callback: crash → nothing |
| `comdlg32/0001` | w2-comdlg | Open dialog with "file must exist": typed `data01` for `data01.sav` said "does not exist" → opens it |

Run 7 confirms `user32/0008`. The first version in s30/batch changed the button id too early; take the later commit.
**`comdlg32` is new in the patch set** (`MODULES`): the arm64ec reference must be updated once.
Wine tests before → after: user32 `dialog` 0 failures → 0 (one todo now passes, marked as such in the patch), `msg` 1 → 1;
winmm `timer`, `mmio` 0; comdlg32 `filedlg`, `itemdlg` 0 → 0.

Run 7, other `w3-*`: `instance`, `display` equal but for trivia; `mci` differs only where the runner has no sound card (an
unknown alias: 263 on Windows, 281 here); `propsheet` did not build there (fixed). Yes/No boxes report default id 1
(Windows 6): tried, `DM_SETDEFID` had no effect, cosmetic.

## Real differences left, by how likely a VN or installer meets them

1. Z-order: `SetForegroundWindow`/`HWND_TOP` on a window can leave its owned popup behind it (`setwindowpos`; Windows keeps
   owned windows on top). `BringWindowToTop` repairs it. A message or settings window could hide. win32u (unix side).
2. Minimising the only window does not deactivate it: no `WM_ACTIVATEAPP(0)`, a full screen DirectDraw/D3D game does not
   lose its device (`msg-showstate`, `ddraw-fullscreen`, `dinput`). win32u (unix side).
3. ANSI multiline edit: offsets count characters, a lone `\n` breaks the line (`controls`, `w4-edit`). **Not changed**: the
   runner is code page 1252, where bytes and characters are the same, so there is no evidence for Japanese Windows. The only
   backed difference is the lone `\n`, and copying it would make LF-only licence and readme boxes worse.
4. Key names are X11 names ("Return", "Control"); numpad 5 has no scan code (`keyboard`). winex11.
5. shell32: an unknown verb starts the program (Windows: error 1155) (`shellexec`); a saved shortcut forgets "maximised"
   (`w3-shellfile`, `shelllink.c` never restores `iShowCmd`); `ShellExecuteEx` of a `.lnk` gives no process handle
   (`w4-launch`, Windows not measured yet). Not patched: shell32 is not in the set. It **can be overlaid safely** (the
   runtime's own build has no changes there, `research/night/unix.md`), worth it if the handle is confirmed.
6. `SHGetPathFromIDList(Documents)` ends with a backslash (`shfolder`). shell32; harmless in path building.
7. Small: `ScrollDC` reports no update rectangle (unix side); DirectDraw blits while a DC is held instead of
   `DDERR_SURFACEBUSY`; `GetDlgItemInt` accepts trailing text; `GetPrivateProfileString` leaves error 0 where Windows
   sets 2/234; ja-JP short date is `yyyy/M/d` (Windows `yyyy/MM/dd`, locale.nls).

No change needed: message order at window creation, CreateFile/FindFirstFile errors that differ only in the code.

## Third batch (`w4-*`): lab output stable over two runs, no Windows results yet

Sound on a server without a card is not possible (MCI `waveaudio` does not open on the runner), so: `launch`
(ShellExecute(Ex) with Japanese paths, working folder, handles), `edit`, `gdifont` (Japanese faces at odd sizes, dx,
rotated, `@` vertical, glyph outlines), `dib` (all depths, partial scans, regions, palettes), `crt` (printf, strtod,
scanf), `runtime` (exception in a window procedure, TLS, critical sections, DLL search, version info), `ofnhook` (file
dialog hooks, old and Explorer style: both work in the lab; templates not tried).

Lab only, not bugs: the lab's keyboard layout is 0409 (a posted Shift-JIS byte pair turns into cp1252 letters), and Wine has
no `.txt` association of its own (the app registers its viewer).
