# VNDB top 300: what runs, what is unproven (2026-12-22)

`titles.tsv` holds the union of the top 300 by rating and the top 300 by votes (514 titles) with engines, resolutions and copy protection
from the VNDB dump. Five reports cover them. Labels: **[tested]** lab (x86 Wine 11.9 + our patches, no GPU, no phone), **[source]**,
**[reported]**, **[guess]**.

| File | Engines |
|---|---|
| `01-kirikiri.md` | KiriKiri 2 and Z (91 titles) |
| `02-key-bgi-nscripter.md` | BGI, Siglus, RealLive, NScripter, Majiro, YU-RIS, FVP, NeXAS, Malie, rUGP, adv32, codeX, minori, LiveMaker |
| `03-nitro-artemis-catsystem.md` | N2System, Diesel, Artemis, CatSystem2/3, AliceSoft, ExHibit, EntisGLS, System-NNN, ... |
| `04-unity-mages-ports.md` | Unity, MAGES., KID, AQUAPLUS, console ports |
| `05-unknown-and-protection.md` | titles without a known engine, one-off engines, copy protection, installers |

## Where we stand

Counted per title by its engine: "runs" means the engine was seen running, not this title.

| | 300 most voted | 300 best rated |
|---|---|---|
| engine runs on the owner's phone | about 165 | about 115 |
| engine ran in the lab only | about 60 | about 57 |
| Ren'Py, RPG Maker, Tyrano (other runners exist, out of scope) | 28 | 37 |
| engine never run by us | about 45 | about 73 |
| no Windows release | 1 | 17 |

So the 95 % goal is not proven. The largest unproven families are MAGES. (Steins;Gate 0, Chaos;Child), Spike Chunsoft and Zero Escape,
Capcom's D3D12 collections, Eushully, Flowers. Most have good Proton reports.

## Bugs found and fixed in this round

| Problem | Titles | Fix |
|---|---|---|
| Unity's VideoPlayer is black on DXVK and WineD3D (no shared texture) [tested with Unity 2022.3] | up to 63 | DXVK reports an AMD GPU for Unity games, `XServerDisplayActivity.prepareGameFiles`; shortcut extra `unityVideoFix=0` turns it off |
| Windowed 1280x720 game on the 1280x720 screen loses its bottom line or menu [tested] | every windowed 720p game | `user32/0002` + one-time offer of 1600x900 with "Fit game window" for that game |
| Freeze when a DirectShow graph is released (3 of 159 lab runs) [tested] | every game with DirectShow movies | `quartz/0021`: 0 of 293 |
| Stock WoWBox64 0.4.4 hangs when a program raises and handles its own exceptions [tested under qemu] | packed and protected exes | `0.4.4-vn`, second step of the start help |
| 64-bit programs had none of our Wine patches | KiriKiri Z (64-bit engine.exe), Unity, MAGES. ports | see `build-wine-patches-arm64ec.sh` |
| MS Video 1, Indeo, RLE, PNG AVI: sound only or crash [tested] | old AVI games | `winegstreamer/0013-0015`, `msvidc32/0001`, `quartz/0018` |
| MAGES. games run too fast above 60 fps [reported] | 10 | `DXVK_FRAME_RATE=60` for that engine unless a limit is set |
| FVP exits with an error box without the Japanese locale [tested] | 5 | locale chosen by engine (also CMVS) |
| Engines that need a mouse move before the click (LiveMaker) [tested] | Shigatsu Youka and others | direct touch moves the pointer 50 ms before the click |

| Movies on the phone's DXVK: wrong colours, slow 1080p (3 s clip took 12 s), VMR9/EVR ignored the movie rectangle [tested with DXVK 2.3.1] | every VMR9 and Media Foundation movie (Yuzusoft, KiriKiri Z) | `evr/0003-0005`, `quartz/0022-0023`, `mfplat/0002`, `winegstreamer/0016-0018` |
| GDI+ flow charts and gradients drawn wrong or not at all [tested] | engines that draw their UI with GDI+ | `gdiplus/0001-0002` |
| NW.js, Electron and Direct2D programs did not see the Japanese fonts; Chromium ended at the first unknown character [tested] | browser based VNs, some launchers | `core/FontRegistry.kt` |
| Translation patches that work as a proxy DLL (dinput8, version, winmm, d3d9...) were not loaded [tested] | CoZ patches, many fan translations | `core/PatchDlls.kt` |
| D3D12 off by default | Capcom collections, newer ports | `core/Direct3D12.kt`: on for RE Engine, offered for others |
| electron-builder installers and the DMM player ask PowerShell first and stopped [tested] | downloads with such an installer | `powershell/0001` |
| Sound plugin crashed the game after switching apps or unplugging headphones [source] | every game | `ALSAComponent.patchPlugin` |

## Cannot run (the app says so when the game does not start, `core/Protection.kt`)

- Soft-Denchi (106 releases): stops on stock Wine. Its own tool starts once three general Wine bugs are fixed (patches by fitudao3788);
  not tested further here and not shipped, the owner decides. See `../drm/01-soft-denchi.md`.
- SafeDisc, StarForce, Alpha-ROM, Ring Protect discs: need a Windows driver or the original disc.
- Steam copies with SteamStub: need the Steam client.
- PlayDRM (58): may work; not run with a bought title. DMM client: its player installs in the lab, games not tried. See `../drm/02-other-protections.md`.
A DRM-free, GOG, JAST, MangaGamer or DLsite edition is the way out in most cases.
