# VN lab: Windows visual novels under our Wine on Linux

Runs real Windows VNs (free games, trial versions), VNprobe and Wine's own conformance tests under
**the same Wine version (11.9) and the same `wine-patches/` the app ships**, on a headless Linux
host, so agents can reproduce and fix Wine bugs without the phone. Everything lives in
`/opt/vnlab` (install, builds) and `/opt/vnlab/var` (prefixes, results); only these scripts are
in the repo.

| Script | Does |
|---|---|
| `setup.sh` | one-time host setup (idempotent): packages, Wine 11.9, patched DLLs, VNprobe, default prefix |
| `apply-patches.sh [dll...]` | rebuild our patched i386 DLLs from `wine-patches/` and overlay them (incremental) |
| `prefix.sh <name>` | create a prefix configured like a VNnlator container |
| `run.sh [opts] <exe> [args]` | run a program on a private Xvfb + PulseAudio: screenshots, scripted input, timeout, summary |
| `screencheck.py <png/dir>` | judge screenshots: black/white/uniform/content, % changed between frames, colour search |
| `vnprobe.sh [opts] [-- tests]` | run VNprobe (the app's API probe) and summarize |
| `winetest.sh <dll> [tests]` | build + run Wine's conformance tests for a DLL (with our patches) and summarize todo/failures |
| `dxvk.sh PREFIX command…` | the same with the phone's DXVK on software Vulkan (lavapipe) instead of wined3d: right for colours and D3D errors, slow |
| `perf/perfrun.sh SIZE test-id` | CPU time of one VNprobe movie test, split into PE (emulated on the phone) and native code; `perf/pesym.py` reads the samples (`--under kernel`) |
| `fetch-winehq.sh` | used by setup.sh: downloads the WineHQ 11.9 .debs, verifying signature and SHA-256 |
| `catalog.md` | free / official-trial VNs by engine, with download URLs (pick test games here) |

Durable state is under `/opt/vnlab/var` (override with `VNLAB_VAR`): `prefixes/`, `results/`,
`winetest/`, and put game downloads in `/opt/vnlab/var/downloads/<title>/`. `/tmp` gets wiped when the
container restarts; `/opt/vnlab` survives.

## Setup (once per machine)

```sh
tools/vnlab/setup.sh          # as root; ~5 min on a fresh host (downloads ~290 MB of WineHQ debs)
```

Wine: WineHQ `wine-devel 11.9~noble-1` (amd64 + i386 packages), **extracted** to `/opt/vnlab/wine`
(not installed: the distro's `/usr/bin/wine` 9.0 stays as it is; the lab scripts never use it).
All lab Wine processes run with `WINEARCH=wow64`: 32-bit programs use the i386 PE DLLs on top of the
64-bit unix side (new WoW64), which is how the phone's arm64ec runtime runs them, so the i386 unix libs
in the package stay unused and no i386 GStreamer is needed. `winegstreamer.so` uses the host's
GStreamer 1.24 (plugins base/good/bad/ugly + libav).

## Typical loop

```sh
# 1. a prefix (optional: run.sh creates the one it is given)
tools/vnlab/prefix.sh mygame                      # → /opt/vnlab/var/prefixes/mygame

# 2. install/unpack the game (see "Installers" below), e.g. into the prefix's C: drive
7z x -o/opt/vnlab/var/prefixes/mygame/drive_c/game trial.zip

# 3. run it: screenshot every 5 s, click through the title screen, stop after 120 s
tools/vnlab/run.sh --prefix mygame --locale ja --timeout 120 \
    --keys "sleep 15; click 640 500; sleep 3; key Return; shot after-start; sleep 20; shot movie" \
    /opt/vnlab/var/prefixes/mygame/drive_c/game/game.exe
#   → prints the summary; results in /opt/vnlab/var/results/mygame-<time>/
#     summary.txt  wine.log  shots/t0005.png ... shots/t0018-after-start.png  input.log

# 4. look at shots (Read the PNG), or judge them automatically
tools/vnlab/screencheck.py /opt/vnlab/var/results/mygame-<time>/shots

# 5. trace what you need
tools/vnlab/run.sh --prefix mygame --winedebug +quartz,+strmbase,+winegstreamer --timeout 60 game.exe

# 6. change/add a patch in wine-patches/<dll>/, rebuild + overlay just that DLL, rerun
tools/vnlab/apply-patches.sh quartz               # a few seconds after the first build
```

**Input timing (2026-12-18):** `click`/`press`/`dblclick`/`key` are human-like: pointer moves, 0.3 s hover, button
or key held 120-150 ms. A bare `xdotool click` (down+up < 1 ms) is lost by engines that poll button state once per
frame (Softpal PAL.dll: delivered as WM_LBUTTONDOWN/UP to DefWindowProc, never acted on). That was the cause of
"click does nothing" in the Softpal trial and probably Siglus/BGI/Artemis; `clickfast` keeps the old behaviour.
No window manager is needed (the Wine desktop gets focus itself).

### run.sh options

`--prefix NAME` (default `default`), `--locale ja|en|<LC>` (ja = `ja_JP.UTF-8`, code page 932,
what the app's Japanese-game detection sets; default en_US.UTF-8), `--winedebug STR` (default:
Wine's default err+fixme), `--timeout SEC` (default 300; the run ends earlier when *every* process
of the prefix has exited, so launcher stubs that spawn the game are followed), `--shot-every SEC`
(default 5, 0 = off), `--keys SCRIPT` / `--keys-file FILE`, `--desktop WxH` (default 1280x720),
`--host-fonts`, `--cwd DIR`, `--results DIR`, `--env VAR=VALUE` (repeatable, e.g.
`--env WINEDLLOVERRIDES=quartz=n,b` to try a native DLL dropped in the game folder),
`--wine NAME|DIR`. The program can be an .exe/.com (run directly, exit code reported), an .msi
(`msiexec /i`), any other file (`start /wait /unix`), or a Wine command (`regedit`, `winecfg`,
`msiexec /a ...`).

Input script commands (`;` or newline separated): `sleep S`, `key KEY...` (xdotool names: `Return`,
`Escape`, `space`, `ctrl+s`, `Down`), `type TEXT` (Unicode works), `click X Y [BUTTON]`,
`dblclick X Y`, `clickfast X Y`, `press X Y` (= click), `move X Y`, `down [BUTTON]`, `up [BUTTON]`, `exec SHELL-COMMAND` (runs with the run's DISPLAY), `shot NAME`, `wait-window REGEX [SEC]` (X window title; Wine's virtual
desktop is one X window, so this mostly matches the desktop), `kill`. Coordinates are desktop pixels
(the Xvfb screen is exactly the desktop). Timestamps of every command go to `input.log`.

The summary has: command, Wine/patch state (`patched i386 DLLs: ...`), exit status or "still running
at timeout: killed", crash markers (unhandled exceptions / page faults; the crash dialog is off, so
winedbg backtraces land in `wine.log`), the most frequent `err:` lines, missing-DLL lines, and the
screencheck verdict of the last frames (`black`, `white`, `uniform #rrggbb`, `content`,
`changed=x%`, `STATIC`). Typical judgements: a movie that plays changes > 1 % per 5 s frame; a white
or black movie window shows as a uniform region (use `screencheck.py --region x,y,w,h`), and
`--color C83C28` finds VNprobe's test-clip box.

Parallel runs: each run has its own Xvfb display and PulseAudio, so several agents can run at once,
but **one run per prefix** (a lock refuses a second one). Use your own prefix names.

### Prefixes (`prefix.sh`)

`/opt/vnlab/var/prefixes/<name>`, 64-bit (WoW64), all DLLs builtin (no overrides, like the
phone). Configured like `WineFontManager.kt` does on the phone: Ume fonts (`.github/scripts/fetch-jp-fonts.sh`)
and Noto Sans/Serif CJK copied into `C:\windows\Fonts`; `HKCU\Software\Wine\Fonts\Replacements` maps
`MS Gothic`, `ＭＳ ゴシック`, `MS ゴシック` → Ume Gothic, `MS PGothic`/`ＭＳ Ｐゴシック` → Ume P Gothic,
`MS UI Gothic` → Ume UI Gothic, the Mincho names → Ume Mincho/Ume P Mincho, Meiryo/Yu/Chinese/Korean faces → Noto CJK;
grayscale font smoothing; audio driver pulse; virtual desktop `shell` 1280x720 (the app starts
`explorer /desktop=shell,1280x720`); no crash dialog. `--plain` skips the VN settings (used for
conformance tests), `--force` recreates. run.sh hides the host's fonts from Wine by default (an
empty fontconfig), so only Wine's own and the prefix's fonts exist, as on the phone.

