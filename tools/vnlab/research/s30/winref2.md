# winref2: probes compared with real Windows (2026-12-30)

The 37 `w2-*` probes ran on windows-2022 and windows-2025 (the two agree on every probe that matters) and again in the lab
with our patches (branch s30/batch merged). 6 more probes (`w3-*`) wait for a Windows run.

## Runner artefacts (not differences)

- The runner is an English system. The probes' manifest asks for code page 932, but `user32`/`shlwapi` A calls there
  still behave as code page 1252 (`PathFindFileName` splits at a 0x5C trail byte, window titles become `?`). So the
  Japanese results of `paths`, `menu`, `controls`, `cp932`, `process` say nothing about a Japanese Windows.
- Theme and font metrics (`metrics`, window sizes in every message log), `.NET`/WMP/file type registry keys, server
  product type, no 8.3 names on the runner's drive, lab-only things (only Xvfb's modes, root may write read-only files).

## Fixed

| Patch | Probe | Before → now (= Windows) |
|---|---|---|
| `user32/0008` | msgbox-loop, w3-cbthook | Esc/close on an OK box: 2 → IDOK. On Yes/No, Abort/Retry/Ignore: closed with IDCANCEL → ignored, close button grey. OK button id 1 → 2 |
| `winmm/0006` | timers | `timeSetEvent` with a null callback: crash after the delay → nothing |

The first Windows run of `msgbox-loop` only shows that the OK button has id 2 and ignores a posted IDOK (the probe looped;
fixed now). The return values on Windows come from Microsoft's `MessageBox` documentation: run it once more.
Wine tests before and after: user32 `dialog` 0 failures, `msg` 1 (same todo success); winmm `timer`, `mmio` 0.

## Real differences left, by how likely a VN or installer meets them

1. Z-order: `SetForegroundWindow`/`HWND_TOP` on a window can leave its owned popup behind it (`setwindowpos`; Windows keeps
   owned windows on top). `BringWindowToTop` repairs it. A message or settings window could hide. win32u (unix side).
2. Minimising the only window does not deactivate it: no `WM_ACTIVATEAPP(0)`, a full screen DirectDraw/D3D game does not
   lose its device (`msg-showstate`, `ddraw-fullscreen`, `dinput`). win32u (unix side).
3. ANSI multiline edit: offsets count characters, not bytes; a lone `\n` breaks the line (`controls`). user32, a bigger change.
4. Key names are X11 names ("Return", "Control"); numpad 5 has no scan code (`keyboard`). winex11.
5. `ShellExecute` with an unknown verb starts the program (Windows: error 1155) (`shellexec`). shell32, not in the set.
6. `SHGetPathFromIDList(Documents)` ends with a backslash (`shfolder`). shell32; harmless in path building.
7. Small: `ScrollDC` reports no update rectangle (unix side); DirectDraw blits while a DC is held instead of
   `DDERR_SURFACEBUSY`; `GetDlgItemInt` accepts trailing text; `GetPrivateProfileString` leaves error 0 where Windows
   sets 2/234; ja-JP short date is `yyyy/M/d` (Windows `yyyy/MM/dd`, locale.nls).

No change needed: message order at window creation, CreateFile/FindFirstFile errors that differ only in the code.

## Next probes (`w3-*`, run in the lab, no Windows results yet)

`cbthook` (relabelled message boxes), `instance` (mutex, child process, exit codes), `shellfile` (IShellLink,
SHFileOperation), `propsheet` (page notifications), `mci` (error numbers, states), `display` (ChangeDisplaySettings).
Nothing obviously wrong in the lab output.
