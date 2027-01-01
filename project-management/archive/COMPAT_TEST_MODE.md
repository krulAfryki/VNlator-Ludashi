# Compatibility test mode ("Test lab")

Owner's order (2026-12-24, verbatim in short): a toggle for a compatibility testing mode. Every novel shows whether it was tested
(updateable from any phone, hosted in this repo) and whether it contains movies. A start button runs every shortcut by itself with the
debug log on, skips through text, makes choices, gets to a movie as soon as possible, checks that it plays, saves the logs, goes on with
the next game. At the end a popup says what works and what does not, with an export button for one pack of logs. Not in the APK if it
adds more than 40 MB: then a download from this repo. Goal: another phone with 10-15 games runs unattended and gives a log pack.

## Since app build 87 / suite build 1 (2026-12-24)
- The suite is its own package: source and build in `krulAfryki/VNlator-Test-Suite`, downloaded by the app (Settings). Contract `suite/SuiteApi.kt`.
- The list is `krulAfryki/VNlator-Compatibility-list`; only the owner's phone writes it, with a GitHub token pasted once and kept encrypted there. This replaces the
  "tested status" and upload page decisions below: other phones only read, their own marks stay on them. No key is in the app or a repository.
- Clicks and pictures use `core/PictureMapping` (the surface buffer is smaller than the view; before, clicks were shifted sideways).
- Hangs and crashes end a start at once (`HangWatch`, `CrashFacts`: Wine's crash lines, winedbg, error boxes, a picture that stands while inputs do nothing).
- Vertical, pale and animated title menus; diagnostic HUD; "Mouse" hands the pointer to the user until "Go on" or 60 s without a touch.

## Decisions
- App code: package `com.winlator.cmod.testlab`, contracts in `TestLabApi.kt`. Everything except the Android glue is plain Kotlin and
  runs in the lab against real trials. Switch: Settings, "Compatibility test mode", off by default (pref `test_lab`).
- **Tested status, updateable from any phone**: public data branch `compat-data` of this repo: `tested.json` (kept by the maintainers) and
  `reports/<utc>-<device>.json` (one per upload). The app reads both without a login. Upload: the app opens GitHub's "new file" page
  (`https://github.com/<repo>/new/compat-data/reports?filename=...&value=...`) in the browser with everything filled in, and the owner taps
  Commit. **No token or key in the app** (the repo and APK are public). Uploaded: game title, VNDB id, results, phone model, GPU, app build.
  Nothing is sent without that tap. Newest report per game wins; the user can also mark a game by hand.
- **Movies**: `MovieScan` looks for movie files in the game folder by name and by file signature, and for movie names/signatures inside
  archives with a small reading limit. Answer: yes (list), probably (inside archives), none found. During a test the truth is added.
- **Reading the screen**: PP-OCR mobile models (Apache 2.0) with ONNX Runtime, for title menus ("はじめから", "NEW GAME"), choices, dialogs. Bundled if all
  of it stays below 40 MB, fetched in CI with fixed checksums, never committed. The player also works without it (hover and keys).
- **The run**: the app restarts itself after every session, so the state is a file (`files/testlab/run.json`); `MainActivity` continues the run.
  Popups never wait for a person during a run: their content is recorded, and for a failed start the next StartHelp step or DirectDraw wrapper is tried
  automatically (at most 3 starts per game). The settings a game had before come back afterwards; the setting that worked is in the report.
- Safety: the game's save folder is backed up before the first start of a run and restored after it; never clicks save/delete/overwrite; pause above a battery temperature
  limit; screen stays on; a run can be stopped any time (notification, Back) and continued later.
- **A game's own protection or login is never worked around**: recorded as the reason and skipped.

## Order inside one game
start, wait for window and picture, brand movies (judged, then skipped with a click), title, new game, skip (Ctrl held, Enter/click), choices (first one, another
one when a screen comes back), until a movie of the story was judged, or the time limit (default 10 minutes, 5/10/20/30) is over. Then screenshots, log, next.

## Report pack (`VNlator-test-<date>.zip`, shared through Android, also saved to Download)
`report.json`, `report.txt` (table), per game: log (full debug, repeats filtered), Winlator log, summary, timeline, screenshots (start, title, story, every movie), settings.

`report.json`:
```
{"schema":1,"device":{"model":"","soc":"","gpu":"","android":""},"app":{"build":"","commit":"","patches":""},"started":"ISO","ended":"ISO",
 "games":[{"title":"","vndb":"v123","engine":"","exe":"","container":"","outcome":"PLAYS","reason":"","setup":"FEXCore, ...","starts":1,"seconds":0,
   "stage":"STORY","choices":0,"textScreens":0,"moviesInFiles":"YES","movies":[{"name":"","format":"","source":"","verdict":"PLAYED","seconds":0,"changesPerSecond":0,"stage":"INTRO","atMs":0}],
   "fps":{"avg":0,"min":0},"problems":[""],"timeline":[{"t":0,"text":""}]}]}
```
`tested.json`: `{"schema":1,"games":[{"title":"","aliases":[""],"vndb":"","status":"works|minor|broken|untested","movies":"works|broken|none|unknown","note":"","build":"","date":""}]}`

## Work packages (branches `lab/<name>`, worktrees /opt/wt/<name>)
| Name | What |
|---|---|
| tl-player | `AutoPlayer`, `ScreenAnalysis`, `MovieJudge`, lab harness on real trials |
| tl-ocr | `OcrReader`, models, fetch script, size check |
| tl-data | `MovieScan`, `CompatDb`, `TestReport`, branch `compat-data`, library badges |
| tl-run | `TestRun` (state, order, retries), `TestSession` (screen, input, signals), watchdog, screens and popups |
| night/review | finishes and merges the open night branches, so that one APK holds everything |

## State
- 13:40 UTC: contracts written, five agents work on the packages (tl-player, tl-ocr, tl-data, tl-run, integrator in /opt/wt/review). Next: merge lab/* into
  `ccr-abf9c2bb-2ys1tw`, review, push the branch `compat-data`, one CI build, tell the owner how to use it.
- 14:40 UTC: branch `compat-data` pushed (41 games). tl-data finished (lab/tl-data). OCR 29.8 MB, so it is bundled. tl-run has the whole chain, fixes 6 review
  points. tl-player: Artemis and QLIE engines play into the story by themselves; RealLive still stuck before the title. Not tried yet: upload page in a phone browser.
- 14:55 UTC: tl-data, tl-ocr, tl-run merged; night/review merged (`lab/merge`), unit tests and 64-bit build running, then CI.
- 15:20 UTC: everything merged and pushed (3023364), CI build #84 started. OCR adds ~30 MB. Player reaches the story alone in KiriKiri, YU-RIS, Artemis, Siglus, CatSystem2 and
  RealLive (lab); MovieJudge checked on one real movie only.
- 16:10 UTC: CI build #85 (e90df1b) green: APK, 328 unit tests, X++ host tests. APK 486 MB (#83: 441 MB; ~30 MB of it is the text reader).
- 16:35 UTC (after #85): PONScripter reads a movie into memory and closes the file; the judge now goes on by the picture (Umineko trial: story after 50 s, opening PLAYED).
  BGI (Kudan no Folklore): story after 59 s, choices made. Full-screen story text is no longer taken for a choice.
- 16:45 UTC: the automatic run found its first Wine bug by itself: Umineko crashed in every long run (`midiStreamOpen` after a failed open), fixed with `winmm/0004`.
  With the fix two runs of 4 minutes went through (before: 7 of 8 long runs crashed). Known limit: PONScripter sometimes ends a movie at once while Ctrl is held; the report then
  says the movie was not seen, not that it is broken.
- 17:25 UTC: CI build #86 (d8dca0e) green, holds the player fixes and `winmm/0004`. Runs of up to 8 minutes in BGI, YU-RIS, CatSystem2 and Artemis: no crash; other choices on the second round.
  Harmonica no Yoru (Artemis) with an already finished save stops on the first page of its opening: also without any input and on stock Wine 11.9, so neither the player nor
  our patches cause it (game or Wine, not looked into further); a fresh save plays through.
- 18:20 UTC, after build #86: a title menu of which the pointer search had seen only two entries got its last one clicked, "exit", and the game counted as crashed. The last
  entry is never clicked unread now, and a second search keeps what the first found (test `neverPicksTheLastEntryUnread`). Only matters when the text reader finds no words
  in the menu. **Not in build #86**; goes into the next one.
  Next: first run on the phone.
