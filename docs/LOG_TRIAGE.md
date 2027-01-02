# Game log triage (`winlator/logs/<game>/`)

Owner logs live in `<winlator path>/logs/<Shortcut_Name>/<exe>_<date>.txt` (plus a
`.summary.txt` sidecar if the app died). With **Settings → Logs → VN full debug** the log has
the `[vn]`/`[vndebug]` header, Wine traces, `[vnwin]`/`[vnproc]`/`[vnsummary]` and emulator/DXVK
output; the **performance log** adds `[vnperf]` every 3 s (it is included in full debug). A
debug log keeps the first 10 MB plus a rolling tail (`[vnlog]` markers). Logs are 1–50 MB:
never read them whole, never paste owner logs or private data into the repo or docs. The
examples below are synthetic.

## Run the digest

```sh
python3 tools/agent/vnlog.py "/storage/emulated/0/.../winlator/logs/<game>/"
python3 tools/agent/vnlog.py --json --top 10 log.txt
python3 tools/agent/vnlog.py --sections header,errors,notable --tail 10 <dir>
python3 tools/agent/vnlog.py --full --top 40 log.txt
```

- Accepts files and/or directories; a directory is scanned recursively for `*.txt`/`*.log`,
  sorted by mtime. Binary/oversized files are skipped with a message; missing/unreadable files
  are reported on stderr. Exit 0 if any file was read, 1 if none, 2 for bad arguments.
- `--top N` error templates (20), `--tail N` tail lines (15), `--sections a,b,c` subset of
  `files,header,windows,perf,errors,notable,tail`, `--full` more detail (cap ~600 lines instead
  of ~200), `--json` structured dict (also for several files). Stdlib-only Python 3, no writes.
- Output is bounded (~200 lines default). For 2–3 logs it prints each digest, then a
  cross-file summary: same/different build, patches, emulator/presets and error templates
  that appear in only one file.

## What the sections mean

- `files` — path, size, line count, first/last timestamp, `[vnlog]` truncation markers and
  `[vnsummary] log lines written=… suppressed=…` (filter activity).
- `header` — mined `[vn]`/`[vndebug]` facts: build/branch/commit/patch label, device/RAM,
  emulator/presets, dxwrapper/driver/screen/CPUs, exe path/PE machine/sections/unusual section
  names (packer), engine, game DLLs that replace Wine or are packed, relevant env, `[locale]`,
  `[patches]`, `[start]`, `[protect]`, `[patchdll]`, `[fonts]`, first unique `[vnsched]`.
- `windows` — message box and dialog texts (`[vnwin]` and Wine `trace:msgbox`), window events,
  `[vnproc]` starts/exits/no-window/idle verdicts, `[testlab]`, `[vnsummary]`.
- `perf` — `[vnperf]` config, `t=` samples (last 3), per-process sample count/last/max CPU,
  expected game process absent from the last sample, busiest thread, last `frames:` line,
  `[vnsched]` count.
- `errors` — `err:`/`warn:`/`fixme:`/`trace:` totals and top templates. Numbers, `0x…` hex,
  addresses, PIDs, line/column numbers and bracketed times become `#`; quoted paths/names are
  kept and exception `code=c0000005` is kept so codes stay distinguishable. Shows severity,
  channel:function prefix, count and first line number.
- `notable` — grouped signals with counts, first..last line and one example: crash/exceptions,
  emulator (Box64/FEX), missing modules/DLLs, files/paths/noexec, media/movies (DirectShow/MF/
  GStreamer), audio, graphics/render, fonts/locale, waits/hangs, app signals (`[patchdll]`,
  `[vnscreen]`, `[ddraw]`, `[hud]`, `[patches] FAILED`, …). Templates are deduplicated inside
  each group.
- `tail` — last N distinct non-spam lines (periodic perf lines and noisy trace functions
  dropped), timestamps kept.

## First-command cheat sheet (raw lines)

```sh
grep -a -m1 "config:" "$log"                      # emulator, presets, dxwrapper, driver
grep -a "^\[vndebug\]" "$log" | head -40          # full header + exe facts
grep -aE "Loaded L" "$log" | head -30             # builtin vs native DLL loads
grep -a "\[vnperf\] t=" "$log" | tail -5          # processes/CPU every 3 s
grep -anE "import_dll|Failed to load module|warn:module" "$log" | head -20
grep -anE "EXCEPTION_|Unhandled exception|err:seh|virtual_setup_exception" "$log" | head -20
grep -anE "(err|warn):(quartz|wmvcore|mf|evr|qasf|amstream|mci)" "$log" | head -40
grep -anE "winegstreamer|GST_|gst.c:|avdec_|setjmp" "$log" | head -40
grep -anE "^\[vnwin\]|MSGBOX_OnInit|vnfont:|vnscreen:|noexec" "$log" | head -30
grep -aE "err:|warn:module|fixme:" "$log" | sed 's/^....://' | sort | uniq -c | sort -rn | head
```

