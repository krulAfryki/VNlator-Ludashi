# Top 300: Key, BGI, NScripter and other classic engines (report 02, 2026-12-22)

Labels: **[tested]** lab (x86 Wine 11.9 + our patches, no GPU, no X++/emulator), **[source]**, **[reported]** (URL), **[guess]**.
Scope: 136 of the 514 titles. ProtonDB links are `protondb.com/app/<id>`, read from its public report dump.

## Summary
PENDING

## Engines
| Engine | Path (draw / movie / sound) | State on our app | Risks |
|---|---|---|---|
| BGI / Ethornell | D3D9 or DDraw; MPEG/WMV via DirectShow into own renderer; DirectSound | works (owner Subahibi, Fureraba, Making Lovers) [tested: Kudan trial] | trials/retail need `Setup.exe` first [tested]; old retail Alpha-ROM; lab cannot judge movies |
| SiglusEngine | D3D9; own `.omv` decoder, some `.wmv`; DirectSound | works (owner Hoshi Ori, Summer Pockets) [tested: SP trial] | picks a font by name, invisible text if missing [reported 897220] (we ship substitutes); `.wmv` games (anemoi) unverified, broken on some Wine builds [reported [lutris](https://forums.lutris.net/t/anemoi-siglusengine-wmv-videos-not-working-on-modern-wine/25994)]; DRM download editions |
| RealLive / AVG32 | GDI/DDraw; MPEG/AVI/WMV; DirectSound, CD audio on old CDs | works (owner Kanon) [tested: fan demo: title, font dialog, menu] | ANSI/SJIS: needs ja locale [reported 316720]; CLANNAD movies fail on Proton [reported 324160] |
| Luca System (Key HD) | D3D11/GL; own movie decode | works (owner AIR) | FEX Performance preset for AIR movies [owner] |
| NScripter / ONScripter | GDI or SDL; MCI/DirectShow or own decoders | works (owner Tsukihime) [tested: Tri Anthology] | ONScripter screen scaling is slow [owner] |
| Majiro | DDraw/D3D9; DirectShow | **never run** | free trial found (Sukisuki, 2 GB), not downloaded |
| YU-RIS | D3D9; MCI "MPEGVideo"; DirectSound | expected works [tested: SDK + `engine.yuris.*`] | several titles are 1024x768 |
| FVP (Favorite) | D3D9; MPEG/WMV DirectShow | works (owner Hoshimemo) [tested] | **crashes without ja locale** [reported 715580] (fix 1) |
| NeXAS | D3D9; DirectShow | works (owner Baldr Sky, Majikoi) | BALDR SKY save/pause menu crashes with DXVK, fine with WineD3D [reported 741140] |
| Malie | D3D9/DDraw; DirectShow | works (owner Dies irae) | Steam Dies irae does not start on Proton, MangaGamer copy does [reported 644540] |
| rUGP / AGES | D3D; own movie path | works (owner Muv-Luv) | needs vcredist 2022 + its registry (`.reg` import); Soft-Denchi on disc editions |
| adv32 (Circus) | DDraw/D3D; DirectShow | not run yet | DL editions PlayDRM |
| codeX RScript (Liar-soft) | DDraw/GDI; MPEG DirectShow; ACM Vorbis from game folder | works [tested: Kindred Spirits demo, Mizuchi] | none seen |
| Musica (minori) | DDraw/D3D; DirectShow WMV | BSF works [tested, `ddraw/0001`] | crash after the intro movie on some Proton builds [reported 315810, 2737970] |
| LiveMaker | GDI/DDraw; DirectShow audio/video; `live.dll` | works [tested: Shigatsu Youka] | full screen switches the mode to the game size |
| Lucifen, Ikura GDL, Family Adv, A98SYS | 1998-2010 DDraw/GDI, MCI | **never run** [guess: works] | disc protection on originals (Buddy, Ring Protect, SafeDisc) |

## Lab runs of this report
- **LiveMaker, Shigatsu Youka 2.0.0.4** (rank 11, freeware [freem](https://www.freem.ne.jp/win/game/19917)), ja: starts, Japanese text,
  clicks, the game's own save check across a restart, clean exit, full-screen item works (mode 960x540, picture 1:1 top-left;
  the app's small-mode zoom or Fit game window covers it). Movie not judged. Resources are Japanese (VERSION 0x411), so the app's
  locale detection picks ja [source + parsed exe]. Its English patch page says a non-Japanese locale gives a black screen.
- **codeX RScript, Kindred Spirits demo** (MangaGamer), en: title, text, options; voice through the game's `vorbis.acm`
  (`acmStreamOpen` OK). 800x600.
- **RealLive, Labirinto Branco fan demo** (PT-BR), ja: Inno installer, launcher, font dialog lists all MS names, title, menu.

## Fixes (size, risk)
1. **Japanese locale by engine** (small, low): FVP (`*.hcb`) with no locale set should start with ja, like the CMVS hint but
   automatic. `JapaneseGame` skips the folder rule for Steam copies, so an English FVP HD release likely starts en_US and crashes
   [reported + source; not reproduced yet].
2. **WineD3D advice for NeXAS crashes** (tiny, low): one line in the engine hint ("crash in save or pause menu: try WineD3D").
   [reported only; do not change the default].
3. **Disc protection message** (small, none): SafeDisc/SecuROM/Ring discs cannot run (no driver in Wine); say so by name.

## Phone tests (owner)
PENDING

## Titles
PENDING
