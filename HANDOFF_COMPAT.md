# VNnlator compatibility dev: start here

You are the **compatibility patching dev** for VNnlator, a fork of Winlator Ludashi (Android: Wine + Box64/FEX + our
own X server "X++") whose only goal is that **Windows visual novels just work**. For now nothing matters except
compatibility: games starting, drawing, playing movies and sound, and taking input correctly. No UI features, no
size work, no refactors.

Read this file, then `CLAUDE.md` (the long-form shared memory: architecture table, every key finding with log
evidence, status table, open work). This file is the short version plus the current to-do list.

## 1. Rules (non-negotiable)

- **Branch:** commit and push only to `claude/visual-novel-winlator-compat-2xmuv8`. `git fetch` and read `git log`
  first. No pull requests unless the owner asks.
- **Builds happen only in GitHub Actions**, never on the owner's phone. Three workflows run on pushes to `claude/**`:
  - `wine-patches.yml`: builds the patched i386 Wine DLLs and **publishes** them to the rolling release
    `vn-patches-latest`. The phone picks them up via Settings → "Update Wine patches & VN Probe". **No APK needed.**
  - `vnprobe.yml`: builds VNprobe (our API test exe) and publishes it the same way. No APK needed.
  - `build-apk.yml`: the debug APK. It is path-filtered: `wine-patches/`, `tools/vnprobe/`, `tools/vnlab/`, `*.md`
    don't trigger it. **Owner rule: only build an APK when a compatibility change needs app code** (Java/Kotlin/C++
    in `app/`). Put `[skip ci]` in commit messages for doc-only or lab-only pushes.
  - `build.yml`, `steam-port.yml`, `native-x11-test.yml` are upstream workflows: ignore them.
- Check CI after pushing:
  `gh api "repos/krulAfryki/VNlator-Ludashi/actions/runs?branch=claude/visual-novel-winlator-compat-2xmuv8&per_page=6" --jq '.workflow_runs[] | "\(.head_sha[0:7]) \(.name) \(.run_number) \(.status) \(.conclusion)"'`
- **Never** change `app/vnnlator-debug.keystore` or the applicationId (users would have to uninstall).
- **Don't commit** downloaded/built assets (`imagefs.tar.zst`, `wine-*.tar.xz`, `assets/wine_patches/`, `assets/vnprobe`).
- No model identifiers in commits, code or docs. Commit trailer: see the session's attribution rules.
- **Owner logs are huge** (often 1-50 MB): use grep/sed/awk, never read a log whole. Useful first commands:
  `grep -a -m1 "config:" log` (emulator, presets, dxwrapper, driver), `grep -aE "Loaded L" log` (which DLLs, builtin
  vs native), `grep -aE "err:|warn:module|fixme:" log | sed 's/^....://' | sort | uniq -c | sort -rn | head`,
  `grep -a "\[vnperf\] t=" log` (per-process CPU every 3 s; a missing game process = exited or 0% = hung).
- **Update `CLAUDE.md`** (Status table, Key findings, Open work) whenever you learn or fix something. It is the
  memory for the next agent.

## 2. How a fix is made

1. **Find the cause in the owner's log** (VN debug toggle on gives quartz/strmbase/mf*/winegstreamer/loaddll/reg/
   warn+module traces; the `[vnperf]` lines give CPU/threads/X server counters).
2. **Reproduce in the VN lab** if at all possible (section 3). Many bugs were found only there.
3. **Patch Wine, not the game setup:** one Wine runtime for all games (vanilla **Wine 11.9 arm64ec**). Proton breaks
   VN movies; never switch Wine versions per game.
   - Source patch: write it against `wine-11.9`, put it in `wine-patches/<dll>/NNNN-<dll>-<what>.patch`, add the DLL
     to `MODULES` in `.github/scripts/build-wine-patches.sh` (if new), add a row to `wine-patches/README.md`.
     Patches apply alphabetically by directory, then by number. `strmbase` is a static lib linked into
     quartz/qasf (no MODULES entry needed). Only **i386 PE DLLs** are rebuilt (VNs are 32-bit); 64-bit (arm64ec)
     DLLs and unix-side `.so` files are not rebuilt.
   - Unix-side `.so` files (ntdll.so, winex11.so, win32u.so…) can't be rebuilt in CI: the only option is a
     hash-guarded byte patch in `app/src/main/assets/wine_binary_patches/wine-11.9-arm64ec.json` (two exist in
     ntdll.so: LC_ALL locale fix and noexec `mprotect` retry). That needs an APK build.
   - X++ (our native X server, `app/src/main/cpp/ludashix11`) bugs are fixed in C++ with a host test in `tests/`
     (`cmake -S app/src/main/cpp/ludashix11 -B build && cmake --build build && python3 tests/<test>.py build/ludashix11_host`). Needs an APK build.
