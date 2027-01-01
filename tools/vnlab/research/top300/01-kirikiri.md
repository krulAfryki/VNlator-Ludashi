# KiriKiri 2 / KiriKiri Z (91 titles)

## Summary
- The engine itself runs: KiriKiri 2.32 (32-bit) and Z 1.4.0r2 (32 and 64-bit) start, draw Japanese text, switch full screen and back in the lab **[tested]**.
- No new Wine engine bug found. No patch written.
- Real risks: 64-bit Z engines get none of our Wine patches; Yuzusoft flowchart drawn by Wine's gdiplus; copy protection (Soft-Denchi, Steam-only).
- KiriKiri 2 needs code page 932 for Japanese scripts; the app's detection covers it. It does not fire for stock Z resources, which did not matter in the test.
- No title needs a desktop above 1280x720: full screen scales 800x600 and 1920x1080.
- Proton's KiriKiri movie complaints are mostly Proton's own media stack and DXVK; do not copy their fixes blindly.

## Engine paths and expected state

| Part | KiriKiri 2 (2.2x-2.32, KAG3) | KiriKiri Z (KAGEX, Yuzusoft) |
|---|---|---|
| Bits | 32 | 32 and 64; Yuzusoft launcher starts 64-bit `engine.exe`, `engine32.exe` also shipped **[reported]** ProtonDB DRACU-RIOT |
| Drawing | GDI / DirectDraw / D3D (`-drawer`) | Direct3D9, COPY swap, Present with rects, dynamic texture locked with NO_DIRTY_UPDATE **[source]** |
| Movies | `krmovie.dll`: DirectShow overlay / layer / VMR9 mixer | same plus Media Foundation EVR (`vomMFEVR`) for MP4 |
| Audio | DirectSound; wuvorbis/wuopus decode in the plugin | same |
| Text | Unicode window, ANSI script decoding (CP_ACP) | own Shift-JIS table; default read encoding UTF-8, games pass `-readencoding` |
| Plugins with OS calls | windowEx, menu, fstat, layerExDraw (GDI+), sys.tpm (decryption) | same, plus psdfile, emoteplayer, SQLite |
| Settings tool | `krkrconf` / "engine settings" exe, `*.cf`/`*.cfu` | same, plus in-game movie "rendering mode" |

Lab results **[tested]** (lab: llvmpipe + wined3d, not DXVK; TJS test scripts, not a commercial game):
- 2.32, `en_US`: a Shift-JIS script decodes as CP1252 (3 kana become 6 wrong characters). `ja_JP`: correct.
- `JapaneseGame.isJapanese` logic run on the exes: 2.32 `krkr.eXe` = Japanese (yes); Z `tvpwin32/64.exe` = no (30 ja, 27 zh, 27 en resources).
- Z, `en_US` with `-readencoding=Shift_JIS`: Shift-JIS script and file with Japanese name read correctly (32 and 64-bit). So no locale change needed for Z.
- Z without `-readencoding`: a Shift-JIS file fails with "cannot convert narrow string to wide string" in any locale. That is the engine's UTF-8 default, not Wine.
- Screen 1280x720. Full screen: 800x600 (2.32) pillarboxed to 960x720, 1920x1080 (2.32 and Z) scaled to fit. Back to window works.
- Windowed 1920x1080: Z keeps the big window and cuts off right and bottom; 2.32 shrinks it and adds scroll bars. Tell the user to use full screen.
- krmovie modes were already replayed and fixed earlier (`tools/vnprobe/engines/kirikiri.md`); not repeated.

## Risks

1. **64-bit engine = unpatched DLLs** **[source]**. `wine-patches/` builds i386 only. A 64-bit Z game playing MP4 through EVR would hit the bug
   that `evr/0001` fixes (white movie, Senren), and lacks quartz/winegstreamer/strmbase fixes. Not tested with a 64-bit movie.
2. **Flowchart misaligned (Yuzusoft)** **[reported]** several ProtonDB reports (Riddle Joker, Café Stella, DRACU-RIOT, Senren); native `gdiplus` fixes it.
   One user fixed it with a 32-bit prefix. layerExDraw draws on a GDI+ bitmap, so Wine uses its software path with custom arrow caps **[source]**.
   Cause not found: no flowchart game could be run.
3. **DXVK flicker / black** **[reported]** https://github.com/doitsujin/dxvk/issues/4754 (open): Riddle Joker, Senren; maintainer: partial
   presentation, use wined3d. Also https://github.com/ValveSoftware/Proton/issues/5567. Senren works on the owner's phone with DXVK.
