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
- "Full screen" here is a borderless window (DXVK: `Windowed: true`). Mechanism seen in `+msg,+win,+d3d9` traces: the
  first frame is presented; during loading the window gets an update region (two strips, `(1277,0)-(1280,691)` and
  `(0,691)-(1280,720)`); the game's `WM_PAINT` handler returns without validating and calls nothing; its loop renders only
  when the queue is empty, so `WM_PAINT` repeats for ever (about 1.2 million messages in 60 s, no `Present`).
- The strips look like a late X `Expose` for the grown window [guess]. A small program doing resize, validate, sleep,
  loop did **not** reproduce it, so the exact trigger is not proven. What Windows does was not checked.
- No fix: the likely places (`winex11.so`, `win32u.so`) cannot be rebuilt, and dropping `Expose` in X++ is too risky for one
  game. Workaround: keep the game windowed, or delete `Documents/My Games/『MUSICA!』体験α版/savedata/system.sav`.

## Looked for and not run

- Steam Prison trial (Hunex): the engine inside is BGI, already covered. Deleted without running.
- Negaeba Kitto (freem 895): turned out to be NScripter, already covered. Deleted without running.
- Flowers (Innocent Grey) trial: the mirrors linked from the maker's page are dead.
- TRUE REMEMBRANCE (Comic Maker): download is on Vector behind a browser check. Sukimazakura trial (Stuff Script
  Engine): only third-party mirrors over plain HTTP, and the brand is mostly adult. Both left alone.

Not covered in this round: installers, patchers, .NET/WPF/HTA launchers, movies, and no new title with Media
Foundation, Direct2D/DirectWrite or Direct3D 11 video.
