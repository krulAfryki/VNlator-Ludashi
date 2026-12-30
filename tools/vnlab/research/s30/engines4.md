# engines4: more real VNs in the lab (2026-12-30)

Lab: Wine 11.9 wow64 with this branch's i386 patches (all `MODULES`), Xvfb, llvmpipe, wined3d, null PulseAudio.
Nothing here says anything about Box64/FEX, DXVK on the phone, X++ or speed.

| Title | Engine | Source | Reached | Result |
|---|---|---|---|---|
| MUSICA! trial alpha (all-ages per VNDB, minage 0) | Yox ADV+++ (32-bit, D3D9) | musica.over-drive.jp (maker) | title, new game, 20+ advances, hide text, config, Alt+Enter to full screen | works windowed; **black on a second start with full screen saved** (below) |
| Hirahira Hihiru trial (all-ages) | Unity IL2CPP, 64-bit, D3D11 | trial.dlsite.com VJ01000628 (maker's DLsite trial) | with DXVK 2.3.1: language choice, title, new game, Japanese text with ruby, advances, exit dialog, clean exit (code 0), second start, autosave in the load screen | pass. 64-bit DLLs of the lab are stock Wine. No movie seen |
| 手紙 (Tegami) 2005, freeware (VNDB minage 0) | Yuuki! Novel 0.52, 32-bit, Delphi | freem.ne.jp/win/game/834 (maker's distribution) | title, new game, 15 text advances, right-click menu, bookmark-save dialog | pass with our patches. Buttons need a press of about 1 s (the game polls). Full screen, loading and music not checked. A box "無効なデバイスIDです" at start: the lab has no MIDI device. Alt+F4 with a menu open gives the game's own `EAssertionFailed` (NkDIB.pas), same on stock Wine |

## Black screen: MUSICA! started with full screen saved [tested]

- With `savedata/system.sav` saying full screen the picture stays black (watched up to 130 s). Windowed start is fine.
- Seen with our patches on wined3d, and the same with stock DLLs (`apply-patches.sh --restore`), so not our patches.
  Also on the app's X server (`xpp.sh`) and with DXVK 2.3.1 (`dxvk.sh`); those two runs and the traces below used the
  stock i386 DLLs. So it is likely to happen on the phone too [guess, not run there].
- "Full screen" here is a borderless window (DXVK: `Windowed: true`). The game's `WM_PAINT` handler returns without
  validating once its main loop runs, and it renders only when the queue is empty: one late `WM_PAINT` and it
  repeats for ever (about 1.2 million messages in 60 s, no `Present`).
- Workaround: keep the game windowed, or delete `Documents/My Games/『MUSICA!』体験α版/savedata/system.sav`.

### Which event invalidates the window [tested]

`+event,+win,+x11drv,+msg` trace on Xvfb. The last `BeginPaint` covers the whole window, then:

```
0024:trace:event:X11DRV_Expose win 0x1005c (800061) 1277,0 3x691
0024:trace:win:NtUserRedrawWindow 0x1005c rect (1277,0)-(1280,691) flags: RDW_INVALIDATE RDW_ALLCHILDREN RDW_FRAME
0024:trace:event:X11DRV_Expose win 0x1005c (800061) 0,691 1280x29
```

`800061` is not the game window but winex11's **client window** (the child X window Direct3D presents to; winex11
selects only `ExposureMask` on it, `window.c` `client_window_events_enable`). winex11 first shrinks the parent from
1286x732 to 1280x720, which clips the child at (3,29) to 1277x691, then moves it to (0,0) and grows it to 1280x720:
the two strips are exactly the new area (1280-1277 = 3, 720-691 = 29), so the X server is right to send them.
They arrive after the game has painted. Causal test: a preload that drops these two events (`XFilterEvent`) makes the
game show its title screen on a saved full screen start.

### Probe: `tools/winref/probes/w2-paint-d3d9.c` [tested in the lab, not yet on Windows]

The engine's window calls, four scenarios, each with a handler that validates and one that does not in the main
loop. In the lab (Xvfb and X++ alike) "does not validate" hangs (`late` 150,000-270,000, `idle=0`) for both
borderless scenarios with a device; exclusive full screen and borderless without a device do not get a late
`WM_PAINT`. Needs `w2.h` of the winref probes; add `w2-paint-d3d9|90|probes\w2-paint-d3d9.exe` to `tests.list`.

### Fix (in X++) [tested]

Windows run 10 (2022 and 2025) gave `late=0` in all 8 probe cases, so this was a real gap. Two parts, both needed:

1. **Resize follows bit gravity** (`window_geometry.cpp`, `WindowNode::Resize`). A resized window keeps the pixels its
   gravity keeps and gets `Expose` only for the rest (`ForgetGravity`, now the default as in X: whole window). Nothing
   is copied when the size does not change.
2. **No resize `Expose` for Wine's client window**. Rule: the only event selected on the window is `ExposureMask`, and
   not by the client that created it. Wine 11.9 creates that window on one connection without events and selects
   `ExposureMask`, alone, on another; its other `XCreateWindow` calls select more events, other events or none, and
   GDI child windows have no X window at all. The first `Expose` (on map) is still sent. A foreign program doing the
   same on somebody else's window would lose resize `Expose` only.

Proof: MUSICA! saved full-screen start is black before (3 of 3 shots) and shows the title after (3 of 3). Probe
`late=0` in 8 of 8 on X++. New tests fail on the old binary and pass now: `test_xvfb_events.py` (resize group, events
and every pixel against Xvfb, seeds 1-3) and `test_window_lifecycle.py` (client window rule). All 67 host tests pass
after merging `s30/batch`, also with ASan+UBSan; `test_vulkan_renderer.py` skips here. Screenshots after 7 moves and
resizes of a `WM_PAINT`-only window with a menu, a message box, Notepad, winecfg and regedit: old and new X++ differ
from Xvfb in the same places (cursor, caret, menu; a leftover window copy that Xvfb shows after one move; regedit's
first size before any resize).

Not checked: the phone, the Java X server, DXVK on a device, a commercial GDI game. A window that relied on the
repeated whole-window `Expose` after shrinking now keeps its old pixels, as on a real X server.

## Looked for and not run

- Steam Prison trial (Hunex): the engine inside is BGI, already covered. Deleted without running.
- Negaeba Kitto (freem 895): turned out to be NScripter, already covered. Deleted without running.
- Flowers (Innocent Grey) trial: the mirrors linked from the maker's page are dead.
- TRUE REMEMBRANCE (Comic Maker): download is on Vector behind a browser check. Sukimazakura trial (Stuff Script
  Engine): only third-party mirrors over plain HTTP, and the brand is mostly adult. Both left alone.

Not covered in this round: installers, patchers, .NET/WPF/HTA launchers, movies, and no new title with Media
Foundation, Direct2D/DirectWrite or Direct3D 11 video.
