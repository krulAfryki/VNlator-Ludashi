# Status, open work and VN debug checklist

> Reference doc split from the old `CLAUDE.md`. Keep the Status table, Open work and game results current after meaningful work. Rules: [`../AGENTS.md`](../AGENTS.md). Architecture: [`ARCHITECTURE.md`](ARCHITECTURE.md). Findings: [`FINDINGS.md`](FINDINGS.md).

| Game | Engine / movie path | State |
|---|---|---|
| Narcissu 2 | n/a | Works perfectly |
| Hoshi Ori Yume Mirai | SiglusEngine (own movie path) | Works; log clean |
| Sabbat of the Witch | KiriKiri, krmovie → VMR9 renderless (own D3D9 device on a child window); feathers overlay via buffer renderer | Works; movies smoother at ~1.5 W (owner, build 14) |
| White Album 2 | DirectShow `RenderFile`, WM ASF Reader → VMR7 → DirectDraw/wined3d GL (child video window) | Smooth on every display server incl. X++, ~1.4 W during movies (owner, build 21) |
| Senren＊Banka | KiriKiri Z (Yuzusoft), krmovie → Media Foundation (MP4) → EVR | Works incl. opening movie (owner, build 16, evr patch) |
| Grisaia no Kajitsu | CatSystem2 (D3D9 + GDI on one window) | Works perfectly incl. 1080p static CGs and movies with DXVK 2.7.1 (owner, build 26: copy-on-write fixes). Still works with the sweep build (owner, 2026-12-23). Java X server: GDI frames still hidden. Settings property sheet page overflows (font metrics suspected, needs a `+font,+dialog` log) |
| Cyanotype Daydream | CatSystem2 (`cs2.exe`) | Works (owner, build 17) |
| Making Lovers | (smee) | Works out of the box incl. movies (owner, 2026-12-02) |
| Majikoi | DirectShow `RenderFile` MPEG-1 → VMR7, window resized after Run | Works incl. opening movie (owner, build 29: `quartz/0002` + X++ alias fix) |
| Rance 7 | AliceSoft | Works (owner) |
| School Days HQ | (Overflow), 2-disc installer | Installed from ISOs with the virtual CD drive + disc swap; works perfectly (owner, 2026-12-13) |
| Kanon (RealLive, HD/English) | RealLive | Plays perfectly; Font setup box/`????` dialogs = ACP 1252, auto Japanese locale added (APK ≥ 60) |
| Saya no Uta, ATRI, Fureraba, Summer Pockets (Siglus, Steam), 5-toubun (Steam), Kara no Shoujo, Futamata, Find Love or Die Trying, If My Heart Had Wings (AdvHD) | various | Work on the 8 Gen 2 phone (owner, 2026-12-03 logs). X++ threads ≤14%, draw max ~10 ms (Fureraba 33 ms) |
| If My Heart Had Wings (Steam English, AdvHD) | AdvHD; MPEG-1 `.DAT` movies via DirectShow → game renderer (RGB24) | Runs reliably on **FEXCore** (hangs at start on WoWBox64); crashes with the Japanese locale (keep default). Looping movies: 0.4 s freeze per loop fixed by `winegstreamer/0003` (confirmed active); no longer stop (`winegstreamer/0003-0005`, owner, patch set 58); small hitch per loop remains. 3D scene was CPU-bound on the little cores (default affinity 0,1): 25-39 fps on cores 3-7, default changed (APK ≥ 65) |
| Fate/hollow ataraxia (Steam, 64-bit) | OpenGL, fuzz smash::fw engine (`fz*` threads) | Runs; ~20 fps in gameplay on every GL driver, not CPU-bound (see key finding): needs GPU line + limiter 0 + `vnprobe64 timing.` log |
| Muv-Luv (`muvluv16.exe`, Steam copy + SmartSteamEmu) | Age engine (AGES3 / rUGP, `Ages3ResT.dll`, `muvluv16.rio` data archive), own movie path | **Works perfectly incl. movies (owner, 2026-12-20).** Needed: `vcredist2022_dll` (mfc140u), then its registry: `ages.reg` from the game folder imported with **.reg import** ("32-bit game"). Without it AGES5 showed `RuntimeError(1006)` (install incomplete); with the file as shipped its install paths said `C:\Muv-Luv`, giving `RuntimeError(406)` (data not found), so every path in the .reg must be rewritten to the real Wine path (`D:\VisualNovels\Muv-Luv`) (the .reg import offers this itself since 2026-12-22). The emulator was not the problem (no Goldberg re-patch needed). |
| Ever17 (2002 PC + English patch) | KID engine, DirectDraw; MPEG-1 movies via `RenderFile` → VMR7 (owned child video window) | Works perfectly with builtin quartz incl. movies (owner, patch set 50: quartz/0003-0005, winegstreamer/0002, gdi32/0002). Use a container screen larger than 800x600 plus X++ Fit game window for borderless fullscreen |
| Tsukihime (ONScripter build) | ONScripter | Plays correctly; the apparent freeze was ONScripter screen scaling (owner, 2026-12-07) |
| Hoshizora no Memoria (FVP), Nekopara (KiriKiri Z + E-mote), ReLord 1-3, Amizone Revenger, Baldr Sky (NeXAS), Dies irae (malie) | various | Work incl. movies (owner, 2026-12-15, patch set from ff1c0b4) |
| Akatsuki no Goei Trinity CE | KiriKiri 2 (DirectDraw drawer) | Works perfectly incl. movies with DirectDraw wrapper cnc-ddraw or dd7to9; builtin ddraw hangs at the full-screen switch (see Open work) |
| Subahibi FVHD (BGI engine, legit copy) | BGI | Works incl. movies (owner, 2026-12-16); still works with the sweep build (owner, 2026-12-23). BGI itself is fine; only the cracked Daitoshokan copy fails |
| Ever17 | KID, DirectDraw | Also works without a DirectDraw wrapper now (owner, 2026-12-15: `ddraw/0001`); still works with the sweep build (owner, 2026-12-23) |
| Full Metal Daemon Muramasa | N2System (Nitro+), DirectDraw + D3D9 | Worked a few builds before the sweep (reported by the owner 2026-12-23, build not known); not re-checked since |
| Kara no Shoujo | (Innocent Grey) | Works out of the box with the sweep build (owner, 2026-12-23) |
| Doki Doki Literature Club Plus (64-bit) | Unity (Mono) | Works since build 82 with FEX Performance (owner, 2026-12-23; movie not checked). Was a black screen after the loading bar: Wine bug, fixed by the `ntdll.dll` byte patch. Its own dialogs follow the container's locale (ja_JP here): set English in the shortcut |
| Da Capo (BGI 1.69) | BGI | Black for ~33 s at the start (owner, build 86): it looks for ~600 missing files in 8 folders, each a whole folder listing on Android's storage. `ntdll.so` byte patch in APK >= 87 doubled the speed (17 → 40 numbers a second of 5000, owner's logs on #89), still too slow: closed after 80 s. Second byte patch (`fuse-lookup-ntdll.s`): missing short names ("BSA") no longer list the folder (in APK 109, not timed on the phone). Run of 2026-12-25 with the test mode (older build, FEX Performance): starts, two movies played. |
| Evangile | carries Soft-Denchi | Window opened outside the screen (x=2176, a saved place of a second monitor); `user32/0006` in APK >= 87 brings it back; the protection may still stop it 2026-12-25: works on FEX Compatibility incl. `op.mpg`; the window was moved back on the screen. |
| Slow Damage (English) | Nitro+ Mware, D3D11 | Launches and runs at 60 fps on WoWBox64 (owner, build 82). The animations in the log are drawn by the engine; no movie was opened in Wine |
| Kamidori Alchemy Meister | Eushully AGE | Not started yet: the owner ran the exe inside the patch folder `Kamidori 1_1 ENG`, which lacks `SYS4INI.BIN` ("cannot open the initialization file", same on FEX and Box64). Patch files belong into the installed game folder |
| Steins;Gate (Steam + Committee of Zero patch) | MAGES., D3D9 | Launcher and menu animation work at 60 fps (owner, build 80). Black for ~75 s at the start: the game compiles its shaders with `d3dcompiler_43` on one thread, slowed by FEX CUSTOM-1 (full SMC checks) |
| Bishoujo Mangekyou | QLIE | Hung in its first window on WoWBox64 0.4.4 and before, works with the owner's 0.4.5 build (2026-12-25). Likely cause: preset values never reached the emulator, x87 ran in float and a timer loop never ended. Fixed in the app and in 0.4.5-vn; not re-tested on the phone yet 2026-12-25: works on the owner's 0.4.5 build incl. movie. |
| Cartagra | Unity 4.5 (Mono, 32-bit), own movie playback | Works without problems (owner, 2026-12-25). One freeze in a test mode run with VN full debug on: WoWBox64 can leave its own locks held by a suspended thread (reproduced with `tools/vnlab/wowbox64/suspend.c`; fixed by patches 0008/0009 of 0.4.5-vn, APK >= 107) |
| The Most Forbidden Love in the World | AdvHD 1.9.2.5, D3D11 | Crashed or hung after about 50 s (owner, builds 123/124): 32-bit address space used up. Cause: `vcomp140.dll` starts its workers with an empty group affinity mask, Wine lost each thread's 4 MB stack. Fixed by `kernelbase/0001` (lab: x86 and ARM64 Wine with WoWBox64); not yet run on the phone |
| Tomoyo After | (Visual Art's) | Runs on FEXCore (owner, 2026-12-25) |
| Chrono Clock (`cmvs64.exe`) | CMVS | Works on FEXCore up to the story (owner, 2026-12-25); the 32-bit exe crashes, see Open work |
| Evenicle, KoiChoco, Ambition | AliceSoft, Unity, various | Work, the first two incl. movie (owner's test run, 2026-12-25) |
| Hanachirasu | Nitro+ N2System, windowed GDI | Runs at 66 fps. Buttons reacted late; works with `WINEESYNC=0` (owner, 2026-12-26). Automatic since builds 119/120 (that part not yet run on a phone) |
| Aiyoku no Eustia | BGI 1.520, exe wrapped in Themida (says so in its debug output) | **Starts now (owner, 2026-12-26; build and emulator not stated).** Before: FEX fails right at the start; WoWBox64 0.4.5-vn (build of 23 Dec, before patches 0005-0007) runs busy for 110 s, then a legal write into its own code section is reported as an access violation. The matching general emulator bug is fixed by patch 0010 (found with our own programs; the protection itself is not touched): try APK 109/110 on 0.4.5-vn, not proven to be the only cause |
| Daitoshokan no Hitsujikai (copy with changed `BGI.exe` + `kDays.dll`) | BGI 1.566, wrapped exe | **Starts now (owner, 2026-12-26; which copy, build and emulator not stated).** Before, as a black box 2026-12-25: starts on x86 Wine; on ARM a general WoWBox64 bug (patch 0010) crashes it, and past that the protector asks for the original disc. Not pursued beyond that; an original disc or an edition without disc check is needed |
| AIR (Steam, 64-bit) | engine-internal movie decode under FEX | Runs great with the FEX **Performance** preset (owner, 2026-12-03); the cutscene lag was the default FEX preset (TSO on) plus debug logging, not Wine/X++. Earlier startup failure came from a third-party `WINMM.dll` hook in the game folder |

Work branches: the old feature/compat branches are merged or stale. Active integration is local
`experimental`; new work uses `agent/<topic>` branches per `AGENTS.md` and
`project-management/AGENT_BRIEFING.md`. Media/Wine work and app features are separate work
packets merged by the orchestrator.

## Open work

- [ ] **2027-01-02 batch (pushed to `origin/experimental`; suite changes on suite `experimental`; no device test yet).** Branch adds: switch-gated Termux automation CLI (`app/src/main/java/com/winlator/cmod/cli/`, `tools/agent/vncli.py`, `docs/TERMUX_CLI.md`; 11 host tests pass), streaming log digest (`tools/agent/vnlog.py`, `docs/LOG_TRIAGE.md`), 125-game 5-batch queue (`docs/TEST_QUEUE.md` / `docs/test-queue.json`), and workflow skills (`.opencode/skills/`). Local suite `main` adds: movie detection overhaul + 60 s minimum test time when an opening/story movie comes early, adaptive skip ladder (Ctrl → game SKIP button → clicks → Enter/Space, read-only Ctrl fallback, learned mode), picture-button choices + wider hover/grid/staggered/vertical layouts, and unattended CLI-run pickup (`cli-request.json` → `CliRun`). `SuiteApi.kt` unchanged (`VERSION = 1`). **Needs:** (a) APK build (CLI switch/service; builds only when owner asks); (b) new suite package from local suite `main` (CI release); (c) phone check: Settings → Logs switch ON → `python3 tools/agent/vncli.py ping|help|settings get`; `suite start --games ...` with 2–3 games → `suite wait` / `suite pull` / `logs pull`; toggle OFF must close port and remove `cli.json`; (d) one suite run verifying movie detection (log/file/picture), opening movie → ≥1 min test + continues to title/story, Ctrl-less engine fallback, image choice buttons, and no stray clicks on save/load grids (see branch notes in `project-management/TEST_RUNS.md`). Local checks: `check-local` PASS; app `TermuxCliCoreTest` 11/11 PASS; suite host tests 190 pass / 5 skipped / 45 fail all from the proot Robolectric/conscrypt host limitation (32 baseline + 13 new `CliRunTest`; full-suite CI still required).
- [ ] **Owner: The Most Forbidden Love in the World** after Settings → "Update Wine patches…" (patch set of 2026-12-29 or later; works in app builds 123/124 too).
- [ ] Owner (first app build after 2026-12-29): the emulator and version rows of container and shortcut settings are there at once; "Update Wine patches, WoWBox64…" names both results.
- Owner, builds 123/124: the EAccessViolation of a Delphi game and the hang of a Unity VN are gone on 0.4.5-vn (patches 0021-0031).
- WoWBox64 hang with exceptions in several threads: **fixed by patch 0030**, confirmed on real ARM (lab run 24, 6 machines: 6 hangs in 216 processes without it, 0 in 216 with it;
      its first version gave stale registers in 29 of 72 `suspend` processes, the merged one in 0 of 72). Open: a rarer hang at HLT, seen twice, only under qemu.
- [ ] Owner: "Last start" on the game page after a failed start: does it show the right ending and reasons, and nothing after a normal session? Tests that draw with Compose call `ComposeQueue.wake()` first.
- [ ] Owner: audit 3 (`tools/vnlab/research/night/audit3.md`, lab only): `winmm/0005` (waveOut position no longer 100 ms ahead: lip sync, voice-timed text)
      and `winegstreamer/0020` (XviD/MJPEG AVI now drawn as RGB32 with GDI). Also a game with xWMA voices/music (XAudio2 or XACT): line ends no longer cut
      (`xaudio2_7/0002`; lab only).
- [ ] WoWBox64 random x86 tests (`fuzz.c`): all 31 patches confirmed on real ARM (run 25, six machines, speed as before; only the known `cpu.cvt`, `x87_float24`, `x87_tbyte`, one `faultregs` line and smc `output` differ). Left open on purpose (owner: no new ones): x87/SSE float differences, no thread or page-crossing tests, one qemu loader SIGSEGV without output (`tools/vnlab/wowbox64/README.md`).
- [ ] Owner (build 119/120 or later): a game that repeats short sounds quickly (clicks, voices) and one with CD music: `dsound/0002` (a sound restarted just as it ended stayed silent in 1 of 4 cases,
      our own `dsound/0001`), `mcicda/0003` (last 0.16 s of a track). Recordings against vanilla: `tools/vnlab/research/night/sound-check.md`; the phone's sound output is not in the lab.
- [ ] Owner: a game that plays its sound or voices with MCI `waveaudio` and stops/pauses them (`mciwave/0001`, lab only; `mciwave.dll` is new in the patch set).
- [ ] **Owner: Majikoi's opening and another movie game once more** (`quartz/0032`: calls that move or show the movie window wait for it again, at most 200 ms once; a stuck
      window thread was tested in the lab only). Audit of our own patches against vanilla Wine with open notes: `tools/vnlab/research/night/patch-audit.md`.
- [ ] Owner (APK 113 or later): a CatSystem2 game with a WebM opening, and a windowed DirectDraw game (`ddraw/0003`, `quartz/0030`; lab only, see
      `tools/vnlab/research/night/regress-112.md`). Before `ddraw/0003`, frames drawn through a clipper on another window than the cooperative one were lost.
- **Test suite and compatibility list live in their own repositories** (2026-12-24). `krulAfryki/VNlator-Test-Suite`: all suite code, built there, published as release `suite-latest`,
      downloaded by the app (Settings). `krulAfryki/VNlator-Compatibility-list`: `tested.json`, read by every phone without a key, written only from the owner's phone with a
      fine-grained GitHub token for that repository (`testlab/CompatOwner.kt`, `CompatPublisher.kt`, `CompatList.kt`, `ui/settings/CompatListRow.kt`; stored encrypted, never in the
      repo or a log). `suite/SuiteApi.kt` must be the same file in both repositories. Branch `compat-data` is only read by builds up to 86.
- **Reference runs on real Windows** (GitHub runner, `.github/workflows/windows-reference.yml` and `tools/winref/`, only on `experimental`; pushes with `[probes]` run just the
      small probes): what Windows does, next to our patched Wine. Results and open differences: `tools/vnlab/research/night/windows-diff.md`. Check a doubtful patch there first.
- [ ] **Owner: Cartagra (Unity 4.5), which froze once in a test run** (`RtlpWaitForCriticalSection` in `wowbox64.dll`): run it on **0.4.5-vn** (patches 0008/0009: Mono's
      collector stops threads; stock 0.4.4 has the same deadlock). Test `tools/vnlab/wowbox64/suspend.c`: 108 of 108 runs pass on real ARM machines (stock: none); not run on a phone.
- [ ] **Owner: WoWBox64 check (APK 113 or later, all 16 patches).** Bishoujo Mangekyou on the default (0.4.4) and on 0.4.5-vn, one movie game, and the speed of a heavy scene: "Performance (TSO)" really orders
      memory on 0.4.5-vn only, and only when the phone does it cheaply: send a log, the line `x86 memory order:` tells. If My Heart Had Wings again on WoWBox64: its random start hang fits the missing ordering.
      0.4.5-vn becomes the default when that looks good.
- [ ] Owner: text of games that ask for a missing font (APK after 87) is now smaller and in another face than before in some games; tell us if one looks worse.
- [ ] **HUD crash on build 86 (owner, 2026-12-24): cause not found.** No HUD Java/JNI code changed between builds 82 and 86, and switching it on/off with every preset
      does not fail in unit tests. HUD failures from Java now switch the HUD off and log `[hud]` with the stack trace. Two native suspects are defused: no second Vulkan instance during a game (`GPUInformation.getSystemRenderer`), and the KGSL load reader stays off
      after a native crash within 20 s of its start. `core/CrashReports.kt` keeps Java crashes and Android's own crash records in `logs/app-crashes` (in "Share logs"). If it dies again: ask for that,
      the way it was switched on (sidebar or saved for the start), Classic or Modern, and the display server.
- [ ] **Owner: check the night's patches** with `tools/vnlab/research/night/test-list.md` (10 short tests first). Most at risk: sound (new dsound/FAudio), movies (quartz), a 32-bit game that
      dislikes 4 GB addresses. The test mode can do most of it alone.
- The night's experimental jobs (DXVK shader cache, text log, reading gestures, Windows reference run) are merged into `experimental`; list in `project-management/EXPERIMENTAL.md` there. None is confirmed on a phone.
- [ ] **Owner: second run of the test suite** (app >= 87 + suite >= 1). Check: download in Settings; pointer and yellow cross meet on the button (Evenicle); Start of If My Heart Had
      Wings and a vertical menu (Hanachirasu); a crashing game (Chrono Clock) ends after some seconds; "Mouse" gives the pointer to the user; list token is accepted and "Mark" commits.
- [ ] **Chrono Clock (CMVS, `cmvs32.exe`)**: crashes with the original and the patched exe, WoWBox64 and FEXCore, DXVK and WineD3D: read of 0x11B at 0x406AC6, ~10 ms after the first
      window. In two logs the line before is the font request for MS Gothic. Unproven leads: font setup, or `cmvs.cfg` of another PC (asks for 2048x1152). Next: test with `cmvs.cfg` renamed.
- Compatibility research (2026-12-22/23, historical branch `ccr-abf9c2bb-2ys1tw`): engine map and state of the VNDB top 300 in `tools/vnlab/research/top300/README.md`,
      movies/GDI+/sound in `research/deep/`, copy protection in `research/drm/`, X++ in `research/xpp-lab.md`, ideas in `research/swarm/README.md`.
      Every never-run engine with a free trial now reaches its story text in the lab. **Waits for the owner:** general Wine fixes that let
      Soft-Denchi's own runtime start (`research/drm/01-soft-denchi.md`; not built, not shipped).
- [ ] Owner: Kamidori from the installed game folder; movies: Danganronpa 1, The Nonary Games, Riddle Joker or Café Stella (suggested 2026-12-23).
- [ ] **Owner: phone test of the December 2026 sweep** (historical branch `ccr-abf9c2bb-2ys1tw`, state and decisions in
      `project-management/SWEEP_2026-12.md`). First owner results (2026-12-23): Kara no Shoujo, Ever17, Grisaia and Subahibi work; the rest is untested on a device. The log line `[patches]` shows which patch set is active.
      Title list with what each one proves: end of `project-management/SWEEP_2026-12.md`. Groups:
      1. Start: containers and desktop open (64-bit patch DLLs are new), `[patches]` line without FAILED, first start of old containers.
      2. Movies: WA2, Majikoi, Ever17, Senren＊Banka, Sabbat, IMHHW (loops); colours of a Yuzusoft movie; a Unity VN with a movie.
      3. Sound: MIDI or DirectMusic game, music of a mixed-mode CD, sound after switching apps or unplugging headphones.
      4. X++ drawing: Grisaia CGs and settings page, windowed 1280x720 game (larger screen offered), Fit game window, brushes and borders.
      5. Tools: type Japanese text, screenshot, game clipboard, share logs, Back/Exit question, picture-in-picture, 60 Hz request.
      6. Library: add all games of a folder, Japanese .zip/.7z, engine line, save backup and restore, disc mounted while a game runs.
      0. New 2026-12-23: Akatsuki no Goei Trinity without a wrapper: after about half a minute on the black window the popup "DirectDraw problem?" lets
         you pick a wrapper. Working DirectDraw games (Ever17, WA2, Majikoi) must not show it. All popups have the app's design, Back closes them.
      7. WoWBox64 0.4.5-vn on a packed or crashing game (start help offers it): becomes the default if nothing gets worse.
- [ ] Owner (library batch, `core/{VnEngine,GameScanner,ShortcutCreator,GameArchiveImport}.kt`, `ui/filemanager/GameAdd*.kt`): in the File
      Manager try the add-all button on a folder of games, "Extract here (Japanese names)" on a Japanese zip (names readable, game starts),
      adding the same exe twice (settings kept), the "Engine:" line on a game page, and Settings in the VNDB tab "Look up new games"
      (on by default since 2026-12-25). Host unit tests pass; nothing was run on a device.
- Stub pass: `IMediaSeeking::SetRate` works since `winegstreamer/0015` + `quartz/0020` (sample times are divided by the rate; pitch changes with the
      speed). Still stubs: IVideoFrameStep (CanStep E_NOTIMPL), IMediaDet::GetBitmapBits. AVI with MS Video 1, Indeo, MS RLE and PNG plays since
      `winegstreamer/0013-0014`; UtVideo, zlib and raw YUV9 AVI still show no picture. `quartz/0019`: Stop then Run resumes at the stop point like Windows.
      Lab: the default renderer hung in 1 of 60 (before) and 2 of 60 (after) runs, cause unknown.
- [ ] Lab sweep 2026-12-18 (reports in `tools/vnlab/research/trials/`, research in `tools/vnlab/research/0*.md`, 54 verified trial URLs in `03-new-trials.json`): Artemis (Harmonica no Yoru), QLIE (Osanazuma), Softpal (Chinkamo), CMVS, BGI (Kudan no Folklore), Siglus, KiriKiri all start with correct Japanese text; **no new Wine bug found**. Findings: (1) **lab input artifact**: instant xdotool clicks are missed by engines that poll the button once per frame (looked like 'Softpal ignores input'); `run.sh` click/press now hover + hold 150 ms (`clickfast` = old). (2) QLIE needs a desktop >= 1024x768 (Wine hides modes taller than the desktop; default container is 1280x720, owner keeps it): set the container screen to 1366x768+ for such games. (3) zip entries with cp932 names must be re-decoded (`name.encode('cp437').decode('cp932')`), raw cp932 file names are unopenable by Wine. (4) BGI retail trial needs its `Setup.exe` (BGI.exe alone exits). (5) Lab movies through the game's own texture renderer / krmovie VMR9 look black on llvmpipe (BGI logo.mpg, Chiikano op wmv) although the same engines play on the phone: lab cannot judge presentation. (6) App: taps now hold the left/right button 90 ms (was 30) for engines that poll. CMVS (Nora to Oujo 2 trial, 1.15 GB; the 60 MB 'teaser' is only an mp4): works in ja locale incl. CG scenes, but the default en_US locale fails at start (`loadLabel script.dat Invalid argument`, exit 34): check on the phone that `[locale] Japanese program` is logged for its exe; it loads `plugin/TheoraLib.dll` (own Theora movie path). Unverified: movies of Chiikano/Kudan, Daitoshokan official trial (download throttled, partial `/opt/vnlab/dl/bgi_daitosho/trial.zip`).

- [ ] Owner (APK from 2026-12-16 build): (1) affinity: shortcut with own CPUs 3,4,5 → task manager dialog should show only those, log has `[vnsched] affinity set ...`; (2) VN Probe shortcuts gone from desktop, toggle in Settings → Logs; (3) VN full debug log has `[vndebug]` header + FEX/Box64/DXVK lines; (4) Experimental → Device simulation: core/CPU%/RAM limits visible in perf log/`[vnsched]`, import a profile. Nothing was built or run on a device when written; fix compile errors first if CI fails.

- [ ] Owner (APK after 2026-12-13 noexec patch, VN debug on): IMHHW RE_EN start; Yume Miru "registry error" (log now has `reg` lookups);
      G-senjou movie (log shows why krmovie.dll does not load; also check `plugin\krmovie.dll` or `krmovie.dll` next to the exe exists).
      Sharin no Kuni works with a DirectDraw wrapper; ef works on FEX, crashed sometimes on WoWBox64 (no log yet).


- [ ] Owner: Ever17 movies with builtin quartz after `winegstreamer/0002` (should be 30 fps like native). Earlier: Ever17 with patch set 47 (quartz/0004, gdi32/0002): builtin DirectShow + DDraw wrapper dd7to9 or d7vk → movies visible and smooth? Text in MS Gothic (IPAGothic) without a missing-font toast? Also re-check WA2/Majikoi movies (same VMR7 presenter). Game font picker lists container fonts only on APK ≥ 48.

- [x] `wine-patches/gdi32/0001` (per-game font scale/face + missing-font report, originally from the old features branch) is in the tree. Keep `gdi32` in `MODULES` so a Wine-patch publish does not drop it.
- [ ] Owner: build ≥ 42 APK reinstalls the system files on first start (ImageFS v23); containers should boot again.
- Alpha prep (2026-12-05, this branch): VN defaults + slim APK + store removal pushed; owner to verify a fresh install (new ImageFS/Wine archives only reach a phone on a fresh install or ImageFS reinstall) and that the library/settings work without stores. Build 41 APK: 433 MB (ImageFS 96, Wine 82, container pattern 40, d3d components 31, Zink 17). Next size candidates: dex is ~70 MB unminified (classes.dex 42 MB; material-icons-extended etc.): R8 for debug needs keep rules for JNI/Gson/Retrofit classes and a device test; then OpenXR (Quest VR), LSFG, old DXVK 1.10.3/VKD3D 2.8/nglide assets.
- [ ] Owner: Muv-Luv on the next APK should offer "Install & close" for the Visual C++ 2015-2022
      runtime; then start it again.
- [x] MF/EVR colour bugs: fixed 2026-12-22 (`evr/0003`, `mfplat/0002`; lab with DXVK 2.3.1), owner to confirm on the phone. History: (1) MF source reader RGB32 output inherited the YUV
      source's `MF_MT_DEFAULT_STRIDE` (640 instead of 2560; pixels fine, readers walked a quarter pitch) → `mfreadwrite/0001`.
      (2) EVR `GetCurrentImage` `96571b` = **DXVK < 3.2** YUY2→RGB shader with integer-divided BT.601 coefficients (R=Y'+V', G=Y',
      B=Y'+2U'); fixed upstream in DXVK 3.2. Wine topology picks YUY2 for the EVR, so MF movies (Senren＊Banka) on DXVK 2.7.1 may
      have slightly wrong colours. Decision pending: offer/default DXVK ≥ 3.2 for MF games, or patch that shader (Grisaia works on 2.7.1).
      (3) AVI XviD/MJPEG to RGB32: `msrle32/0001` + narrowed `winegstreamer/0006` (see lab conformance item). Owner: VNprobe `mf.decode.*`,
      `ds.decode.xvid_mp3.avi`/`mjpeg_pcm.avi` should pass (ds.decode now logs `sub= bpp= sizeImage=`).

- [ ] Owner to test: Sabbat cutscene (white rectangle gone?), WA2 mouse with debug toggle off.
- [ ] Owner to test WA2 movie CPU/power/mouse with the alias path: VN debug OFF, Performance
      log ON; then the same with Box64 preset Intermediate and Performance. Read `[vnperf]` lines.
- [ ] Owner to test Grisaia at 1080p (static CG fps) and send a `+font,+dialog` log of its settings dialog.
- [ ] Owner to test Grisaia 1080p (dirty-row uploads).
- [ ] Java X server lacks the readback, alias, paint-through, pixmap-frame and dirty-row fixes.
- [ ] Owner: Kanon on APK ≥ 61 (ntdll LC_ALL patch): log should show `[locale] Japanese program`, no Font setup box, Japanese dialog text.
      Check that Steam/English releases already working (Sabbat, Senren, Summer Pockets, ATRI, Fureraba…) did not switch
      their text language because of the Japanese locale; if one did, set English in its shortcut (or we add exceptions).
- [ ] Grisaia settings dialog overflow: likely font metrics; the features branch maps JP UI fonts
      to Noto CJK (larger metrics), check together after its merge.
- [ ] Owner: a game that asks for a missing Windows component: the dialog names it, Install works (MFC 2005/2008, mfc42.dll first). Catalog (external) still lacks a real 2012 x86 installer and an installable VB6; codec failures are not detected (`tools/vnlab/research/05-dll-audit.md`).
- [ ] Owner: 64-bit DLLs (first time in an APK): containers and desktop start, `[patches]` without failures, a 64-bit game with a movie and Fate/hollow ataraxia still run. Undo: publish a set without them.
- [ ] New HUD (2026-12-23, historical branch `ccr-abf9c2bb-2ys1tw`): the owner approved the pictures; it runs on the phone (build 82). Still to compare:
      FPS with a known game (60 fps title, 30 fps movie, Grisaia CG), and check that the DRAW and FILM lines name the right thing.
- [ ] Possible: upstream the Wine patches.
- Ever17 Himmel "fit font was not found" popup: **owner decision (2026-12-08): leave it, click OK.** The game then uses its own text renderer, which looks right. The Consolas replacement and `gdi32/0003`/`0005` were reverted (per-font metric fixes do not scale across VNs).
- [ ] Owner: virtual CD drives (sidebar → Disc drive): School Days: disc 1 in E:, run the installer, at "Please insert Disk 2" tap "Put in E:" on disc 2, then OK (link-only swap, no mountmgr redefine). If an installer checks the volume label, it needs a mountmgr label refresh (64-bit `mountmgr.sys`, arm64ec build not set up).
- [ ] Source audit: quartz `put_FullScreenMode` implemented (`quartz/0006`, VMR7/VMR9/old renderer: borderless owned topmost popup); device results of VNprobe `ds.play.fullscreen.*` and `ds.amstream.ddraw.*` pending. amstream's DirectDraw-stream flow (the one VNs use) already works in 11.9. `IVideoFrameStep` still stubbed.
- Lab conformance run (2026-12-15): our patches failed Wine tests that pass on vanilla 11.9; **fixed** (quartz/qasf/winmm/msvfw32/
  msrle32/avifil32/amstream tests 0 fails, qasf 1 Windows-correct todo). quartz/0004 keeps vanilla QueryAccept, VMR7 windowed connect
  prefers RGB32 when upstream offers it; quartz/0002 updates the default destination rect on the async path; quartz/0006 full screen
  lives in the filter graph's IVideoWindow (renderers return E_NOTIMPL like native); qasf/0001 starts per-stream threads only when
  downstream Receive can block (renderers do → WA2 kept); winegstreamer/0006 only for compressed AVI streams. **The "AVI Decompressor
  RGB24-sized samples" bug was msrle32 copying RGB24 into RGB32 with memcpy** → `msrle32/0001` (depth conversion). Owner: re-check
  Ever17/Majikoi/WA2 movies after this set.
- [ ] Lab swarm stopped 2026-12-15 (hourly task disabled). Trials left: anemoi OP movie, remaining engines in `tools/vnlab/catalog.md`.
      Lab passes: Yakimochi Stream (krmovie Buffer Renderer, 29.94 fps), maukoro (AdvHD), Tri Anthology (NScripter), Hoshimemo (FVP, owner
      confirmed on device). **Found, not fixed (not reproduced 2026-12-22 in a virtual desktop: 1:1 picture, exact clicks, `research/swarm/04`):** fullscreen display mode smaller than the desktop (1280x720 on 1600x900) stretches the
      picture but mouse coordinates are not scaled (winex11 unix side; repro `/opt/vnlab/var/t-src/modeclick.c`). Workaround: container
      screen = game resolution.
- [x] Closed 2026-12-23 (owner: a wrapper is fine; the app now notices the hang and offers one, `DDrawWatch`). Akatsuki no Goei Trinity CE (KiriKiri 2: sys.tpm + layerEx*/windowEx plugins; 2026-12-15 logs, 5 runs): **works perfectly incl.
      movies with DirectDraw wrapper cnc-ddraw or dd7to9** (owner); builtin ddraw and other wrappers that forward to it (`ddraw_.dll`
      → builtin) show the window with its menu bar and a black client, FPS 0. Not a crash: the game's main thread hangs (0% CPU, no
      more log lines) inside `SetWindowPos` of its 1280x701 drawing child (style 0x56000000) while switching to borderless full screen
      (toplevel style 0x96080000), right after `move_window_bits`; the wined3d CS thread's last line is a client-surface geometry update
      of the toplevel. Lab (krkr.exe 2.32 `-drawer=dd`, windowed and `fullScreen=true`) does not reproduce. Next: `+ddraw,+d3d,+win,+seh`
      log of the hang, or reproduce the windowEx-style menu removal + child resize in the lab; check whether `ddraw/0001` (present per
      primary write) is involved. Until then: use dd7to9/cnc-ddraw for this game. **Lab 2026-12-20 (agent aka-, branch worktree-agent-ac461e2b5118131ca): NOT reproduced.** Reproducer `tools/vnlab/repro/aka-ddraw-switch.c` (mingw i686; args: `top` swapchain on toplevel, `xthread`, `pump` owner message loop, `offset` toplevel at 100,60, `gdi` GDI StretchBlt from presenter) runs 1296x839 windowed → SetMenu(NULL) + style 0x96080000 + toplevel 1280x720 + child 1280x720, presenter Blt every 8 ms, 7 variants x 1 run each, all exit 0 with ~1100-1350 presented frames, no stall (builtin ddraw, patched ddraw/0001 present path active: `ddraw_surface_present_primary` traced). KiriKiri probe `tools/vnlab/repro/aka-krkr-borderless.tjs` (borderStyle=bsNone + setPos(0,0)+setInnerSize(1280,720) on `-drawer=dd`) finished cleanly; the border change is only inferred from a 1292x732 resize, not confirmed. Lead, unverified: `win32u` `update_client_surfaces` (under win32u `surfaces_lock`) calls winex11 `client_surface_update_geometry`, which takes the global `win_data_mutex` (`get_win_data`); `client_surface_update` (CS-thread present/swap) takes the same two locks in the same order, so the cycle needs a third lock holder. 2026-12-23: also not reproduced on X++ in the lab (`xpp.sh`, 12 variants, GLX and EGL, all exit 0). Next: a `+ddraw,+d3d,+win,+seh` log of the phone hang.
