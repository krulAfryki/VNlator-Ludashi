# 01 - Why Windows VNs break under Wine/Proton/Winlator: failure landscape

Date 2026-12-18. Method: ~8 web searches + 2 page fetches (WineHQ bug list, ProtonDB/Steam threads, learnjapanese.moe,
krkrwine README, itch.io JoiPlay threads) combined with the repo's own findings (docs/FINDINGS.md). **Limits:** search snippets
only; no bugzilla page was read in full; no Winlator/r/winlator/JoiPlay-specific source was reachable (only generic itch.io
comments). Claims marked **[own]** come from this repo's evidence or general knowledge and have no external URL.
Frequency numbers are rough judgement, not measured. Treat as a hypothesis list to be validated in the lab.

## 1. Taxonomy, ranked by (VNs affected x severity)

| Rank | Class | Affected share (est.) | Severity | General fix plausible? |
|---|---|---|---|---|
| 1 | Movie / codec / DirectShow / WMV / MPEG / MF | 40-60% of VNs have OP movie; broken => white/black screen, hang, no audio | high (hang) / medium (skip) | Yes, mostly done via Wine patches; keep adding |
| 2 | Locale / codepage / Shift-JIS / mojibake | ~60% of JP-only VNs need ja-JP ACP 932 | high (unreadable/wrong) | Yes (done: LC_ALL patch + auto detect) |
| 3 | Fonts (JP face names, metrics, missing glyphs) | ~50%; overflow layouts, squares | medium | Partly (metric-compatible fonts, FontSubstitutes; user font pack) |
| 4 | Legacy rendering: DirectDraw / D3D8 / D3D9 / GDI+child windows / present path | ~30% (2000-2012 engines) | high (black screen) | Yes, per path; wrappers (cnc-ddraw/dd7to9) as fallback |
| 5 | Fullscreen / display mode / DPI / window geometry / mouse scaling | ~25% | medium | Partly (X++ fit window; winex11 unix side not rebuildable) |
| 6 | Missing redistributables (vcrun/MFC/VB6/PhysX/xlive) | ~10-15% | high but easy | Yes (done: MissingRuntime) |
| 7 | Emulator-specific (x86 emulation: packers, anti-debug, SMC, TSO, mprotect/noexec) | ~5-10%, heavier on Android | high, hard | Partly; per-title emulator preset; generic hardening |
| 8 | DRM / copy protection / disc check / installer | ~10% older titles | high | Partly (virtual CD done); SafeDisc/StarForce/cracks no |
| 9 | Timing / performance (CPU-bound emulated code, frame pacing, core choice) | ~10-20% on phone | medium | Yes: affinity, presets (done in part) |
| 10 | Audio (DirectSound, DirectMusic/MIDI, ACM, XAudio) | ~5% | low-medium | Mostly fine per VNprobe |
| 11 | Filesystem (case, Japanese paths, save location, 8.3, noexec storage) | ~5-10% | medium | Yes (noexec patch done) |
| 12 | Input / IME / gamepad | ~3% | low | Low priority |

## 2. Per-class detail

### 2.1 Movies (rank 1)
- Symptoms: sound-only with white/black screen, hang at OP, no audio after, crash after video.
  Sources: Wine bug 55626 Azumanga Fighter "sound-only with white screen"
  https://list.winehq.org/hyperkitty/list/wine-bugs@list.winehq.org/thread/KAP5G5ONTWWK6CJYJGSQHEZRHMFPRRYB/ ;
  Wine bug 43367 Fruit of Grisaia crash/video issues https://list.winehq.org/archives/list/wine-bugs@list.winehq.org/thread/UZSZVJ7IOMHPT3ZTUWV5DWFUYHYWPG2R ;
  Wine bug 9127 "Games video movies are not playable" (KiriKiri, MPEG-1 system streams) https://www.winehq.org/pipermail/wine-bugs/2011-July/283249.html ;
  bug 40674 RenderFile WMV https://www.winehq.org/pipermail/wine-bugs/2016-May/443706.html.
- Root causes in Wine terms: incomplete quartz/qasf/wmvcore/MF/EVR/VMR implementations; GStreamer backend gaps; engine-specific
  call sequences (krmovie VMR9 renderless + allocator, MCI idioms, RenderFile + VMR7). Alcaro's krkrwine README: project existed
  because Wine/Proton lacked functionality for KiriKiri/BURIKO movies; says all pieces were since upstreamed
  https://github.com/Alcaro/krkrwine/blob/master/README.md (README gives no per-bug list).