## Patches (`apply-patches.sh`)

Same as CI (`.github/scripts/build-wine-patches.sh`): wine-11.9 source in `/opt/vnlab/build/wine`,
every `wine-patches/*/*.patch` applied (re-applied from scratch on each run, so edited/added/removed
patches are picked up), i386-only PE build in `/opt/vnlab/build/i386` with CI's configure flags,
stripped DLLs overlaid onto `/opt/vnlab/wine/lib/wine/i386-windows`. Originals are kept in
`/opt/vnlab/wine-orig/i386-windows`.

```sh
tools/vnlab/apply-patches.sh               # all MODULES of build-wine-patches.sh (first run ~70 s)
tools/vnlab/apply-patches.sh quartz        # one module; any i386 PE module name works
tools/vnlab/apply-patches.sh --status      # which DLLs are patched
tools/vnlab/apply-patches.sh --restore     # back to vanilla 11.9 (or --restore quartz)
tools/vnlab/apply-patches.sh --clone me quartz   # private install /opt/vnlab/wine-me (see below)
```

For a pristine comparison run `apply-patches.sh --restore` in your own `/opt/labns` view, or `run.sh --wine vanilla`
/ `winetest.sh --vanilla`. The `wine-vanilla` clone is only made when it is missing: one left over from an older lab
image keeps that image's DLLs (the run log then lists them as "patched"); delete it to have it made again.

