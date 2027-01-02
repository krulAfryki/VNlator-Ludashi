---
name: vn-log-triage
description: Use when triaging owner VN logs, classifying a visual novel symptom to the right layer, or extracting a privacy-safe evidence snippet for a worker packet.
---

# VN log triage

Fast, privacy-safe triage of a VN session log **without reading the file whole**. Produce: the
likely layer, a short evidence snippet, and the cheapest next check (host test, VN lab/VNprobe,
or one batched phone run). Do not start a VN launch to answer something the log already shows.

## Rules

- Owner logs are private and often 1-50 MB. Never commit them, screenshots, zips, tokens or
  personal paths; keep copies outside the repo (e.g. a temp/private folder).
- Use `grep`/`sed`/`awk` or the helper below. Never `cat`/`Read` a whole log.
- No copy-protection analysis, bypass or cracking. If the log or `[protect]` points to a
  protected/packed copy, classify it as unsupported copy and explain (an original/retail copy is
  needed); stop there.
- Report only what the log proves. Separate "log shows" from "hypothesis" and "needs phone test".
- Keep quotes redacted (user paths, e-mail, tokens, device identifiers). Never paste private
  logs into docs, commits or worker packets beyond the minimal snippet.
- A new app log consumer must add its patterns to `VnLogFilter.needed`
  (`app/.../core/VnLogFilter.kt`, guarded by `VnLogGateTest`); `VnLogFilter` drops non-needed
  lines before callbacks and writes.

## Where logs live (phone)

| What | Path / code |
|---|---|
| Logs root | `<winlator path>/logs` — `LogView.getLogsRoot(context)`; path from pref `winlator_path_uri`, else `SettingsFragment.DEFAULT_WINLATOR_PATH` |
| Game folder | `logs/<folder>/` — `LogView.folderFor(name)`: trimmed name from shortcut, else exe, else `Other`; removes `\/:*?"<>|` and control chars, whitespace → `_`, strips leading dots, max 80 chars |
| Session log | `logs/<folder>/<exe>_<yyyy-MM-dd_HH-mm-ss>.txt` (lowercase exe base, spaces → `_`); Winlator log has `_winlator` before the timestamp; killed session leaves `<log>.summary.txt` |
| App crashes | `logs/app-crashes/` (`CrashReports.kt`); included in "Share logs" with the last 3 days |
| Share logs | Settings → Logs / game page: zip of that game's sessions (7 days up to newest, 64 MB cap, `left-out.txt`), shortcut + container settings (secrets removed), recent app crashes |
| Suite/testlab | `files/testlab/runs/<id>/{report.json,report.txt,*.zip}` and `files/testlab/run.json` — test-mode results, not the game log |
| VNprobe | `D:\vnprobe-log.txt` / `D:\vnprobe64-log.txt` (Android Download when run from the shortcut) |

## Step 1 — compact digest first

Newest session first; use the newest log that contains the symptom.

```sh
python3 tools/agent/vnlog.py <log-file-or-folder>
```

`tools/agent/vnlog.py` is the standard first step and prints a compact digest: `[vn]`/`[vndebug]`
header + `config:`, error histogram, notable signals (`[locale]`, `[protect]`, `[patches]`,
`[start]`, `import_dll`, `err:seh`, `x86 memory order:`, `vnfont:`, `vnscreen:`, ...),
performance (`[vnperf]`) and movie/DirectShow/MF lines. Options (verify with `--help`):

- `--json` — machine-readable digest for scripts/notes;
- `--full` — more lines/templates/details (default output is bounded to ~200 lines);
- `--sections a,b,c` — subset of: `files`, `header`, `windows`, `perf`, `errors`, `notable`, `tail`
  (e.g. `--sections errors,notable --top 30`);
- `--top N` — error-template histogram size (default 20);
- `--tail N` — distinct last lines (default 15; end of session, crashes, `[vnsummary]`).
  Movie/media lines are grouped under `notable` (media/movies) and in the error histogram.

If `tools/agent/vnlog.py` is missing in this checkout, use the fallback commands below and mention
that the helper was unavailable. The helper summarises; for exact line-number evidence still run
a targeted `grep -an`.

## Step 2 — fallback searches

