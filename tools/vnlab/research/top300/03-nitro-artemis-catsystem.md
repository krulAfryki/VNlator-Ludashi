# Nitroplus, Artemis, CatSystem, AliceSoft and the smaller engines (125 titles)

## Summary
- No Wine engine bug found in these families. No patch written.
- Lab trials that start, show Japanese text and advance: AliceSoft System 4 (two builds), Diesel/Mware (Slow Damage), Artemis, ExHibit, EntisGLS, N2System, System-NNN.
- **N2System (Muramasa official trial): installer, menu, movie, vertical text all work [tested].** The old "videos need LAV Filters" report (Wine 6.13) does not apply to our build.
- The earlier "System 4.0 stalls at the logo" result does not reproduce: Manana plays into the story.
- Main screen-size need: 1024x768 games (AliceSoft, Amakano, QLIE). The app's new larger-screen offer covers them.

## Engines: path, state, risks
| engine | draw / movie / audio / other | state | risks |
|---|---|---|---|
| AliceSoft System 4 | DirectDraw/D3D9 (TapirEngine for 3D) / PlayMovie, DrawMovie DLLs (MPEG, `.alm`) / DirectSound | **[tested]** Manana (4.0) title to story; Rance Quest test build title to story. Rance 7 **[owner]** | 1024x768 window clipped at 720 **[tested]**; Rance IX DrawMovie3 movies fail on Proton 8 **[reported]** https://github.com/ValveSoftware/Proton/issues/6989 (cause not known; ProtonDB users of newer GE-Proton see them play) |
| AliceSoft System 3.x | DirectDraw 640x480, CD audio, MIDI | **[tested]** earlier lab runs | CD audio needs tracks on a mounted disc |
| CatSystem2 / 3 | D3D9 + GDI on one window / DirectShow / DirectSound; settings in a property sheet | **[owner]** Grisaia, Cyanotype | DXVK present-rect path is costly (fixed in X++); CatSystem3 not run |
| Artemis | D3D9 (new builds D3D11, x86/x64/ARM64EC **[reported]** https://www.ies-net.com/?page_id=24) / DirectShow (FilterGraph CLSID in the exe **[source]**), layer video Ogg Theora / DirectSound | **[tested]** Harmonica, Fireworks prologue (2011) | no trial with a movie run; 64-bit builds get none of our Wine patches |
| Diesel Engine, Nitroplus middleware (Mware) | D3D11 / Media Foundation source reader / XAudio2 2.8, XInput 1.4 | **[tested]** Slow Damage trial (2020); Saya no Uta **[owner]** | movie not reached; D3D11 on DXVK not judged here |
| N2System (Nitroplus, older) | DirectDraw + D3D9 / DirectShow `RenderFile` of MPEG-1 files named `.ngs`, as a child window of the game / DirectSound / InstallShield installer | **[tested]** Muramasa trial 2.00: installs, title, promo movie, vertical text advance. 1024x576. titles.tsv files Muramasa under Diesel; its .npa/.nss data is N2System [guess] | Wine 6.13 report of silent videos **[reported]** https://nipkownix.github.io/ChaoticHead/ not reproduced |
| System-NNN | DirectDraw / DirectShow (`movie/*.wmv`; quartz and winegstreamer load) / DirectSound | **[tested]** Extravaganza trial: title, New Game, text advance. 800x600 window | op movie not judged |
| ExHibit | D3D9 | **[tested]** Hoshizora Tea Party Extra trial | 1280x720 window plus title bar is taller than a 720 screen |
| EntisGLS | DirectDraw / own movie DLL | **[tested]** Tsubasa wo Kudasai trial: title, save slot, story | same window size note |
| QLIE, CMVS, Softpal, ADV Player HD, InnocentGrey | see `research/trials/`, `04-trial-results.md` | **[tested]**/**[owner]** earlier | QLIE needs 1024x768; CMVS needs ja locale |
| DDSystem, Yox, LC-Script, Rejet, AI5/AI6, Xuse, Marble, SystemAoi, xlvns | | not run | unknown |
| Whale, NekoSDK, Silky, KaGuYa, Eushully, OVERDRIVE | | **[tested]** in round 2 (below) | see below |

## Titles
| rank rating/votes | title | eng | expected | needs |
|---|---|---|---|---|
| -/1 | Saya no Uta | DSL | works [owner] | - |
| 1/276 | Rance X -Kessen- | S4 | likely (same engine run) | 1920x1080 window: take 1920x1080 screen or play full screen |
| 2/5 | STEINS;GATE | N2 | likely (N2System tested) | 1024x576; Steam release is MAGES |
| 4/38 | Soukou Akki Muramasa | DSL | works [tested trial] | ja; InstallShield setup runs |
| 89/9 | Grisaia no Kajitsu -LE FRUIT DE LA GRI | CS2 | works [owner] | - |
| 13/- | Shingakkou -Noli me tangere- | DDS | unknown (engine not run) | Soft-Denchi/PlayDRM disc DRM possible |
| 17/122 | Sakura no Uta -Sakura no Mori no Ue o  | ART | works (movie not run) | ja locale |
| 22/294 | Sakura no Toki -Sakura no Mori no Shit | ART | works (movie not run) | ja locale |
| -/25 | Kimi to Kanojo to Kanojo no Koi. | DSL | works | ja locale |
| 27/- | Amakano 2+ | CS2 | works | ja locale |
| 248/29 | Kara no Shoujo | ART | works [owner] | - |
| 29/165 | Hentai Prison | ART | works (movie not run) | ja locale |
| -/37 | CHAOS;HEAD | N2 | works | ja locale |
| 37/- | Saihate no Ima | XUSE | unknown (not run) | ja locale |
| 38/226 | Slow Damage | DSL | works [tested trial] | ja |
| -/40 | Kono Oozora ni, Tsubasa o Hirogete | ADV | works | ja locale; Steam English: default |
| -/41 | Yume Miru Kusuri | ADV | likely | old Willadv 800x600 |
| 80/43 | Sengoku Rance | S4 | likely | ja; 1280x720 or 800x600 |
| 45/- | Sengoku † Koihime ~Otome Kenran ☆ Seng | CS3 | likely (BaseSon trial tested) | ja locale |
| 48/167 | Rance 03 - Leazas Kanraku | S4 | likely | 1024x768: larger screen |
| 49/77 | Kara no Shoujo - The Second Episode | ART | works (movie not run) | ja locale |
| -/56 | CROSS†CHANNEL | ADV | works | ja locale; Steam English: default |
| 56/140 | Hakuchuumu no Aojashin | CS2 | works | ja locale |
| 57/102 | Aiyoku no Eustia | ART | works (movie not run) | ja locale; Alpha-ROM disc edition at risk |
| 243/58 | Grisaia no Meikyuu -LE LABYRINTHE DE L | CS2 | likely | ja |
| 62/205 | Kara no Shoujo - The Last Episode | ART | works (movie not run) | ja locale |
| -/64 | CHAOS;HEAD NOAH | N2 | works | ja locale |
| 66/- | Amakano ~Second Season~+ | CS2 | likely | 1024x768: larger screen |
| 67/- | Mama×Holic ~Miwaku no Mama to Ama Ama  | KAG | works; larger screen (engine tested) | ja locale |
| 69/- | Ken ga Kimi | REJ | unknown (not run) | ja locale |
| -/72 | SHUFFLE! | ART | works (movie not run) | ja locale |
| 229/74 | Grisaia no Rakuen -LE EDEN DE LA GRISA | CS2 | likely | ja |
| 75/- | Kichikuou Rance | S3 | works | ja locale |
| 83/215 | Nukige Mitai na Shima ni Sunderu Watas | ART | works (movie not run) | ja locale |
| -/84 | Neko Para Vol.3 Neko-tachi no Aromatiz | CS2 | works | ja locale |
| -/85 | Wanko to Kurasou | MAR | unknown (not run) | ja locale |
| -/86 | Rance 01 - Hikari o Motomete - | S4 | likely | 1024x768: larger screen |
| 86/- | Ikusa Megami Zero | ARC | unknown (only new AGE tested) | ja locale |
| -/90 | Princess Evangile | EXH | works | ja locale |
| 90/236 | Rance IX - Helman Kakumei - | S4 | likely; movies at risk | DrawMovie3 movies fail on Proton 8 [reported] |
| -/92 | Evenicle | S4 | works | ja locale; 1024x768 builds: larger screen |
| 95/- | Kyonyuu Fantasy Gaiden 2 | NSDK | works (engine tested) | ja locale |
| -/96 | Cartagra ~Tsuki Kurui no Yamai~ | IG | works | ja locale |
| -/97 | Chrono Clock | CMVS | works | ja locale (fails without) |
| 97/- | Shin Koihime † Musou -Kakumei- Son Go  | CS3 | likely (BaseSon trial tested) | ja locale |
| -/100 | Nukige Mitai na Shima ni Sunderu Watas | ART | works (movie not run) | ja locale |

Rank over 100, grouped (number = best of the two ranks):

| eng | expected | needs | titles |
|---|---|---|---|
| ADV | likely | Software Defender/PlayDRM editions at risk | PRINCESS WALTZ (150) |
| ADV | unknown | StarForce editions cannot run; DRM-free download: likely | Koisuru Natsu no Last Resort (148) |
| ADV | works | ja locale; Steam English: default | Miagete Goran, Yozora no Hoshi o (216); Sekai de Ichiban Dame na Koi (267) |
| AI5 | unknown (not run) | ja locale | Kono Yo no Hate de Koi o Utau Shoujo Y (144) |
| AI6 | unknown (not run) | ja locale | Kisaku (176) |
| AOI | unknown (not run) | ja locale | BUNNYBLACK (184) |
| ARC | unknown (only new AGE tested) | ja locale | Ikusa Megami VERITA (129) |
| ART | works (movie not run) | ja locale | Kintouka (109); AMNESIA (126); Amakano 3 (135); Collar x Malice (144); Shuuen no Virche -ErroR:salvation- (147); Tanetsumi no Uta (161); Otome Riron to Sono Shuuhen -Ecole de (167); Tsui no Stella (177); Ryuusei World Actor (190); Hatsuyuki Sakura (203); IxSHE Tell (239) |
| CMVS | works | ja locale (fails without) | Amatsutsumi (162); Hapymaher (182) |
| CS2 | likely | 1024x768: larger screen | Amakano+ (192); Amakano ~Second Season~ (212); Amakano (284) |
| CS2 | works | ja locale | Amakano 2 (145); ISLAND (156); Ikinari Anata ni Koishiteiru (206); Newton to Ringo no Ki (221); HHG Megami no Shuuen (230); Himawari (265); Grisaia no Yuukan (281) |
| CS3 | likely (BaseSon trial tested) | ja locale | Shin Koihime † Musou -Kakumei- Souten (151); Shin Koihime † Musou -Kakumei- Ryuuki (156); Shin Koihime † Eiyuutan (211) |
| DDS | unknown (not run) | ja locale | Zettai Kaikyuu Gakuen ~Eden with Roses (150) |
| DSL | works | ja locale | DRAMAtical Murder (108); Zanmataisei Demonbane (158); Togainu no Chi (176); sweet pool (185); Minikui Mojika no Ko (248) |
| ENT | works | ja locale | Yosuga no Sora (128); Zombie no Afureta Sekai de Ore Dake ga (222); PRIMAL×HEARTS (250) |
| EXH | likely | ExHibit 1024x600 | Imouto Paradise! ~Onii-chan to Gonin n (145) |
| EXH | works | ja locale | Princess Evangile W Happiness (225) |
| IG | works | ja locale | FLOWERS -Le volume sur printemps- (192) |
| KAG | works; larger screen (engine tested) | ja locale | Mamagoto ~Mama to Naisho no Ecchi Shim (194); Bunny's Mama Daikou Service (247) |
| LCS | unknown (not run) | ja locale | Koihime † Musou ~Doki ★ Otome Darake n (139); ONE ~Kagayaku Kisetsu e~ (262) |
| N2 | works | ja locale | Hanachirasu (136) |
| NNN | likely (same engine tested) | ja locale | Gore Screaming Show (179); SaDistic BlooD (293) |
| NNN | works [tested trial] | ja; Soft-Denchi/PlayDRM copies may refuse | EXTRAVAGANZA ~Mushi Mederu Shoujo~ (165) |
| NPS | unknown | ja locale | Kishin Hishou Demonbane (213) |
| NSDK | works (engine tested) | ja locale | Kyonyuu Fantasy (186) |
| OVD | likely (BGI trial tested) | ja locale | Edelweiss (147) |
| PAL | works | ja locale | Dimension Totsu Lovers!! (116) |
| QLIE | likely | QLIE build: screen 1280x960 only if it asks | Tsuki ni Yorisou Otome no Sahou (299) |
| QLIE | works | ja locale; screen 1280x960 | Bishoujo Mangekyou -Norowareshi Denset (131); Koiken Otome (201); Shinigami no Kiss wa Wakare no Aji (232) |
| REJ | unknown (not run) | ja locale | Black Wolves Saga -Bloody Nightmare- (209) |
| S3 | works | ja locale | Rance 5D - Hitoribocchi no Onna no Ko (217); Rance IV - Kyoudan no Isan - (244) |
| S4 | likely | 640x480 | Rance VI - Zeth Houkai - (143) |
| S4 | likely; Soft-Denchi/PlayDRM copies may refuse | DLsite/DMM DRM | doHna:doHna -Issho ni Warui Koto o Shi (123) |
| S4 | works | ja locale; 1024x768 builds: larger screen | Rance 02 Kai - Hangyaku no Shoujo-tach (130); Daibanchou -Big Bang Age- (249); Rance -Hikari o Motomete- (290) |
| S4 | works [tested trial] | 1024x768: screen 1280x960 | Rance Quest (208) |
| SIL | works; larger screen (engine tested) | ja locale | Nanairo Reincarnation (160); Hikari no Umi no Apeiria (237); Akeiro Kaikitan (275) |
| WHA | works (engine tested) | ja locale | Tsujidou-san no Jun'ai Road (166); Nora to Oujo to Noraneko Heart (270) |
| XLV | unknown (not run) | ja locale | ToHeart2 (296) |
| YOX | unknown (not run) | ja locale | MUSICUS! (232) |

## Screen size
- 1024x768 window: Rance 01/03/Quest, Amakano (1, +, Second Season), some QLIE. At 1280x720 the top and bottom are cut off **[tested]** Rance Quest; at 1280x960 it fits. `ScreenAdvisor` offers this **[source]**.
- 1280x720 window plus frame on a 720 screen (ExHibit, EntisGLS): title bar pushes the bottom out. Full screen or Fit game window avoids it **[guess]**.
- Full-screen Rance X (1920x1080): pick a 1920x1080 screen.

## Installers [tested]
- Japanese InstallShield (Muramasa) and a WinRAR self-extractor with Japanese folder names (Extravaganza) both finish under our Wine with the ja locale. The SFX ends with a "no program associated" box; the files are all there.

## Web reports (other than in the tables)
- FLOWERS printemps (Steam, GOG): protonfixes installs the bundled Overlock-Mod font, else English text overflows the box. FLOWERS hiver: protonfixes replaces the d3d9.dll text proxy and config.json to stop a start crash. **[reported]** https://github.com/Open-Wine-Components/umu-protonfixes . Not tried on our app.
- Nanairo Reincarnation: one crash after about an hour (2021) **[reported]** https://github.com/ValveSoftware/Proton/issues/5423
- No report found: CatSystem2, EntisGLS, ExHibit, Eushully, KaGuYa, NekoSDK, DDSystem, QLIE, CMVS, InnocentGrey (apart from FLOWERS), MUSICUS, Apeiria, Akeiro.
- The search was by engine and for high ranks. A title without a note was not searched one by one.
- NekoNovel (Lucy, rank 214) is not in my families, so it is not in the table.

## Proposed fixes (ranked)
| # | fix | size | risk |
|---|---|---|---|
| 1 | Phone-test the movie paths below before any code change | owner time | none |
| 2 | Build the patched DLLs for arm64ec too, for 64-bit games (new Artemis builds) | large | medium |
| 3 | FLOWERS English: if text overflows, hint to install the font from the game folder (`VnEngine` or notes) | small | low |
| 4 | Done since: `user32/0002` offers a larger screen when only the frame does not fit | - | - |

## Owner phone tests
| title | how to get it | proves |
|---|---|---|
| Rance Quest test build (or Rance 03) | download.alicesoft.com/rancequesttest100.zip | the larger-screen offer for 1024x768 on device |
| Muramasa trial | data.nitroplus.co.jp/dl/fmdm/fmdm_trial2.zip | InstallShield, and an MPEG-1 movie in a child window on X++ |
| Rance IX | own copy | DrawMovie3 `.alm` movies (fail on some Proton builds) |
| Slow Damage trial | data.nitroplus.co.jp/dl/slow-damage/slowdamage_trial.zip | D3D11 + Media Foundation + XAudio2 2.8 on DXVK |
| A recent Artemis game with an opening movie (Nukitashi, Sakura no Toki) | own copy or trial | Artemis movie playback, not judged in the lab |

## Not judged in round 1
- Save/load, full screen, audio output and quit were not judged. The lab has no X++ or emulator; DXVK only through `dxvk.sh`.

## Round 2: engines that nobody had run
Lab: our Wine, wined3d, llvmpipe. Trials from makers or their official mirrors.
- **Whale [tested]** noncolor "Worst☆Contact" trial (2011), ja: launch dialog, D3D9 title, Japanese text advance, save, load screen, full screen all work. Movie is TheoraLib.dll (the game's own decoder, no Wine codec); not judged. One game notice ("Software cannot be used, starting with Hardware") at each start, then normal. en locale: the dialogs are unreadable (code page), the game itself still reaches the title: use ja. EXIT + YES ends the process.
- **NekoSDK [tested]** Waffle "Kyonyuu Fantasy Gaiden 2" trial (2013), ja: resolution picker, D3D8 title, story text, load screen, close box asks and quits (exit 0). The picker greys out 4:3 sizes of 1024x768 and up on a 720 screen (16:9 sizes work). en locale: window title is mojibake, the rest is images and works. No movie in the trial. Save screen not reached; full screen not tried.
- **Silky's Engine [tested]** official "Nanairo Reincarnation" trial 1.2, ja: launcher (start.exe) and game exe, D3D9 + d3dx9_43 (builtin), title and story text work. Window is 1280x720 plus caption and menu: the bottom is cut on a 720 screen. With the final lab Wine it prints `vnscreen: framed 1280x720`, so the app offers a larger screen (user32/0002) **[tested]**. Title fades are slow on llvmpipe. Save, movie, quit not tried.
- **KaGuYa [tested]** "Neechan no Susume" trial (2019), ja: start dialog (DirectX or GDI drawing), D3D9 title, name entry dialog, Japanese story text, read lines in yellow. Same with the phone's DXVK 2.3.1 (`dxvk.sh`): no difference. 1280x720 client plus caption, so it needs the larger screen. No movie in the trial; save and full screen not tried.
- **Eushully AGE [tested]** "Tenmei no Conquista" trial (2020), ja: InstallShield installs, title, settings page (Meiryo/Yu Gothic/MS Gothic names all draw), Japanese story text advance. D3D11 + Direct2D + DirectWrite + Media Foundation; same picture with DXVK 2.3.1. 1280x720 plus caption and menu: needs the larger screen. After a forced close it asks about settings at the next start (normal). No movie reached; save not tried. Older AGE titles (Ikusa Megami) not run.
- **CatSystem2 engine, BaseSon installer [tested]** "Shin Koihime Kakumei Souten no Haou" trial (2018; the CatSystem3 title on the list, but this exe uses CS2-style .int/hg3 data), ja: the disc-style installer finishes; the game sees that its 1280x720 window does not fit a 720 desktop, says so and runs full screen; title and story text work, same with DXVK 2.3.1. No `vnscreen` line, none needed. movie.int not reached; save not tried.
- **OVERDRIVE (BGI engine) [tested]** "Kira☆Kira Curtain Call" trial (2008), ja: own installer (Setup.exe) works, 800x600 title, Japanese story text advance. BGI.exe in the unpacked download exits at once (it must be installed). `RtlpWaitForCriticalSection ... timed out` lines are the engine's idle threads, not a hang. The opening `.mpg` was not reached.

## Round 2 result
- Run: Whale, NekoSDK, Silky, KaGuYa, Eushully (new AGE), BaseSon/CatSystem, OVERDRIVE/BGI. All reach Japanese story text (NekoSDK, Whale also load screen; Whale also save, full screen, quit). **No Wine defect found, no patch.**
- Not run: LC-Script (no free official download found), Yox/MUSICUS (no direct link), OVERDRIVER's own engine, older Eushully AGE, CatSystem3 proper, DDSystem, Rejet, AI5/AI6, Xuse, Marble, SystemAoi, xlvns.
- No movie was seen playing in any of these trials, and audio was not judged.
