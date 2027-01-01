# Phone test list for the owner (2026-12-24)

Titles from `../top300/titles.tsv` (number = place in "most voted"). Owned titles and their last result are in docs/STATUS.md "Status".
"Expected" comes from lab runs and reports, not from a phone [guess unless said]. For every test: note if it starts, if Japanese
text is right, and send the log when something is wrong (Settings → Logs → VN full debug).

## The 10 tests with the best information per minute (do these first)

| # | Test (about 2-3 min each) | Why it is worth it |
|---|---|---|
| 1 | **Senren＊Banka**: opening movie, then one in-game movie | Media Foundation path got the most changes (evr, mfplat, mfreadwrite, mf, winegstreamer). Skin colours must look right |
| 2 | **Grisaia**: a static CG, then the settings window | X server core drawing was rewritten in places; fonts changed (Ume) |
| 3 | **Sabbat of the Witch**: a cutscene with the movie in mixer mode | vmr9 repaint and format patches |
| 4 | **If My Heart Had Wings**: start, then wait in a looping movie for 1 minute | patch-DLL loading, DirectShow loop patches, sample release |
| 5 | **Doki Doki Literature Club Plus**: start to the save, open the music player | ntdll byte patch and the Unity video fix must still be fine |
| 6 | **White Album 2**: opening movie, skip it, play it again from the menu | WM ASF reader (qasf, changed tonight) and quartz |
| 7 | **Ever17** and **Akatsuki no Goei** (no wrapper) | the DirectDraw popup must appear for Akatsuki and must **not** appear for Ever17 |
| 8 | **AIR** (Steam): start it with the folder as it is now | patch DLLs next to the game are now forced on; an old WINMM.dll hook broke AIR before |
| 9 | **Danganronpa 1** (Steam/GOG): intro movies and a class trial | first Spike Chunsoft title; 3D, movies, many votes (6) |
| 10 | **euphoria** (MangaGamer) or the free Elf no Kuni trial (YU-RIS): start, first choice, movie | new engine; 1024x768 (screen offer must appear) |

## Part 1: families never run on the phone (most voted first)

