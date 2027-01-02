# Visual Novel Testing Queue (new titles for ~5 days on the phone)

Generated 2027-01-02 from the VNDB title table and research notes in `tools/vnlab/research/` (no network).  
Machine-readable copy: [`docs/test-queue.json`](test-queue.json) (`title`, optional `alt`, `vndb`, `engine`, `priority`, `why`, `watch`, `source`). Check with `python3 tools/agent/test_queue.py check --tested ../VNlator-Compatibility-list/tested.json`.

## Summary

- **125 new visual novels** in **5 themed batches** (25, 25, 25, 25, 25 each).
- Priority: **P1 42**, **P2 60**, **P3 23**. P1+P2 = 102 (~20/day for 5 days); P3 is overflow.
- **Exclusions:** every title/alias/vndb currently in `VNlator-Compatibility-list/tested.json` is excluded, as are games reported working in `docs/STATUS.md` (including Evangile/Princess Evangile, Majikoi, Rance 7, Baldr Sky, etc.).
- **No copy-protection-only entries:** every entry has a DRM-free, Steam/GOG, official-trial or freeware route. Soft-Denchi, SafeDisc, StarForce, Alpha-ROM, Ring Protect, DMM-only and SteamStub-only titles were left out; where a protected edition exists it is called out in *Watch* / *Source* and must not be used.
- **Engines targeted:** gap engines run only in the lab or never on device (Artemis, QLIE, Malie, CMVS, Softpal, System-NNN, Silky, ExHibit, EntisGLS, SystemC, Shiina Rio, KaGuYa, NekoSDK, Whale, Rejet, Light.vn, Stuff Script, Yox ADV+++, Eushully AGE, newer AdvHD), plus 64-bit engines/movies (KiriKiri Z, MAGES., Unity VideoPlayer, AQUAPLUS, HuneX, D3D11/D3D12) and old DirectDraw paths (RealLive/AVG32, NScripter, YU-RIS, AliceSoft, Majiro, Ikura GDL, LiveMaker).
- **Facts:** VNDB ids and titles come from `tools/vnlab/research/top300/titles.tsv`; trials/freeware come from `research/03-new-trials.json`, `research/catalog.md`, `research/trials/` and `research/top300/0*.md`. No URLs are invented; exact trial URLs are in those research files.

### How to use this queue

1. **About 20-25 games per day** (one day per batch). Test **P1 first**, then P2; treat P3 as optional overflow. Approximate time: 3-5 minutes per game to reach the title/first text/OP movie.
2. **One game at a time.** Use a DRM-free/Steam/GOG/official-trial/freeware copy only. Do not use cracks, Steam-emulator/SteamStub bypasses, or Soft-Denchi workarounds.
3. **Screen size:** several titles need a larger container screen (1024x768 or 1366x768+) — QLIE/AliceSoft/Amakano/Starless/YU-RIS/ExHibit and 1280x720 framed windows. Check the app's larger-screen offer and `Fit game window` for 800x600/640x480 games.
4. **Enable Settings → Logs → VN full debug** for each run. Note: title, build + patch set (`[patches]` line), emulator/preset, container screen, did it start, first Japanese/English text, movie yes/no, and any dialog. If it hangs/crashes at start, try the start-help alternate emulator once, then move on.
5. **Each checkbox row:** `[ ]` = not tested; mark `[x]` when you have started it and recorded the result. For a trial/freeware, that is still a valid engine test — no need for the full game.
6. **After each day:** send the logs/results to the orchestrator (large files stay on disk; use grep/zip, do not paste whole logs). The orchestrator triages by engine cluster, updates `docs/STATUS.md` / `docs/FINDINGS.md`, and proposes fixes.
7. **Compatibility list:** only the owner's phone/app writes `tested.json` (via Mark). Agents never edit the public list.
8. Some titles are from 18+ brands; trial/engine checks do not require reading adult content — skip if unwanted.

### Engine distribution (primary family)

| Engine family | Games |
|---|---:|
| KiriKiri 2 | 20 |
| Artemis | 13 |
| Unity | 8 |
| MAGES. | 6 |
| KiriKiri Z | 5 |
| Malie | 5 |
| NScripter | 5 |
| AliceSoft | 4 |
| CatSystem2 | 4 |
| CMVS | 3 |
| RealLive | 3 |
| SiglusEngine | 3 |
| Spike | 3 |
| AQUAPLUS | 2 |
| BGI/Ethornell | 2 |
| EntisGLS | 2 |
| FVP | 2 |
| NeXAS | 2 |
| QLIE | 2 |
| Softpal | 2 |
| System-NNN | 2 |
| Zero Escape | 2 |
| codeX | 2 |
| AI5WIN | 1 |
| AVG32 | 1 |
| AdvHD | 1 |
| Capcom | 1 |
| Eushully | 1 |
| ExHibit | 1 |
| HuneX | 1 |
| Ikura GDL | 1 |
| KaGuYa | 1 |
| Light.vn | 1 |
| LiveMaker | 1 |
| Majiro | 1 |
| Media.Vision | 1 |
| Musica | 1 |
| NekoSDK | 1 |
| Rejet | 1 |
| Shiina Rio | 1 |
| Silky | 1 |
| Stuff Script | 1 |
| SystemC | 1 |
| Whale | 1 |
| YU-RIS | 1 |
| Yox | 1 |

## Batch 1 — Artemis, QLIE, Malie, CMVS and Softpal: engines run in the lab but not yet proven on the phone

25 games · P1 12 · P2 10 · P3 3

