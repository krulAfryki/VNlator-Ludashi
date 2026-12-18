# CMVS trial: Nora to Oujo to Noraneko Heart 2 (Harukaze, 2017 trial 1.00)

Prefix: `cmvs1` (WoW64 Wine 11.9 + our patch set, `--locale ja` unless noted). Date: 2026-12-18.

## Source
- Teaser (`nora2-teaser.zip`, 60.7 MB): **not a game**, one file `ティザームービー校正/0612_nora2pv_ck.mp4`. Deleted, skipped.
- Trial used instead: `nora2_trial_1.00.zip` (1,150,413,709 bytes, under the 1.2 GB limit), downloaded to `/opt/vnlab/dl/cmvs_nora2/` (kept).
- Names decoded with `encode('cp437').decode('cp932')`, all valid (`ノラと皇女と野良猫ハート２ 体験版/...`). Unpacked to `/opt/vnlab/var/downloads/cmvs1/`, copied to `drive_c/game/ノラと皇女と野良猫ハート２ 体験版/`.
- Main exe: `ノラと皇女と野良猫ハート２.exe` (PE32, 8 sections, plain). Engine files: `script.dat`, `arc0-2.dat`, `mv/OP.dat` (134 MB), `mv/iriscg02.dat`, `plugin/TheoraLib.dll`, `plugin/wuvorbis.dll`, `plugin/bregexp.dll`.

## Commands
```
tools/vnlab/prefix.sh cmvs1
tools/vnlab/run.sh --prefix cmvs1 --locale ja --timeout 200 --shot-every 10 --keys "<script>" "<game>.exe"
```
Input script (working): wait 5 s, click the "save data to Documents?" box's はい at (514,415), click 起動 (start) at (764,458) on the 起動設定 dialog, click OK at (641,392) on the "Software が使えないので Hardware で起動します" box, wait ~20 s, click Start on the title at (640,428), then click (640,500) every 3-4 s to advance text.
Note: a plain click at the middle of the dialog misses the buttons; move first, then click.

## Results
| Check | Result |
|---|---|
| Engine starts (ja) | yes |
| Dialogs | 3 game-side dialogs before the title (see above); the "Software が使えない" one says it is harmless |
| Window | 800x450 windowed (`起動設定` default 960x540 DBD; script selected 800x450); window 960x? on the 1280x720 desktop |
| Title | yes, Continue/Start/Load/Config/Exit, Japanese text correct |
| Text (ja) | yes, dialog boxes with speaker names, Japanese text readable (`夜、目覚める。`, `冥界の母`, `ナレーション`), click advances |
| Images | yes: night-sky background, a CG at a throne room, a snow scene, a 500% CG with overlay |
| Movie | **not reached** in ~8 min of play across 3 runs. `TheoraLib.dll` loads at start (plugin, Theora in `mv/*.dat`), so the movie path is the game's own plugin, not DirectShow. Not verified |
| Audio | not checked (null sink; no screencheck for audio) |
| Crash | none (`crash markers: 0`) in any run |
| Errors in wine.log (default err+fixme) | 1 distinct: `err:ntoskrnl:ZwLoadDriver ... winebth ... c00000e5` (harmless: no Bluetooth on the lab host) |
| Graphics API | `d3d9.dll`, `opengl32.dll`, `wined3d.dll` loaded in the trace run (wined3d/GL on llvmpipe). No ddraw DLL load line seen |
| Fonts | `warn:font` lines in the trace run (360 `opentype_get_ttc_sfnt_v1`, 300 `new_ft_face`): font warnings from the TTC face handling, not visible on screen |

### en_US locale (default)
- Run `232138`: **fails**. Game shows `loadLabel / script.dat Invalid argument` and exits with code 34 after 30 s. Japanese locale is needed for this title (the game's own script/path code). This matches the Japanese-game detection (`JapaneseGame.kt`); the app would set `ja_JP` if the exe's resources are Japanese (should be detected here).

## Evidence (under /opt/vnlab/var/results/)
- `cmvs1-20261218-225203/` first run (save-data dialog only)
- `cmvs1-20261218-225352/` (launch settings dialog)
- `cmvs1-20261218-225630/`, `cmvs1-20261218-230428/`: title and text progress, the stall and CPU sampling
- `cmvs1-20261218-230008/`: ddraw/d3d/+loaddll/+seh trace, 3.5 GB wine.log (do not open whole). Title screenshot `shots/t0086-b6.png`
- `cmvs1-20261218-230930/`: stall rerun with varied keys; `t0110-p2.png`, `t0151-p5.png` show dialogue
- `cmvs1-20261218-231310/`: 8-min run; `t0057`-`t0480`: CG scenes, `t0474.png` 500% CG scene, `t0163-m30.png` snow scene
- `cmvs1-20261218-232138/`: en_US run: `t0015.png` loadLabel error
- Screenshot judge: `tools/vnlab/screencheck.py` says `content` for every frame (the "0.0%" in the last rows is a column artefact of my awk, not uniform frames).

## Suspected issues (ranked)
1. **Movie not verified.** The trial plays `mv/OP.dat` / `iriscg02.dat` through `TheoraLib.dll`. Next step: find the scripted point that plays the movie (try the Config/extra menus, or a longer run with more text clicks and `+loaddll,+seh,warn+all` to see whether `TheoraLib` is called).
2. **Japanese locale required.** Without it the game exits (`loadLabel script.dat Invalid argument`). Check that the app's `JapaneseGame` detection sets `ja_JP` for this exe.
3. **Startup dialogs need user input** (save-data prompt, launch settings, a 3D-hardware fallback notice). Not a Wine bug, but a phone user will see them once; check that the "Software が使えない" box is not a real D3D failure: the message says it does not affect the game, and the game ran with the wined3d GL path here (GPU-less, so the game may choose differently on a phone).
4. Stall of ~30-60 s between text lines in some runs (game CPU about 190% average while the frame looked static): probably the engine's own wait/timers under llvmpipe, not a Wine error. Not confirmed.
5. Harmless: `winebth` driver load error.

Not verified: audio output (null sink), movie playback, any input beyond clicks/keys, the Windows-side DirectX path (this lab has no GPU, so wined3d/llvmpipe only).
