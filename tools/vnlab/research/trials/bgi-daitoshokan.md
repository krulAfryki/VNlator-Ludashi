# BGI engine trial run (lab, bgi1 prefix): Kudan no Folklore official trial

**Important deviation:** the assigned game (Daitoshokan no Hitsujikai, suezou official trial, 1.7 GB) could not be
downloaded. The mirror throttled (about 230 KB/s to 740 KB/s) and dropped the connection repeatedly. Partial file kept at
`/opt/vnlab/dl/bgi_daitosho/trial.zip` (~525 MB of 1790 MB, resumable with `curl -C -`). On the coordinator's instruction I
tested the smaller official BGI trial **Kudan no Folklore** (`http://sukerasparo.com/data/kudan_trial.zip`, 278 MB,
`190412_kudan_trial`). This answers whether the BGI engine works under our Wine; it does NOT test the Daitoshokan copy.

## Verdict
- Engine starts: **yes**, after installing with the trial's own `Setup.exe` (its readme requires it).
- Window appears: **yes** (Setup, then the game in fullscreen-sized window on the 1280x720 desktop).
- Text readable Japanese: **yes** (disclaimer, in-game text box, Setup UI, menu labels; no boxes or mojibake).
- Images correct: **yes** (title art, UI and in-game text box render; no garbage frames).
- Movie: **not verified.** No movie was seen in any run, and no movie file is visible in the install folder (BGI packs
  assets in `.arc` files, so this is not conclusive).
- Audio init: **yes, no errors.** DirectSound volume and buffer calls run (`dsound` trace); no `err:dsound`/mmdevapi lines.
- Crash: **none** (exit status only at the timeout kill).

## Commands
Download: `curl -L -o /opt/vnlab/dl/bgi_daitosho/trial.zip <suezou url>` (interrupted, resumed with `curl -L -C -`).
Kudan: `curl -L -C - -o /opt/vnlab/dl/bgi_kudan/trial.zip http://sukerasparo.com/data/kudan_trial.zip`, then
`unzip -O cp932 -o trial.zip -d /opt/vnlab/var/prefixes/bgi1/drive_c/game`. Name check: 0 non-UTF-8 names. Zip deleted after unpack.

1. `run.sh --prefix bgi1 --locale ja --timeout 90 ... BGI.exe` (extracted folder, no install): **exits with code 0 after 7 s, no
   window**. The log shows the game's own unwind loop (`RtlUnwindEx code=80000026` repeated 119 times at start, after winex11
   init) and a `GetDC without ReleaseDC` warning, then a normal exit. Likely the game expects the install step (registry/install dir).
2. `run.sh ... Setup.exe` (trial installer): title window, Japanese UI; "インストール" then install folder
   `C:\SukeraSparo\クダンノフォークロア体験版` → "インストールが完了しました". Screens: `shots/t0025-setup-a.png`, `t0033-inst-2.png`, `t0120-inst-5.png`.
3. Installed `BGI.exe` (`--cwd` the install dir) with scripted input. Runs:
   - `bgi1-20261218-221430`: disclaimer→title→menu visible, title art clean (`shots/t0041-g-d.png`).
   - `bgi1-20261218-221640`: disclaimer `t0010.png`, then the title stays static until ~30 s; START click at 30 s+ works.
   - `bgi1-20261218-222130` (`--winedebug +seh,+dsound,+quartz,+timer,warn+all`): in-game text box with Japanese
     (`shots/t0070-t2.png`).
   - `bgi1-20261218-222323` (14 advance cycles, 200 s): title and menu reached (`t0031.png` shows START highlighted), then an
     empty black text box with the button bar (`t0102-p10.png`); no movie appeared.
   Screencheck: `screencheck.py` flags black/static frames as expected; the frames above are judged by eye.

## Issues (ranked by severity)
1. **High, unconfirmed: unresponsive title/menu at start.** Clicks and keys on the title did nothing for ~30 s, then START worked.
   Possible cause: the engine's startup is slow (fade and BGM timers, `dsound` volume ramps) or the first input is consumed.
   Needs a repeat with a longer wait, or a `+timer` trace.
2. **High (for the owner's copy): extracted BGI.exe quits by itself** (exit 0 after 7 s) without the install step. The trial's
   `Setup.exe` must run first. Unknown whether the owner's cracked copy has the same dependency; it still never opened a window.
3. **Medium: blank text box after ~100 s of advancing** (`t0102-p10.png`). Text may be blocked by a wait, a transition, or our
   click targets (640,600 hits the text window). Not confirmed as a Wine bug.
4. **Low: repeated `err:sync:RtlpWaitForCriticalSection ... blocked by 0024`** during menu/setup. Game-internal lock contention
   under Wine; harmless so far but can slow threads.
5. **Low: `err:quartz:send_buffer Failed to get a sample, hr 0x80040211`** once, during the in-game run. Probably end of a
   stream/DSP buffer (BGI sound or movie); needs a `+quartz` trace of that moment to say.
6. **Info:** `err:winediag:MIDIMAP_drvOpen No software synthesizer` (expected on lab), `err:ntoskrnl ... winebth` (harmless),
   `fixme:quartz:MediaSeeking_*` stubs (only matter if a movie plays).

## Not done / could not verify
- Daitoshokan itself (download throttled; partial file kept).
- Movie playback (not reached).
- Owner's cracked copy (not in the lab).
- Text advance beyond the first lines of the Kudan game screen.
