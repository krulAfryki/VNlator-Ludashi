# Engine matrix, free test material and test plan (research 03, 2026-12-18)

Scope: VN engines for Windows VNs 1995-2026; legitimately free/official material; test plan.
**Evidence levels.** *Measured* = fetched today (VNDB API counts, HEAD requests). *Knowledge* = from memory of engine
docs/community notes, **not re-verified here** (WineHQ AppDB/ProtonDB/Lutris could not be searched: the web search
tool returned nothing useful for JP engine names). Treat every "known Wine issue" cell as a lead to check in the lab,
not a finding. VNDB counts = Windows *releases* with that engine tag (a VN usually has several), queried 2026-12-18
via `api.vndb.org/kana/release` (`engine=`, `platform=win`); "free" = release flagged freeware (trials/demos included).

## 1. Engine matrix

Bits: 32 = i386 PE; "dx" = DirectX generation. Movie path abbreviations: DS = DirectShow (RenderFile or own graph),
MF = Media Foundation, own = in-engine decoder (no Windows media API), MCI, VfW = AVIFile/DrawDib.
"VNprobe" column: covered = replicated in `tools/vnprobe/engines` (see README), partial, **none**.

| Engine (VNDB tag) | Years | Bits | Graphics | Movie path | Audio | Protection / launcher | Locale | Wine/Android notes (knowledge unless marked) | VNDB win rel. (free) | VNprobe |
|---|---|---|---|---|---|---|---|---|---|---|
| KiriKiri 2 / Z ("KiriKiri") | 2000-now | 32 (Z has 64) | GDI/DDraw (2), D3D9 (Z, `-drawer`), OpenGL opt. | krmovie.dll DS (3 modes), Z: MF+EVR; some use `.wmv`/MPEG via `krmovie`, others Theora plugin | DirectSound, ogg/wav, wmp plugin | xp3 encryption plugins; Steam krkrsteam wrapper; some SafeDisc-free | JP often needs ja locale | Measured in this repo: dozens of fixes (krmovie, EVR, VMR9 renderless). Biggest family: most regressions show here first | 8580 (2721) | covered (`engine.krkr.*`) |
| SiglusEngine | 2005-now (Key/Visual Art's) | 32 | D3D9 (+GDI) | own `.omv` Theora-derived + some wmv | DirectSound, own ogg `.nwa/.ovk` | Visual Art's launcher, Steam | JP/EN builds | works (owner: Summer Pockets, Hoshi Ori). Trials exist (below) | 264 (74) | partial (D3D9 only) |
| RealLive | 2000-2010 (Key, VA, Sprite) | 32 | DDraw/GDI 8-16-32bpp, 800x600 | `.mpg`/`.avi` via DS/VfW; many ".g00" frames | DirectSound, nwa | SecuROM/SafeDisc on some retail | JP, strict cp932 | Kanon works; font/locale only | 248 (42) | none dedicated |
| AVG32 / SiglusEngine predecessors | 1998-2003 | 32 | DDraw 640x480 16bpp | AVI Cinepak/MPEG, CD-audio (MCI cdaudio) | MIDI/CD-DA/PCM | CD check | cp932 | **old-era**: CD-audio and 256-colour modes (see §4) | 7 AVG32 tag | none |
| CatSystem2 | 2005-now (Frontwing, Makura, Ensemble CS for Unity) | 32 | D3D9 + GDI hybrid | DS own graph / VMR | DirectSound ogg | Steam | JP; UI MS UI Gothic metrics | Grisaia works; settings dialog width (font metrics) | 303 (71) | partial (D3D9/GDI via logs) |
| AdvHD / WillPlus ("ADV Player HD") | 2007-now | 32 | D3D9 (DX11Effect.arc newer) | DS to game's own RGB24 texture renderer | DirectSound | Willplus launcher | JP | movie renderer pattern replicated; FEX needed for IMHHW | 30 free (+Willadv 33) | covered (`advhd-texrenderer`) |
| BGI / Ethornell | 1996-now (Buriko, August, Hooksoft, Lump of Sugar, Smee) | 32 | DDraw (old) / D3D9? / GDI | DS `RenderFile`+own; some mpg | DirectSound ogg | `kDays`-type NoCD cracks seen; ACProtect on pirated copies | JP | Making Lovers OK. Cracked exes break (not engine) | 430 (102) | none |
| Majiro (Majiro Script Engine v1-3) | 1998-now (Cotton Soft, Will/Empress, nekoneko) | 32 | DDraw -> D3D9 (v3) | DS/own `.avi`/`.mpg` via VfW/MCI idioms | DirectSound, ogg | few | JP | Old Cotton/Majiro v1: DDraw 640x480 | 283 (32, mostly dead 2006-2013 links) | none |
| Artemis | 2009-now (huge indie/doujin + Steam translations) | 32 (+64 later) | D3D9/GL via DXVK-like own layer | own (Lua; ffmpeg-based) | DirectSound / XAudio | Steam | JP | **Artemis Engine popular on Steam**; moderate risk: own movie decode | 603 (176) | none |
| Softpal ADV System ("UNiSON") | 2005-now (Amusecraft family, Sweet&Tea ?) | 32 | D3D9 | DS movie via own renderer? (unverified) | DirectSound ogg | Dlsite style | JP | many small brands | 138 (35) | none |
| QLIE | 2002-now (Tinker Bell? Key? Navel, Lump of Sugar, Favorite? "Qlie") | 32 | D3D9/DDraw | DS own + `.wmv` | DirectSound | uses pack*.pack encryption | JP | unknown | 213 (38) | none |
| Malie System | 2008-now (Light, Campus, Janis) | 32 | D3D9 | mpg/wmv DS | DirectSound/ogg | launcher | JP | unknown | 220 (56) | none |
| CMVS / CMVS32 (Purple software) | 2002-2020 | 32 | D3D9/DDraw | wmv/mpg | DirectSound | Purple launcher | JP | Steam Euphoria? unknown | 56 (12) | none |
| NeXAS (Giga, Hikarifield) | 2005-now | 32 | D3D9 | own+DS | DirectSound | Steam | JP | Baldr Sky works (Status) | 219 (41) | none |
| YU-RIS | 2003-now (huge doujin/low-budget; Clockup, Souffle) | 32 | DDraw/GDI -> D3D9 | MCI MPEGVideo + `mciSendCommand` | DirectSound/MCI | few | JP | MCI idioms covered | 997 (264) | covered (`yuris.md`) |
| Utage (Unity add-on, Japan) | 2013-now | 32/64 | Unity | Unity VideoPlayer | Unity | Steam | any | Unity MF path; no Windows trial found | tagged Unity | partial (`mf.*`) |
| AliceSoft System 3.x | 1992-2002 | 16->32 | DDraw 640x480 8/16bpp | CD-DA, mpeg | MIDI/CD | free-dist (done) | cp932 | lab: AmbivalenZ ok | 91 (17) | none dedicated |
| AliceSoft System 4 / AinSystem | 2002-now | 32 -> 64 (Ain) | DDraw -> D3D9 | HLL PlayMovie MPEG-1 PS | DirectSound/ogg | Steam | JP | Rance 7 works | 185 (43) | covered (`system4.md`) |
| Eushully AGE | 1996-now | 32 | DDraw/D3D | own | DirectSound | CD-check older | JP | not in VNDB tag list with that name | n/a | none |
| FVP (Favorite) | 2008-now | 32 | D3D9 | own+MPEG/WMV DS | DirectSound | Steam | JP | Hoshimemo works | 53 (7) | none |
| minori | 2000-now | 32 | DDraw/GL | own paz | DirectSound | none | JP | BSF fixed (`ddraw/0001`) | n/a | none |
| Liar-soft ("codeX RScript") | 2007-now | 32 | D3D9 | MPEG DS RenderFile | DirectSound | none | JP | lab passes | 31 free | covered (RenderFile) |
| Escude | 2002-now | 32 | DDraw/D3D9 | wmv only in sample | DirectSound | none | JP | **no trial found**; sample is only a wmv | n/a | none |
| Pajamas Adventure System / "Lillian" | 2000-2010 | 32 | DDraw 800x600 | mpg/AVI | DirectSound | none | JP | niche | 16 (3) | none |
| Kaleido/Entergram | 2008-now | 32 | D3D9 | own | DirectSound | Steam | JP | niche | n/a | none |
| ExHibit | 2008-now | 32 | D3D9 | DS | DirectSound | none | JP | niche; trials below | 145 (36) | none |
| Circus engine | 2000-2012 | 32 | DDraw 800x600 | AVI/Mpeg | DirectSound/CD | CD-check, SafeDisc? | JP | Da Capo era | n/a | none |
| SystemC / Marble | 2005-now | 32 | DDraw/GDI | DS | DirectSound | none | JP | niche | 55 (14) | none |
| System-NNN | 2000-now (Tiare/Cyclet…) | 32 | DDraw/GDI | AVI/DS | DirectSound | none | JP | many releases (409) | 409 (31) | none |
| Hana (Cube/Mink) | 2000s | 32 | DDraw | AVI | DirectSound | none | JP | niche; not in VNDB tag list | n/a | none |
| Silky Engine (Silky's Plus, Fanza) | 2005-now | 32 | D3D9 | own movie `.wmv`? | DirectSound | none | JP | trials below | 68 (14) | none |
| Wilplus / WillAdv | 2000-2010 | 32 | DDraw 640x480-800x600 | AVI/Mpeg | DirectSound | none | JP | early Will; DDraw-bound | 33 (2) | none |
| EntisGLS (Entis) | 2000-2012 | 32 | DDraw/D3D | Entis MIO/ERI own | DirectSound | none | JP | `.eri` image decode inside engine | 24 free | none |
| Shiina Rio | 2000-2012 (doujin, many) | 32 | DDraw 640x480-800x600 | AVI/MPEG | DirectSound | self-extract installers | JP | doujin staple; 349 releases | 349 (23) | none |
| Ikura GDL | 1995-2000s | 32 (16-bit installers) | DDraw 640x480 | AVI | MIDI/PCM | CD check | JP | **old-era** | 165 (1) | none |
| Tiare / Elf / Silky's old | 1996-2003 | 16/32 | DDraw 640x480 8-16bpp | MIDI, CD | MIDI | CD check | JP | **old-era** | n/a | none |
| NScripter | 2001-now (Tsukihime, 07th) | 32 | GDI/DDraw | `avi`/`mpegplay` -> DS/MCI | wav/ogg/mp3/MIDI | none | JP | 2301 releases | 2301 (1011) | partial |
| ONScripter / PONScripter variants | 2005-now | 32/64 | SDL (GL/GDI) | own decode | SDL_mixer | none | JP/EN | trivial for Wine | folded into NScripter | n/a |
| Ren'Py | 2004-now | 32/64 | SDL2/GL (7: py2+pygame) | own ffmpeg (webm/ogv/mp4 via bundled) | SDL | none | any | GL context/Vulkan: lab only | 27622 (21909) | none (no Windows media API) |
| Unity VNs (Naninovel, Utage, CatSystem for Unity, Fungus) | 2014-now | 64 mostly | D3D11 (D3D9/GL option) | Unity VideoPlayer = MF (+Theora/WebM in Naninovel) | FMOD/Unity | Steam | any | **Unity VideoPlayer on Wine is a known weak point** (MF); needs Steam/itch client for most free builds | 4441 (1987) | partial (`mf.*`) |
| Wolf RPG Editor ADV | 2004-now | 32 | DDraw/GDI | none | DirectSound | none | JP | wine ok, cp932 | 241 (183) | none |
| TyranoScript / TyranoBuilder (NW.js) | 2013-now | 64 | Chromium | HTML5 video | WebAudio | none | any | needs GPU/Skia; 5226 releases mostly itch | 5226 (3673) | n/a |
| LiveMaker | 2000-now (doujin) | 32 | GDI/DDraw | own | DirectSound | self-extract | JP | 1825 releases | 1825 (1008) | none |
| Light.vn / Visual Novel Maker | 2015-now | 64 (NW.js / own) | various | HTML5 | | | any | 194 / 222 | | n/a |
| NVList / Yuuki! Novel / AIRNovel | niche | | Java / Flash AIR | | | | | NVList/AIRNovel need runtime installs; Flash/AIR VNs: 468/ etc. | 6 / 162 / 27 | none |

## 2. Free test material (new, verified)

54 direct downloads in `03-new-trials.json` (every URL re-checked with a HEAD request on 2026-12-18; size = Content-Length;
none downloaded). Sources: publisher sites (Silky's Plus, Skysphere, Liar-soft, Willplus, AliceSoft, Visual Art's CDN,
Souffle, Sukera Sparo), MangaGamer/MoeNovel S3 buckets, DLsite/DMM official trial CDNs, and `suezou.dyndns.org`
(volunteer mirror used by the earlier catalog; marked in `notes`). Many are 18+ brands (VNDB lists trial editions as free); the
lab never needs the adult content, but note the age rating. New engine coverage vs catalog.md: **QLIE, Malie, CMVS, NeXAS,
Artemis, Softpal, System-NNN, Silky, ExHibit, EntisGLS, SystemC, Shiina Rio, C,system, AliceSoft System4 (free titles)**; more
samples for KiriKiri (Appetite/Orcsoft/DMM), Siglus (3), BGI (3, incl. 2007 Fortune Arterial), AdvHD (English IMHHW demo), codeX
(English Kindred Spirits/Gahkthun demos), YU-RIS (3), Ren'Py (SDK 7.8.7 and 6.99.14.3 = legacy pygame/SDL1 path).

Not obtainable by HEAD (no direct URL, listed for the owner): Steam free demos/itch builds for Unity/Ren'Py/Tyrano
(VNDB search "freeware" + engine Unity returns hundreds; Steam app IDs e.g. TOUCHSTARVED demo 2185510, Hazelnut Latte
2837700, Witch Please! demo 4670990, STARLET☆DISORDER demo 5421480 are Unity/Steam via `steamcmd`; itch needs a client token).
Narcissu (NScripter) is torrent-only from insani.org; Doki Doki Literature Club is Steam/itch only (not Wine-fetchable).
Majiro and Eushully/Escude/Circus/Hana/Tiare: no live legitimate trial found (Majiro trial pages are dead Web Archive links).

## 3. Prioritized test plan (popularity x chance Wine/Android differs from Windows)

Score high when: many releases, movie path through Wine DirectShow/MF (our patch area), old DirectDraw modes, or own decoder using
setjmp/mprotect/noexec things we already hit.

1. **KiriKiri 2/Z** (8580 rel.) - already heavy lab work; use the new Appetite/Orcsoft trials as extra regression (krmovie variants, 2026 builds) and run on device with WoWBox64 *and* FEX.
2. **Unity VNs** (4441) - Unity VideoPlayer (MF) + D3D11 on Turnip; **no VNprobe equivalent for Unity VideoPlayer: build a probe** (MF source-reader -> D3D11 texture). Samples need Steam/itch: owner device test.
3. **Ren'Py 6/7/8** (27622) - run SDK 6.99.14.3 and 8.x The Question: GL/SDL1-vs-2, mp4/webm; low Wine risk, high volume.
4. **NScripter / ONScripter** (2301) - MPEG via `wcmpg.dll` (Tri trial done); add YU-RIS/NS older MCI games.
5. **Artemis** (603, many Steam translations) - own movie decode, D3D layer: try Harmonica no Yoru + Fireworks prologue (**not replicated, no probe**).
6. **Softpal / QLIE / Malie / BGI / NeXAS / CMVS** (138/213/220/430/219/56): D3D9 + DS movies; run one trial each (all new above) with the quartz/winegstreamer logs on; **none replicated in VNprobe**.
7. **SiglusEngine** (264, wide use on Steam from Key/VA): own omv + D3D9; run Prima Doll + LOOPERS trials (movie decode path under FEX).
8. **System-NNN / SystemC / Shiina Rio / LiveMaker / Wolf** - old DDraw engines (640x480, 16bpp, self-extract installers); good for display-mode (mouse scaling bug already found) and DDraw tests.
9. **ExHibit / Silky / C,system / EntisGLS / Liar-soft** - spot checks, low priority.
10. **Old-era (section 4)** from owner's own copies: highest per-title yield for Wine differences (16-bit installers, CD audio, 8/16-bit DDraw).

Gaps in VNprobe (no replication in `tools/vnprobe/engines`): Unity VideoPlayer, Artemis, Softpal, QLIE, Malie, CMVS, NeXAS, BGI, FVP,
minori, Eushully, Entis (ERI/MIO decode), AVG32/RealLive, MCI `cdaudio` (CD-audio track play, `mci.md` covers MPEG only),
MIDI sequencer path (`mciSendCommand MCI_SEQ`), 8-bit palette DirectDraw / `SetPaletteEntries`, Cinepak/Indeo VfW decoders (cinepak is present as msvc?).

## 4. Old-era VNs for owner-supplied copies (no links, ranked by expected yield)

"Stress" lists what the game is *expected* to exercise (knowledge/hedged; none verified in the lab).

| # | Title | Engine / year | What it stresses |
|---|---|---|---|
| 1 | Yu-No (Windows ver.) | Elf, Win95 1997 | 16-bit installer risk, 640x480 8/16-bit DDraw, MIDI music (bank selection), CD check |
| 2 | Isaku / Kakyuusei era Elf titles | Elf, 1998-99 | same as above, full-screen mode switch, MIDI |
| 3 | White Album (original) | Leaf, 1998 | DDraw 640x480 16bpp, AVI/music, CD swap |
| 4 | To Heart (Win) | Leaf, 1997 | Win95 installer, 640x480, MIDI vs wave, CD check |
| 5 | Shizuku / Kizuato (Win) | Leaf, 1996 | 16-bit setup program, palette (256 colour) |
| 6 | Utawarerumono (original CD) | Leaf/Aquaplus, 2002 | DirectDraw 640x480, DirectSound, CD check (SafeDisc/SecuROM-era mastering) |
| 7 | Tsukihime (original + Plus-Disc) | Type-Moon, 2000-01 | NScripter-like own engine: 640x480, MIDI/ogg, disc-swap checks |
| 8 | Higurashi ch.1-3 original | 07th, NScripter, 2002 | cp932, MPEG via wcmpg, mp3/MIDI |
| 9 | Never7 / Ever17 original discs | KID, 2000-02 | DirectDraw modes, MPEG-1 movies via DS, CD check (Ever17 works already: use disc) |
| 10 | Memories Off (series) | KID, 1999-2001 | DDraw 16bpp, AVI, Indeo/Cinepak codecs |
| 11 | Season of the Sakura | JAST USA (Win95), 1998 English | 16-bit installer, 640x480 DDraw, MIDI, English-patch locale |
| 12 | Pia Carrot e Youkoso!! 2 | NEC Interchannel / JAST 2000 | VfW AVI movies, DirectDraw, MIDI |
| 13 | Divi-Dead (Windows) | Cocktail Soft, 2000 | AVI + QuickTime? movies (check), DDraw |
| 14 | Kanon / AIR (original CD, AVG32) | Key/VA, 1999-2000 | AVG32: 640x480 DDraw, MCI cdaudio/MIDI, CD check |
| 15 | Clannad (original) | RealLive, 2004 | DDraw 800x600, mpg DS, DVD-ROM check |
| 16 | Da Capo (original) | Circus, 2002 | DDraw 800x600, AVI, CD/DVD check |
| 17 | Fate/stay night (original DVD) | Type-Moon, 2004 | custom engine, DVD check, movies |
| 18 | School Days (original) | Overflow, 2005 | done (works via virtual disc) - use as regression |
| 19 | Muv-Luv / Kimi ga Nozomu Eien | Age, 2001-03 | MFC apps (need mfc runtime), DVD, mpg, disc check |
| 20 | Sengoku Rance / earlier Rance | AliceSoft System 3.9-4, 2003-05 | CD, 640x480 palette modes, System 3/4 |
| 21 | Majokko-style Majiro v1 titles (nekoneko, Cotton) | Majiro v1, 2004-06 | DDraw 640x480, AVI mpeg1 |
| 22 | planetarian (original) | Key/KiriKiri, 2004 | KiriKiri 2 `krmovie` old path, CD? |
| 23 | Narcissu (original English) | NScripter, 2005 | works; use as check of Windows-native dll path |
| 24 | Kana: Little Sister | KID/JAST, 1999 | 640x480, AVI, palette |

Expected yield beyond engine: (a) installers (16-bit InstallShield 3 / WISE) will fail under any 64-bit Wine - owner should copy installed files instead;
(b) any title that does `LoadLibrary("winmm")` CD-audio (`mciSendString "open cdaudio"`) needs a virtual disc with audio tracks, which our `VirtualDiscs` does not model;
(c) SafeDisc/SecuROM era retail exes often need cracks - those fail for reasons unrelated to Wine.