```sh
LOG=path/to/session.txt

# Header, environment and config
grep -aE '^\[vndebug\]|^\[vn\]' "$LOG" | head -60
grep -a -m1 'config:' "$LOG"            # emulator, presets, dxwrapper, driver, cpus=
grep -aE '\[locale\]|\[patches\]|\[start\]|\[protect\]|\[vnsched\]|x86 memory order:' "$LOG" | head -40

# Errors / warnings histogram (generic)
grep -aE 'err:|warn:module|fixme:' "$LOG" | sed 's/^....://' | sort | uniq -c | sort -rn | head -30

# Loaded / missing DLLs
grep -aE 'Loaded L' "$LOG" | head -40
grep -anE 'import_dll|Failed to load module|warn:module' "$LOG" | head -40

# Performance stream (one line per process every 3 s)
grep -a '\[vnperf\] t=' "$LOG" | head -5
grep -a '\[vnperf\] t=' "$LOG" | tail -5     # missing process in tail = exited/hung

# Signals, line numbers, and counts
grep -anE '\[vnsummary\]|\[vnwin\]|\[vnproc\]|\[vnengine\]|err:seh|EXCEPTION_|virtual_setup_exception|Unhandled|noexec filesystem\?|vnfont: missing|vnscreen:' "$LOG" | head -80

PAT='err:seh|EXCEPTION_|virtual_setup_exception|Unhandled'
grep -anE "$PAT" "$LOG" | head -5
printf 'occurrences: '; grep -acE "$PAT" "$LOG"
```

Targeted slices (line ranges) keep context tiny:

```sh
sed -n '1230,1265p' "$LOG"
awk 'NR>=500 && NR<=520' "$LOG"
```

`[vnsummary]` (present when VN debug/summary ran, or `<log>.summary.txt`) gives the app's own
error/movie/finding counts and hints; read it before deep greps.

## Symptom → layer map

| Symptom / log signals | Likely layer | First checks |
|---|---|---|
| Black/white/static movie, no end event, graph errors, `VFW_E_*`, `RenderFile`, `EC_COMPLETE`, `quartz`, `strmbase`, `qasf`, WM/ASF reader, AVI splitter | Wine media / DirectShow (quartz) | `wine-patches/{quartz,qasf,strmbase,winmm,wmp,winegstreamer}/README.md`, VNprobe `ds.*`, VN lab `--winedebug +quartz,+strmbase` |
| MF/EVR movies, `mfplat`/`mfreadwrite`/`evr`/`IMF*`, `MF_E_*`, wrong colours on DXVK < 3.2 | Media Foundation / EVR (+ DXVK colour) | Media Foundation patches `evr/`, `mf*`, `mfplat/`, `mfreadwrite/`; VNprobe `mf.*`; lab with `dxvk.sh` |
| GStreamer errors, `winegstreamer`, `quartz_parser`, `mpegpsdemux`, `still in use, trouble ahead`, AVI/MPEG/WMV splitter/decoder | `winegstreamer` PE DLL | `winegstreamer/` patches, VNprobe `ds.decode.*`/`ds.play.*`, lab `winetest.sh quartz` and `run.sh --winedebug +quartz,+winegstreamer` |
| `err:seh`, `Unhandled`, `EXCEPTION_*`, `virtual_setup_exception`, `wowbox64`/`FEX`, crashes/hangs, `RtlpWaitForCriticalSection`, `[vnperf]` process stops/CPU spins, `x86 memory order:` | WoWBox64 / FEXCore emulator | Check emulator/preset in `[vndebug]`/`config:`; `docs/STATUS.md`; `wowbox64-patches/README.md`; qemu/ARM lab; VNprobe `seh.*`/`cpu.*`; do not blame Wine until emulator excluded |
| Wrong/missing drawing, frame copy counters `alias`/`GetImage`, fit-window/aliasing, `[vnperf]` X server metrics, `[vnwin]` window facts | X++ native X server / app drawing | `docs/ARCHITECTURE.md` (X++, fit window, `X11Metrics`), host tests `ludashix11/tests`, `tools/vnlab/xpp.sh`; no GPU in lab |
| Missing glyphs, `????`, mojibake `ƒtƒ@ƒCƒ‹`, `vnfont: missing`, wrong text face/size, ACP 1252 vs 932, `[locale]` line | Fonts / locale | `[locale] Japanese program`, `WINE_VN_FONT_*`, `WineFontManager`, `gdi32/0001-0004`; check shortcut locale and installed fonts |
| `import_dll Library X (which is needed by ...) not found`, missing redistributable/DLL, `Failed to load module`, missing `krmovie.dll`/plugin | Missing DLL / redistributable / game setup | `MissingRuntime.kt` catalog / Advanced → Missing components; game folder patch files; VNprobe; missing components only *reported* |
| Black/white DirectDraw surface, `err:ddraw`, `DDERR_*`, full-screen switch hang, `[ddraw]` popup | DirectDraw / wrapper | `DDrawWatch`/`DDrawAdvisor`; `ddraw/0001-0003`; try cnc-ddraw/dd7to9/d7vk only as offered (never silently) |
| Installer/patch failure, missing file/resource, `RuntimeError`, missing `.reg`, `SYS4INI.BIN`, wrong install folder, Japanese paths, `mmioOpen`/registry | Installer / paths / registry | Game must run from installed folder (not patch subfolder); `.reg import` (`RegImport`, `RegPathFix`), Japanese locale, `winmm/0002`; reinstall/extract in lab |
| `[protect]` line, unusual/random PE sections, packed exe, anti-debug/SEH loop, "damaged file"/disc check | Protection / packer | Inform only (`core/Protection.kt`). Do not analyse/bypass; close as unsupported copy and ask for an original/retail copy or official trial |
| App crash, UI/state bug, `[hud]`, `[ddraw]` popup, `[start]`/`[patchdll]`, settings/library/VNDB, test suite errors | App / UI / testlab | `logs/app-crashes/`, `docs/ARCHITECTURE.md`, `testlab/`/`suite/`; route to the app/features side; suite batch report under `files/testlab/runs/` |
| No sound, `dsound`/FAudio, `winmm`/MCI, `waveOutGetPosition`, `mcicda`, `xaudio2`, MIDI device | Wine audio / MCI | `dsound/`, `winmm/`, `mci*`, `xaudio2_7/`, `mcicda/`; VNprobe `audio.*`/`snd-*` repros; lab has null PulseAudio |