| Done | Game / VNDB | Engine · Priority | Why in queue | Watch | Source / availability |
|---|---|---|---|---|---|
| [ ] | **Sakura no Uta -Sakura no Mori no Ue o Mau-** — *Sakura no Uta -To Dance Over the Cherry Blossoms-* <br>`v562` | Artemis Engine / BGI/Ethornell · **P1** | Artemis is popular on Steam and only reached story text in the lab; this title has Artemis and BGI editions and a DRM-free release. | Artemis movie/Lua path, Japanese locale, 1920x1080, pick the DRM-free edition (Soft-Denchi releases cannot run) | DRM-free release (VNDB); avoid Soft-Denchi editions |
| [ ] | **Sakura no Toki -Sakura no Mori no Shita o Ayumu-** <br>`v20431` | Artemis Engine · **P1** | Recent Artemis release at 1920x1080; newer Artemis builds can be 64-bit and no movie path has been judged on the phone. | movies, Japanese locale, 64-bit Artemis / arm64ec patch gap, DRM-free edition | DRM-free release (VNDB); avoid Soft-Denchi editions |
| [ ] | **Hentai Prison** — *HENPRI: HENTAI PRISON* <br>`v31055` | Artemis Engine · **P1** | Steam-era Artemis title; lab only started the free Harmonica sample, never this kind of full release. | movies/Artemis decode path, Japanese vs English locale, 1600x900 | DRM-free release (VNDB); other editions carry Johren activation |
| [ ] | **Nukige Mitai na Shima ni Sunderu Watashi wa Dou Surya Ii Desu ka?** — *NUKITASHI* <br>`v22899` | Artemis Engine / Shiina Rio · **P1** | Nukitashi is the key recent Artemis movie test called out in the phone-test list; movie playback has never been judged. | opening/in-game movies, 1600x900, DRM-free edition | DRM-free download (VNDB; research/night/test-list.md) |
| [ ] | **Nukige Mitai na Shima ni Sunderu Watashi wa Dou Surya Ii Desu ka? 2** — *NUKITASHI 2* <br>`v23741` | Artemis Engine / Shiina Rio · **P2** | Sequel on the same Artemis engine, 1600x900; useful after the first title proves Artemis movies on the phone. | movies, 1600x900, locale, DRM-free vs Steam/Johren editions | DRM-free release (VNDB); Steam/Johren editions exist |
| [ ] | **Kara no Shoujo - The Second Episode** — *Kara no Shojo - The Second Episode* <br>`v5922` | Artemis Engine / InnocentGrey / Luca System / Unity · **P1** | Sequel to Kara no Shoujo (works on the phone), so it isolates the newer Artemis/Innocent Grey engine path. | Japanese locale, opening movie, 1280x720/1920x1080, edition engine detection | DRM-free download (VNDB; research/night/test-list.md) |
| [ ] | **Kara no Shoujo - The Last Episode** — *The Shell Part III: Paradiso* <br>`v17012` | Artemis Engine / InnocentGrey · **P2** | Third entry in the series; tests the newer Artemis engine at 1280x720/1920x1080. | Japanese locale, movies, multi-edition engine detection | DRM-free download (VNDB) |
| [ ] | **AMNESIA** — *Amnesia: Memories* <br>`v7803` | Artemis Engine · **P2** | Otome Artemis port at 1920x1080; Artemis is a lab-only engine on our device so far. | D3D9/Artemis movie, 1920x1080, Japanese/English text | DRM-free release (VNDB); Steam/GOG editions where sold |
| [ ] | **Collar x Malice** <br>`v18160` | Artemis Engine · **P2** | Another Artemis otome release, 1920x1080; checks the engine on a second brand. | movies, 1920x1080, Japanese locale if Japanese release | DRM-free release (VNDB) |
| [ ] | **Amakano 3** — *AMAKANO 3* <br>`v50215` | Artemis Engine · **P3** | Newer Artemis title; Amakano series uses 1024x768 on CatSystem2 but this entry is Artemis. | 1920x1080, movies, DRM-free edition vs Soft-Denchi | DRM-free release (VNDB); avoid Soft-Denchi editions |
| [ ] | **Ryuusei World Actor** — *Meteor World Actor* <br>`v24110` | Artemis Engine · **P3** | DRM-free Artemis release at 1920x1080; broadens Artemis coverage beyond Steam-only titles. | movies, 1920x1080, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Harmonica no Yoru** — *ハルモニカの夜* <br>`(trial/freeware; no VNDB id in docs)` | Artemis Engine · **P1** | Freeware full Artemis game used in the lab (title, text, vertical text, audio init); asks for held clicks and its movie was not in the zip. | held taps/input timing, caption mojibake on en locale, movie path not present in free zip | Freeware full game (souslepaulownia.net; see research/trials/artemis.md) |
| [ ] | **Sekai no Hajimari Gokko** <br>`(trial/freeware; no VNDB id in docs)` | Artemis Engine · **P2** | Second freeware Artemis full game verified in research/03-new-trials.json; good fallback if Harmonica's movie is missing. | Artemis movie path, input timing, Japanese locale | Freeware full game (yorunohitsuji.xii.jp; in research/03-new-trials.json) |
| [ ] | **Koiken Otome** <br>`v10608` | QLIE · **P1** | QLIE was only run in the lab (Osanazuma trial); no QLIE title has been verified on the owner's phone. | desktop at least 1024x768 / QLIE 1280x960 hint, D3D9/DDraw, movies, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Ten'yoku no Asklein trial** <br>`(trial/freeware; no VNDB id in docs)` | QLIE · **P1** | Official QLIE trial from research/03-new-trials.json with a likely OP movie; QLIE pack*.pack path never ran on the phone. | QLIE pack archives, movie path, 1280x960 screen hint, Japanese locale | Official trial (route2.co.jp trial zip; URL in research/03-new-trials.json); 18+ brand |
| [ ] | **Chinkamo Twins! trial** <br>`(trial/freeware; no VNDB id in docs)` | Softpal ADV System · **P1** | Softpal lab trial reached the title but never accepted input; the real phone is the only way to tell tap/held-tap behaviour. | input polling/held tap, first-run window-mode dialog, GDI/gdiplus drawing, Japanese locale | Official/mirror trial (suezou link in research/03-new-trials.json); 18+ brand |
| [ ] | **Tensei Maou-sama wa Yuusha ni K... trial** <br>`(trial/freeware; no VNDB id in docs)` | Softpal ADV System · **P2** | 2024 Softpal trial, possibly a newer D3D11 Softpal build than the GDI-era Chinkamo trial. | renderer (D3D11?), OP movie, input/taps, Japanese locale | Publisher trial (kumanomi-soft.amusecraft.com; URL in research/03-new-trials.json) |
| [ ] | **Kajiri Kamui Kagura** <br>`v5844` | Malie · **P1** | Malie on the phone is only proven by Dies irae; this is a major 1920x1080 Malie title never run on device. | D3D9/DirectShow movies, Japanese locale, 1920x1080 | DRM-free release (VNDB) |
| [ ] | **Soushuu Senshinkan Gakuen: Hachimyoujin** <br>`v12455` | Malie · **P2** | Second Malie title at 1920x1080; checks the engine beyond Dies irae. | movies, 1920x1080, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Silverio Trinity** <br>`v19223` | Malie · **P2** | Malie title with 3840x2160 assets; checks large-window/fullscreen handling. | 4K assets/fullscreen, movies, 16:9 window | DRM-free release (VNDB) |
| [ ] | **Silverio Vendetta** <br>`v16134` | Malie · **P3** | Malie title with a DRM-free release alongside protected editions; tests 1080p/4K. | use DRM-free edition (Alpha-ROM/DMM/Soft-Denchi cannot run), movies | DRM-free release (VNDB) |
| [ ] | **Haru Uso -Passing Memories- trial** <br>`(trial/freeware; no VNDB id in docs)` | Malie · **P2** | Official/mirror Malie trial from research/03-new-trials.json with a likely OP movie. | DirectShow OP movie, Japanese locale, input | Official/mirror trial (suezou link in research/03-new-trials.json) |
| [ ] | **Amatsutsumi** <br>`v18852` | CMVS · **P1** | CMVS closes at start without the Japanese locale (lab: Nora 2 trial); Amatsutsumi is the phone-test-list DRM-free CMVS check. | Japanese locale detection ([locale] line), TheoraLib/mv movies, startup dialogs, 1280x720 | DRM-free download (VNDB; research/night/test-list.md) |
| [ ] | **Hapymaher** — *HAPYMAHER* <br>`v10957` | CMVS · **P1** | Another CMVS title, 1280x720/1920x1080; CMVS is still lab-only on our device. | Japanese locale, TheoraLib/mv movies, DRM-free edition | DRM-free release (VNDB); avoid Soft-Denchi editions |
| [ ] | **Nora to Oujo to Noraneko Heart 2 trial** <br>`(trial/freeware; no VNDB id in docs)` | CMVS · **P2** | The exact CMVS trial run in the lab: reaches story/CG in ja locale, movie path (TheoraLib.dll) never seen playing. | startup dialogs, Japanese locale required, TheoraLib movie, 800x450/960x540 window | Official/mirror trial (suezou link in research/03-new-trials.json; see research/trials/cmvs.md); 18+ brand |

