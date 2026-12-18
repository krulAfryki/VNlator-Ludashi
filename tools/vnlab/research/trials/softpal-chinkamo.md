# Softpal ADV System trial: Chinkamo Twins! (Milimili), lab run 2026-12-18

Engine: Softpal ADV System (`chinkamo_try.exe` + `dll/PAL.dll`, own .pac archives). Adult-rated publisher trial; only the engine behaviour is recorded here.

## Setup and commands

- Download: `curl -L -C - -o chinkamo_try.zip http://suezou.dyndns.org/dl2019/milimili/chinkamo/chinkamo_try.zip` (136 MB, into `/opt/vnlab/dl/softpal2/`). The zip was deleted after unpacking.
- Zip names are plain ASCII (checked with python zipfile, no cp932 fix needed). Shin-neko fallback not needed.
- Unpacked into `/opt/vnlab/var/prefixes/softpal2/drive_c/game/chinkamo_try/`. Game exe: `chinkamo_try/chinkamo_try.exe`.
- Prefix: `tools/vnlab/prefix.sh softpal2`.
- Run: `tools/vnlab/run.sh --prefix softpal2 --locale ja --timeout 90 --shot-every 5 --keys "..." <exe>`.
- Wine: /opt/vnlab/wine (11.9), patched i386 DLLs: ddraw evr gdi32 mciqtz32 mfreadwrite msrle32 msvfw32 qasf quartz winegstreamer winmm wmp.

## Results

| Step | Result | Evidence |
|---|---|---|
| Engine starts | yes | `results/softpal2-20261218-222112` (first run: window-mode dialog, Japanese) |
| First-run dialog (window mode, OK) | OK click at (643,408) closes it; it does not reappear | `results/softpal2-20261218-222257/shots/t0020*` |
| Title screen with readable Japanese UI (ja locale) | yes, drawn correctly | `results/softpal2-20261218-222257/shots/t0021.png`, `t0061.png` |
| Title screen (en_US locale) | yes, drawn correctly, hover highlights "New Game" | `results/softpal2-20261218-223203/shots/t0054-n3.png` |
| Advancing past the title (New Game) | **NO** in all variants tried | see below |
| Movie reached | not reached | - |
| Audio init | no error seen (winmm/dsound loaded) | DSOUND.dll loaded, no err: |
| Crash | no unhandled exception, no crash dialog; process stays alive | `wine.log` |

Input variants tried on the title (all failed to start New Game):
1. ja locale, click at 640,360 (artwork): nothing. (Also hit the window-mode checkbox label in the first-run dialog.)
2. ja locale, move + click on New Game (230,346), clicks on 640,600 every 4-5 s, up to 150 s (`222543`).
3. ja locale, hover + click + Return + space + click (`222829`).
4. ja locale, keyboard only: Down, Return, space, Escape (`222938`).
5. en_US locale, move + click + repeated click after 25 s wait (`223203`): New Game gets the hover highlight, click does nothing.
6. en_US locale, keyboard only: Return, space, Down+Return, click (`223314`): nothing.

Screencheck: the title frames are "content", static (changed 0%) after the title appears; no black or white frames.

## Wine trace findings

- `winedebug +message` (`results/softpal2-20261218-223101/wine.log`): WM_LBUTTONDOWN/UP at client (230,346) and WM_KEYDOWN/UP (Return) **are delivered** to the game window (0x2005c, ja title caption). They are passed to DefWindowProc, meaning the game's own window procedure does not act on them. The game does not appear to use DirectInput: `dinput` is not loaded and no `GetAsyncKeyState`/`GetKeyboardState` trace line shows up. Input is most likely polled by PAL.dll or handled in a message path that does not match the title's state.
- `+seh,+module,+loaddll,+d3d,+ddraw,+win,warn+all` (`results/softpal2-20261218-223038/wine.log`, ja): no d3d/ddraw DLLs are loaded; graphics are GDI (+ gdiplus, uxtheme). Two access violations (code 0x80000005) inside the 32-bit ntdll range (7BD214B0, handler in ntdll at 7BCFD000) are handled by the game's SEH chain, followed by ~13 `RtlUnwindEx` runs (code 0x80000026). No loop of them, so not likely the cause of the stall, but unexplained.
- Process CPU sampled once during the title (`ps`, t=30 s): **175% with 17 threads**. Whether this is an idle-title busy loop (normal for this engine) or a spin was not established.
- `err:` lines: only `err:ntoskrnl:ZwLoadDriver ... winebth` (c00000e5, harmless, same as other lab runs). `fixme:ntdll:NtQuerySystemInformation` (benign).
- `warn:font:opentype_get_ttc_sfnt_v1 unsupported` (360x) and `warn:font:new_ft_ Ignoring` (300x): font loading noise, not investigated.

## Suspected issues, ranked

1. **Title input is not accepted (highest).** Mouse hover is seen on en_US (highlight), but a click and Return are not acted on in either locale. Hypotheses to check next: (a) PAL.dll reads input via a path Wine delivers differently (for example a timer or a `PeekMessage` filter); (b) the first-run window-mode dialog left the game in a state that needs a specific window focus or activation; (c) the 175% CPU suggests the main loop is busy or stalled in a wait that never returns. Next test: `+seh,+timestamp,+message,+timer` plus a sample of thread stacks (winedbg `info threads` / `bt`) while the title is up.
2. **ja locale changed hover behaviour**: on ja the title never showed the hover highlight (no change on mouse move), on en_US it did. This may be a locale-dependent code path in the engine or a font/metric issue. Needs a direct comparison with the same sequence on both locales.
3. Two unexplained access violations in 32-bit ntdll during the title (SEH, probably engine-internal). Low priority.

## What I could not verify

- Whether a real user-level click in the trial advances the game (the game was never past the title in the lab).
- Text in the game window beyond the title, movies, audio output (no sound device, PulseAudio null sink), and the rest of the engine path (movies, save/load) are untested.
- Graphics on the phone (DXVK/Zink) and X++ are not represented by the lab (no GPU, plain Xvfb).
- Whether 175% CPU is normal for this engine on the title.