| Votes | Title and edition | Engine | What it proves | Look at | Expected problem |
|---|---|---|---|---|---|
| 6, 8 | Danganronpa 1 / 2, Steam (GOG if you have it) | Spike, 32-bit D3D9 | new engine, movies | opening, first trial | needs `direct3d` component (on by default) |
| 18 | Ace Attorney Trilogy, Steam | Unity (Capcom) | 64-bit Unity from another studio | title, options, first trial | works on Linux [reported]; Steam client check |
| 21 | Zero Escape: The Nonary Games, Steam | own, DirectShow WMV | WMV movies in a port | intro movie, first escape room | Steam copy may want the client |
| 22 | Danganronpa V3, Steam | Spike, 64-bit D3D11 | heavy 3D on FEX | opening movie | opening movie freeze or green bar on Proton [reported] |
| 31 | Steins;Gate 0, Steam | MAGES. | MAGES. D3D11 port, 60 fps cap | title, a movie, speed | runs too fast if the cap fails |
| 39 | euphoria, MangaGamer | YU-RIS | YU-RIS, MCI movies | start, movie, options | larger screen needed |
| 42 | Utawarerumono: Mask of Deception, Steam/DLsite | AQUAPLUS, 64-bit D3D11 | 64-bit remaster | battle tutorial | old disc version cannot run (SafeDisc) |
| 47 | Witch on the Holy Night, Steam | HuneX, 64-bit D3D11 | console-style port | opening movie | error loop or skipped movies [reported] |
| 50 | Chaos;Child, GOG/Steam | MAGES. | second MAGES. title | opening, speed | as SG0 |
| 51 | VA-11 Hall-A, GOG | GameMaker | GameMaker | first night, save | none known |
| 52 | Kamidori Alchemy Meister, installed game with patch files | Eushully AGE | old AGE engine | first battle | files must be in the game folder, not the patch folder |
| 67 | Apollo Justice Trilogy, Steam | RE Engine, D3D12 | D3D12 on Turnip, Enigma under FEX | start | may not start at all |
| 70 | NEEDY GIRL OVERDOSE, Steam | Unity | small 64-bit Unity | movie clips | Unity video (fixed by the AMD vendor setting) |
| 73 | Kara no Shoujo 2, DRM-free download | Innocent Grey / Artemis | the newer engine of this series | opening movie | Japanese locale |
| 79 | eden*, MangaGamer/GOG | Musica (minori) | minori movies | opening movie | crash after intro on some Proton builds [reported] |
| 86 | Rance 01, MangaGamer | System 4, 1024x768 | AliceSoft full screen size | full screen | larger screen offer |
| 90 | Princess Evangile, MangaGamer/JAST | ExHibit | new engine | title, first choice | window taller than 720 with title bar |
| 97 / 162 | Chrono Clock or Amatsutsumi, DRM-free | CMVS | locale by engine | start, movie | wrong locale = closes at start |
| 100 | Nukitashi, DRM-free download | Artemis, maybe 64-bit | new Artemis, movies | opening movie | movie playback never judged |
| 131 | Bishoujo Mangekyou, DL edition | QLIE | QLIE | start, movie | screen 1280x960 needed |
| 139 | Koihime Musou, DRM-free | LC-Script | unknown engine | start | unknown |
| 192 | Flowers printemps, GOG/Steam | Innocent Grey | English port | text boxes | English text too wide (needs the game's font) |
| - | Shigatsu Youka, free (freem.ne.jp) | LiveMaker | lab passes, phone never | full screen | picture may sit top left |

## Part 2: things that worked before and might be broken by the December patches

Changes since commit 51ccf57. Each row: what changed, what could break, the 2-minute check.

| Change | Touches | Title and check |
|---|---|---|
| `evr/0002-0005`, `mfplat/0001-0002`, `mf/*`, `mfreadwrite/*` | Media Foundation movies (KiriKiri Z, Unity) | Senren＊Banka opening: picture, colour, sound, ends by itself |
| `winegstreamer/0016-0018` | colour conversion of movies | same, plus Nekopara opening |
| `quartz/0016-0020`, `0024` | DirectShow run/stop/position/rate | Majikoi and Dies irae opening; skip with a tap; watch it twice |
| `quartz/0021` | closing a movie | any game: play a movie, skip it, 5 times. No freeze |
| `quartz/0022-0023` | VMR9 (krmovie mixer mode) | Sabbat cutscene: right place, right colours |
| `winegstreamer/0010-0015`, `0019`, `msvidc32/0001` | old AVI and MPEG, stream selection | Baldr Sky opening; Akatsuki movie (with dd7to9) |
| `qasf/0002` (tonight) | WM ASF reader seek | White Album 2: movie, skip, replay |
| `mciqtz32/0003-0004` (0004 tonight), `mciavi32/*` | movies played through MCI | any HSP or YU-RIS title; Tsukihime video if it has one |
| `gdiplus/0001-0002` | KiriKiri flow charts (layerExDraw) | a KiriKiri title with a flow chart or route map |
| `dmusic/0001`, MIDI on by default, `mcicda/*` | MIDI and CD music | a game with MIDI BGM; old containers switch MIDI on once |
| ALSA plugin patch | every game's sound | switch to another app and back; unplug headphones: no crash, sound returns |
| `ntdll.dll` byte patch | every 64-bit program | DDLC Plus and Fate/hollow ataraxia start |
| `user32/0001-0002`, screen offer | any window bigger than the screen | Hoshi Ori (1280x720): at most one question, "keep" changes nothing |
| X++ core drawing fixes, small full-screen modes enlarged | GDI games, 640x480/800x600 games | Grisaia CG; Kanon; Tsukihime and Ever17 fill the screen and taps land right |
| Ume fonts instead of IPA, font list for DirectWrite (`FontRegistry`) | all Japanese text | Kanon font dialog; Grisaia settings; a Unity or browser-based game |
| Japanese locale by engine (FVP, CMVS); Chinese/Korean container left alone (tonight) | locale | Hoshimemo starts without an error box |
| Patch DLLs forced on (`PatchDlls`) | games with dinput8/version/winmm/d3d9 next to the exe | IMHHW, AIR, Steins;Gate (CoZ patch): starts as before |
| Unity: DXVK reports an AMD GPU | every Unity game | DDLC Plus: picture and speed as before (undo: shortcut extra `unityVideoFix=0`) |
| MAGES.: 60 fps limit | `.mpk` games | Steins;Gate: speed normal |
| DirectDraw watch popup | DirectDraw games | WA2, Majikoi, Ever17 must show no popup, also on a black story screen for 30 s |
| Start help (no window after 45 s, quit within 20 s) | slow starters | Steins;Gate (75 s black): a question may appear; "keep waiting" must work |
| Patch overlay uses manifest hashes | every start | first log line `[patches] ... applied` or `up to date`, no FAILED |