## Batch 2 — KiriKiri 2 / KiriKiri Z: 64-bit engines, movie paths, gdiplus flowcharts and krmovie regressions

25 games · P1 4 · P2 9 · P3 12

| Done | Game / VNDB | Engine · Priority | Why in queue | Watch | Source / availability |
|---|---|---|---|---|---|
| [ ] | **Café Stella to Shinigami no Chou** — *Café Stella and the Reapers' Butterflies* <br>`v26414` | KiriKiri Z · **P1** | 64-bit KiriKiri Z movies lacked our patches (evr/quartz/winegstreamer); Proton reports ending-movie crashes and a gdiplus flowchart. | 64-bit engine vs engine32 fallback, OP/ending movies and -vomstyle=layer, flowchart arrows/gdiplus, DRM-free edition | DRM-free release (VNDB); avoid Soft-Denchi/Steam-client-only copies |
| [ ] | **DRACU-RIOT!** <br>`v8213` | KiriKiri Z · **P1** | 64-bit Z title with Proton reports of skipped/crashed OP; best test of the 32-bit fallback strategy. | engine.exe 64-bit vs engine32.exe, OP/ED movies, gdiplus flowchart | DRM-free release (VNDB) |
| [ ] | **LimeLight Lemonade Jam** <br>`v56650` | KiriKiri Z · **P1** | Recent Yuzusoft Z title; known version.dll proxy and -vomstyle=layer movie workaround, neither judged on phone. | PatchDlls version.dll, -vomstyle=layer movie path, 64-bit engine, flowchart | DRM-free release (VNDB) |
| [ ] | **Tenshi☆Souzou RE-BOOT!** — *Angelic☆Chaos RE-BOOT!* <br>`v40520` | KiriKiri Z · **P2** | 64-bit Z title with the same movie workaround as Senren; lab cannot judge presentation. | OP movie/-vomstyle=layer, 64-bit engine, flowchart, DRM-free edition | DRM-free release (VNDB) |
| [ ] | **Kin'iro Loveriche -Golden Time-** — *Kinkoi: Golden Time* <br>`v24717` | KiriKiri Z · **P2** | 1080p KiriKiri title with no protection listed; good clean movie/fullscreen check. | krmovie/VMR9 movie, 1920x1080 fullscreen, flowchart if present | DRM-free release (VNDB) |
| [ ] | **G-senjou no Maou** — *G-senjou no Maou - The Devil on G-String* <br>`v211` | KiriKiri 2 · **P1** | Open issue: krmovie.dll not loaded on the phone / Steam reports movie and stutter trouble; needs a device log. | krmovie.dll presence and load warnings, movie, 1280x720/800x600, plugin folder layout | DRM-free release (VNDB); Steam edition also exists (check krmovie.dll under plugin/ or next to exe) |
| [ ] | **Ooe** <br>`v30925` | KiriKiri 2 · **P2** | 1280x720 DRM-free KiriKiri title; checks windowed/fullscreen modes on the default 720p screen. | 1280x720 framed window, fullscreen scaling, text rendering | DRM-free release (VNDB) |
| [ ] | **Fata Morgana no Yakata** — *The House in Fata Morgana* <br>`v12402` | KiriKiri 2 / Unity · **P2** | 800x600 original KiriKiri build and a Unity edition both exist; tests edition detection and old 800x600 scaling. | edition detection, 800x600 scaling/fonts, English text, movies if present | DRM-free release (VNDB); Steam/GOG editions |
| [ ] | **Fata Morgana no Yakata -Another Episodes-** — *The House in Fata Morgana: A Requiem for Innocence* <br>`v18397` | KiriKiri 2 / Unity · **P3** | Sequel/fan-disc with the same KiriKiri/Unity split; low-risk follow-up. | edition detection, 800x600 scaling, English fonts | Steam/GOG editions (DRM-free where available) |
| [ ] | **Amatsukaze ~Kugutsu Jinpuu-chou~** <br>`v1046` | KiriKiri 2 · **P2** | Old 800x600 KiriKiri 2 title; covers the DirectDraw/GDI drawer and old krmovie path. | DirectDraw/GDI drawer, old krmovie, Japanese locale, 800x600 | DRM-free release (VNDB) |
| [ ] | **Rui wa Tomo o Yobu** <br>`v776` | KiriKiri 2 · **P2** | 800x600 KiriKiri title with no protection; old-engine regression check. | old drawer/movies, 800x600, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Clover Day's** <br>`v13325` | KiriKiri 2 / Unity · **P3** | Plus/edition split where WineD3D is suggested if it does not start; checks edition detection. | edition detection, D3D9 vs WineD3D start, 1280x720 | Steam release (Plus edition); DRM-free where available |
| [ ] | **Maitetsu** <br>`v18131` | KiriKiri 2 · **P2** | Known locale issue (Invalid character/black screen without ja locale); verify the app's Japanese detection. | Japanese locale line, 1280x720, DRM-free vs Steam-client edition | DRM-free release (VNDB); Steam edition may need the Steam client |
| [ ] | **Hitotsu Yane no, Tsubasa no Shita de** — *Under One Wing* <br>`v17827` | KiriKiri 2 · **P3** | 1280x720 DRM-free KiriKiri title; broadens recent KiriKiri coverage. | movies, 1280x720, Japanese locale | DRM-free release (VNDB) |
| [ ] | **D.C.5 ~Da Capo 5~** <br>`v36687` | KiriKiri 2 · **P2** | Newer entry in a long series; DRM-free release exists alongside Soft-Denchi. | OP/ED movies, 1280x720, Japanese locale, DRM-free edition | DRM-free release (VNDB) |
| [ ] | **Tokyo 24-ku** <br>`v25712` | KiriKiri 2 · **P3** | KiriKiri title with no protection listed; fills a gap in recent KiriKiri coverage. | movies, fullscreen, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Tokeijikake no Ley Line -Tasogaredoki no Kyoukaisen-** — *A Clockwork Ley-Line: The Borderline of Dusk* <br>`v10016` | KiriKiri 2 · **P2** | Proton reports launcher/CONFIG.exe and WMV trouble; the fix lead is running LayLine.exe directly. | launcher vs direct LayLine.exe, WMV opening, 1280x720, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Tokeijikake no Ley Line -Zan'ei no Yoru ga Akeru Toki-** — *A Clockwork Ley-Line: Daybreak of Remnants Shadow* <br>`v11093` | KiriKiri 2 · **P3** | Third Ley-Line title; same launcher/WMV risk, good regression partner. | direct exe launch, WMV movie, 1280x720 | DRM-free release (VNDB) |
| [ ] | **SeaBed** <br>`v19273` | KiriKiri 2 / Unity · **P3** | 1440x1080 KiriKiri build plus a Unity Steam build; one report says black until full screen is toggled. | fullscreen toggle/zoom, edition detection, 1440x1080 scaling | DRM-free release (VNDB); Steam/GOG editions |
| [ ] | **Suki to Suki to de Sankaku Ren'ai** — *Sankaku Renai: Love Triangle Trouble* <br>`v19444` | KiriKiri 2 · **P3** | DRM-free edition available; 1280x720 movie/text check. | movies, 1280x720, Japanese/English text, DRM-free edition | DRM-free release (VNDB) |
| [ ] | **11eyes -Tsumi to Batsu to Aganai no Shoujo-** <br>`v729` | KiriKiri 2 · **P3** | Older KiriKiri title with a DRM-free release; 800x600/1280x720 split. | old drawer, 800x600/1280x720, movies, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Ren'ai, Karichaimashita** — *Renai Karichaimashita: Koikari - Love For Hire* <br>`v25366` | KiriKiri 2 · **P3** | DRM-free 720p/1440p KiriKiri title; tests high-resolution window vs host screen. | 1280x720/2560x1440 window scaling, movies, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Hello Lady!** <br>`v13631` | KiriKiri 2 · **P3** | DRM-free release exists alongside a Johren-activation edition; 1080p movie check. | OP movie, 1920x1080, DRM-free edition | DRM-free release (VNDB) |
| [ ] | **Wagamama High Spec** — *WAGAMAMA HIGH SPEC* <br>`v17823` | KiriKiri 2 · **P3** | DRM-free 1280x720 KiriKiri title; cheap regression for text/movies. | movies, 1280x720, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Koi ga Saku Koro Sakura Doki** — *Saku Saku: Love Blooms with the Cherry Blossoms* <br>`v10304` | KiriKiri 2 · **P3** | Proton reports movie/stutter trouble (silver tier); DRM-free release avoids Soft-Denchi. | krmovie movie/stutter, 1280x720, DRM-free edition | DRM-free release (VNDB) |

