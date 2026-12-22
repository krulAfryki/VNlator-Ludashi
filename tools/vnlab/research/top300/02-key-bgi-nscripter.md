# Top 300: Key, BGI, NScripter and other classic engines (report 02, 2026-12-22)

Labels: **[tested]** lab (x86 Wine 11.9 + our patches, no GPU, no X++/emulator), **[source]**, **[reported]** (URL), **[guess]**.
Scope: about 136 of the 514 titles. ProtonDB links are `protondb.com/app/<id>`, read from its public report dump.

## Summary
- Main new finding: **a windowed 1280x720 game on the default 1280x720 screen is cut off at the bottom** (caption pushes it off).
  Dal Segno, a YU-RIS and a Majiro trial lose their menu or third
  text line [tested]; nothing offers a larger screen. Draft fix tested.
- FVP exits with an error box in a non-Japanese locale [tested]; the app picks ja from the exe resources, so normally fine.
- No new Wine defect in LiveMaker, codeX, RealLive, YU-RIS, FVP, Majiro, adv32 starts.
- Majiro ran for the first time: works up to story text. Never run: Lucifen, Ikura GDL, A98SYS, Family Adv. Disc-protected originals cannot run.

## Engines
| Engine | Path (draw / movie / sound) | State on our app | Risks |
|---|---|---|---|
| BGI / Ethornell | D3D9 or DDraw; MPEG/WMV via DirectShow into own renderer; DirectSound | works (owner Subahibi, Fureraba, Making Lovers) [tested: Kudan trial] | trials/retail need `Setup.exe` first [tested]; old retail Alpha-ROM; lab cannot judge movies |
| SiglusEngine | D3D9; own `.omv` decoder, some `.wmv`; DirectSound | works (owner Hoshi Ori, Summer Pockets) [tested: SP trial] | picks a font by name, invisible text if missing [reported 897220] (we ship substitutes); `.wmv` games (anemoi) unverified, broken on some Wine builds [reported [lutris](https://forums.lutris.net/t/anemoi-siglusengine-wmv-videos-not-working-on-modern-wine/25994)]; DRM download editions |
| RealLive / AVG32 | GDI/DDraw; MPEG/AVI/WMV; DirectSound, CD audio on old CDs | works (owner Kanon) [tested: fan demo: title, font dialog, menu] | ANSI/SJIS: needs ja locale [reported 316720]; CLANNAD movies fail on Proton [reported 324160] |
| Luca System (Key HD) | D3D11/GL; own movie decode | works (owner AIR) | FEX Performance preset for AIR movies [owner] |
| NScripter / ONScripter | GDI or SDL; MCI/DirectShow or own decoders | works (owner Tsukihime) [tested: Tri Anthology] | ONScripter screen scaling is slow [owner] |
| Majiro | D3D; DirectShow (WMV/MPEG movie folder) | works [tested: Sukisuki trial: logo, title, start, text] | 1280x720 caption cut; WMV scene movies not reached; one `quartz:send_buffer` error at start, no visible effect |
| YU-RIS | D3D9; MCI "MPEGVideo"; DirectSound | works [tested: Elf no Kuni trial: title, start, text] | several titles are 1024x768 |
| FVP (Favorite) | D3D9; MPEG/WMV DirectShow | works (owner Hoshimemo) [tested] | **exits with an error box without ja locale** [tested; reported 715580] |
| NeXAS | D3D9; DirectShow | works (owner Baldr Sky, Majikoi) | BALDR SKY save/pause menu crashes with DXVK, fine with WineD3D [reported 741140] |
| Malie | D3D9/DDraw; DirectShow | works (owner Dies irae) | Steam Dies irae does not start on Proton, MangaGamer copy does [reported 644540] |
| rUGP / AGES | D3D; own movie path | works (owner Muv-Luv) | needs vcredist 2022 + its registry (`.reg` import); Soft-Denchi on disc editions |
| adv32 (Circus) | D3D9 (d3dx9_32); DirectShow | starts [tested: Dal Segno trial, title only] | DL editions PlayDRM |
| codeX RScript (Liar-soft) | DDraw/GDI; MPEG DirectShow; ACM Vorbis from game folder | works [tested: Kindred Spirits demo, Mizuchi] | none seen |
| Musica (minori) | DDraw/D3D; DirectShow WMV | BSF works [tested, `ddraw/0001`] | crash after the intro movie on some Proton builds [reported 315810, 2737970] |
| LiveMaker | GDI/DDraw; DirectShow audio/video; `live.dll` | works [tested: Shigatsu Youka] | full screen switches the mode to the game size |
| Lucifen, Ikura GDL, Family Adv, A98SYS | 1998-2010 DDraw/GDI, MCI | **never run** [guess: works] | disc protection on originals (Buddy, Ring Protect, SafeDisc) |

## Lab runs of this report
- **LiveMaker, Shigatsu Youka** (freeware [freem](https://www.freem.ne.jp/win/game/19917)), ja: title, Japanese text, clicks, save
  check across a restart, clean exit, full screen (960x540 shown 1:1 top-left). Exe resources are Japanese, so auto locale works.
- **codeX, Kindred Spirits demo**, en: title, options, text, voice via the game's `vorbis.acm`. 800x600.
- **RealLive, Labirinto Branco fan demo**, ja: installer, font dialog, title, menu. Movie and voice not tested.
- **FVP, Hoshimemo trial** (favo-soft.jp), ja: title, start, text, right click. en: black window and error box `graph(main_window)...`,
  exit. 800x600.
- **adv32, Dal Segno trial**, ja: logo, warning, title, menu. Game start not confirmed (scripted clicks ran out of time).
  `err:sync:RtlLeaveCriticalSection ... not acquired` x38, harmless so far. 1280x720.
- **YU-RIS, Elf no Kuni trial** (souffle-soft.com), ja: title, start, name box, text advances. 1280x720.
- **Majiro, "Suki nara Suki tte Itte" trial** (chuablesoft), ja: notice, title, start, text advances. 1280x720: third line cut off.
- Not judged anywhere: movies, sound output (null sink), real GPU, X++, emulator.

## Fixes (size, risk)
1. **Framed 1280x720 window** (small, low). `user32` reports only clients larger than the desktop. Draft
   `tools/vnlab/repro/k2-user32-framed-window.patch` also prints `vnscreen: framed WxH` when a captioned window fits by client but
   not with its frame [tested: Dal Segno, YU-RIS trial, probe program]. App: `ScreenAdvisor.parse` must accept `framed` and use
   `forWindow` (gives 1600x900). Alternative without a dialog: let X++/winex11 place such a window with its caption above the
   screen edge (bigger change, unix side).
2. **FVP locale by engine** (tiny, low): `*.hcb` in the folder and no locale set => ja. Only matters for a release whose exe has
   non-Japanese resources (not seen; `isJapaneseFolder` skips Steam copies) [guess].
3. **NeXAS hint** (tiny): "crash in save or pause menu: try WineD3D" [reported only].
4. **Disc protection message** (small): name SafeDisc/Ring/Buddy/Soft-Denchi discs as unsupported.

## Screen size
Needs more than 1280x720: Starless, euphoria, Eroge!, Summer Salt, Omerta, Muv-Luv Alternative (1024x768), Kana (1152x864),
Maggot baits (1152x720 fits), THE DAY AFTER (1280x750). Without it: full-screen mode is refused (QLIE/YU-RIS may stop at start)
or the window is cut. 1280x720 window titles: see fix 1. 800x600 and 1024x640 fit; 1280x960 modes are optional.

## Phone tests (owner)
1. Any 1280x720 windowed game on the default screen (Dal Segno or Elf no Kuni trial): is the bottom cut off? Proves fix 1.
2. Steam Hoshizora no Memoria HD or Sakura Moyu, default settings: log must show `[locale] Japanese program`. Proves fix 2 need.
3. BALDR SKY Dive1/2 on DXVK: open pause/save menus often. Proves or refutes the DXVK crash reports.
4. anemoi trial (va-trialdist.azureedge.net/trial-anemoi-ver1.1.zip): do the movies play? Settles the Siglus WMV claim.
5. A Majiro title with movies (Guardians trial or a full game): do the WMV scene movies play?

## Titles
| Engine | State | Titles (VNDB rating rank; p = popularity rank) | Needs / reports |
|---|---|---|---|
| BGI | works: owner (Subahibi, Fureraba, Making Lovers) | Wonderful Everyday ~Diskontinuierliches Dasein~ (24), Fureraba ~Friend to Lover~ (p101), Making * Lovers (p71) | - |
| BGI | expected works [guess from engine] | Aokana (120), Aokana EX1 (p155), Aokana EX2 (20), Sakura no Uta -To Dance Over the Cherry Blossoms- (17), Eustia (57), SHUFFLE! (p72), Love, Elections, & Chocolate (p103), Kira Kira (p106), DEARDROPS (p141), Edelweiss (p147), Edelweiss Eiden (p266), Dengeki Stryker (p234), Sugar*Style (p200), Cherry Clouds * Scarlet Love (203), Jewelry Hearts Academia -We will wing wonder world- (223), Go! Go! Nippon (p220) | Aokana: stock Proton shows test-pattern movies [reported 1044620]; PlayDRM/Soft-Denchi discs cannot |
| BGI | retail works expected; cracked copy cannot (owner) | Daitoshokan no Hitsujikai (p142) | original BGI.exe |
| Siglus | works: owner | Hoshi Ori Yume Mirai (235), Summer Pockets (58) | - |
| Siglus | expected works | Rewrite (43), Angel Beats! 1st beat (p235), Harmonia (p246), LOOPERS (p245), Kinkoi: Golden Loveriche (170), Tsuki no Kanata de Aimashou (202), Tsuki SweetSummerRainbow (128), Gin'iro, Haruka (163), Hatsukoi 1/1 (p180), Stella of The End (204), Hatsuyuki Sakura: White Graduation (263) | Rewrite: OP flicker under DXVK in one report [DXVK 2171]; Stella/Hatsuyuki: OP needs Proton 8/GE [reported]; Kinkoi: patch 1.13 fixes full screen |
| Siglus | unknown | anemoi (159) | WMV movies reported broken on Wine 8+ [lutris, unverified] |
| RealLive/AVG32/Luca | works: owner (AIR, Kanon, CLANNAD-era engine) | AIR (p107), Kanon (p63) | AIR: FEX Performance preset |
| RealLive/AVG32/Luca | expected works, ja locale | CLANNAD (18), Little Busters! (30), Tomoyo After ~It's a Wonderful Life~ (p109), planetarian (p24), ONE (p262), Sayonara o Oshiete (p212) | planetarian: breaks without ja locale [reported]; Little Busters retail Alpha-ROM disc: cannot |
| Innocent Grey | see report 01 (KiriKiri/Artemis) | Cartagra ~Affliction of the Soul~ (p96), Kara no Shojo (248), Kara no Shojo - The Second Episode (49), The Shell Part III: Paradiso (62), Butterfly's Poison (273) | Kara no Shojo works (owner); StarForce disc: cannot |
| NScripter | works: owner/lab | Tsukihime (160), narcissu (p32) | - |
| NScripter | expected works | Umineko Q (9), Umineko A (5), Umineko Musubi (127), Higurashi Q (34), Higurashi A (12), Higurashi Rei (p195), Higanbana (p213), Ciconia When They Cry (p261), Kagetsu Tohya (p88), Tsukihime Plus (p134), narcissu 2 (p113), Saya no Uta (p1), MGQ Origins (p69), MGQ Part 2 (264) | ja locale for Japanese releases; Saya works (owner); Steam Higurashi is Unity |
| Majiro | expected works [tested on Sukisuki trial] | Yume Miru Kusuri - A Drug That Makes You Dream (p41), If You Love Me, Then Say So! (p252), Guardians of Daybreak (p260), Guardians TJ (281) | Yume Miru: owner saw a registry error once |
| Majiro | expected works, needs screen >=1024x768 | Starless: Nymphomaniac's Paradise (p188) | 1280x960 screen in the shortcut; Soft-Denchi/PlayDRM editions cannot |
| YU-RIS | expected works [tested on Elf no Kuni trial] | Youkoso! Sukebe Elf no Mori e (270) | 1280x720: caption cut (fix 1) |
| YU-RIS | expected works, needs screen >=1024x768 | euphoria (p39), EROGE! (p125), Maggot baits (p218), Summer☆Salt ~Doutei to Shojo no Fuufu~ (220) | full screen mode missing on 1280x720: offered by Start help |
| Malie | works: owner | Dies irae (185) | Steam copy failed on Proton for one user [644540] |
| Malie | expected works | Kajiri Kamui Kagura (71), Soushuu Senshinkan Gakuen: Hachimyoujin (102), Soushuu Senshinkan Gakuen: Bansenjin (168), Silverio Trinity (111), Silverio Vendetta (267), Kaziklu Bey (250), Omerta (224) | Omerta 1024x768; DRM editions cannot |
| NeXAS | works: owner | BALDR SKY Dive1 (177), Majikoi (87) | Baldr Sky: DXVK menu crash in reports, fine on owner's phone |
| NeXAS | expected works | BALDR SKY Dive2 (26), Majikoi S (140), Majikoi A-1 (236), A-2 (p149), A-3 (p253), A-5 (157) | Alpha-ROM disc editions cannot |
| FVP | works: lab+owner | Hoshimemo (p48) | ja locale required (tested) |
| FVP | expected works, ja locale | Sakura, Moyu (41), Colorful Light (65), AstralAir (210), Irotoridori (215) | same crash without ja [reported 2138000] |
| rUGP/AGES | works: owner | Muv-Luv (p13) | vcredist2022 + .reg import |
| rUGP/AGES | expected works like Muv-Luv | Muv-Luv Alternative (6), THE DAY AFTER (139), Schwarzesmarken (76) | Alternative 1024x768 and TDA 1280x750: larger screen; Soft-Denchi discs cannot |
| adv32 | lab: trial starts, title OK | Dal Segno (p278) | 1280x720 caption cut (fix 1); PlayDRM cannot |
| adv32 | unknown | Da Capo (p129), Da Capo 2 (p174), D.C.II Dearest Marriage (169), D.C.III Dream Days (297) | - |
| codeX | works: lab demo | Kindred Spirits on the Roof (p229) | - |
| codeX | expected works | Kagerou Touryuuki (68), Bengarachou Hakubutsushi (70), Albatross Log (107), Hanachirutani Sanjinkou (155), Inganock (p196), Sona-Nyl (178) | Soft-Denchi discs cannot |
| Musica | expected works [BSF tested] | eden* (p79), ef (221), Mashiroiro HD (p241) | eden*, Mashiroiro: crash at movie on Proton, WineD3D helps [reported]; ef works (owner) |
| LiveMaker | works: lab | Shigatsu Youka (11) | ja locale |
| Lucifen | unknown (never run) | Ore-tachi ni Tsubasa wa Nai (40) | Soft-Denchi disc cannot |
| Ikura GDL / Family / A98SYS | unknown (never run) | Kana -Little Sister- (p164), Family Project ~Kazoku Keikaku~ (p204), Crescendo (p198), Hitomi -My Stepsister- (p287), The Sagara Family (p228), Snow Sakura (p199), Discipline -The Record of a Crusade- (p259), Bible Black - The Game (p153), Which girl should I choose? (p273) | Buddy/Ring/SafeDisc discs cannot; DL editions guess works; Kana 1152x864 full screen |

Not this report (MAGES/KID or KiriKiri, listed under my engine filter): Steins;Gate, 0, Darling, Chaos;Child, Chaos;Head,
Robotics;Notes, Never7, Ever17 (works, owner), My Merry Maybe, YU-NO, Fate (report 01).
"Expected" = same engine works somewhere, title itself not run. No individual web search for most older titles: treat as "no report".