- [ ] Daitoshokan no Hitsujikai (BGI, Japanese release from an abandonware site + `kDays.dll` next to `BGI.exe`; 2026-12-15, 10 logs):
      never shows a window. Right after `BGI.exe`/`kDays.dll` load (before any Win32 call): WoWBox64 spins at 100% forever (all presets,
      Box64 log adds nothing), FEXCore dies with `virtual_setup_exception stack overflow` in host code. Wine flags `BGI.exe` with
      "disabling no-exec" (unusual sections: packer/protection). Startup code breaks under emulation, not a Wine API gap. Runs with
      `BOX64_DYNAREC=0` crashed Winlator's `winhandler.exe` instead (game never launched). Owner will test other copies later.
      **2026-12-16, 3 more logs (FEX, FEX, WoWBox64; VN debug on):** identical in all three. Wine side is fine: BGI.exe loads, `kDays.dll`
      (native) loads as an import, user32/gdi32/ole32 initialise, fonts and the X11 driver config are read, then the main thread sits at
      99% CPU forever with no further Wine trace (no `err:`/`fixme:` from the game; no window ever created). Run 1 (FEX) died after ~6 s with
      `virtual_setup_exception stack overflow` on the 64-bit stack (0x100110000-0x10020fd20, sp 0x100110630, i.e. the full 1 MB used = runaway
      recursion while handling an exception); FEX run 2 and Box64 spun. **`kDays.dll` is not part of BGI: it is "Visual Art's Game Universal
      Cracker" (no-CD crack), packed with ACProtect** (public sandbox reports), i.e. an anti-debug packer (SEH/trap-flag/timing tricks) that is
      known to misbehave under emulators. Decision: do not chase it (reversing a protection packer is out of scope). Next data point is
      **engine vs crack**: run the official August web trial (`tools/vnlab/catalog.md`, BGI row) or a copy with the original `BGI.exe`
      and no `kDays.dll` under FEX and WoWBox64; if the trial starts, the engine is fine and only this crack is incompatible.
      **2026-12-16 later:** FEX with full SMC checks (`CUSTOM-1`) still spins (same trace). Owner uploaded `BGI.exe` (5.18 MB) and `BGI.hvl`
      (header-only inspection): the exe is **packed and patched**, not a plain rip: sections `rjwkuulw`/`iemfacyk`x2 (random names), entry point in the
      last `iemfacyk`, an added `.detour` section and `.idata ` with `kDays.dll` injected as the 3rd import. `BGI.hvl` (BHV file list) names the retail
      set `BHVC.exe`, `BGI.exe`, `*.arc`, an ESU updater: so the owner's exe is not the retail one. Not pursued (protection packer). Needs an unpatched BGI.exe.
      **+seh log (19:22, FEX CUSTOM-1):** after `kDays.dll` DllMain and ole32 init the packed BGI.exe raises `EXCEPTION_PRIV_INSTRUCTION` at 0x9d30c9 and
      0x6346b9 (inside the packer's own section; its SEH handler at 0x9d30a5 returns ExceptionContinueExecution both times), then an AV writing 0x130000
      with esp=0x130004 (just above the stack top) and ebx=0x240c8b04 (4 code bytes), after which the SEH chain head is a handler at 0x0: Wine calls it, it
      faults (exec AV at 0), and the dispatch repeats forever (spin; FEX run 1: host-stack overflow in `virtual_setup_exception`). So the packer uses
      privileged-instruction exceptions as an anti-emulator/anti-debug check and its derived state is wrong under FEX/Box64. Finding which
      instruction/value differs needs the protector's decrypted code: not done (protection analysis). Possible generic hardening, not done: terminate the process
      instead of looping when a SEH handler address is invalid.
      **BHVC.exe (Buriko Hash Value Checker, 19:32/19:33 logs + screenshot):** runs fine on FEX and Box64 (plain console program, clean log): `BHVC.exe` OK,
      **`BGI.exe` ERROR** ("damaged file detected, reinstall the game"). Confirms the owner's `BGI.exe` is not the retail file (crack-patched, hash differs
      from `BGI.hvl`). Conclusion: engine/Wine/emulator are not the problem; this copy cannot work without an original `BGI.exe`. Closed unless a retail
      copy turns up. (Side note: the console window's Japanese text renders as garbled glyphs, cosmetic.)
- [ ] Compatibility swarm (2026-12-14, this branch, hourly scheduled continuation): Linux lab with our Wine 11.9 + patches (`tools/vnlab/`), Wine conformance tests for media DLLs (`todo_wine` = differs from Windows), per-engine call-sequence replication in VNprobe (`tools/vnprobe/engines/*.md`, `engine.<family>.*` tests), free/trial VN catalogue, MF colour bug.

## Crucial debug info for VN reports (checklist)

Ask for / look at these first: `[vndebug]` header (device, RAM, build, patch set, emulator, presets, screen, exe PE sections: random section names = packer/crack),
`[vnsched]` (affinity really applied, RAM ballast), `[vnperf]` (per-thread CPU, `config:`), `err:module`/`import_dll … not found` (missing redistributable),
`warn:module` (failed LoadLibrary of plugins such as krmovie.dll), `err:seh`/`EXCEPTION_*` + FEX/Box64 lines (emulator or protection), DXVK `info:`/`warn:` lines,
quartz/winegstreamer/mfplat traces for movies, `noexec filesystem?` (game on D:), locale line `[locale]`. Enable via Settings → Logs → VN full debug.