## Batch 3 — 64-bit modern engines: MAGES., AQUAPLUS, Unity VideoPlayer, Spike/HuneX/Media.Vision and D3D11/D3D12

25 games · P1 10 · P2 12 · P3 3

| Done | Game / VNDB | Engine · Priority | Why in queue | Watch | Source / availability |
|---|---|---|---|---|---|
| [ ] | **STEINS;GATE 0** <br>`v17102` | MAGES. Engine · **P1** | MAGES. 64-bit-capable D3D11 port; needs the 60 fps cap and tests WMV/MP4 movies outside Steins;Gate 1. | 60 fps cap, opening movie, XAudio/voices, CoZ-style dinput8 patch if used, 1920x1080 | Steam release (research/night/test-list.md) |
| [ ] | **CHAOS;CHILD** <br>`v14018` | MAGES. Engine · **P1** | Second MAGES. title; DRM-free/Steam release exists and small text on a phone is a known concern. | 60 fps cap, opening movie, small text/1080p, DRM-free edition | DRM-free release (VNDB); Steam/GOG editions |
| [ ] | **CHAOS;HEAD NOAH** <br>`v22505` | MAGES. Engine / N2System / Nitrosharp · **P1** | MAGES. engine with multiple editions/engines (N2System, Nitrosharp); DRM-free release. | engine detection (.mpk etc.), 60 fps cap, movies, 1024x600/1920x1080 | DRM-free release (VNDB) |
| [ ] | **ROBOTICS;NOTES** <br>`v5883` | MAGES. Engine · **P2** | MAGES. science-adventure title; DaSH cousin crashes on Proton, try WineD3D if needed. | opening movie, 60 fps cap, 1920x1080, WineD3D fallback if crash | DRM-free release (VNDB); Steam/GOG editions |
| [ ] | **STEINS;GATE: Hiyoku Renri no Darling** — *STEINS;GATE: My Darling’s Embrace* <br>`v6618` | MAGES. Engine / Ren'Py · **P2** | MAGES. spin-off with 1024x576/1920x1080 releases; tests MAGES. movie/speed again. | 60 fps cap, movie, 1024x576/1080p, engine detection | DRM-free release (VNDB); Steam/GOG editions |
| [ ] | **Never7 -the end of infinity-** — *Never 7 - The End of Infinity* <br>`v248` | MAGES. Engine / LOVE · **P2** | MAGES. remaster with a DRM-free release alongside Soft-Denchi; 1600x1200/1920x1080. | remaster engine, 1600x1200/1080p, movie, DRM-free edition | DRM-free release (VNDB) |
| [ ] | **Kono Yo no Hate de Koi o Utau Shoujo YU-NO** — *YU-NO - The Girl that Chants Love at the Edge of the World* <br>`v1377` | AI5WIN / MAGES. Engine · **P2** | MAGES. remake (old release was AI5WIN); ProtonDB gold, 1920x1080. | remake engine detection, movies, 1920x1080 | Steam release (ProtonDB gold per research/top300/05); DRM-free where sold |
| [ ] | **Utawarerumono: Futari no Hakuoro** — *Utawarerumono: Mask of Truth* <br>`v18717` | AQUAPLUS Engine · **P1** | 64-bit D3D11 AQUAPLUS remaster; 720p with 3D/battle scenes, never run on the phone. | 64-bit D3D11 rendering, battle/3D performance, movies, 1280x720 | Steam/DLsite (per research/night/test-list.md for the series) |
| [ ] | **Utawarerumono: Itsuwari no Kamen** — *Utawarerumono: Mask of Deception* <br>`v7721` | AQUAPLUS Engine · **P1** | 64-bit D3D11 remaster and first part of the duology; battle tutorial is the stress point. | battle/3D performance, movies, 1280x720, 64-bit build | Steam/DLsite (research/night/test-list.md) |
| [ ] | **Dangan Ronpa: Kibou no Gakuen to Zetsubou no Koukousei** — *Danganronpa: Trigger Happy Havoc* <br>`v7014` | Spike (Unity port / 32-bit D3D9) · **P1** | First Spike Chunsoft title; pre-rendered movies and 3D on D3D9, many votes. | opening/class-trial movies, direct3d component (default on), 3D performance | Steam/GOG (research/night/test-list.md) |
| [ ] | **Super Dangan Ronpa 2 Sayonara Zetsubou Gakuen** — *Danganronpa 2: Goodbye Despair* <br>`v7679` | Spike (own engine) · **P2** | Sequel with the same pre-rendered movie path; needs Steam client on some editions. | movies, direct3d component, 3D, Steam client check | Steam (may need Steam client) / GOG if owned (research/night/test-list.md) |
| [ ] | **New Dangan Ronpa V3 Minna no Koroshiai Shingakki** — *Danganronpa V3: Killing Harmony* <br>`v18334` | Spike (64-bit D3D11) · **P1** | Heavy 64-bit 3D Spike title; opening movie freeze or green bar reported on Proton 10/11. | opening movie, FEX vs WoWBox64 performance, 3D frame rate | Steam/GOG (research/night/test-list.md) |
| [ ] | **Kyokugen Dasshutsu - 9-Jikan 9-Nin 9 no Tobira** — *999: Nine Hours, Nine Persons, Nine Doors* <br>`v3112` | Zero Escape (own) · **P2** | DirectShow WMV movies inside a console port; Deck marks it unsupported although ProtonDB is platinum. | intro WMV movie, escape-room input, Steam client check | Steam release (Steam client may be required; research/night/test-list.md) |
| [ ] | **Kyokugen Dasshutsu ADV - Zennin Shibou Desu** — *Zero Escape: Virtue's Last Reward* <br>`v7809` | Zero Escape (own) · **P2** | Second Zero Escape port; same WMV/DirectShow path. | WMV movies, 3D/input, Steam client check | Steam release (Steam client may be required) |
| [ ] | **AI: Somnium Files** — *AI: THE SOMNIUM FILES* <br>`v26532` | Unity (64-bit) · **P1** | 64-bit Unity VN with many videos; key test of the Unity VideoPlayer fix and 64-bit patch coverage. | Unity video vendor fix (AMD GPU report), movies, 64-bit Unity, 1920x1080 | Steam/GOG (DRM-free GOG preferred; Steam edition may need client) |
| [ ] | **AI: Somnium Files - nirvanA Initiative** — *AI: THE SOMNIUM FILES - nirvanA Initiative* <br>`v31469` | Unity (64-bit) · **P2** | Sequel on the same 64-bit Unity path; broadens Unity VideoPlayer evidence. | Unity video fix, movies, 64-bit Unity, 1920x1080 | Steam/GOG (DRM-free GOG preferred) |
| [ ] | **NEEDY GIRL OVERDOSE** — *NEEDY STREAMER OVERLOAD* <br>`v33493` | Unity · **P1** | Small 64-bit Unity VN that uses many video clips; best low-cost Unity VideoPlayer proof on the phone. | Unity video vendor fix, video clips, 1920x1080, short session | Steam/GOG (DRM-free where available; research/night/test-list.md) |
| [ ] | **Gyakuten Saiban** — *Phoenix Wright: Ace Attorney* <br>`v711` | Unity (Capcom) · **P2** | Capcom's 64-bit Unity port from another studio; checks Unity build outside visual-novel-specific engines. | 64-bit Unity, title/options/first trial, text scaling, Steam client check | Steam (Ace Attorney Trilogy) |
| [ ] | **Gyakuten Kenji 2** — *Ace Attorney Investigations 2: Prosecutor's Gambit* <br>`v6639` | Unity (Capcom; D3D12, Enigma) · **P2** | D3D12 collection with Enigma Protector; tests VKD3D 2.14.1 and packer under FEX/WoWBox64. | VKD3D 2.14.1 setting, D3D12 on Turnip, Enigma/packer hang under emulator, Steam client | Steam (Ace Attorney Investigations Collection) |
| [ ] | **Dai Gyakuten Saiban 2 -Naruhodou Ryuunosuke no Kakugo-** — *The Great Ace Attorney 2: Resolve* <br>`v19987` | Capcom (D3D11) · **P3** | 1080p D3D11 console-port bundle; ProtonDB gold/Deck verified but needs Steam client. | D3D11 1080p performance, Steam client check, text rendering | Steam (The Great Ace Attorney Chronicles) |
| [ ] | **HUNDRED LINE -Saishuu Bouei Gakuen-** — *The Hundred Line -Last Defense Academy-* <br>`v54897` | Media.Vision Game Library · **P2** | 64-bit D3D11 game by Media.Vision; April 2026 update crashed on Proton 10, fine on Proton 9. | D3D11 performance, start/update crash, Steam client check | Steam release |
| [ ] | **Mahoutsukai no Yoru** — *Witch on the Holy Night* <br>`v777` | HuneX (64-bit D3D11) / KiriKiri · **P1** | HuneX 64-bit console port; Proton reports error loop, artifacts and skipped opening movie. | opening movie, error loop, D3D artifacts/WineD3D fallback, 1024x576/1920x1080 | Steam release (research/night/test-list.md); avoid Disc-check-only copies |
| [ ] | **Rei-Jin-G-Lu-P** — *Raging Loop* <br>`v21289` | Unity · **P2** | Unity release with 1280x720/3840x2160; tests Unity VideoPlayer and Steam client behaviour. | Unity video fix if movies play, 720p/4K scaling, Steam client check | Steam release (Steam DRM listed on VNDB; may need client) |
| [ ] | **Corpse Party: Blood Covered** — *Corpse Party* <br>`v2632` | Unity (2021) · **P3** | Unity 2021 port at 640x480 with DRM-free release; tests old aspect/Unity video. | Unity video fix, 640x480 scaling, text/fonts | DRM-free release (VNDB); Steam/GOG |
| [ ] | **PARANORMASIGHT FILE23: Honjo Nanafushigi** — *PARANORMASIGHT: The Seven Mysteries of Honjo* <br>`v42561` | Unity · **P3** | Square Enix Unity title, Deck verified; low-risk 1080p Unity video check. | Unity video fix, 1920x1080, text/fonts | Steam/GOG (DRM-free where available) |