4. **Run Wine's conformance tests** for every DLL you touched (`tools/vnlab/winetest.sh <dll>`): a patch must not
   fail a test that passes on vanilla 11.9. Current baselines with the full patch set: quartz 0 fails (the 2
   "succeeded inside todo" at `mpegsplit.c:594/597` are our patch matching Windows), winmm/mci 0, dsound 0,
   msvfw32/msrle32/avifil32/amstream 0, qasf 1 (`asfreader.c:1080`, Windows-correct). Our earlier patches did
   regress tests once; the lab caught it.
5. Push, check CI, tell the owner exactly what to test (game, scene, what "fixed" looks like).

## 3. The VN lab (Linux, this container)

`tools/vnlab/` (read its `README.md`), state in `/opt/vnlab` (survives container restarts; `/tmp` does not).
WineHQ 11.9 wow64 extracted to `/opt/vnlab/wine` with our patches overlaid (`apply-patches.sh [dll...]`),
Xvfb + null PulseAudio per run, prefixes configured like a VNnlator container.

- `run.sh --prefix NAME [--locale ja] [--winedebug ...] [--timeout S] [--keys "sleep 5; click X Y; key Return; press X Y; keydown Control_L; shot name"] game.exe`
  → screenshots + `wine.log` + summary in `/opt/vnlab/var/results/…`. `press X Y` = slow click for games that poll the
  button state. A prefix can be "in use by another run": retry after a few seconds.
- `screencheck.py` judges screenshots (black/white/static), `vnprobe.sh` runs VNprobe, `winetest.sh` runs Wine tests
  (`--vanilla` to compare against unpatched).
- **Limits:** x86 runs natively (no Box64/FEX), llvmpipe instead of a GPU, Xvfb instead of X++. So the lab finds Wine
  API/media bugs; it cannot reproduce emulator bugs, GPU-driver bugs or X++ bugs.
- KiriKiri 2 SDK engine (real `krkr.exe` + `krmovie.dll`) is at `/opt/vnlab/var/krkr/` with a TJS test harness
  (`mk.sh`, `run1.sh`, `template.tjs`); use it for any KiriKiri question.
- Trial/free VN catalogue with verified URLs: `tools/vnlab/catalog.md` / `catalog.json`. Some downloads are in
  `/opt/vnlab/dl/`.
- The machine has 4 cores: at most 2-3 parallel lab runs/agents.

VNprobe (`tools/vnprobe/`) is the on-device equivalent: a Windows exe testing every API path VNs use (DirectShow
through every renderer, Media Foundation, MCI, VfW, audio APIs, D3D/DDraw/GL, fonts, locale, timing…) plus
`engine.*` tests replaying each engine's real call sequences (`tools/vnprobe/engines/*.md` documents each engine's
media path). The owner runs the "VN Probe" shortcut and sends `D:\vnprobe-log.txt`; 64-bit: `vnprobe64.exe`.

## 4. What has been accomplished (short)

Detail and evidence for each is in `CLAUDE.md` → Key findings.

**Wine patches (all published, 34 patches, 12 DLLs + strmbase):**
- **DirectShow (quartz):** VMR9 mixing mode RGB only (krmovie black), video window moves async (Majikoi hang),
  VMR7 presenter clipping + GDI drawing (Ever17 white/blank), owned video window coordinates, full-screen mode,
  seek caps/preroll, key forwarding/HideCursor, visibility across style changes, graph position follows the shown
  frame, VMR9 mixer settings stored, DirectSound renderer EOS race, strmbase ConnectedTo deadlock.
- **WM ASF reader (qasf):** per-stream delivery threads (White Album 2 black/stuck movies).
- **winegstreamer:** WM reader sample order (WA2 stutter), QoS frame dropping (Ever17 10 fps), MPEG-1 timestamps
  rebased to 0 + flush fixes (IMHHW looping movies froze/stopped), raw AVI formats, MPEG1Video/VideoCD input,
  seeking in rebased time, seek on one pin applies to all.
- **Media Foundation:** EVR `ConvertToContiguousBuffer` (Senren＊Banka white movie), source reader RGB32 stride.
- **MCI / VfW / WMP:** MCI mp4 extension, `play … wait`, replay notify, `seek to`, `put destination` rect; DrawDib
  decompressor reuse; msrle32 RGB24→RGB32 conversion; WMP play/open state.
- **gdi32:** Shift-JIS ANSI face names (`ＭＳ ゴシック` from ANSI games), per-game font scale/face.
- **ddraw:** windowed primary updates are presented instead of drawn to the EGL-emulated front buffer (minori text
  black; Ever17 now works **without** a DirectDraw wrapper).
- **ntdll.so byte patches:** `LC_ALL` honoured on Android (Japanese locale really applies; auto Japanese locale for
  Japanese exes), `mprotect` exec retry on noexec shared storage (games/patch DLLs on D:).

**App/X++ side (already in the APK):** presented-frame readback, GPU alias copies, GDI paint-through over D3D
child windows, pixmap frames, dirty-row uploads, copy-on-write fixes, fence-wait CPU fix (Grisaia, WA2, Majikoi,
Sabbat), "Fit game window" crop, virtual CD drives with disc swap, Japanese font pack install, missing-runtime
detection ("Install & close" for VC++/VB6/…), CPU affinity default = all but the slowest cluster, perf log.

