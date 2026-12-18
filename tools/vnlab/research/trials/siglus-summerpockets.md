# Summer Pockets Sunnyside Stories (trial, SiglusEngine) on the VN lab

Date: 2026-12-18. Prefix: `siglus1`. Wine 11.9 + our patch set (lab WoW64, x86_64 host, no GPU: llvmpipe, no Box64/FEX).

## Setup
- Download: `curl -L -o /opt/vnlab/dl/siglus_sp/trial.zip https://va-trialdist.azureedge.net/trial-SummerPocketsSS.zip`
  dropped at ~46 MB three times ("Connection reset by peer"); resumed with `curl -L -C - --retry 5 --retry-all-errors`. Zip verified with `unzip -t` (OK).
- Unpack: `unzip -O cp932` (names shown as `#U...` escapes by this unzip; folder still usable), zip deleted.
- Game moved to `/opt/vnlab/var/prefixes/siglus1/drive_c/game/sp/`.
- Launcher is `Start.exe` (+ `StartData/StartMenu.exe`, `Config.exe`); the engine that runs the game is
  `StartData/GameData/SiglusEngine.exe`. I ran that directly with `--cwd` set to `GameData` (no setup program; the trial needs no install).

## Commands (all `tools/vnlab/run.sh --prefix siglus1 ... "$G/SiglusEngine.exe"`, `G=.../StartData/GameData`)
1. `--locale ja --timeout 90`, centre clicks on the title image: **title shows, clicks do nothing** (640,360 is not the START button; START is at 420,367). Results `siglus1-20261218-214837`.
2. `--locale ja`, clicks at START (420,367): button highlights but no start. Result `siglus1-20261218-215020`.
3. `move` to START, then `click` 420 367 + Return: **game starts**. Result `siglus1-20261218-215300` (`shots/t0023-a1.png` title, `t0036-a3.png` white loading screen, `t0078-late.png` story text).
4. **Main run, `--locale ja`, 180 s, screenshots every 4 s**: `/opt/vnlab/var/results/siglus1-20261218-215543/` (`contact_4-24.png` = contact sheet of the intro). Sequence: title → white screen → sky CG with particles (animated, 20-27 % change per 4 s) → Japanese text lines over a CG → sky with a figure → character CG with text → clean text advance.
5. **Run, `--locale en` (default), `--winedebug +loaddll,warn+module,warn+dsound,warn+mmdevapi`, 180 s**: `/opt/vnlab/var/results/siglus1-20261218-215859/` and `/opt/vnlab/var/results/siglus1-en-run.txt`. Same progression as run 4; text still Japanese (the game is Japanese-only, locale did not change the text). Taskbar label is English ("Start"), so the locale setting does reach Wine.

## Results per check
| Check | Result |
|---|---|
| Engine starts | **Yes** (SiglusEngine.exe, title screen after ~15 s) |
| Window | Yes, 960x540 client, windowed, title bar text `Summer Pockets Sunnyside Stories 体験版 贈る言葉` |
| Japanese text | **Yes**: title menu, story lines, title bar render correctly with `--locale ja` and `--locale en` (IPA substitutes; no boxes/mojibake seen) |
| Images | Yes: title art, sky CGs, character CG correct colours in screenshots |
| Movie (.omv) | **Not verified.** No Wine media DLL was loaded in run 5 (no quartz / winegstreamer / mfplat load). Siglus plays `.omv` with its own decoder, so Wine's DirectShow/GStreamer path is not exercised. The sky sequence after the white screen is animated (possibly the opening movie `mov/1005_ED04_.omv`), but I did not confirm that it is a video rather than a scripted CG effect. |
| Audio init | No errors except `warn:dsound:DSOUND_PerformMix Probable buffer underrun` (1 line) and `DSSCL_PRIORITY not fully supported` (1 line). Null PulseAudio sink, so audibility not judged. |
| Crash | None (`crash markers: 0`, game alive at timeout in all runs) |
| Freeze | Not seen within ~3 min of trial |

## wine.log (run 4 / 5): distinct err:/fixme:/warn: lines
- `err:ntoskrnl:ZwLoadDriver ... winebth: c00000e5` and `fixme:service ... winebth failed to start: 1359`: Bluetooth driver absent in the lab. Harmless here (also seen with the phone's runtime? not checked).
- `fixme:wbemprox:client_security_SetBlanket/Release`: WMI stub; harmless.
- `fixme:ntdll:NtQuerySystemInformation info_class SYSTEM_PERFORMANCE_INFORMATION`: game queries perf info; harmless.
- `ERROR: VkInstanceCreateInfo::pApplicationInfo::apiVersion has value of 0`: Vulkan loader message from a DXVK/driver probe; not seen to matter (game uses GL/wined3d path here: `llvmpipe`).
- `fixme:d3d:wined3d_guess_card ... vendor 0000` and `state_linepattern_w ... OpenGL core` : lab GPU only.
- Run 5 (+loaddll): `Failed to load module ...\GameData\SiglusDebugger3.dll; status=c0000135` (x3). The game ignores it and runs; looks like an optional debugger hook shipped in the trial. Not confirmed whether it is optional in the retail build.
- `Failed to load module winemac.drv` : expected on Linux.

## Suspected issues (ranked)
1. **(Medium, unverified) Movie path**: whether the `.omv` playback is correct on the phone (Theora decode in engine, GL/DXVK output) is not testable here: no GPU, no Box64/FEX. Please check on device whether the opening movie plays smoothly and in colour.
2. **(Low) `SiglusDebugger3.dll` missing**: game continues; only log noise. Do not fix unless a device run shows a dialog.
3. **(Low) dsound `Probable buffer underrun`**: single occurrence in a null-sink run; check on the phone's audio log.
4. **(Note, lab-only) Vulkan `apiVersion 0` message and winebth service**: environment, not a Wine bug for this game.

## Not verified
- Movie playback (see above), audio output, GPU rendering, performance, long play sessions, save/load, the rest of the trial after ~3 min.
- Launcher `Start.exe`/`StartMenu.exe` flow was not run (only the engine exe).

## Conclusion
- Engine starts: **yes**
- Text: **yes** (Japanese renders correctly)
- Movie: **not verified** (no media DLL used; movie decode is in-engine)