Use `grep -an` to keep line numbers for the worker packet; pipe through `head`/`tail`/`sed`
instead of opening whole files.

## Symptom → layer map

| Symptom | First look | Likely layer / evidence |
|---|---|---|
| Movie black/white/static, wrong colours, stuck or unskippable | `notable` media + `errors` quartz/wmvcore; `movie file` lines in `vndebug`; `warn:module` for `krmovie.dll` | DirectShow/quartz/strmbase/amstream/qasf/wmvcore (`err:quartz:FilterGraph2_RenderFile`, `hr=#`, mixer/renderer warnings) |
| MP4/WMV modern movie fails or wrong tint | `errors` mfplat/mfreadwrite/mfplay/evr; DXVK version | Media Foundation/EVR (`err:mfplat`, `warn:evr`, codec in `movie file`) |
| Decoder abort, weird codec choice, movie only fails in Wine | `notable` media GStreamer lines/`avdec_*`, `setjmp cookie mismatch` | winegstreamer/GStreamer (`WARN`/`ERROR`, `creating element`, image decoder abort) |
| Crash, hang, 100% CPU, no window, emulator-specific failure | `notable` crash/emulator + `windows` `[vnproc]`; compare logs with same game on each emulator | WoWBox64/FEX (`err:seh`/`EXCEPTION_*`, `[BOX64] Error/segfault`, `virtual_setup_exception`); see `exe unusual_sections` (packer) and presets |
| Empty/black picture, no drawing, stretched or flickering text/UI, choppy present | `windows` `[vnwin]`/`vnscreen:`, `perf` `frames:`/X11 lines, `[ddraw]` | X++ drawing/window path (`vnscreen:`, `[vnperf] x11 copies/s`, `GetImage/materialize`, DDraw advisor/wrapper, driver/DXVK) |
| Garbled/`????`/boxes/missing font popup, wrong language | `header` `[locale]`/fonts, `notable` fonts, `vnfont: missing`, msgbox text | Fonts/locale (`[vndebug] exe resources japanese=`, `LC_ALL=`, `[vnsummary]` hints) |
| Missing DLL/runtime or COM class error before the game starts | `errors`/`notable` modules + `[vnwin]` msgbox, `vndebug` components | Missing redistributable/plugin (`import_dll … not found`, `Failed to load module`, `com_get_class_object`) |
| Packed/protected exe spins or dies in emulator; anti-debug/disc check | `header` exe sections, `[protect]`, crash codes | Protection/packer: unusual sections/`packer/protection likely`, `EXCEPTION_PRIV_INSTRUCTION` (`c0000096`), random-named stubs. Inform only; never analyse/fake/remove protection |
| Installer/start fails, files not found, “program too big”, noexec | `notable` files, `[start]`, `[vnproc]`, `[vnsummary]` | Installer/paths (`ON NOEXEC STORAGE`, `warn:file … not found`, wrong folder/registry, disc swap, `[patchdll]`) |

## Evidence to hand a worker

Hand the digest plus 1–3 exact lines with file name and line number; include the build/commit
and patch label, emulator/preset config, engine and exe PE facts from `header`, and state
whether the other logs differ (same crash? only in one run? one emulator?). Synthetic shape:

```text
Log: game_2027-01-01_10-00-00.txt (VN full debug + perf)
Build: app=1.0 build=#120 branch=experimental commit=abc1234 patches=app build #45
Config: emulator=Box64 box64Preset=Performance (TSO) dxwrapper=DXVK screen=1280x720
Engine: KiriKiri 2/Z; PE i386 PE32; unusual sections [.upx0] (packer/protection likely)
Signal: err:quartz:FilterGraph2_RenderFile Failed to render L"D:\Game\op.mpg" hr=#
        (2x, lines 44..81) + warn:module:load_dll L"krmovie.dll" status=c0000135 (line 42)
Other logs: same on Box64 0.4.5-vn; not seen on FEXCore run.
```

Keep excerpts minimal and redacted (no usernames, e-mail addresses, tokens, full paths unless
needed for the bug). Request one batched phone run only when static/lab checks cannot answer.