The shared install is used by every agent. If you are experimenting with a patch that is not
committed yet, use a private copy: `--clone NAME` makes `/opt/vnlab/wine-NAME` (hardlinked copy of
pristine 11.9, a few MB) and overlays there; run with `run.sh --wine NAME` / `winetest.sh --wine NAME`.
Builds are serialized with a lock (`/opt/vnlab/build/.lock`); builds use `-j4` (`VNLAB_JOBS`).
A running game keeps the old DLLs loaded: restart it after an overlay.

New module: add the patch in `wine-patches/<dll>/`, run `apply-patches.sh <dll>`, and (for the
phone) add the DLL to `MODULES` in `.github/scripts/build-wine-patches.sh` + a row in
`wine-patches/README.md`. Without arguments apply-patches.sh builds exactly the `MODULES` list.

### Input latency (`repro/input-latency.c`, `.py`)

A window that redraws 800x600 every 15 ms, with four message loop styles; the Python driver injects moves
and taps and reports how late the messages arrive. Run `input-latency.exe MODE Z:/tmp/x.txt 100` through
`run.sh` or `xpp.sh` with `--keys "exec python3 $PWD/tools/vnlab/repro/input-latency.py /tmp/x.txt 100 > /tmp/x.sum"`.
2026-12-26, 100 rounds per mode on Xvfb and on X++ (`--no-shm`): every message arrived, worst 28 ms.

### esync and events (`repro/esync-events.c`)

Counts which signals of a manual-reset event reach a blocked thread. It needs an esync-capable Wine (the lab's
WineHQ build has none, so there it is the control): run it with `WINEESYNC=1` and `0`, `wineserver -k` between.
2026-12-26, Wine 10.0 staging-tkg, 200 rounds: esync loses `SetEvent`+`ResetEvent` and `PulseEvent`, not
`SetEvent`, `Sleep(1)`, `ResetEvent`.

## VNprobe (`vnprobe.sh`)

```sh
tools/vnlab/vnprobe.sh                         # all tests, ~10 min; prefix "vnprobe"
tools/vnlab/vnprobe.sh -- ds.play mf.          # subsets (test-id prefixes)
tools/vnlab/vnprobe.sh --locale ja -- fonts. sys.
```
Built once into `/opt/vnlab/vnprobe` (rebuild after changing `tools/vnprobe`:
`tools/vnprobe/build.sh /opt/vnlab/vnprobe`; or build into another dir and run it with
`VNPROBE_DIR=<dir> tools/vnlab/vnprobe.sh ...`). Log: `<results>/vnprobe-log.txt`, same format as the
phone's `D:\vnprobe-log.txt`, so lab and phone logs can be diffed line by line.

Lab result (2026-12-15, patch set of commit 7f5e704, full run 236 s): **95 pass, 6 warn, 6 fail**.
Same as the phone: MF source reader RGB32 colours wrong (`mf.decode.*`, `bytes@centre=fd0000ff`),
DirectShow AVI Decompressor RGB24-sized samples (`ds.decode.xvid_mp3.avi`/`mjpeg_pcm.avi`), display
modes without 1024x768, ACP 1252 warnings without `--locale ja` (with it: ACP 932, Shift-JIS files
ok). Different from the phone: EVR `GetCurrentImage` and GL readback colours are right here (so those
phone failures are DXVK/freedreno, not Wine), no MIDI device. With the branch's newer patches
(mfreadwrite/0001, winegstreamer/0006, run with `apply-patches.sh --clone branch --patches <dir>`):
all `mf.decode.*` pass. 2026-12-15 (regression fixes, full set incl. quartz/0007-0009, mciqtz32, msvfw32,
msrle32): 159 pass, 11 warn, 4 fail in a loaded full run; `ds.decode.*` and `engine.ds.texrenderer*` all pass,
`ds.amstream.ddraw.xvid_mp3.avi` failed on vanilla 11.9 too (fixed 2026-12-23 by `winegstreamer/0019`), and the 2 `ds.play.default` AVI HANGs pass when run alone.