- Community workarounds: winetricks wmp9/wmp11, quartz, lavfilters, ffdshow, K-Lite, mf-fix, Proton-GE; skip movies in settings.
  ProtonDB/Steam threads: https://www.gamenguides.com/nl/how-to-fix-opening-and-endings-movies-in-ginka-steam-deck ,
  https://www.protondb.com/app/2052410 , Zero Escape guide (lavfilters, reported "no sound" side effect)
  https://steamcommunity.com/sharedfiles/filedetails/?id=3081015374 . learnjapanese.moe states MF "not fully implemented in
  upstream Wine" and suggests mf-fix/K-Lite/wmp/lavfilters/ffdshow https://learnjapanese.moe/vn-linux .
  Caveat from a Grisaia report: LAVFilters fixed picture but lost sound and froze after the video (bug 43367 above).
- Our status: most engines replicated in lab (docs/FINDINGS.md). This is also our biggest lever; every engine family that
  plays movies needs a lab replication (see engines/*.md).
- General fix: yes, already the project's core approach (small patches in wine-patches/).

### 2.2 Locale / codepage (rank 2)
- Japanese ANSI (Shift-JIS) games call *A APIs; with ACP 1252 text is mojibake, font names don't match, file names fail.
  Sources: Wine bug 57540 SHIFT_JIS locale https://list.winehq.org/archives/list/wine-bugs@list.winehq.org/thread/YAENKOB5LO64OHOSVMAVNADFX7KY473V ;
  bug 49046 "Some japanese games won't work" (regression in 5.7) https://list.winehq.org/hyperkitty/list/wine-bugs@list.winehq.org/thread/HAZB5NRUMR37YMZTMQJF7GTER5UCDRNM/ ;
  bug 42606 locale corner cases, font charset follows system locale https://list.winehq.org/hyperkitty/list/wine-bugs@list.winehq.org/thread/JIFG5XN4WG3YCNBBIGZHXA45Z2QNU6JF/ ;
  Wine forum: LC_ALL=ja_JP.UTF-8 side effects on other games https://forum.winehq.org/viewtopic.php?p=127513 ;
  learnjapanese.moe: LC_ALL=ja_JP.UTF-8 + TZ=Asia/Tokyo, `chcp 65001` for batch files.
- Windows analogue: AppLocale/Locale Emulator or system locale = Japanese. Wine has no per-process ACP; community sets LC_ALL per game.
- Risk: English/Unicode releases break under ja-JP (docs/FINDINGS.md: IMHHW Steam crashes with Japanese locale). Detection heuristics needed
  (already: `JapaneseGame`). **Open question:** games that are ANSI but with Latin resources; games that check TZ (learnjapanese.moe says some do).
- General fix: done; remaining work = detection quality + per-game override UI.

### 2.3 Fonts (rank 3)
- Squares/missing glyphs without CJK fonts (e.g. https://list.winehq.org/archives/list/wine-bugs@list.winehq.org/message/BWEJKP4AT43VBPKVIP3ZOXHVS6RM4U2V ,
  bug 55132 JP text in settings utility https://list.winehq.org/archives/list/wine-bugs@list.winehq.org/thread/UWH5SMEB7734SMH6WRX64VY5THRIO22W);
  Wine bug reports recommend fonts-droid-fallback / noto-cjk / ipafont and sometimes FontReplacement registry keys.
- Metrics mismatch (proportional "MS Gothic" substitute, wider kana in MS UI Gothic -> clipped property sheets) **[own]** (CatSystem2, Grisaia).
- Community fix: copy real Windows JP fonts (msgothic.ttc, msmincho, meiryo, yu*) into prefix Fonts (learnjapanese.moe).
- Plausible general fix: ship metric-compatible fonts and FontSubstitutes for the standard ~10 JP names; offer the font pack importer (exists).
  Cannot legally bundle MS fonts.

### 2.4 Legacy rendering (rank 4)
- DirectDraw black screens and fullscreen-switch hangs: bug 59016 "Directdraw games get black screen"
  https://list.winehq.org/hyperkitty/list/wine-bugs@list.winehq.org/thread/IGQEHQ3VKLCHK52ESYVPQTYAEA2OYFZ7/ ;
  a VN-related fullscreen-blank report in the same search (Wine 7.0-rc5). Workarounds: cnc-ddraw (`WINEDLLOVERRIDES=ddraw=n,b`)
  https://github.com/vogonsorg/CnCNet-cnc-ddraw , `DirectDrawRenderer=gdi`, windowed mode, virtual desktop.
- Our own findings: windowed DirectDraw primary on EGL (minori), Akatsuki no Goei fullscreen hang, Ever17 -> several patches.
- D3D8/9 via DXVK/wined3d generally fine in VNprobe; issue is the presentation path (GDI + child window, offscreen children) **[own]**.
- General fix: partly; keep a wrapper list (cnc-ddraw, dd7to9, d7vk, dgVoodoo2 for DX8-era) as per-shortcut options, auto-pick heuristics.

### 2.5 Fullscreen / display mode (rank 5)
- Games set 640x480/800x600/1024x768 modes; Wine emulates modes, mouse/scale issues; windowed fixes it ("odd scaling, stretching, or mouse
  input: switch to windowed" - learnjapanese.moe). Our lab: fullscreen mode smaller than desktop does not scale mouse **[own]**; 1024x768 not offered **[own]**.
- General fix: X++ fit/crop (done); a mode-scaling fix needs winex11 unix-side rebuild (arm64ec not set up).

### 2.6 Missing redistributables (rank 6)
- MFC/VC++ (Muv-Luv), VB6, PhysX, xlive **[own]**; winetricks equivalents vcrun*, mfc*, vb6run. Done via MissingRuntime; extend the catalog (e.g. d3dx9_xx, d3dcompiler, xact, dotnet 2/4 for some tools, msxml, gdiplus).
- learnjapanese.moe: decline the installer's DirectX install step (can overwrite DLLs). Our installer-handling should do the same.

### 2.7 Emulator-specific (rank 7)
- Packers/anti-debug under FEX/Box64: Daitoshokan (ACProtect crack) **[own]**; WoWBox64 hangs IMHHW Steam **[own]**; noexec storage mprotect **[own]**.
  No external source found for Winlator/Box64 VN breakage (search returned nothing relevant). **Uncertain** how common beyond own logs.
- Suggested general approach: per-title emulator + preset database keyed by exe hash/engine, auto-fallback (FEX <-> WoWBox64) on crash/hang; ship
  presets ("Performance TSO" vs strong-mem) per engine.

### 2.8 DRM / discs / installers (rank 8)
- Wine devs: SafeDisc/StarForce/LaserLock read Windows internals and "Wine will NEVER match these" https://www.winehq.org/pipermail/wine-users/2010-December/083486.html ;
  CodeWeavers list: SecuROM 4.83 works, ProtectDISC/SafeDisc/StarForce not https://codeweavers.com/compatibility/crossover/copy-protection (flagged outdated).
  Most JP VNs use none of these; typical JP issues are no-CD cracks, CD-check for disc label, KEY NoDVD workaround (learnjapanese.moe), disc images (CDemu). Steam builds use Steam DRM/emulators.
- Our status: virtual CD done (volume label/serial limits). Packed/cracked exes (kDays/ACProtect) not fixable generally.

### 2.9 Timing / performance (rank 9)
- Phone-specific: emulated game thread bound; wrong cluster affinity; presets. Nitroplus games very slow under Proton with esync/fsync, fix = disable esync/fsync + xact
  (learnjapanese.moe); **uncertain** whether it applies (no esync on Android? **[own]** unknown). Worth a lab check of xact/xaudio for Nitroplus (Muramasa/Saya no Uta).

### 2.10-2.12 Audio, filesystem, input
- Audio: ACM/MIDI/DirectMusic fine in VNprobe **[own]**; verify winetricks `directmusic`, `xact`, `xaudio29` equivalents exist.
- Filesystem: case-insensitivity handled by Wine; Japanese paths in .bat need chcp 65001; "Game not installed" registry-dependent launchers (learnjapanese.moe); Android shared storage noexec (patched).
- JoiPlay/Winlator context: itch.io comments show users treating Winlator as the fallback when JoiPlay fails (https://itch.io/post/13735533 and neighbours; anecdotal, mostly RPG Maker/Ren'Py), so the Android VN audience's expectations are "Winlator = works if emulation OK".

## 3. winetricks / AppDB tricks and our single-runtime equivalent

| Trick | What it does / why | Equivalent for us |
|---|---|---|
| wmp9/wmp10/wmp11 | native wmvcore/wmp/quartz-codec DLLs so WMV/ASF play | Not needed if wmvcore/qasf work; WMV via winegstreamer+gst-libav. Keep wine patches; add MF/WMP conformance. Don't ship MS binaries |
| quartz (native) | Windows DirectShow graph; works but needs codec filters | Rejected (license); fix builtin quartz (done many patches) |
| lavfilters / ffdshow / K-Lite | DirectShow filters for MPEG/H.264/etc. registered so quartz finds decoders | Our builtin winegstreamer decoders cover MPEG1/2, WMV, H.264 via gst-libav. Verify engines that need *specific* filter GUIDs (krmovie, lavfilters-dependent graph building) |
| mf-fix / mf / xvid / allcodecs | MF + VfW codecs (Xvid, DivX, Cinepak) | VfW codec coverage: msvc/cvid done; consider bundling free Xvid/Huffyuv VfW (GPL, check) or map FOURCCs to avdec |
| cjkfonts / fakejapanese / fakejapanese_ipamona | CJK fonts + replacements | Done via IPA + Noto + user font pack; add MS UI Gothic/MS Gothic/Meiryo FontSubstitutes tuned for metrics |
| AppLocale / LC_ALL / TZ=Asia/Tokyo | system code page 932 | Done (LC_ALL + auto); consider optional TZ=Asia/Tokyo per game |
| vcrun6/2005-2022, mfc42/mfc140 | CRT/MFC | MissingRuntime catalog; pre-seed vc2005-2022 + mfc42 by default? (cost small) |
| d3dx9_*, d3dcompiler_43/47, d3dx10/11, xact, xaudio | D3D helper DLLs, audio | Check present in DXVK component package; xact for Nitroplus |
| directmusic, dsound(native) | MIDI/DM engines | Wine's builtin exists; verify BGM MIDI engines (VNprobe) |
| gdiplus, msxml, riched20, ie8/ie-embedded | UI of launchers/config tools | Launchers often use IE control/riched; test config tools of popular engines; builtin mshtml needs wine-gecko -> check bundled |
| dgvoodoo2 / cnc-ddraw / dd7to9 / d7vk | DirectDraw/D3D8 wrappers | Offer as per-shortcut toggle (cnc-ddraw, dd7to9 exist); autoselect on DDraw-fullscreen hang |
| win7/winxp version | version-gated games | Per-shortcut Windows version already? verify |
| csmt, esync, fsync flags | perf/hang toggles | Container options |
| CDemu / NoDVD | disc images, DRM | Virtual CD done |
| krkrwine | (Proton add-on) KiriKiri/BURIKO movies | Superseded by our patches (upstreamed in Wine per README) |

## 4. Top recommendations (what to test/fix first)
1. Build a **matrix of engines x features** (movie renderer path, locale, DDraw/D3D, fonts) and run lab/device tests per engine family; priority engines by VN share: KiriKiri/Z, Siglus/RealLive, CatSystem2, AdvHD, BGI, Majiro, Artemis, Softpal, QLIE, Malie, CMVS, NeXAS, Eushully, System4, YU-RIS, FVP, Ren'Py not needed.
2. **MF/EVR colour bugs** (open) and MF-based movies (Steam KiriKiri Z releases use MP4 via MF) - finish and verify on DXVK >= 3.2 decision.
3. **Locale detection robustness**: test English/Unicode Steam releases vs Japanese ANSI titles; add allow/deny list and visible per-game locale switch; check TZ-sensitive titles.
4. **JP font metric pack**: choose metric-compatible substitutes for MS Gothic/PGothic/UI Gothic/Mincho/Meiryo; test CatSystem2/Grisaia config dialogs.
5. **Auto-fallback emulator/preset policy** (FEX vs WoWBox64, TSO) keyed by exe fingerprint/engine, plus crash/hang detection to suggest alternate.
6. **DirectDraw path**: reproduce Akatsuki no Goei fullscreen hang in lab; ship cnc-ddraw/dd7to9 auto-selection for DDraw-fullscreen engines; test Wine bug 59016 pattern.
7. **Display mode / mouse scaling** with game mode smaller than desktop (winex11 unix side; needs arm64ec build pipeline or X++-side emulation of the mode).
8. **Redistributable catalog expansion** (vcrun all, mfc42, vb6, d3dx9 all, xact, dotnet where feasible) and a "decline DirectX installer" behaviour for installers.
9. **Installer/launcher compatibility**: many VNs arrive as installers with IE-based or MFC launchers; test top 20 installers/launchers (config tools, DirectX prompts, registry-based "not installed").
10. **Nitroplus / xact / esync check** and CPU-bound titles: validate affinity/preset defaults across several devices (lab simulation profiles).

## 5. Gaps in this research
- No primary data for Winlator/JoiPlay VN failures beyond anecdote; recommend mining r/winlator, Winlator GitHub issues, JoiPlay Discord, and VNDB "runs on" tags next.
- Frequencies are estimates. A scan of VNDB top-500 by engine + known-movie-API per engine would give hard numbers.