Remember the phone-only factors in `tools/vnlab/README.md` (*Known differences from the phone*):
GPU/DXVK/driver, X++, arm64ec runtime/Box64/FEX, Android storage/alsas. If the log points only
there, plan a phone test rather than a lab run.

## Step 3 — evidence snippet for a worker packet

A packet snippet is self-contained: a worker who never saw the full log can reproduce and check
the hypothesis. Include only:

1. **Source facts**: session filename (private, not in repo), size, whether VN full debug/perf
   was on, game/engine/build label, last known working state if any.
2. **Key header lines** (5-15 lines): `[vndebug]` device/build/patch set/emulator/preset/screen
   and exe PE facts (unusual section names = packer note), `config:` line, `[patches]`,
   `[locale]`, `x86 memory order:`.
3. **Symptom evidence**: first occurrence with line number, approximate timestamp, total count,
   1-3 representative lines (`--full`-style exact text), last relevant line, and any paired
   error line 1-5 lines before it.
4. **Timeline** (optional, 3-6 lines): window shown / movie start / hang / exit from
   `[vnsummary]`, `[vnwin]`, `[vnproc]`, `[vnperf]`.
5. **Unknowns / next cheapest check**: what the log cannot answer (GPU/X++/emulator/real
   playback), and which lab/VNprobe host check or single phone step should answer it.

Template:

```sh
LOG=path/to/session.txt
grep -aE '^\[vndebug\]' "$LOG" | head -40
grep -a -m1 'config:' "$LOG"
grep -anE 'pattern-from-symptom' "$LOG" | head -10
grep -acE 'pattern-from-symptom' "$LOG"
```

Redact before pasting: replace user/home paths, device serials, e-mail, tokens and game folder
paths with `<user>`, `<path>`, `<token>`. Keep exact Wine/DirectShow/fixme text and line numbers.

## Handoff

- Cluster multiple reports/logs by **layer/root cause**, not by game; give the orchestrator the
  numbered symptoms, layer, snippet, and cheapest proof per item.
- If the fix belongs to Wine/GStreamer/emulator/X++/app, say so up front; do not start editing
  from this skill.
- Update shared memory only when meaningful: `docs/STATUS.md` (status/open work),
  `docs/FINDINGS.md` (durable evidence), role journal, and `TEST_RUNS.md` for device batches.
- If the only conclusion is "needs owner phone test", state exactly which game/scene, what
  "fixed" looks like, and what build/patch set is required.
