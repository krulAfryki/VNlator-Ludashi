# Trial results, 2026-12-20 (lab, Wine 11.9 + our patch set unless noted)

Scope: engines not yet covered per `research/03-new-trials.json` / `catalog.md`. Already covered by 2026-12-18
notes in `research/trials/` (not redone): Artemis (Harmonica), BGI (Kudan), CMVS (Nora2 trial), KiriKiri
(Chiisana Kanojo, chiikano), QLIE (Osanazuma), Softpal (Chinkamo; Aina has no exe), Siglus (Summer Pockets).
Malie (Dies irae) and Liar-soft (Mizuchi) are already confirmed on device or in the lab.

**No Wine patch was written.** No root cause was isolated for any failure below. Every result is backed by the
commands and results folders listed; nothing is inferred from a screenshot alone unless marked.

## Results

| Game | Engine | URL (verified 200 / zip test OK) | Result | Frames reached | Evidence |
|---|---|---|---|---|---|
| Ultra Mahou Shoujo Manana Vol.1 | AliceSoft System 4.0 (`System40.exe`) | https://download.alicesoft.com/manana/manana_vol1.zip (297 MB) | **Stalls at the AliceLogo2 screen**; opening movie `MananaOP.mpg` never requested | Window + logo only | `results/trial-manana-20261220-090849`, `-091021`, `-091434`, `-091931`, `-092027` (relay), `-092126` (MCI), `-092226` (msg), `-092320` (file) |
| Kindred Spirits on the Roof demo | codeX RScript (`KindredSpirits.exe`) | https://s3.amazonaws.com/mangagamer_public/KindredSpiritsDemo.zip (237 MB) | **Title renders; no input response** (START press, click, Return, space, Down) | Title screen | `results/trial-kindred-20261220-093248`, `-093349`, `-093528` (msg), `-093628` (keys) |
| The Question (Ren'Py 8.6.2 SDK sample) | Ren'Py 8.6.2 (`renpy.exe the_question`) | https://www.renpy.org/dl/8.6.2/renpy-8.6.2-sdk.zip (156 MB) | **Starts; menu, START and first scene render (English)**; later clicks/keys do not advance the text | Menu, first dialogue line | `results/trial-renpy-20261220-092437`, `-092631` (START works), `-092833`, `-093006` (msg), `-093116` (CPU sample during the scene) |
| Anebu / Ane Club trial (SystemC, Candy Soft) | SystemC (`anebu-Trial.exe`, `IHS.exe`) | http://suezou.dyndns.org/dl2013/marble-candysoft/ane_club/anebu_Trial.zip (165 MB) | Game alone: "may not be installed" box. Installer: **does not complete** (returns to start page, "Game start" stays disabled, no install folder) | Installer setup page | `results/trial-aneclub-20261220-094034`, `-094145`, `-094246`, `-094649` |
| Akeiro Kaikitan demo | Silky | http://www.silkysplus.jp/game/akeiro/misc/akeiro_demo.zip (86 MB) | **Not testable**: archive contains one MP4 (90 MB movie, no exe, no engine) | n/a | `unzip -l` / zipfile listing |
| Shojo Mama trial | Shiina Rio (self-extract exe) | http://raidsys.sakura.ne.jp/masterup/sozai/soft/movie/shojomama_taikenban.exe (163 MB) | **Downloaded, not run** (out of budget) | n/a | `/opt/vnlab/dl/shiina_shojomama/` |

Not downloaded or not run (time): Escude, Majiro, Ren'Py windows game (only the SDK sample was run), Unity VNs,
Eushully, Nitro+, EntisGLS (Tsubasa 544 MB), ExHibit, System-NNN, codeX Gahkthun (not needed: same engine as Kindred).

## Details

### Manana (System 4.0)
- Setup: `extract_trial.py` (cp932 names), prefix `trial-manana` (`prefix.sh`), run from the game folder.
- Window (800x600 client) and the AliceLogo2 logo draw correctly (`shots/t0010.png`). After t0050 the screen never changes.
- Thread CPU: the game main thread is at 93% (state R): a tight loop, not a block.
- Loop per iteration (relay trace, `+relay`, 25 s): `PeekMessage`, `GetActiveWindow` (returns a valid hwnd), `GetDC`,
  `BitBlt`, `ReleaseDC`, `timeGetTime`, `QueryPerformanceCounter`, `WaitForSingleObject(…,0)`, and
  `IDirectSoundBuffer::SetVolume(0)`. Nothing else in the loop changes state.
- Ruled out:
  - Timers: `timer.c` (`tools/vnlab/research/probes/timer.c`) shows `timeGetTime`, `GetTickCount` and
    `QueryPerformanceCounter` advance correctly (600 ms of Sleep reads 601 / 585 / 600.8 ms).
  - Patches: unpatched clone `/opt/vnlab/wine-vanilla` (`apply-patches.sh --status`: originals) shows the same
    stall (`results/trial-manana-20261220-091744`).
  - Input: clicks and key presses reach the game (`+msg`: `WM_LBUTTONDOWN/UP`, `WM_KEYDOWN`; `results/trial-manana-20261220-092226`).
  - Movie / MCI: no `mci*`, `mmio` or `quartz` activity at all in 30 s (`results/trial-manana-20261220-092126`).
  - Save data: `SaveData\まななＶＯＬ１SYS.asd` is a normal 26-byte file.
  - Window activation: `GetActiveWindow` returns the main hwnd.
- Not checked: the game's own state machine (the logo wait). Next: a log of `ALD` reads (`GA.ALD` reopened every loop)
  and what they feed, or the engine's `Sys42VM.dll` trace with the game's own log output (if it writes one).

### Kindred Spirits (codeX RScript)
- Setup: prefix `trial-kindred`; title art, buttons and text render correctly.
- START via `press 843 115`, then `click`, `key Return`, `key space`, `key Down`: no change (screens 093349, 093628).
- Thread CPU: main thread sleeps (about 3%; `ps -eLo`), so it waits for input and does not act on it.
- Messages do arrive: `+msg` shows `WM_LBUTTONDOWN` for hwnd `0x1005a` and `WM_NCHITTEST` calls (so the window is hit-tested).
- Ruled out as the lab: `mouse.c` (`tools/vnlab/research/probes/mouse.c`, a plain Win32 window that logs its button
  messages) receives the same `click` input at the expected client coordinates (`click 300 250` → client (196,120);
  `click 200 180` → (96,50)). So pointer delivery in the lab is correct.
- Imports: `GetMessageA`, `PeekMessageA`, `MsgWaitForMultipleObjects`, `SetCapture`, `QueryPerformanceCounter`,
  `timeGetTime`, `mciSendCommandA`, `IMM32`. The game uses its own engine DLLs (`RsComp.dll`, `RsInit.dll`, `FlowDll.dll`).
- Not resolved: whether the engine reads input through another path (DirectInput is not imported) or needs a
  specific state. Owner-side check: does the demo respond on a phone? (Not tested by me.)

### Ren'Py 8.6.2 (The Question)
- Works: `renpy.exe the_question` run from the SDK folder (relative project name). The absolute Unix path
  `…\renpy\the_question` fails with "Base directory … does not exist" (`results/trial-renpy-20261220-092407`).
- Renders the main menu (`log.txt`: GL2 renderer via llvmpipe, "Requesting OpenGL 3.3").
- `click 155 274` (START) works: the scene starts and the English dialogue renders (`results/trial-renpy-20261220-092631/shots/t0043-later.png`).
- Not resolved: after the first dialogue line, `click` at the scene, `press`, `key space` and `key Return` do not
  advance it. The window receives `WM_LBUTTONDOWN/UP` (`+msg`, `results/trial-renpy-20261220-093006`), and the
  process is idle (about 7% per thread), so Ren'Py is not busy.
- Harmless: `err:ole:create_server class {…} not registered` (96 each), `nvdrs: Couldn't load nvlib` (log only).
- Note: Ren'Py SDK sample starts without any game data beyond `the_question`; it is an engine test, not a VN trial.

### Ane Club trial (SystemC)
- Running `anebu-Trial.exe` directly shows the message "インストールされてない恐れがあります" (may not be installed).
- `IHS.exe` (installer, `Install.ifo`: `$InstallDir = CANDYSOFT`, `$InstallSubDir = ANEBU_TRIAL`) opens.
- `press` on インストール → setup page (`results/trial-aneclub-20261220-094246/shots/t0149-final.png`); Next ×4
  (`-094649`) → back to the start page; "ゲーム起動" stays disabled; `C:\Program Files (x86)` holds no ANEBU folder.
- Main process exit code 255 (reported by `run.sh`) and no `err:` line in `wine.log`; not yet isolated.
- Next: run `IHS.exe` with `+process,+file` and find the child that exits 255.

## Notes for the next agent
- Probes and the extractor are in `tools/vnlab/research/probes/` (`timer.c`, `mouse.c`, `extract_trial.py`).
  Build: `i686-w64-mingw32-gcc -O1 -o x.exe x.c -luser32 -lwinmm`; copy into a prefix's `drive_c`.
- Downloads are in `/opt/vnlab/dl/<engine>/` (not committed). Extracted games are in `/opt/vnlab/var/prefixes/trial-*`.
- The lab's download speed was 6-25 MB/s this run (earlier notes said 60 KB/s); a 300 MB trial takes under a minute.
