# Compatibility research swarm, 2026-12-22

Ten research agents, one topic each. The main session checked the claims marked "checked" below. Lab and source work only:
nothing here ran on a phone. Labels in the files: **[tested]**, **[source]**, **[reported]**, **[guess]**.

| File | Topic |
|---|---|
| `01-console-ports.md` | PC ports: MAGES., Zero Escape, Utawarerumono, HuneX, Luca System |
| `02-unity.md` | Unity and its VideoPlayer |
| `03-cd-audio-midi.md` | CD music and MIDI in old games |
| `04-display-modes.md` | Mode list, full screen, mouse position |
| `05-fonts-text.md` | Japanese, Korean and Chinese fonts and their widths |
| `06-upstream-wine.md` | Wine bug reports and fixes after 11.9 |
| `07-emulators.md` | WoWBox64, FEXCore, packed programs |
| `08-web-doujin-engines.md` | TyranoScript, RPG Maker, Ren'Py, Wolf RPG, Flash, Director |
| `09-launchers-installers.md` | Installers, launchers, shop wrappers, patch DLLs |
| `10-movies.md` | Codec and container matrix, open DirectShow stubs |

## Fixed during this round (bugs of our own patches)

| Patch | Problem | State |
|---|---|---|
| `wine-patches/mfreadwrite/0003` | 32-bit asynchronous Media Foundation readers never got the end of the stream (last frame stays, no loop). Came with our `0002`. | checked: old build hangs, new build matches stock Wine |
| `wine-patches/winegstreamer/0012` | WMV read through the WM reader could loop forever after a seek. Came with our `0001`; stock Wine aborts at the same point. | checked with the reader directly; a DirectShow loop of the same clip did not hang even before |

Both bugs are in the patch set of `VNnlator-debug-76`. The fixes reach a phone with the next APK or patch-set build.

## Ranked: what to do next

**State 2026-12-23:** 1-13 are done (no. 7 as the selectable version 0.4.4-vn, no. 6 on by default for Unity games). No. 14 is not: games on
NW.js 0.50 run (`core/FontRegistry.kt` fixed their crash), newer NW.js and Electron versions still need the flags by hand (shortcut arguments).
Later findings are in `../top300/`, `../deep/`, `../drm/` and `../xpp-lab.md`.

Order = how many games it helps x how bad the problem is / work and risk.

| # | What | Effort | Risk | Evidence | File |
|---|---|---|---|---|---|
| 1 | Let game-folder `dinput8`, `dinput`, `xinput*` DLLs load (our registry override blocks them; the Steins;Gate family patches use `dinput8.dll`) | small | low | checked in source; tested in lab | 09 F3, 01 F1 |
| 2 | MIDI: SoundFont on by default, honour the shortcut's choice, copy it as `gm.dls` for DirectMusic, remove the timer that cuts held notes | small | low | off by default, shortcut value and timer checked in source; `gm.dls` tested in lab | 03 M1-M3 |
| 3 | Fonts: Ume instead of IPA for the MS Gothic family, own entry for MS UI Gothic (now about 15% too wide) | medium | medium: spacing changes in every GDI game | tested in lab | 05 F1-F2 |
| 4 | AVI with MS Video 1 or Indeo 3/4 plays sound only; PNG and MS RLE AVI can abort; msvidc32 swaps red and blue. | small | low; conformance tests still to run | MS Video 1 checked, rest tested by the agent | 10 no. 1-3 |
| 5 | Offer Mono and Gecko when a .NET or HTML launcher needs them (`MissingRuntime`) | small | low | tested in lab | 09 F5-F6 |
| 6 | Unity: `dxgi.customVendorId = 1002` as a per-game switch for black videos | small | unknown: needs a real game | parts tested in lab | 02 no. 3 |
| 7 | VNprobe `seh.*` tests, then our own WoWBox64 build with the write-fault check (0.4.4 retries a bad write forever) | medium | medium, needs the phone | retry loop checked in source | 07 no. 1-2 |
| 8 | After a hang or crash at start: offer the other emulator, then safer presets; suggest FEXCore for packed programs, Box64 Stability for installers | medium | low | source | 07 no. 4 |
| 9 | Say clearly that a 16-bit program cannot run; suggest a 1280x960 screen for QLIE; 60 fps cap advice for MAGES. games | small | none | tested / reported | 09 F1, 04 no. 1, 01 F2 |
| 10 | "Fit game window" for small full-screen games (640x480 on 1600x900) | small | low to medium | checked in source | 04 no. 3 |
| 11 | `IMediaSeeking::SetRate`: cause of the earlier regression found (sample times multiplied instead of divided) | medium | medium: the audio part is not written | tested by the agent, video only | 10 no. 7 |
| 12 | CD music for mounted `.cue/.bin` discs. | medium | low to medium | tested on a synthetic disc | 03 C1 |
| 13 | Upstream backports: quartz `e4b6e739`, mf/mfreadwrite `04fc97d0` + `524d234d`, mf `37fd158b` | small | low | source | 06 F3 |

| 14 | NW.js 0.75+ quits about 10 s after a video starts: `--disable-features=HardwareMediaKeyHandling,MediaSessionService --use-angle=d3d9`. Electron 38 is white: `--no-sandbox --use-angle=d3d9`. Show them as engine hints first, defaults only after a phone test (DXVK there, wined3d in the lab) | small | low as a hint | tested by the agent | 08 |

## Owner's decisions

- FEXCore instead of WoWBox64 as the default for 32-bit games in new containers (07 no. 5). Compare a few working games first.
- Font change (no. 3): it alters the look of games that are fine today. IPA could stay as a per-game choice.
- `--no-sandbox` for Electron games (no. 14) switches off Chromium's own protection; only as a visible choice.
- CD music (no. 12) only pays off with original CD games that use audio tracks.

## Not worth it or not possible

- RandR modes in X++: the runtime's `winex11.so` is built without RandR (checked). Gamma ramps fail for the same reason.
- 16-bit programs, EUDC characters, the negative `GetGlyphOutline` size, the delayed-free heap switch of Proton: need parts of Wine
  that we do not build.
- DXVK 3 or shared textures for Unity, wine-staging's larger sets, the new quartz colour converter: too large or missing libraries.
- Shop copy protection: only recognise it and say so; no workarounds.

## Corrections to older notes

- `docs/FINDINGS.md` says a full-screen mode smaller than the desktop is stretched with wrong mouse positions. In a virtual desktop the lab
  shows a 1:1 picture at the top left and exact clicks (04 no. 2). Retest before working on it.
- The default DXVK on Adreno is 2.3.1 (`core/DefaultVersion.java`), not 2.7.1.
- IPA fonts are not metric-compatible with MS PGothic and MS UI Gothic. A 100x100 dialog-unit box is 175x150 px, not about 150x150.

## Not covered

- Never run: RPG Maker 2000 to VX Ace, LiveMaker, Light.vn, GameMaker, Flash, Director, Java, Shiina Rio, System-NNN.
- InstallShield, Wise and Setup Factory installers; Proton's own patches; most shop wrappers.
- TyranoScript message text did not show in the lab; a real TyranoBuilder game is needed to judge it.
