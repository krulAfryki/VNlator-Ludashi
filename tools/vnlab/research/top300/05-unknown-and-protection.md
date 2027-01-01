# 05: titles with unknown engines, one-off engines, copy protection, installers (VNDB top 300)

Labels: **[tested]** lab (Wine 11.9 + our patches, x86 Linux, no phone), **[source]**, **[reported]** (URL), **[guess]**.

## Summary
1. **[tested]** Soft-Denchi runtime 5.0.9.0 (vendor's free download) now installs in Wine 11.9, but its main DLL `UCOpgDlg.dll` fails to start (`c0000142`). Games that need it (106 releases in the list) should be told "cannot run for now".
2. **[tested]** The 32-bit Soft-Denchi package refuses 64-bit Windows; the `_x64` package is the one a container needs.
3. SafeDisc, StarForce and ring-check discs need a kernel driver or a physical disc: cannot work. Most of these titles have a newer edition.
4. Steam editions of the "unknown engine" console ports are mostly reported good on Proton; they still need a Steam client or a DRM-free copy.
5. No new Wine defect found in our patches. No patch proposed. Most proposals are app messages.
6. Two engines run for the first time, both work: LiveMaker (Shigatsu Youka) and Stuff Script Engine (Kitto trial).

## One-off engine families: path and risk
Where nothing is said, the path is not verified. Engine names labelled [source] come from the VNDB release data or the GARbro format list (https://github.com/morkt/GARbro, docs/supported.html).

| Family | Path (drawing / movie / audio) | Risk on our app |
|---|---|---|
| Leaf / Aquaplus (WA2) | DirectShow, WM ASF reader, VMR7 [tested on phone] | low, works |
| Nitro+ NPA (Saya, Muramasa, Lamento, Demonbane, Hello world, Dra+Koi, Phenomeno) | Direct3D, DirectShow movies [guess] | ja locale; old builds are said to want XP mode (VNDB patch note on Demonbane) |
| Eushully AGE (.ALF) | DirectDraw/D3D, own movies [guess] | unknown; only 10-year-old Wine reports [reported] https://forum.winehq.org/viewtopic.php?p=83877 , https://forums.fuwanovel.moe/topic/13565-linux-kamidori-alchemy-meister-help-always-crashing |
| KID (Ever17, Never7, Remember11) | DirectDraw, MPEG-1 via DirectShow | low: Ever17 works on the phone |
| LiveMaker (Shigatsu Youka 2.0.0.4) | window with a menu bar, own drawing | **[tested]** starts, Japanese text, buttons, transitions, autosave written. A click counts only after the pointer moved onto the button (a second tap on the same spot may be ignored) |
| Stuff Script Engine (Kitto trial) | 800x600 window with menu bar | **[tested]** starts, title, start game, text draws and advances, particle effects; Alt+Return did nothing (full screen is in its menu, not tried) |
| NScripter, HSP, YU-RIS, KiriKiri, Artemis, BGI | see the other reports and `tools/vnprobe/engines/` | |
| Comic Maker, SRPG Studio, Sim RPG Maker 95, Light.vn, NekoNovel, Yox, Whale, Stuff, Marble, LC-Script, Kachina, Lucifen, SystemAoi, Deal | not verified | unknown, except where the table says a Steam edition is reported good |

## Titles (all 60 "?" rows plus the one-off engines; sorted by best rank)
"likely works" means reports on Proton/desktop Linux (or the same engine working), **not** a phone test. ProtonDB tiers are from `https://www.protondb.com/api/v1/reports/summaries/<appid>.json`, Deck verdicts from Steam's compatibility report, both read 2026-12-22 **[reported]**. No umu-protonfixes script exists for any Steam app id of these titles **[source]** (https://github.com/Open-Wine-Components/umu-protonfixes).

Screen size: only titles noted 1024x768 matter, and all fit in 1280x720 width but not height: in full screen they need a container screen of at least 1024x768 (1366x768 is safe). 640x480, 800x600, 1024x576, 1024x640 fit in 1280x720.

| Rank (rating/votes) | Title | Engine | Expected | Needs / note |
|---|---|---|---|---|
| -/1 | Saya no Uta ~ The Song of Saya | Nitro+ (N2System, NScripter editions) | works | owner has it working |
| 2/5 | Steins;Gate | MAGES. [source] | see other report | listed in protection only |
| 3/59 | WHITE ALBUM2 | Leaf engine [source] | works | owner runs WA2 on the phone (docs/FINDINGS.md status); Soft-Denchi retail copies: see protection |
| 4/38 | Full Metal Daemon Muramasa | N2System / Nitroplus System [source] | unknown | trial exists, not run; Soft-Denchi on some editions; 2560x1440 edition: bigger screen |
| 216/8 | Danganronpa 2: Goodbye Despair | Spike Chunsoft own | likely works | ProtonDB platinum; needs Steam client |
| 11/- | Shigatsu Youka | LiveMaker [source] | works in the lab | freeware (freem.ne.jp 19917). Full screen switches to 960x540; in the lab the picture stays top left with a white strip below (taskbar); on the phone check that it is enlarged |
| 14/105 | TSUKIHIME | fan reimplementations only | out of scope | no official Windows release |
| 15/- | Sakura Taisen 3 ~Paris wa Moeteiru | SEGA own [guess] | cannot (retail disc) | SafeDisc/StarForce driver; 640x480 |
| 19/211 | The Great Ace Attorney 2: Resolve | Capcom (Steam TGAA Chronicles) | likely works | ProtonDB gold, Deck verified; 1080p D3D11; Steam copy needs the Steam client |
| 101/21 | 999: Nine Hours, Nine Persons, Nin | Zero Escape Nonary Games | likely works | ProtonDB platinum; Deck "unsupported" verdict; Steam client |
| -/22 | Danganronpa V3: Killing Harmony | Spike Chunsoft own | likely works | ProtonDB gold, Deck verified; heavy 3D, 64-bit |
| 25/- | Qianfu: Chi Tu | Chengguang [source] | unknown | no report |
| 28/- | lesson | YU-RIS [source] | likely works | YU-RIS covered by VNprobe engine tests |
| 37/- | Saihate no Ima | Xuse Engine [source] | unknown | no report |
| 40/- | Ore-tachi ni Tsubasa wa Nai | Lucifen (Navel) [source] | unknown | Soft-Denchi editions cannot run; no report otherwise |
| 141/44 | Zero Escape: Virtue's Last Reward | see 999 | likely works | as 999 |
| 51/- | Luckydog1+bad egg | not identified | unknown | PlayDRM or Soft-Denchi copies |
| 52/- | Taishou Mebiusline Teito Bibouroku | KiriKiri [source] | likely works | KiriKiri, see 01 |
| 190/52 | Kamidori Alchemy Meister | Eushully AGE (.ALF) [source] | unknown | Soft-Denchi on new editions; vendor trial page answers 403 here; old reports: needs ja locale and a JP font, one menu crash (Wine 1.x) |
| -/56 | CROSS†CHANNEL | Yeti (Steam) | likely works | ProtonDB platinum |
| 60/- | Sakura Taisen 2 ~Kimi, Shinitamou | SEGA own [guess] | cannot (retail disc) | SafeDisc/StarForce; 640x480 |
| 61/- | Taishou Mebiusline | KiriKiri [source] | likely works | KiriKiri, see 01 |
| -/61 | School Days | FORIS-OS / Stack Script / Nice Boat | works (HQ) | owner installed School Days HQ from ISOs |
| 64/- | Blackish House | not identified (honeybee)  | unknown | no report |
| -/72 | SHUFFLE! | Unity / Artemis / BGI | likely works | Steam ProtonDB gold |
| 74/- | Mamatomo | KaGuYa [source] | unknown | PlayDRM / Soft-Denchi |
| 77/202 | 428: Shibuya Scramble | Kachina [source] | likely works | ProtonDB platinum |
| 84/- | Labyrinth of Galleria: The Moon So | Nippon Ichi port | likely works | ProtonDB platinum, Deck verified; Steam client |
| -/85 | Wanko to Kurasou | Marble [source] | unknown | disc copy has key + online activation |
| 88/- | Kitto, Sumiwataru Asairo Yori mo, | Stuff Script Engine [source] | works in the lab (trial) | full game may carry PlayDRM; trial run 2026-12-22 |
| 91/- | D.C.5 ~Da Capo 5~ Future Link | KiriKiri [source] | likely works | KiriKiri, see 01 |
| 94/- | Lamento | Nitro+ (NPA) [source] | unknown | PlayDRM edition; 800x600 |
| 96/298 | Flowers | Innocent Grey own [guess] | unknown, movie risk | ProtonDB silver; one 2022 report: intro video needed extra codecs |
| 106/98 | Remember11 | KID Engine [source] | likely works | Ever17 (same maker) works on the phone; Soft-Denchi editions cannot |
| 100/- | TAISHO x ALICE | Primula | likely works | Steam episodes ProtonDB platinum (4); full screen 1024x768 edition |
| -/103 | Love, Elections, & Chocolate | BGI / Director / Unity | likely works | Steam ProtonDB platinum; the Director disc original is unverified |
| 104/- | Funbag Fantasy 4 | Waffle, not identified | unknown | DMM editions cannot; Steam listing Deck "unsupported" |
| 110/- | Flowers | same | unknown | ProtonDB gold |
| -/115 | Kikokugai | Director original; newer editions Ren'Py/N2System | likely works (new) | buy the newer edition; Director original untested |
| 117/- | Joker no Kuni no Alice ~Wonderful | QuinRose own [guess] | unknown | 800x600, no report |
| 122/- | Money for Girls: Amortized | not identified | likely works | ProtonDB platinum (3) |
| 124/- | Toaru Hitozuma no Netorare Jijou 2 | HSP [guess, same maker as v22211] | unknown | 1024x768 window |
| -/128 | Yosuga no Sora | KiriKiri / EntisGLS / Godot | likely works | depends on edition |
| 131/- | Mahou Shoujo | SRPG Studio / Sim RPG Maker 95 | unknown | freeware (author site did not resolve here) |
| -/132 | Fate/EXTRA | not released | n/a | first Windows release date 2027 |
| 173/138 | Symphonic Rain | Kogado HyPack [source] | likely works | ProtonDB gold (7); Deck "unsupported" |
| -/139 | Koihime Musou ~A Heart-Throbbing, | LC-Script [source] | unknown | Soft-Denchi / PlayDRM editions |
| 222/144 | YU-NO | AI5WIN (old), MAGES. (remake) | likely works (remake) | Steam ProtonDB gold |
| -/146 | Root Double | Yeti/Regista [source] | likely works | Deck verified |
| -/147 | Edelweiss | BGI [source] | likely works |  |
| -/152 | Eiyuu Senki | FFD [source] | likely works | ProtonDB platinum |
| -/153 | Bible Black | A98SYS / Ren'Py | likely works (new) |  |
| -/157 | Sharin no Kuni, Yuukyuu no Shounen | KiriKiri 2 [tested] | works | lab: trial-era KiriKiri 2 Sharin no Kuni ran (docs/FINDINGS.md) |
| -/159 | The Great Ace Attorney: Adventures | see v19987 | likely works |  |
| -/161 | Phenomeno | Nitro+ (NPA) [source] | unknown | no report |
| -/166 | Tsujidou-san no Jun'ai Road | Whale [source] | unknown |  |
| 176/- | Kisaku | AI6WIN [source] | unknown | 640x480 |
| -/176 | Togainu no Chi ~Lost Blood~ | Nitroplus System / Diesel | likely works | Steam ProtonDB platinum (3) |
| -/181 | Hatoful Boyfriend | Unity (Steam) | likely works | ProtonDB gold |
| -/183 | MELTY BLOOD | French Bread | likely works | 2002 original is a fighting game; Steam Actress Again: ProtonDB gold (51), some intro video/crash reports |
| 184/- | Toaru Hahaoya no Ayamachi ~Yukari | HSP [source] | unknown | Soft-Denchi copy cannot; HSP3 calls covered by VNprobe |
| -/184 | Bunny Black | SystemAoi [source] | unknown |  |
| -/187 | TRUE REMEMBRANCE | Comic Maker (2003) / KiriKiri remake | likely works (remake) | freeware |
| 191/- | Kyonyuu Fantasy 2 if | NekoSDK [source] | unknown | no report |
| -/193 | Tsui no Sora Remake | Artemis [source] | likely works | Artemis lab trial ran (other report) |
| -/197 | Dra†Koi | N2System [source] | unknown | ja locale (patch note says so) |
| 200/279 | Code: Realize ~Guardian of Rebirth | Otomate port | unknown | no report |
| -/204 | Family Project ~Kazoku Keikaku~ | Ikura GDL / Family Adv | cannot (Buddy/Ring disc) [guess]; new edition unknown |  |
| 213/- | Kishin Hishou Demonbane | Nitroplus System [source] | unknown | patch note: run in XP mode on Win10+ |
| -/214 | Lucy | NekoNovel [source] | likely works | ProtonDB platinum (11) |
| 217/- | Chou no Doku Hana no Kusari ~Genso | Aromarie | unknown | 800x600 |
| 218/- | WHITE ALBUM2 Mini After Story | Leaf engine [source] | works | as WA2 |
| -/219 | Never 7 | KID; Steam remaster | likely works | no ProtonDB score yet |
| -/222 | I Walk Among Zombies Vol. 1 | EntisGLS [source] | unknown | Deck verified for vol.1 |
| -/224 | Tears to Tiara | Leaf [guess] | unknown | 800x600, 3D battles |
| 225/- | Ayakashi Gohan | honeybee, not identified | unknown | no report |
| -/230 | Corpse Party: Book of Shadows | console port | likely works | ProtonDB platinum, Deck verified; 1080p |
| 232/- | MUSICUS! | Yox ADV+++ [source] | likely works | Deck verified |
| 234/- | Twinkle ☆ Crusaders | Lillian [guess] | unknown | Soft-Denchi editions cannot; 1024x640 |
| 238/- | UuultraC | ADELTA | likely works | ProtonDB platinum (3) |
| 242/- | Twinkle ☆ Crusaders | Pajamas Adventure System [source] | unknown | 1024x640 |
| 244/- | Kyonyuu Fantasy Gaiden 2 After | Waffle | unknown | DMM Player / PlayDRM editions |
| 245/- | Holy Valkyrie ExS-TIA 3 | Lusterise | unknown | 1024x768 |
| 249/- | Ayakashi Gohan ~Okawari!~ | same | unknown |  |
| -/250 | PRIMAL HEARTS | EntisGLS [source] | unknown | Steam censored edition ProtonDB platinum; Johren copy: see protection |
| 254/- | Hello, world. | Nitro+ (NPA) [source] | cannot (retail disc) | SafeDisc; 800x600 |
| 255/- | Rondo Leaflet | RondoLeaflet [source] | unknown | trial page, not run |
| -/256 | Hakuoki ~Demon of the Fleeting Blo | Otomate port | likely works | Steam ProtonDB gold |
| 258/- | Staffer Case: A Supernatural Myste | Unity [guess] | likely works | ProtonDB platinum, Deck verified |
| 261/- | Putrika 2nd.cut:For the Exquisite | Light.vn [source] | unknown | 2026 release; Deck "playable" |
| -/262 | ONE ~To the Radiant Season~ | Unity (Steam); LC-Script/RealLive old | likely works | ProtonDB platinum (3) |
| 268/- | Tsuyokiss FESTIVAL | Candy Soft | unknown | Soft-Denchi editions cannot |
| -/270 | The Princess, the Stray Cat, and M | Whale / KiriKiri | likely works | Steam ProtonDB platinum |
| 271/- | BUSTAFELLOWS Season 2 | console port | unknown | Deck note: picture not scaled correctly |
| 272/- | Clover no Kuni no Alice ~Wonderful | same | unknown | 800x600, no report |
| -/273 | Which girl should I choose? | Deal Engine / A98SYS [source] | unknown |  |
| -/277 | Higanbana no Saku Yoru ni | NScripter [source] | likely works | NScripter runs in the lab |
| -/284 | Yumina the Ethereal | Xuse ETERNAL [source] | unknown | trial on eternal-will.jp, not run; 800x600 |
| 285/- | Flowers | same | unknown | ProtonDB platinum |
| 286/- | Kotoneiro | not identified | unknown | 2026 release |
| -/286 | The Hundred Line | Media.Vision (Unity [guess]) | likely works | ProtonDB platinum (37) |
| 288/- | Saimin Seishidou | YU-RIS [source] | likely works | Soft-Denchi editions cannot |
| 290/- | CAGE | not identified | unknown | 800x600 |
| 295/- | Mesu Kyoushi 4 ~Kegasareta Kyoudan | Bishop BSArc [source] | unknown | 1024x768 |
| -/296 | ToHeart2 | Leaf | unknown | Soft-Denchi copies cannot |

## Copy protection
| Protection (releases) | What it needs | Under Wine / our app | How the app can recognise it | What to tell the user |
|---|---|---|---|---|
| Soft-Denchi (106), Paltio Soft | runtime: MSI, service `UCManSvc`, ActiveX `UCX.ocx`, `SatX4.ocx`, `UCOpgDlg.dll`, HTML pages; no kernel driver in the MSI **[tested: MSI tables]** ; online activation | does not work (details below) | `softdenchi`/`UCUtil*.dll`/`UCOpgDlg`/`UCManSvc` names in the exe's imports or strings; `SdMeter.exe`, a "ソフト電池" readme [guess for the game side] | "Needs the Soft-Denchi runtime, which does not work here yet." |
| PlayDRM (58), DLsite | per-title activation window, online | **[reported]** one user: PlayDRM works, other DLsite DRM does not https://lemmy.imagisphe.re/post/119096/419403 ; a WineHQ thread (403 to us, search excerpt only) reports no serial window https://forum.winehq.org/viewtopic.php?p=145381 ; a CrossOver community tip calls it compatible | no verified file mark | "Protected with DLsite DRM; activation may or may not open. Try it." |
| DMM Game Player (8) and DMM activation | DMM client, or Soft-Denchi with a DMM account **[reported]** https://support.dmm.com/dlsoft/article/43365 | **[reported]** DMM titles do not run (same lemmy post; GamingOnLinux https://www.gamingonlinux.com/2023/08/5-years-ago-valve-released-proton-forever-changing-linux-gaming/ ) | none verified | "Needs the DMM client." |
| Johren code (15) | store activation | **[reported]** opinion only, no test found | none | no claim |
| Steam / CEG (59) | Steam client | app ships no Steam client [source] | `steam_api*.dll`, PE section `.bind` | "Needs Steam." |
| Enigma Protector (5: Ace Attorney) | nothing extra | **[reported]** ProtonDB platinum for the Steam trilogies and Investigations (2187220, 2401970, 787480), Deck verified. Under WoWBox64 stock 0.4.4 packers can hang (see 07-emulators); 64-bit games go through FEXCore | sections `.enigma1`/`.enigma2` [guess] | nothing; suggest FEXCore/0.4.4-vn if it hangs |
| SafeDisc (5) | kernel driver `secdrv.sys` | cannot: Wine 11.9 has no `secdrv` **[source: dlls/ listing]**; SafeDisc's 32-bit driver cannot load in an arm64 container [guess] | sections `stxt371`/`stxt774`; files `00000001.TMP`, `CLCD32.DLL`, `CLOKSPL.EXE`, `drvmgt.dll`, `secdrv.sys` | "Disc protection needs a Windows driver; cannot run. A download or newer edition may." |
| StarForce (4) | own kernel drivers | cannot | sections `.sforce`/`.brick`; `protect.dll`, `protect.exe`, `sfdrv*.sys` | same |
| Alpha-ROM (4), SETTEC | disc with special sectors | cannot from an image [guess] | strings `SETTEC0000` or `\SETTEC` in `.data`/overlay | same |
| Ring Protect (3) | physical ring on the disc | cannot: our virtual disc has no physical features | `protect.pro` on the disc | same |
| Buddy (6, Ikura GDL era) | unknown; no usable source found | unknown | none | no claim |
| CD key (10) | nothing | works [guess] | none | none |
| Disc check (8) | volume label / file on disc | likely works with the virtual CD drive (School Days precedent) | none | "Mount the disc." |

Markers for SafeDisc, StarForce, Alpha-ROM and Ring Protect are taken from BinaryObjectScanner **[source]** https://github.com/SabreTools/BinaryObjectScanner (`BinaryObjectScanner/Protection/`). No removal or bypass is proposed.

### Soft-Denchi in detail **[tested]**
Vendor page https://www.paltio.co.jp/home_contents/paltiosoft/userpages/basicforuse/download/ (files `sdrt5090_x64.exe`, `sdrt5090_win32.exe`, about 32 MB, InstallShield). Vendor states Windows 7 to 11 **[reported]** https://ja.wikipedia.org/wiki/%E3%82%BD%E3%83%95%E3%83%88%E9%9B%BB%E6%B1%A0 . No game was bought or cracked; only the free runtime was installed in a throwaway prefix.
1. `_win32` package: installs its VC++ 2019 parts, then the MSI stops with 1603 (launch condition `NOT VersionNT64`).
2. `_x64` package: the InstallShield welcome and licence pages draw, but keys/clicks did not get past the licence page in the lab (cause not examined; on the phone this may or may not happen). Its MSI, run with `msiexec /i sdrt50_x64.msi /qn`, installs: files, `UCX.ocx` registered (32 and 64-bit), service `UCManSvc` registered and started. The old "UCX.ocx failed to register" report (Wine bug 52441) did not reproduce.
3. `SdMeter.exe` (the runtime's own tool) then exits 66: `LoadComm41(1) failed.(0)` from the service, `"UCOpgDlg.dll" failed to initialize`, `c0000142`. Same result on three runs. `UCOpgDlg.dll` loads in another process but its DllMain returns FALSE in this one. The service also logs `CryptVerifySignature failed (NTE_BAD_SIGNATURE)` during install.
4. Not examined further: the reason is inside the protection's own checks. Finding it may mean analysing the DRM, which needs the owner's decision. Old reports agree that it does not work: https://forum.winehq.org/viewtopic.php?t=33825 , https://forum.winehq.org/viewtopic.php?t=39018 (search excerpts).
Result for the app: no component should be offered. A game that asks for the runtime should get an honest message.

## Installers (list titles of 1996-2003)
- The phone runtime has no 16-bit support (see `../swarm/09-launchers-installers.md` F1). 16-bit setup stubs cannot run.
- List titles first released before 2003: ONE (1998), Bible Black and YU-NO old port (2000), Kisaku, Sakura Taisen 2, Never7, Kazoku Keikaku (2001), Hello world, Kikokugai, Discipline, Sakura Taisen 3, Melty Blood (2002). Whether their discs use a 16-bit stub is **not verified** (no discs).
- Easiest route for almost all: a later edition (Steam/JAST/download: ONE, Never7, YU-NO, Bible Black, Discipline, Melty Blood, Kikokugai). Sakura Taisen 2/3 and Hello world have SafeDisc/StarForce: the retail disc cannot work even if the installer does.
- Where only the installer is the problem: install on a PC and copy the folder, then use `.reg import` if the game wants registry keys (worked for Muv-Luv).
- Multi-disc installs: the virtual CD drive and "Put in E:" swap work (School Days). Installers that check the volume label after a swap are still open (docs/FINDINGS.md).
- InstallShield 5/6/7 and Wise: not tested by anyone yet. The Soft-Denchi InstallShield (recent version) stopping at its licence page is a lead, not a finding.

## Proposed fixes
| # | Fix | Size | Risk |
|---|---|---|---|
| 1 | Game page / start help: a small protection detector (table above, markers for Soft-Denchi, SafeDisc, StarForce, Alpha-ROM, Ring, Steam) that says the likely reason. Never blocks the start, no bypass advice | ~80 lines Kotlin next to `VnEngine` | low; false "cannot" if a marker is wrong, so word it "may" |
| 2 | Same detector writes `[protect] <name>` into the session log | tiny | none |
| 3 | Do not add Soft-Denchi to Missing components | none | - |
| 4 | Full-screen 1024x768 titles: `ScreenAdvisor` already offers a larger screen; nothing to do | - | - |
No Wine patch and no draft patch from this report.

## For the owner to test (each proves one thing)
1. Any bought PlayDRM title (58 releases depend on it): does the activation window open and accept the key? This is the biggest unknown.
2. A Soft-Denchi title, only if owned: confirms the lab result on the real runtime (expected: fails).
3. Kamidori or another Eushully game (engine never run; rank 52 by votes).
4. A FLOWERS volume (rank 96-110 by rating, one old movie report): does the opening play?
5. Shigatsu Youka (rank 11, free on freem.ne.jp): touch input on a LiveMaker game, and whether its 960x540 full screen is enlarged.

## Not done
- Run in the lab: the Soft-Denchi runtime, LiveMaker, Stuff Script. Voice, BGM, movies, save/load and quit were not judged in the two games (the lab cannot hear; no movie reached).
- Not run: Eushully (another agent), Comic Maker, Xuse, Littlewitch (see round 2: no download found). Lillian and Light.vn were run in round 2.
- The Soft-Denchi MSI was installed silently (`/qn`), so its licence dialog was never accepted on screen.
- Per-title web search was done only for a few top titles; for the rest "unknown" means no report was looked for or none found.
- Engine names marked [guess] are from memory.

## Round 2: official trials and freeware run in the lab (2026-12-22) [tested]
x86 lab, llvmpipe, no sound output to hear: "audio" means no error was logged. Screenshots were checked by eye.

| Engine | Sample (source) | Start ja / en | Text + advance | Save / load | Full screen, quit | Movie |
|---|---|---|---|---|---|---|
| Light.vn (64-bit, D3D11) | free game, freem.ne.jp 33167 | ok / ok | ok, menu ok | quick save writes slot + thumbnail, quick load returns to the line | 終了 exits with code 0; Alt+Return does nothing | none met |
| Lillian PJADV (Twinkle Crusaders) | official battle trial (MSI installer), lillian.jp/kurukuru | ok / **error box at start when the folder has a Japanese name** (ok from an ASCII path, only the title is garbled); app's auto Japanese locale covers it (exe resources are 0x411) | ok | quick load works after its yes/no box (which state came back was not proven) | Alt+Return to full screen and back works; close asks and waits | none met |
| Circus adv32 (D.S. -Dal Segno-) | official trial, circus-co.jp | ok / ok (title garbled) | ok, right-click menu SAVE/LOAD/CONFIG/SIZE | save screen opens, DST01.dat written; loading it back **not proven** (lab timing) | not reached (Alt+Return try landed on the title) | MPEG opening plays (picture seen) |
| Silky's / AI6WIN family (inumani digest trial, silkyssakura.jp) | official trial zip | ok / ok (title `????`) | ok | save/load **not proven** (SAVE/Q.SAVE clicks left no new save in the lab) | Alt+Return full screen works | none in trial |
| Yox ADV+++ (La luna blanca, D3D9) | freeware, freem.ne.jp 3801 | ok / not run | ok (title, New Game, CG transitions) | **not tried** | not proven | WMV logo movie plays with wined3d **and with the phone's DXVK 2.3.1** (no difference seen) |
| Rejet (Ken ga Kimi trial, otome) | official self-extractor, rejetweb.jp | ok / ok (title garbled) | ok, name entry, vertical text, ruby | slot screen opens; a save was **not proven** | not tried | MPEG-1 logo movie plays (wined3d and DXVK) |

Circus: the game window is 1280x720 plus a title bar, and its title menu (START/LOAD/CONFIG) is at the very
bottom: on the default 1280x720 screen the menu is off screen. A 1600x900 screen shows it. ScreenAdvisor
should cover this; owner to check that it offers the larger screen. Log noise `RtlLeaveCriticalSection ... is not
acquired` is harmless.

No runnable download found (dead mirrors or 404, 2026-12-23): Xuse/Yumina, Littlewitch (Rondo Leaflet), Marble/SystemC trials,
Pajamas (Nirvana, Nanatsuiro), Otomate (Lyla trial zips 404), SystemAoi (BunnyBlack 3). Still unknown in the lab.
DXVK note: Light.vn (D3D11), Yox and Rejet (D3D9) with the phone's DXVK 2.3.1 on software Vulkan looked the same as with wined3d.
