# Trial: Aina (愛奈 －あいな－, Erect Lip / Softpal ADV System) demo

Status: **engine NOT testable from this download.** The archive has no game executable.

## What was obtained
- Source: http://suezou.dyndns.org/dl2012/erectlip/aina/aina_demo.zip (89.7 MB, downloaded with `curl -L -C -`, ~1 h at ~60 KB/s).
- Contents (2 entries, both names cp932 without UTF-8 flag, decoded with `name.encode('cp437').decode('cp932')`):
  - `愛奈 －あいな－デモムービー.wmv` (91 MB): WMV3 1280x720 30 fps + WMA (wmav2) 48 kHz stereo, 125.1 s.
  - `...txt` readme (Japanese, cp932): "demo movie" only; the publisher's package text, no launcher or engine files.
- Extracted to `/opt/vnlab/var/prefixes/softpal1_src/` as `demo.wmv`, `readme.txt` (ASCII names; the zip itself deleted).
- Copied to prefix `softpal1` (`drive_c/aina/demo.wmv`).

So the "engine" part of the task (title, text, scripted input, game exe, graphics API of the engine) cannot be verified.
The only thing this download exercises is the movie path.

## Commands
```sh
tools/vnlab/prefix.sh softpal1                                    # 25 s, prefix ready
# movie via Wine's wmplayer.exe: stub (exits in 4 s, "wmain stub") -> not usable
# movie via a mingw DirectShow probe (RenderFile/Run/event loop), built outside the repo:
#   i686-w64-mingw32-g++ -O1 -static -static-libgcc -static-libstdc++ -municode -o dsplay.exe dsplay.cpp -lole32 -loleaut32 -luuid -lstrmiids
tools/vnlab/run.sh --prefix softpal1 --locale ja --timeout 110 --shot-every 5 \
  --winedebug +quartz,+winegstreamer,err+all,warn+module \
  --keys "sleep 12; shot t12; sleep 25; shot t37; sleep 30; shot t67; sleep 25; shot t92" \
  "C:\\aina\\dsplay.exe" "C:\\aina\\demo.wmv" 90
tools/vnlab/run.sh --prefix softpal1 --timeout 60 ... "C:\\aina\\dsplay.exe" "C:\\aina\\demo.wmv" 45   # default en_US locale
```
(The probe is a 460 KB static exe; it is not in the repo. Source copy: `/tmp/claude-0/s/473863738812/scratchpad/dsplay/dsplay.cpp`.)

## Results per check
| Check | Result | Evidence |
|---|---|---|
| Game exe / engine starts | not tested (no exe in the download) | `/opt/vnlab/var/prefixes/softpal1_src/` |
| Window | yes: "ActiveMovie Window" 1280x720, default VMR renderer | `results/softpal1-20261218-221259/shots/t0037-t37.png` |
| Movie plays (ja locale) | yes: full 90 s played, frames change 27-95% per 5 s, correct colour; the movie's own Japanese subtitle is legible | `shots/t0037-t37.png`, `shots/t0068-t67.png`; screencheck `changed=` values |
| Movie plays (en locale) | yes, same behaviour in 45 s | `results/softpal1-20261218-221454/shots/` |
| Audio init | yes: no audio errors; probe ran with the null sink (not heard) | wine.log: no `err:` from winepulse/mmdevapi |
| Crash | no (exit 0; the window goes black only after the probe's own 90 s / 45 s timeout closed it, movie is 125 s) | summary `crash markers: 0` |
| EC_COMPLETE not reached | expected: probe stopped the graph at its timeout | probe output: `RenderFile 00000000`, `video size 1280x720`, `Run 00000001`, one event `0xd` at 0 ms |

Graphics / movie path: DirectShow `RenderFile` → WM ASF Reader (`wmvcore`/`qasf`) → winegstreamer WMV3 decode → default
video renderer (VMR7-style image presenter, `quartz`). No DirectDraw/D3D game, so no engine API evidence.

## wine.log: distinct err:/fixme: lines (ja run, top)
- `err:quartz:send_buffer Failed to get a sample, hr 0x80040211` (1 occurrence; movie kept playing, cause unknown)
- `fixme:quartz:image_presenter_StartPresenting` / `StopPresenting` stub (1 each; the default presenter does not need them to show frames)
- `err:winediag:MIDIMAP_drvOpen No software synthesizer midi port` (lab has no MIDI; not a VN issue)
- `err:ntoskrnl:ZwLoadDriver winebth` / `fixme:service ... winebth` (lab noise, no Bluetooth)
- `fixme:d3d:wined3d_guess_card` x9 (llvmpipe)
- No missing DLLs, no exceptions, no `err:module`.

## Suspected issues, ranked
1. (Unverified, low) `quartz send_buffer 0x80040211` once at start: may be harmless end-of-stream or a sample-time race in the WM reader; check whether it repeats on a longer run.
2. (Not a bug found) `wmplayer.exe` in our Wine is a stub; if a VN relies on the WMP app itself, it will not play. Real VNs use DirectShow/WMP control, which works (see VNprobe `wmp.*`).
3. Engine path untested: Softpal ADV System / Aina itself needs the full game (the publisher's full demo, or a Softpal trial) to test title, Japanese text, D3D/DirectDraw, and its movie calls.

## Not verified
- Any game UI, text rendering, input, or the engine's own movie calls (no game binary).
- Whether the movie plays with the phone's X++ / DXVK path (lab has llvmpipe, no GPU, no X++/Box64).
- Audio content (null sink only).

## Next step to close the trial
Obtain a Softpal Aina *game* build (trial or official), then run `tools/vnlab/run.sh --prefix softpal1 --locale ja` on its exe with the usual key script.