## Batch 4 — Classic DirectDraw and old-era engines: RealLive/AVG32, NScripter, YU-RIS, AliceSoft, Majiro, Ikura, LiveMaker, plus small engines

25 games · P1 10 · P2 14 · P3 1

| Done | Game / VNDB | Engine · Priority | Why in queue | Watch | Source / availability |
|---|---|---|---|---|---|
| [ ] | **CLANNAD** <br>`v4` | RealLive · **P1** | RealLive 800x600 DirectDraw/AVI/MPEG; movies fail on Proton reports and strict Japanese locale is required. | Japanese locale detection, DirectDraw mode, movies, 800x600 fonts | GOG/Steam (DRM-free edition preferred; Steam also listed) |
| [ ] | **planetarian ~Chiisana Hoshi no Yume~** — *planetarian ~Dream of Little Star~* <br>`v34` | RealLive / SiglusEngine · **P1** | Breaks without Japanese locale (reported); classic RealLive 800x600 test. | Japanese locale line, DirectDraw 800x600, fonts, movie | Steam release (may need client); use DRM-free release where available |
| [ ] | **Little Busters!** <br>`v5` | RealLive / Luca System · **P2** | RealLive 1280x720/800x600, but retail discs are Alpha-ROM; test a download/English Edition instead. | Japanese/English locale, movies, 1280x720 window, avoid Alpha-ROM disc | Steam English Edition (Steam DRM; Alpha-ROM retail disc cannot run) |
| [ ] | **Sayonara o Oshiete ~Comment te Dire Adieu~** <br>`v1200` | AVG32 / SiglusEngine · **P2** | Old AVG32 640x480 title with DRM-free release; DirectDraw/scaling and audio are the risks. | 640x480 scaling/taps, DirectDraw, MIDI/CD audio, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Umineko no Naku Koro ni** — *Umineko When They Cry - Question Arcs* <br>`v24` | NScripter · **P1** | Original NScripter release (Steam editions are Unity); 640x480/1280x960 scaling and movie path. | NScripter vs Unity edition detection, 640x480 scaling, wcmpg movie, Japanese locale | DRM-free release (VNDB; 07th Expansion); Steam edition is Unity |
| [ ] | **Umineko no Naku Koro ni Chiru** — *Umineko When They Cry - Answer Arcs* <br>`v2153` | NScripter · **P1** | Original NScripter answer arcs; same scaling/movie path as Question Arcs. | edition detection, 640x480/1280x960 scaling, wcmpg movie | DRM-free release (VNDB; 07th Expansion); Steam edition is Unity |
| [ ] | **Higurashi no Naku Koro ni** — *Higurashi When They Cry - Question Arcs* <br>`v67` | NScripter / BGI/Ethornell · **P2** | Original NScripter release mixed with BGI/Unity editions; tests old cp932 and movie path. | edition detection, MCI/wcmpg movie, 640x480 scaling, Japanese locale | DRM-free release (VNDB; 07th Expansion); Steam edition is Unity |
| [ ] | **Higanbana no Saku Yoru ni - Dai Ichi Ya** — *Higanbana no Saku Yoru ni - The First Night* <br>`v7576` | NScripter · **P2** | 640x480 NScripter title with an official trial/SFX; good old-scaling and installer test. | self-extracting installer, 640x480 scaling, Japanese locale, movie if any | Free trial (07th-expansion.net, research/catalog.md); DRM-free full release |
| [ ] | **Ciconia no Naku Koro ni** — *Ciconia When They Cry* <br>`v24770` | NScripter / ONScripter-family · **P2** | ONScripter-family original with engine-internal video and 1280x720; tests video decode outside Wine media DLLs. | engine-internal video path, SFX installer, 1280x720, Japanese/English text | Free trial (07th-expansion.net, research/catalog.md); DRM-free release |
| [ ] | **STARLESS** — *Starless: Nymphomaniac's Paradise* <br>`v3161` | Majiro · **P2** | Old Majiro engine (DDraw/D3D) at 1024x768; Majiro's WMV scene movies were never judged on the phone. | 1024x768 larger screen offer, WMV scene movies, Japanese locale, DRM-free edition | DRM-free release (VNDB); avoid Soft-Denchi/PlayDRM-only copies |
| [ ] | **euphoria** <br>`v6540` | YU-RIS · **P1** | YU-RIS MCI "MPEGVideo" movies and 1024x768 screen requirement; named in the phone-test list. | MCI movie playback, 1024x768 screen offer/full screen, Japanese locale | MangaGamer DRM-free release (research/night/test-list.md) |
| [ ] | **Rance 03 - Leazas Kanraku** — *Rance 03 - The Fall of Leazas* <br>`v17642` | AliceSoft System4.X · **P1** | System4 1024x768 title; checks the larger-screen offer and AliceSoft movies on device. | 1024x768 clipping / larger screen offer, movies, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Rance 01 - Hikari o Motomete -** — *Rance 01 - Quest for Hikari* <br>`v14022` | AliceSoft System4.X · **P1** | System4 1024x768; MangaGamer release named in test-list as the larger-screen test. | 1024x768 fullscreen/larger screen offer, DDraw/D3D, Japanese locale | DRM-free release (VNDB; MangaGamer per research/night/test-list.md) |
| [ ] | **Rance IX - Helman Kakumei -** — *Rance IX - The Helmanian Revolution* <br>`v13802` | AliceSoft System4.X · **P2** | DrawMovie3 .alm movies fail on Proton 8; test AliceSoft's newer movie path on our Wine. | DrawMovie3/.alm movies, 1280x720, Japanese locale | DRM-free release (VNDB); owner copy per research/top300/03 |
| [ ] | **Kichikuou Rance** <br>`v2045` | AliceSoft System3.X · **P2** | Free-distribution System3 640x480 game; likely exercises DirectDraw palette, MIDI/CD audio and CD checks. | 640x480 scaling, palette DirectDraw, MIDI/CD audio, Japanese locale | Free-distribution release (AliceSoft; research/catalog.md) |
| [ ] | **Kana ~Imouto~** — *Kana -Little Sister-* <br>`v2` | Ikura GDL / KiriKiri / NScripter · **P2** | Ikura GDL old-era title at 1152x864 with DRM-free release; high yield for old display modes. | 1152x864 full screen/larger screen, DirectDraw, AVI movie, Japanese locale | DRM-free release (VNDB); avoid Buddy/Ring-Protect discs |
| [ ] | **Shigatsu Youka** <br>`v27916` | LiveMaker · **P1** | LiveMaker works in the lab but never ran on the phone; click/tap polling and 960x540 full screen are unproven. | held taps/mouse move before click, fullscreen 960x540 picture position, Japanese locale | Freeware (freem.ne.jp 19917; research/top300/02 and 05) |
| [ ] | **EXTRAVAGANZA ~Mushi Mederu Shoujo~** <br>`v324` | System-NNN · **P2** | System-NNN lab trial reached story text; 800x600 with movie/*.wmv, no phone run. | WinRAR SFX Japanese folder names, DirectShow movie/*.wmv, 800x600 | DRM-free release (VNDB); avoid Soft-Denchi/PlayDRM-only editions |
| [ ] | **Gore Screaming Show** <br>`v933` | System-NNN · **P1** | Known compatibility lead: letters far apart needs a ddraw.dll proxy from the game folder (PatchDlls covers ddraw). | ddraw.dll proxy loading, letter spacing/fonts, Japanese locale, 800x600 | DRM-free release (VNDB); avoid Soft-Denchi editions |
| [ ] | **Nanairo Reincarnation** <br>`v15473` | Silky Engine · **P2** | Silky Engine D3D9+d3dx9_43 lab trial; window 1280x720+frame is cut on default 720p screen. | launcher start.exe, 1280x720 framed window/larger screen offer, movies | Official demo (silkysplus.jp in research/03-new-trials.json); DRM-free release |
| [ ] | **Imouto Paradise! ~Onii-chan to Gonin no Imouto no Ecchi Shimakuri na Mainichi~** — *Imouto Paradise!* <br>`v5295` | ExHibit · **P2** | ExHibit lab trial worked; 1024x600 and window taller than 720p with caption, never run on phone. (Princess Evangile is already in tested.json as Evangile.) | 1024x600 title/first choice, window/frame fit, movies, DRM-free edition | DRM-free release (VNDB); avoid PlayDRM-only copies |
| [ ] | **Yosuga no Sora** <br>`v1194` | EntisGLS / KiriKiri / Godot · **P1** | EntisGLS old engine (800x600) with KiriKiri/Godot editions; EntisGLS image/movie DLLs never judged on device. | edition detection, EntisGLS ERI/MIO decoding, 800x600, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Ane Club trial** — *Anebu trial* <br>`(trial/freeware; no VNDB id in docs)` | SystemC (Marble/Candy Soft) · **P2** | Lab coped with 'may not be installed' and the installer never completed; phone test checks installer and SystemC startup. | IHS.exe installer completion, publisher path, Japanese locale, startup | Official/mirror trial (suezou link in research/03-new-trials.json; details in research/04-trial-results.md) |
| [ ] | **Shojo Mama trial** <br>`(trial/freeware; no VNDB id in docs)` | Shiina Rio · **P2** | Shiina Rio self-extracting DirectDraw-era trial downloaded in the lab but never run; tests SFX unpack and old visuals. | self-extracting exe, DirectDraw 640x480/800x600, movie in path, Japanese locale | Official trial (raidsys.sakura.ne.jp; URL in research/03-new-trials.json) |
| [ ] | **Tsubasa o Kudasai trial** <br>`(trial/freeware; no VNDB id in docs)` | EntisGLS · **P3** | Older EntisGLS official trial (2009) that reached story text in lab; complements Yosuga no Sora's old EntisGLS path. | EntisGLS own movie DLL, DirectDraw, 1280x720 framed window, Japanese locale | Official trial (skysphere.jp; URL in research/03-new-trials.json) |

## Batch 5 — Siglus, BGI, CatSystem2, FVP, codeX, NeXAS, Musica and remaining small engines: movies, fonts and audio

25 games · P1 6 · P2 15 · P3 4

| Done | Game / VNDB | Engine · Priority | Why in queue | Watch | Source / availability |
|---|---|---|---|---|---|
| [ ] | **anemoi** <br>`v47937` | SiglusEngine · **P1** | Siglus WMV + .omv movie path reported broken on newer Wine; official free trial avoids the retail protection. | WMV opening movie, Siglus font-by-name lookup, 1920x1080, use free trial only (retail is DRM-protected) | Official trial (va-trialdist.azureedge.net; research/catalog.md); retail PlayDRM/Soft-Denchi not usable |
| [ ] | **Kin'iro Loveriche** — *Kinkoi: Golden Loveriche* <br>`v21852` | SiglusEngine / Unity · **P1** | Siglus/Unity 1080p title; patch 1.13 needed for full screen and DRM-free edition exists. | fullscreen switching/patch level, OP movie, 1920x1080, edition detection | DRM-free release (VNDB); Steam/GOG editions |
| [ ] | **LOOPERS** <br>`v29445` | SiglusEngine / Luca System · **P2** | Official DLsite trial with .omv/WMV movies; retail release is protected so test the free trial. | .omv/WMV movie decode, 1920x1080, Japanese locale, trial versus retail DRM | Official DLsite trial (trial.dlsite.com; research/03-new-trials.json); retail PlayDRM/Soft-Denchi/Steam |
| [ ] | **Ao no Kanata no Four Rhythm** — *Aokana - Four Rhythms Across the Blue* <br>`v12849` | BGI/Ethornell / Unity · **P1** | BGI movies show test-pattern on stock Proton; DRM-free release avoids Soft-Denchi/Steam issues. | BGI movie/test-pattern, 1280x720/1080p, edition detection, DRM-free edition | DRM-free release (VNDB); Steam/GOG editions exist |
| [ ] | **Kudan no Folklore trial** <br>`(trial/freeware; no VNDB id in docs)` | BGI/Ethornell · **P2** | BGI official trial with OP movie; BGI retail/trials need Setup.exe first (lab finding). | run Setup.exe/installer, OP movie, Japanese locale, fonts | Official trial (sukerasparo.com; URL in research/03-new-trials.json) |
| [ ] | **Ikinari Anata ni Koishiteiru** <br>`v5240` | CatSystem2 · **P1** | CatSystem2 lab trial (ikikoi_trial) works; phone still lacks a movie.int/CatSystem2 font test. | CatSystem2 D3D9+GDI, movie.int playback, property-sheet/font metrics, 1024x576 | DRM-free release (VNDB); official trial documented in research/catalog.md |
| [ ] | **Amakano** <br>`v15679` | CatSystem2 · **P2** | CatSystem2 at 1024x768, needs larger-screen offer; DRM-free release exists alongside Soft-Denchi. | 1024x768 clipping/larger screen offer, CatSystem2 movies, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Newton to Ringo no Ki** — *Newton and the Apple Tree* <br>`v20330` | CatSystem2 · **P2** | CatSystem2 1280x720 DRM-free; broadens CatSystem2 coverage beyond Grisaia/Cyanotype. | CatSystem2 D3D9+GDI, movies, 1280x720, text/fonts | DRM-free release (VNDB) |
| [ ] | **Himawari** — *Himawari - The Sunflower -* <br>`v210` | CatSystem2 / KiriKiri · **P2** | Double CatSystem2/KiriKiri editions and a report of black screen after the opening movie. | edition detection, black-after-OP report, movie, 800x600/960x544 | Steam/GOG (DRM-free where available) |
| [ ] | **Sakura, Moyu. -as the Night's, Reincarnation-** — *Sakura, Moyu -as the Night's, Reincarnation-* <br>`v22313` | FVP (Favorite) · **P1** | FVP requires Japanese locale (app picks it by engine); WMV movie and 1280x720 never phone-tested. | [locale] Japanese program line, WMV movie, 1280x720, DRM-free edition | DRM-free release (VNDB); avoid Soft-Denchi discs |
| [ ] | **Irotoridori no Hikari** — *The Colorful Light -The Eternal Chapter In World's End Tale-* <br>`v10028` | FVP (Favorite) · **P2** | FVP 1024x640/1920x1080 release; tests locale-by-engine and WMV/MPEG movies. | Japanese locale detection, movie, 1024x640/1080p, DRM-free edition | DRM-free release (VNDB) |
| [ ] | **Kagerou Touryuuki** <br>`v835` | codeX RScript (Liar-soft) · **P2** | Liar-soft codeX 800x600 with DirectDraw/GDI drawing and MPEG DirectShow movies. | MPEG movie, 800x600, Japanese locale, DirectDraw/GDI | DRM-free release (VNDB) |
| [ ] | **Kindred Spirits on the Roof demo** <br>`(trial/freeware; no VNDB id in docs)` | codeX RScript · **P2** | Lab reached the title but START/clicks did nothing; only a real phone tap can prove this path. | title input/taps, 800x600, English text, Vorbis ACM audio | Free demo (MangaGamer S3 URL in research/03-new-trials.json; details in research/04-trial-results.md) |
| [ ] | **Maji de Watashi ni Koishinasai! A-1** <br>`v20598` | NeXAS · **P2** | NeXAS 800x600 spin-off with no protection; expands NeXAS beyond Majikoi/Baldr Sky. | NeXAS D3D9 movies, 800x600 scaling, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Maji de Watashi ni Koishinasai! A-2** <br>`v20599` | NeXAS · **P3** | Second NeXAS spin-off; cheap follow-up after A-1. | movies, 800x600 scaling, Japanese locale | DRM-free release (VNDB) |
| [ ] | **eden* They were only two, on the planet.** — *Eden* They Were Only Two, On The Planet* <br>`v1286` | Musica (minori) · **P1** | minori engine movie path; Proton reports crash after the intro movie on some builds. | intro movie/crash after movie, DirectDraw/D3D, audio, 1024x640 | DRM-free release (MangaGamer/GOG; research/night/test-list.md) |
| [ ] | **Mamagoto ~Mama to Naisho no Ecchi Shimasho~** <br>`v26530` | KaGuYa · **P3** | KaGuYa D3D9 lab trial only; 1280x720 plus caption needs the larger-screen offer. | 1280x720 framed window/larger screen, title/text, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Kyonyuu Fantasy** — *Funbag Fantasy* <br>`v2762` | NekoSDK · **P2** | NekoSDK D3D8 lab trial; resolution picker greys out 4:3 modes of 1024x768+ on a 720p screen. | D3D8 rendering, resolution picker on 720p screen, Japanese locale, DRM-free edition | DRM-free release (VNDB); avoid PlayDRM-only editions |
| [ ] | **Tsujidou-san no Jun'ai Road** <br>`v9879` | Whale · **P3** | Whale engine D3D9 with TheoraLib/own video path; lab trial succeeded, phone never. | TheoraLib movie path, 1920x1080, title/text, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Ken ga Kimi** — *Ken ga Kimi: The Name of the Sword* <br>`v11472` | Rejet Engine / Unity · **P2** | Rejet 1024x576 otome title; lab trial reached name entry, vertical text and ruby (MPEG logo movie). | name entry, vertical text/ruby fonts, MPEG movie, 1024x576, Japanese locale | DRM-free release (VNDB); Steam/GOG editions where sold |
| [ ] | **Putrika 2nd.cut:For the Exquisite Attire** <br>`v57718` | Light.vn (64-bit) · **P3** | Recent Light.vn 64-bit D3D11 release; Light.vn free sample passed in lab, phone never. | 64-bit Light.vn rendering, mouse/taps, text, Japanese locale | DRM-free release (VNDB) |
| [ ] | **Kitto, Sumiwataru Asairo Yori mo,** <br>`v1483` | Stuff Script Engine · **P2** | Stuff Script lab trial reached title/text/particles; full release may carry PlayDRM. | use free trial if possible, PlayDRM activation risk on full copy, 800x600, Japanese locale | Free trial / full copy may carry PlayDRM (research/top300/05) |
| [ ] | **MUSICUS!** <br>`v22783` | Yox ADV+++ · **P2** | Yox D3D9 lab trial played a WMV logo movie on wined3d and DXVK 2.3.1; Deck verified. | WMV logo movie, D3D9/720p, DRM-free edition vs Soft-Denchi | DRM-free release (VNDB) |
| [ ] | **Tenmei no Conquista trial** <br>`(trial/freeware; no VNDB id in docs)` | Eushully AGE · **P2** | Eushully AGE lab trial (2020) installed and reached story text with D3D11/Direct2D/DirectWrite/MF; old AGE titles not run and Kamidori is already tracked separately. | D3D11/Direct2D/DirectWrite text, Media Foundation movie, larger screen for 1280x720+frame, Japanese locale | Official trial documented in research/top300/03 round 2 (retail protection varies) |
| [ ] | **Tengoku no Vinea trial** <br>`(trial/freeware; no VNDB id in docs)` | AdvHD / WillPlus (DX11Effect.arc) · **P2** | Newer AdvHD with DX11Effect.arc is an unverified gap (IMHHW is the older AdvHD path). | DX11Effect.arc/newer AdvHD renderer, D3D11, movie, Japanese locale | Official trial (willplus-download.com/ensemble/tengoku; research/catalog.md) |

## Verification / caveats

- Excluded against `VNlator-Compatibility-list/tested.json` by exact normalized title, aliases and VNDB id (56 tested entries, including titles reported working in `docs/STATUS.md`). Sequels/spin-offs use distinct VNDB ids (e.g. Kara no Shoujo 2/3, Rance 01/03/IX, Steins;Gate 0, Majikoi A-1/A-2).
- `Princess Evangile` was removed because `docs/STATUS.md` / `tested.json` already list `Evangile` as working; `Imouto Paradise!` (ExHibit) replaces it.
- Steam entries flagged `Steam DRM/CEG` may ask for the Steam client (which the app does not ship): prefer GOG/DRM-free where owned; those entries are P2/P3 or marked in Watch.
- `Tenmei no Conquista trial` (Eushully AGE) and the other trial/freeware entries have no VNDB id in `titles.tsv`; their ids are intentionally empty rather than guessed. The PlayDRM/Johren/activation notes are from `research/drm/` and are not verified on the phone.
- `anemoi`, `LOOPERS` and `Tenmei no Conquista` must be tested with their documented official/free trials; retail editions are protected.

