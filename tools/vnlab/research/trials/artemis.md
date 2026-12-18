# Trial: Harmonica no Yoru (ハルモニカの夜, Artemis engine, freeware)

Prefix: `artemis1` (`/opt/vnlab/var/prefixes/artemis1`). Game: `drive_c/game/harmo/harmonica.exe` + `harmonica.pfs` (87 MB),
from `https://souslepaulownia.net/harmo/file/harmo.zip` (57 MB). Zip names are plain ASCII (no cp932 problem); the readme is cp932.
Only Harmonica was tested. Sekai no Hajimari Gokko was not needed because this one starts.

## Results (summary)
| Check | Result |
|---|---|
| Engine starts | yes: window, title screen, no crash, no exception dialog |
| Japanese text | yes: title logo, menu, story text (vertical, ruby), `--locale ja` and default en locale |
| Images | yes: title art, story backgrounds (photo/CG style), UI icons |
| Input | only by a **held** click (press, ~0.35 s, release). Fast xdotool clicks and Return/Space are ignored on the title (see below) |
| Movie | **not reached, and not present in this copy**: the pfs refers to `Fireworks_Trial_OP.mp4` but no movie file ships in the zip |
| Audio | yes: DSOUND/mmdevapi mixing (BGM loop, SE `sysse_*.ogg` in pfs) through the null PulseAudio sink |
| Window title (en locale) | mojibake (`ﾊﾙﾓﾆｶ…`-style) in the caption; in-game text stays correct |

## Commands
```sh
# download + unpack (no cp932 names)
curl -L -o /opt/vnlab/dl/artemis/harmo.zip https://souslepaulownia.net/harmo/file/harmo.zip
tools/vnlab/prefix.sh artemis1
unzip -q harmo.zip -d /opt/vnlab/var/prefixes/artemis1/drive_c/game ; rm harmo.zip   # → .../game/harmo/

# run with the lab's built-in input (too fast for this game; see Input)
tools/vnlab/run.sh --prefix artemis1 --locale ja --timeout 90 --shot-every 5 \
   --keys "sleep 10; click 1020 400; sleep 6" .../harmo/harmonica.exe

# run with held clicks: driver in scratchpad (waits for the wine game process, reads its DISPLAY,
# then xdotool mousedown / sleep 0.35 / mouseup on 「はじめから」 (1020,400), then 12 advances at 640,600)
tools/vnlab/run.sh --prefix artemis1 --locale ja --timeout 120 --shot-every 5 --keys "sleep 115" .../harmo/harmonica.exe
#   (driver started in parallel; it matched /proc/<pid>/cmdline = /opt/vnlab/var/prefixes/artemis1/drive_c/game/harmo/harmonica.exe)
```
Coordinates: desktop 1280x720, window client origin (128,85); 「はじめから」 is at about (1020,400) on the title.

## Evidence (under /opt/vnlab/var/results/)
- Title, correct Japanese: `artemis1-20261218-220327/shots/t0015-title.png`
- Title hover glow only (clicks not taken): `artemis1-20261218-220510/shots/t0017-after-newgame.png`, `artemis1-20261218-220840/shots/t0033-k3.png` (Return/Down also ignored)
- Message trace: `artemis1-20261218-221201/wine.log`: `WM_LBUTTONDOWN` / `WM_LBUTTONUP` delivered to the game window
  (`lp=013b037c` = client 892,315, correct). So input reaches the window; the game does not act on fast clicks.
- First story text after a held click: `artemis1-20261218-221454/shots/t0109-final.png`
- Full run (held clicks, ja locale, 120 s): `artemis1-20261218-221915/shots/t0042.png` (text), `t0074.png` (street BG, UI icons, ruby),
  `t0107.png` (dark building BG). screencheck: content, changed 9-10% per 5 s while advancing, STATIC only at the end.
- en locale run (held clicks): `artemis1-20261218-222135/shots/t0064.png` (text OK, caption mojibake).
- Driver outputs: `/opt/vnlab/var/artemis1-driver.txt`, `artemis1-driver2.txt`.

## Logs (wine.log, ja run `artemis1-20261218-221915`)
Distinct `err:`: only `ZwLoadDriver ... winebth c00000e5` (no Bluetooth in the lab; harmless). `fixme`: `wined3d_guess_card` (llvmpipe),
`NtQuerySystemInformation SYSTEM_PERFORMANCE_INFORMATION`, `state_linepattern_w` (GL core), Vulkan `apiVersion 0` (DXVK-less lab, harmless here).
`warn:file`: about 2500, almost all Artemis probing for loose files before the pfs (`_windows.pfs`, `system\menu.iet`, `tag.ini`, sound
names); these are "not found" as expected; the game reads assets from `harmonica.pfs` by its own code path (not logged as file errors).
`warn:font`: 762 (Bitmap/TTC fonts such as `MS Sans Serif`, `System`, `FixedSys` fall back to FreeType; normal for legacy fonts).
`warn:seh`: 254 `dispatch_exception "#"` = `OutputDebugStringA "#"` from the game (Wine raises DBG_PRINTEXCEPTION; no debugger attached; benign).
`warn:d3d_perf wined3d_cs_map_upload_bo NOOVERWRITE` seen once. No unhandled exception, no crash, no page fault.
Game-side DLLs (trace run `artemis1-20261218-221014`): `d3d9.dll`, `opengl32.dll`, `wined3d.dll` (DirectX via wined3d on GL), `DSOUND.dll`
(→ mmdevapi). No ddraw, no quartz/mf/qasf loaded by the game in this run (no movie was played).
Graphics API: **D3D9 (wined3d/OpenGL)**. Audio: **DirectSound**. Movie path: not exercised.

## Issues, ranked
1. **Fast mouse clicks are not taken on the title and in the menus (input timing, not a Wine message bug).** WM_LBUTTONDOWN/UP arrive with the
   right coordinates; the game needs the button held for a frame or more (polled), so a 0-ms press is lost. Lab-only observation: the lab's `run.sh click`
   is too fast. On the phone, touch taps are usually held longer, so this may not reproduce there. Worth a check with a real tap.
   Not a fix target for Wine (game-side polling); a note for the lab's `click` helper (add a hold option).
2. **en-locale caption is mojibake** (`ハルモニカの夜` shown as cp1252 bytes). Expected without `LC_ALL=ja_JP`: the app's Japanese-game
   detection should cover this game (its exe has Japanese resources), so it is the detector, not Wine. Check on the phone with the `[locale]` log line.
3. **Movie not testable**: the pfs references `Fireworks_Trial_OP.mp4` (outside the folder, `/../`) but no file ships in the zip. The official
   copy or the trial may carry it: needs another download to test the Artemis movie path (likely MCI or the engine's own decoder; unknown).
4. Lab limits: llvmpipe (no GPU, slow frames; the game used ~120-130% CPU in our lab), no Bluetooth, no Box64/FEX. Speed and frame pacing are not judged here.

## Not verified
- Movie playback and its audio path (no movie file).
- Saves/loads, settings, the whole story (only the first ~60 s of text).
- Phone behaviour (touch input, FEX/Box64 performance, X++).