## Wine conformance tests (`winetest.sh`)

Wine's `dlls/<dll>/tests` built from the same 11.9 source **with our patches applied**, as i386
executables (`/opt/vnlab/build/i386-tests/dlls/<dll>/tests/i386-windows/<dll>_test.exe`), run in a
plain prefix (`winetest`) on a private Xvfb + PulseAudio, one test unit at a time with a timeout.

```sh
tools/vnlab/winetest.sh --list quartz                 # test units
tools/vnlab/winetest.sh quartz                        # all units of quartz_test.exe
tools/vnlab/winetest.sh quartz vmr7 videorenderer     # some units
tools/vnlab/winetest.sh --vanilla quartz vmr7         # same against pristine 11.9 (compare!)
tools/vnlab/winetest.sh --windows mfplat transform    # todo_wine counts as a normal check: every
                                                      # Wine-vs-Windows difference printed with its line
tools/vnlab/winetest.sh --winedebug +quartz quartz vmr7   # traces into the unit's log
```
Before running, it rebuilds the test exe (incremental) and runs `apply-patches.sh` (all modules,
incremental) so the install matches this checkout's patches; `--no-build`/`--no-apply` skip that.
Results: `/opt/vnlab/var/winetest/<dll>-<time>/` with `<unit>.log` and `summary.txt` (per unit: exit code or TIMEOUT, tests executed, `todo` =
todo_wine checks that failed as expected, `fail` = real failures + "Test succeeded inside todo
block", skipped; then the failure lines and the todo_wine locations by `file.c:line` count).

Fixing a todo_wine: find it in `summary.txt` ("todo_wine locations"), read the test at
`/opt/vnlab/build/wine/dlls/<dll>/tests/<file>.c:<line>`, write the fix as a patch in
`wine-patches/<dll>/` (against wine-11.9; generate it with `git -C /opt/vnlab/build/wine diff`
after editing there, but note the tree is reset on the next build), rerun `winetest.sh <dll> <unit>`:
the check should turn into "Test succeeded inside todo block" (= fixed; upstream would drop the
`todo_wine`). Make sure the other units of the DLL do not regress (compare with `--vanilla`).

Media-stack DLLs with tests: quartz, qasf, wmvcore, amstream, qedit, qcap, devenum, mfplat,
mfreadwrite, mf, mfmediaengine, evr, winegstreamer, dmusic/dsound/dmime, winmm, msvfw32, avifil32,
msacm32, mciavi32 (no tests in 11.9 for some: `winetest.sh` says so), ddraw, d3d8, d3d9, gdi32,
user32 (msg/dialog/win are slow: give `--timeout 600`). See the baseline table below for timings.

### Baseline (2026-12-15, our patch set as of commit 7f5e704)

Patched install vs `--vanilla` (pristine 11.9). `fail` that also appear in vanilla come from the
headless environment (Xvfb without gamma ramps / real mode switching, no window manager).

| DLL | tests | todo | fail | notes |
|---|---|---|---|---|
| quartz | 27075 | 719 | 0 | fixed 2026-12-15 (was 7 from quartz/0004, plus 27 avisplit from an early winegstreamer/0006 and 5 vmr7/vmr9 full-screen from quartz/0006). `filtergraph.c:535` GetState intermediate is timing (flaky under load) |
| qasf | 1605 | 40 | 1 | `asfreader.c:1080` "succeeded inside todo": qasf/0001 now uses separate delivery threads exactly when the peer's Receive can block, as Windows does (upstream would drop that todo_wine) |
| winmm | 15935 | 108 | 0 | fixed 2026-12-15 (quartz/0002 updates the default destination on async resizes; was `mci.c:1737/1769`) |
| wmvcore | 36995 | 183 | 0 | |
| evr | 1268 | 18 | 0 | |
| mfplat | 5709203 | 131 | 0 | |
| mfreadwrite | 2895 | 154 | 0 | |
| mf | 75018 | 397 | 1 | `mf.c:3297` "Got different states" (timing) |
| amstream | 4429 | 9 | 0 | |
| dsound | 25612 | 54 | 0 | |
| msvfw32 / avifil32 / msacm32 | 753 / 228 / 1829 | 7 / 0 / 66 | 0 | |
| gdi32 | 4053705 | 293 | 3 | `dc.c` GetDeviceGammaRamp (Xvfb has no gamma) |
| ddraw | 111590 | 644 | 169 | display mode changes inside a virtual desktop / Xvfb (environment) |
| d3d9 | 287869 | 400 | 1 | `device.c:14899` no second display mode (environment) |

winegstreamer and mciavi32 have no tests in 11.9 (winegstreamer is covered by quartz/mf*/wmvcore).
user32 msg/win/dialog were not run (slow; need a window manager for some checks).

## Installers (getting the game files)

Many trials are zip/7z/rar or self-extracting exes; unpacking avoids installer GUIs:

* `7z x file.exe -oDIR` – works on most NSIS installers and SFX archives (also .zip/.rar/.7z/.cab).
* `innoextract -d DIR setup.exe` – Inno Setup installers (`-e` extracts, `--list` lists; Japanese
  installers: add `--codepage 932` if names are garbled).
* `unshield x -d DIR data1.cab` – InstallShield cabinets; `cabextract` – MS cabinets.
* `msiextract -C DIR file.msi` (msitools), or inside Wine: `run.sh -- msiexec /a file.msi /qb TARGETDIR=C:\\game`.
* Real installer GUI: `run.sh --prefix p --timeout 600 --keys "..." setup.exe` and click through
  with screenshots (`shot`) between steps. Disc images: `7z x image.iso -oDIR`.
* Japanese zips: `unzip -O cp932 file.zip` (or `7z x` which detects it) keeps Shift-JIS names.

## Known differences from the phone

| Phone | Lab |
|---|---|
| arm64ec Wine 11.9 (WinNative build), 32-bit code via WoWBox64/FEX | WineHQ x86_64 Wine 11.9, WoW64, native x86 (no emulator: no Box64/FEX timing, TSO or emulation bugs) |
| D3D8-11 via DXVK on Turnip/Zink (Adreno), OpenGL on freedreno/Zink | wined3d (OpenGL) on Mesa llvmpipe, no GPU: D3D/GL paths and speed differ; DXVK is not installed |
| our X++ native X server (alias layers, presented-frame readback, fit window) | Xvfb (a plain X server): X++-specific bugs do not reproduce here |
| Android bionic, imagefs GStreamer 1.26.1/FFmpeg 7.1 | glibc, Ubuntu GStreamer 1.24 / FFmpeg 6.1 (plugin set similar; `jpegdec`/`pngdec` disabled the same way) |
| `ntdll.so` byte patches: LC_ALL honoured, noexec mprotect retry | not needed: glibc setlocale works (`--locale ja` really gives ACP 932), /tmp is exec |
| Audio via ALSA-oboe / PulseAudio to the speaker | private PulseAudio with a null sink (paced in real time, no sound) |
| MIDI device present | no MIDI synth: `midiOut` has 0 devices (VNprobe `audio.midi` WARN) |
| Fonts: Wine's + WineFontManager's + user font packs | Wine's + the same Ume/Noto set; host fonts hidden unless `--host-fonts` |

So: media-pipeline (DirectShow/MF/GStreamer), locale/font, registry/file and Win32 logic bugs
reproduce well; GPU, X server and emulator problems do not.

## X++ instead of Xvfb (`xpp.sh`)

`tools/vnlab/xpp.sh [run.sh options] game.exe` runs a game on the app's own X server
(`app/src/main/cpp/ludashix11`, host build) with the same input script; `--probe` runs VNprobe
on it. Screenshots show what the app's renderer would compose (scene order, cursor, fit window).
`XPP_HOST=<ludashix11_host>` uses a binary you built; else it is built into `$XPP_BUILD`.
Options: `--egl`, `--no-shm`, `--all-ext`, `--fit 0|1|2`. No GPU: this tests window handling,
core drawing and input, not the Vulkan/DRI3 paths. Findings: `research/xpp-lab.md`.

## Threads that lose their stack

`repro/thread-leak.c` counts the address space lost per finished thread, `repro/group-affinity.c` the affinity values
Wine takes. Build both with `i686-w64-mingw32-gcc -O2 -static`. `thread-leak.exe 400 <dll> 56` runs parallel regions of
an OpenMP runtime: use Microsoft's `vcomp140.dll` under another name (from `vc_redist.x86.exe`), Wine's own never showed
the problem. In an ARM64 Wine build tree the i386 DLLs come from the tree, not from `syswow64`.