4. **Movie stutter / crash in Yuzusoft-style games** **[reported]** umu-protonfixes adds `-vomstyle=layer` for Senren (1144400), LimeLight,
   Angelic Chaos, Parquet (https://github.com/Open-Wine-Components/umu-protonfixes). Older fixes installed quartz + wmp11 + qasf, later removed
   when GE-Proton's media stack changed. Those are Proton problems; vanilla Wine differs.
5. **Protection.** Soft-Denchi: needs its runtime; a 2026 write-up needed three Wine patches to run it (https://fitudao.work/posts/832) **[reported]**:
   treat as cannot. Steam DRM/CEG: needs Steam, which the app removed. PlayDRM/activation: unknown. Say so instead of failing silently.
6. **"Authentication failed: unrecognized kernel32 module"** (Wine bug 35306, 2014, https://list.winehq.org/pipermail/wine-bugs/2014-January/373935.html):
   an anti-tamper check on 64-bit systems; KirikiriTools 1.6 names the same error on Win64. Not reproduced, status today unknown. No report of it
   in the 612 ProtonDB reports for these titles (all years).
7. **Akatsuki no Goei Trinity CE**: builtin ddraw hangs at the full-screen switch (owner; docs/FINDINGS.md). Use cnc-ddraw or dd7to9.
8. **File names**: a zip with CP932 names unpacked without re-encoding breaks `.tpm` loading **[tested earlier]** (`trials/krkr-chiikano.md`).
   The app's Japanese extract handles cp932.

## Debugging help
- Add `-forcelog=yes` (or `-logerror=yes`) to the shortcut arguments: the engine writes `krkr.console.log` in the save-data folder
  (`savedata`, or `-datapath`). Hardware exceptions go to `hwexcept.log` **[source]**. The log names the plugins loaded and script errors.
- Movies: `-vomstyle=layer` / `overlay` / `mixer` / `mfevr` picks the path (in Yuzusoft games also in the menu's advanced settings).

## Titles
Rank = VNDB rating rank; "pop" = rank by vote count only. "works [guess]" = engine paths above work and no report says otherwise; the title itself was
not run. ProtonDB tiers were read for Steam ids: most platinum or gold (silver: G-senjou, Saku Saku, Himawari; bronze: Ley Line 1) (data: https://github.com/bdefore/protondb-data, dump of 2026-11-01).

| Rank | VN | State | Needs / note |
|---|---|---|---|
| 10 | Ooe | works [guess] | 2 Steam reports: fine |
| 16 | The House in Fata Morgana | works [guess] | 800x600 build; Unity edition also exists. Proton black-screen reports are Wayland/DXVK |
| 31 | Fate/stay night | works [guess] | Old AGES discs or the Steam Remastered (not KiriKiri; platinum, 46 reports) |
| 35 | Witch on the Holy Night | unknown | PC Steam port is HuneX (see console-port report); Proton needs GE for videos, PROTON_USE_WINED3D for artifacts |
| 42 | The House in Fata Morgana: A Requiem for Inn.. | works [guess] | as Fata Morgana |
| 44 | 9-nine-:Episode 4 | works [guess] | PlayDRM/Soft-Denchi copy cannot; use Steam-free edition. Proton needs native quartz for movies (not seen on vanilla Wine) |
| 63 | Hashihime of the Old Book Town | unknown | Steam DRM only for the KiriKiri build? Unity edition exists |
| 72 | Maitetsu - Last Run!! | unknown | Proton: no video reports; Steam copy needs Steam |
| 81 | Motto! Haramase! Honoo no Oppai Isekai Oppai.. | works [guess] | DRM-free edition |
| 82 | Monobeno -Happy End- | unknown | DRM copy (PlayDRM/Johren activation) may not run |
| 93 | Motto! Haramase! Honoo no Oppai Isekai Oppai.. | needs non-activation edition | online activation |
| 98 | Bakumatsu Jinchuu Houkoku Resshiden Miburo | works [guess] | - |
| 113 | D.C.5 ~Da Capo 5~ | works [guess] | DRM-free edition; Soft-Denchi copy cannot |
| 114 | Mashiroiro Symphony HD -Sana Edition- | works [guess] | - |
| 118 | Yoshiwara Higanbana | works [guess] | - |
| 130 | ChuSinGura 46+1 | works [guess] | Soft-Denchi copy cannot |
| 136 | G-senjou no Maou - The Devil on G-String | unknown | Steam copy: Proton reports movie and stutter trouble; lab: krmovie.dll not loaded on phone (docs/FINDINGS.md) |
| 138 | Rui wa Tomo o Yobu Fan Disc -Asu no Mukou ni.. | works [guess] | - |
| 142 | Kami no Ue no Mahoutsukai | works [guess] | - |
| 162 | A Clockwork Ley-Line: Flowers Falling in the.. | works [guess] | - |
| 166 | Rui wa Tomo o Yobu | works [guess] | - |
| 171 | Lupercalia of the Silent Accord | works [guess] | - |
| 174 | Fate/hollow ataraxia | works [guess] | old edition KiriKiri; Remastered is not KiriKiri (platinum) |
| 175 | Sharin no Kuni: The Girl Among the Sunflowers | works [guess] | KiriKiri 2 trial run in lab (GDI); Soft-Denchi copy cannot |
| 193 | Tokyo 24-ku | works [guess] | - |
| 195 | OPPAI Succubus Academy Sucky and Busty, Demo.. | works [guess] | Proton: needed native quartz for animations; test |
| 198 | Motto! Haramase! Honoo no Oppai Isekai Oppai.. | works [guess] | DRM-free edition |
| 201 | SeaBed | works [guess] | Steam copy now Unity; KiriKiri build 1440x1080: fullscreen zooms |
| 206 | LimeLight Lemonade Jam | works [guess] | If movie stutters: -vomstyle=layer (protonfix). 64-bit engine: see risk 1 |
| 207 | Oba-san Janai, Onna Datta. ~Tonari no Yaoya .. | works [guess] | - |
| 208 | Kikaijikake no Eve ~Dea Ex Machina~ | works [guess] | - |
| 226 | Kinkoi: Golden Time | works [guess] | - |
| 228 | Amatsukaze ~Kugutsu Jinpuu-chou~ | works [guess] | - |
| 231 | Mono no Aware wa Sai no Koro. | works [guess] | - |
| 246 | AMBITIOUS MISSION | works [guess] | - |
| 248 | Kara no Shojo | works [guess] | StarForce discs cannot; Steam (not KiriKiri) build ok |
| 252 | Role player: Okayu Shimai no Nenmaku Portrai.. | needs DRM-free edition | Soft-Denchi copy cannot |
| 266 | ChuSinGura 46+1 Bushi no Kodou | works [guess] | - |
| 269 | Kyojin-tachi | works [guess] | - |
| 273 | Butterfly's Poison; Blood Chains | works [guess] | 800x600 |
| 281 | Guardians of Daybreak: Twilight Judgement | needs cnc-ddraw/dd7to9 if same [guess] | same engine as Trinity |
| 282 | Tasogare no Sinsemilla | works [guess] | Soft-Denchi copy cannot |
| 293 | A Sex-obsessed Older Brother in the Country,.. | works [guess] | - |
| 294 | A Clockwork Ley-Line: Daybreak of Remnants S.. | works [guess] | - |
| pop 26 | NEKOPARA Vol. 1 | works (owner device: series) | - |
| pop 45 | Sabbat of the Witch | works (owner device) | gdiplus if flowchart misplaced |
| pop 49 | Senren＊Banka | works (owner device) | -vomstyle=layer only if movie audio stutters; gdiplus component if flowchart arrows are wrong |
| pop 53 | 9-nine-:Episode 1 | works [guess] | Steam copy needs Steam; DRM-free edition |
| pop 55 | NEKOPARA Vol. 2 | works [guess] | - |
| pop 60 | NEKOPARA Vol. 0 | works [guess] | - |
| pop 62 | Riddle Joker | works [guess] | gdiplus for flowchart; 1920x1080: use in-game fullscreen |
| pop 65 | 9-nine-:Episode 2 | works [guess] | same as Ep.1 |
| pop 68 | DRACU-RIOT! | works [guess] | use engine32.exe if 64-bit misbehaves (risk 1); gdiplus for flowchart |
| pop 78 | 9-nine-:Episode 3 | works [guess] | same as Ep.1 |
| pop 80 | ATRI -My Dear Moments- | works (owner device) | - |
| pop 83 | SWAN SONG | works [guess] | - |
| pop 89 | Noble ☆ Works | works [guess] | Soft-Denchi copy cannot |
| pop 91 | My Girlfriend is the President | works [guess] | - |
| pop 93 | Café Stella and the Reapers' Butterflies | works [guess] | gdiplus for flowchart; Proton ending-movie crashes need a test |
| pop 116 | WAGAMAMA HIGH SPEC | works [guess] | - |
| pop 124 | Saku Saku: Love Blooms with the Cherry Bloss.. | works [guess] | DRM-free edition; Soft-Denchi copy cannot |
| pop 127 | Sankaku Renai: Love Triangle Trouble | works [guess] | DRM-free edition; Soft-Denchi copy cannot |
| pop 128 | Yosuga no Sora | works [guess] | 800x600; fullscreen zoom |
| pop 129 | Da Capo | needs DRM-free edition | Soft-Denchi copy cannot |
| pop 134 | Tsukihime PLUS-DISC | works [guess] | - |
| pop 137 | Renai Karichaimashita: Koikari - Love For Hire | works [guess] | - |
| pop 154 | Coμ -Black Dragon in a Gentle Kingdom- | works [guess] | - |
| pop 163 | 9-nine-:NewEpisode | works [guess] | DRM copy cannot |
| pop 164 | Kana -Little Sister- | unknown | Ring Protect discs cannot; DRM-free ok; 1152x864 window: use fullscreen |
| pop 171 | A Clockwork Ley-Line: The Borderline of Dusk | works [guess] | Proton: launcher/CONFIG.exe and WMV trouble; run LayLine.exe directly |
| pop 173 | NEKOPARA Vol. 4 | works [guess] | - |
| pop 178 | The Ditzy Demons Are in Love With Me | works [guess] | 1280x800: fullscreen zooms |
| pop 187 | TRUE REMEMBRANCE | works [guess] | - |
| pop 189 | Maitetsu | works [guess] | - |
| pop 194 | Angelic☆Chaos RE-BOOT! | works [guess] | -vomstyle=layer (protonfix); DRM-free edition |
| pop 207 | Hello Lady! | works [guess] | Johren copy needs activation |
| pop 227 | Otome * Domain | unknown | Johren activation |
| pop 233 | NEKOPARA Extra | works [guess] | - |
| pop 242 | Renai X Royale - Love's a Battle | works [guess] | DRM-free edition; Soft-Denchi copy cannot |
| pop 247 | A profile | works [guess] | - |
| pop 255 | KARAKARA | works [guess] | - |
| pop 258 | 11eyes -Tsumi to Batsu to Aganai no Shoujo- | works [guess] | DRM-free edition; Soft-Denchi copy cannot |
| pop 260 | Guardians of Daybreak | needs cnc-ddraw or dd7to9 (Trinity CE) | builtin ddraw hangs at fullscreen switch (owner); Majiro original not KiriKiri |
| pop 263 | Clover Day's | works [guess] | - |
| pop 264 | Marco & The Galaxy Dragon | unknown | Steam DRM only; Proton reports video trouble |
| pop 265 | Himawari - The Sunflower - | unknown | Proton: black after opening movie on one report; CatSystem2 builds too |
| pop 269 | Ultimate☆Boob Wars!! ~Big Breasts vs Flat Ch.. | works [guess] | 800x600 |
| pop 270 | The Princess, the Stray Cat, and Matters of .. | works [guess] | - |
| pop 275 | Onii♥Kiss: Onii-chan, Where’s My Kiss? | works [guess] | - |
| pop 283 | Yandere | works [guess] | - |
| pop 297 | Under One Wing | works [guess] | - |

## Proposed fixes (ranked)

| # | What | Size | Risk |
|---|---|---|---|
| 1 | Prefer `engine32.exe` when a game folder has both (engine line / add-game hint for KiriKiri Z), until 64-bit DLLs are patched | small | low: some games may ship 32-bit only as fallback |
| 2 | Build arm64ec/x86_64 copies of `evr`, `quartz`, `winegstreamer`, `strmbase` users (already an open item); helps every 64-bit engine | large | medium |
| 3 | KiriKiri hint in the app: "flowchart arrows wrong → install gdiplus" (the component is in the catalog), "movie stutters → add `-vomstyle=layer`" | small | none (advice only) |
| 4 | VN full debug: add `-forcelog=yes` for KiriKiri games and include `krkr.console.log` / `hwexcept.log` in the shared log zip | small | low |
| 5 | Recognise Soft-Denchi / Steam-only copies and say they cannot run | small | none |
| 6 | Get a KAGEX flowchart (bought game or trial) and compare Wine gdiplus with native; then patch `gdiplus` (i386 PE, patchable) | medium | low to medium |

## Phone tests (owner)

1. **Riddle Joker or Café Stella (64-bit), opening and an ending movie**: whether 64-bit Z movies work without our patches (risk 1); then `engine32.exe`.
2. Same game, **flowchart screen**: whether Wine gdiplus misplaces arrows; if so, again with the gdiplus component.
3. **LimeLight Lemonade Jam or Angelic Chaos** (trial or full), default and `-vomstyle=layer`: whether Proton's movie/stutter fix matters here.
4. **A Japanese-release KiriKiri Z game** that was never run: check title, menus and save names under the default locale (detection says not Japanese).
5. **Any 800x600 and one 1920x1080 KiriKiri title**, Alt+Enter full screen: confirms scaling and taps under X++ (lab had no touch and no DXVK).

## Not done
- No commercial KiriKiri Z or KAGEX game run: Yuzusoft trials are only behind FANZA/Getchu pages.
- No movie in Z, no E-mote, no layerExDraw binary, no `krkrconf`, no save/load or voice check this round.
- Wine Bugzilla refused automated access; several GitHub issues were read only as web summaries.