**Confirmed working on the owner's phone** (see CLAUDE.md Status table): Narcissu 2, Hoshi Ori Yume Mirai, Sabbat of
the Witch, White Album 2, Senren＊Banka, Grisaia, Cyanotype Daydream, Making Lovers, Majikoi, Rance 7, School Days HQ,
Kanon, Saya no Uta, ATRI, Fureraba, Summer Pockets, 5-toubun, Kara no Shoujo, If My Heart Had Wings (FEXCore),
Ever17, Tsukihime, AIR, Hoshizora no Memoria (FVP), Nekopara (KiriKiri Z + E-mote), ReLord 1-3, Amizone Revenger,
Baldr Sky (NeXAS), Dies irae (malie), Akatsuki no Goei (with dd7to9/cnc-ddraw).
**In the lab:** Yakimochi Stream (krmovie), Sakura-iro Mau Koro ni (AdvHD), Tri Anthology (NScripter), Ikikoi
(CatSystem2), Mizuchi (Liar-soft), Sharin no Kuni (KiriKiri 2), AmbivalenZ (System 3), BSF (minori), anemoi
(Siglus, up to its opening movie).

## 5. Still to tackle (priority order)

1. **Akatsuki no Goei Trinity CE: builtin DirectDraw hangs** (works with dd7to9/cnc-ddraw). Main thread freezes at
   0% CPU inside `SetWindowPos` of its 1280x701 drawing child while switching to borderless full screen (toplevel
   style 0x96080000) right after `move_window_bits`. Lab KiriKiri 2 `-drawer=dd` (windowed and `fullScreen=true`)
   does not reproduce: the game has a `windowEx` plugin (menu removal). Check whether `ddraw/0001` is involved
   (present on every primary write while the window is being resized), reproduce menu removal + child resize in the
   lab harness, or ask the owner for a `+ddraw,+d3d,+win,+seh` log. Likely affects other KiriKiri 2 games with the
   DirectDraw drawer.
2. **Fullscreen mode smaller than the desktop: mouse not scaled** (lab, 1280x720 mode on 1600x900): picture
   stretched, clicks land unscaled. winex11 unix side (no rebuild in CI) → needs analysis of where Wine maps the
   pointer for emulated modes; may need a byte patch or an X++/touch-mapping workaround. Repro:
   `/opt/vnlab/var/t-src/modeclick.c`. On the phone: wrong tap positions when a game switches to a mode smaller than
   the container screen.
3. **Fate/hollow ataraxia (64-bit GL) stuck at ~20 fps** (60/3) on every GL driver, not CPU-bound. Suspect a timing
   primitive rounding up under Wine. Needs the owner's `vnprobe64.exe timing.` log + a run with the X++ FPS limiter 0.
4. **DXVK < 3.2 YUY2→RGB shader** gives slightly wrong colours for MF/EVR movies (EVR `GetCurrentImage` `96571b`).
   Owner decision pending: default/offer DXVK ≥ 3.2 for MF games, or patch the shader.
5. **VMR9 mixer effects** (IVMRMixerControl9/IVMRMixerBitmap9) are stored but not drawn (KiriKiri mixer-mode
   overlays/alpha).
6. **Remaining quartz/qedit stubs** that some engines call: filtergraph `SetRate`/`GetAvailable`/`AddSourceFilter`,
   `GetRestorePosition`, `IVideoFrameStep`, qedit `IMediaDet` bitmap grab. Implement when an engine needs them.
7. **Paused lab trials:** anemoi (Siglus) opening movie `anemoi_op.wmv` not yet reached; continue down
   `catalog.md` for engines not yet covered (Escude, Majiro, QLIE, Artemis, Softpal, Eushully, Unity, Ren'Py).
8. **Owner-side retests not yet reported:** WA2/Majikoi/Sabbat/Senren movies on the newest set (regression
   check), G-senjou no Maou movies (krmovie never loaded), ef (minori) on FEXCore, Muv-Luv VC++ install prompt,
   Grisaia settings dialog overflow (JP font metrics), a full VNprobe run on the newest set.
9. **Emulator, not Wine (note, don't chase without new evidence):** Daitoshokan (abandonware copy with `kDays.dll`
   protection) spins on Box64 / stack-overflows on FEX before any Win32 call; IMHHW Steam hangs on WoWBox64 (works on
   FEXCore). Possibly: winedevice SDL poll CPU (byte patch idea), mmdevapi assertion when backgrounded, arm64ec
   builds of patched DLLs for 64-bit games.

## 6. Working with the owner

- Works from the phone; sends logs as `.txt`/`.zip` (zips contain several runs; the `config:` line tells them apart).
- Wants plain progress reports: what was found, what was pushed, what to test (exact game and scene), whether an
  APK update is needed or only Settings → "Update Wine patches & VN Probe".
- Uses Steam emulators / abandonware on copies they own; legitimate for compatibility testing.
- The hourly "Continue VN compatibility swarm" scheduled task is **disabled**; don't recreate scheduling unless asked.
