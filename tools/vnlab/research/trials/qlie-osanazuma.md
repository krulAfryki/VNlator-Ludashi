# QLIE trial: 幼妻がつくしてくれるの 体験版 (Osanazuma ga Tsukushite Kureru no, Natumiya)

Lab: Wine 11.9 + our patches (`/opt/vnlab/wine`), Xvfb + PulseAudio, prefix `qlie1` (WoW64, JP fonts).
Date: 2026-12-18. Archive: `natumiya.sakura.ne.jp/natumiya/osana/osanatai0124.zip` (89 MB, deleted after unpack).

## Setup
- `curl -L -o /opt/vnlab/dl/qlie_osana/trial.zip <url>`; unpacked with python zipfile.
- **Filename fix needed:** no UTF-8 flag; names were cp437-decoded mojibake. Re-decoded with
  `name.encode('cp437').decode('cp932')`; afterwards all names are valid UTF-8 (checked). Not `unzip -O cp932`.
- Game dir: `/opt/vnlab/var/prefixes/qlie1/drive_c/game/幼妻体験版ver1+2/`, exe `幼妻がつくしてくれるの体験版.exe`
  (no 'Data' dir: `GameData/data0..3.pack`, `DLL/` with BREGEXP, TheoraLib.dll, wuvorbis.dll, .pso shaders).

## Runs (evidence under /opt/vnlab/var/results/)
| Run | Desktop | Locale | Result |
|---|---|---|---|
| qlie1-20261218-215657 | 1280x720 | ja | Resolution dialog `解像度が1024x768を満たしていません…実行しますか？` (はい/いいえ). My Return hit いいえ → exit 0. |
| qlie1-20261218-215726 | 1280x720 | ja | Dialog accepted (はい). Title screen OK, readable Japanese menu. Clicks missed START (wrong coords). |
| qlie1-20261218-215916 | 1280x720 | ja | START → black window + `解像度が足りないためウインドウを縮小しました。` (window reduced, OK button). Stuck. |
| qlie1-20261218-220114 | 1280x1024 | ja | No dialog. Title at full size. START coords wrong. |
| qlie1-20261218-220315 | 1280x1024 | ja | START click only highlights. Later clicks/Return did nothing. |
| **qlie1-20261218-220531** | 1280x1024 | ja | **Works:** START → opening scene (street, Japanese subtitle text "日曜日の午後、ショッピングストリートを…" readable) → message window; space opened the in-game menu (Japanese, readable). |
| qlie1-20261218-220741 | 1280x1024 | **default (en_US)** | Window opens black, no title screen within 16 s, title bar empty. Not investigated further. |

Input coordinates that worked (1280x1024 desktop, window at 128,128): START `1066 504`; text advance `Return`.

## Checks (ja, 1280x1024 run 220531)
- Engine starts: **yes** (QLIE title + game start, no crash, `crash markers: 0`).
- Window: yes, 1024-ish window, desktop-sized, not stretched.
- Japanese text: **yes** (title menu, subtitles, in-game menu; glyphs correct, no `????`).
- Images: yes (CG/backgrounds correct in screenshots; no colour corruption seen).
- Movie: **not reached**. The opening (before the first choice) did not show a movie in the ~120 s run; the title/start path has no movie we saw.
- Audio: no dsound/mmdevapi/xaudio2 errors in wine.log (only `winebth` driver noise).
- Crashes/exceptions: none. `err:` lines: only `ntoskrnl:ZwLoadDriver ... winebth c00000e5` (harmless, Bluetooth driver absent) and `fixme:service ... winebth`.
- `vnfont: missing L"MS ????"` appears in the first runs (the game asks for a font named with ????; MS Gothic substitute present). Did not produce visible problems.
- screencheck: static at the title screen (expected: no animation); changed% > 0 only during scene transitions.

## Issues, ranked
1. **Resolution gate (game-specific, but a generic Winlator concern):** the game requires the desktop to be >= 1024x768. Our container default of 1280x720 triggers `解像度が1024x768を満たしていません` (choice dialog) and, once accepted, `解像度が足りないためウインドウを縮小しました` (window shrunk, black screen then stuck at START in run 215916). Workaround in lab: desktop 1280x1024. On the phone: container screen must be >= 1024x768 (e.g. 1280x768 or larger). Suggest: default container screen size for VN shortcuts >= 1024x768, or document it in the catalog.
2. **Default locale (en_US) differs:** the title window was black and the title bar was empty in 16 s. Japanese VNs should use `--locale ja`, which the app sets automatically for JP-text exes (`JapaneseGame`). Not investigated (ran once). Likely a locale/font/timing effect; re-run with `--winedebug +seh,+module,warn+all` if needed.
3. **Input/timing:** the title needed ~8 s before its first click worked; START needed the exact coordinates. Not a Wine bug, just the test script.
4. Not verified: the trial's movie path (none reached in ~120 s), audio output (no error lines, not listened to), long-run stability, keyboard-only flow.

## Engine/start verdict
- Engine starts: yes (with 1024+ screen).
- Text: yes (ja).
- Movie: not reached in this trial session.
