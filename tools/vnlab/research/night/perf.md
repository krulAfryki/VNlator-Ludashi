# Speed, battery, start time (night of 2026-12-24)

No phone here. Times below are from the build machine (x86, loaded by other agents), so only the ratios carry over.

## Fixed

1. **Game start: registry edits** [tested]. `WineRegistryEditor` read the whole file for every lookup and rewrote the whole
   file for every change. `system.reg` of a Wine 11.9 prefix is 3.3 MB, and every start does 48 service lookups there
   (two thirds of them for keys that do not exist) plus about 120 font names in `user.reg`. Now the file is read once,
   edited in memory and written once. `tools/vnlab/repro/regedit-bench.sh <prefix>`: services 1700-4300 ms -> 200-800 ms
   on a machine at load 36 (90 ms against 800-1600 ms at lower load), font names 420-870 ms -> 30-190 ms.
   Same output as the old class in 3000 random edit sessions (compared byte for byte, timestamps removed).
   One difference on purpose: bytes that are not UTF-8 are now kept (test `keepsBytesItDoesNotEdit`).
2. **Game start: patch set file list** [source]. `AssetSource.list` called `AssetManager.list` once for every folder and every
   file (the slow Android call) at every start, for the Wine patches and for VN Probe. Now the list comes from the set's
   manifest, without the hidden files aapt drops; the old walk stays as fallback. Test `VnUpdatesListTest`.
3. **Game start: `ldd` run removed** [source]. Every start ran `ldd libXau.so` in a new process and waited for it, only to
   write a debug line.
4. **Patch overlay off the UI thread** [source]. After an app or patch update it copies tens of MB in `onCreate`. It now runs
   on the start worker thread, before the first step that reads the runtime's DLLs.

## Looked at, nothing changed

- **X++ server** [tested]. 1920x1080 frames as 36 IncludeInferiors strips over a child window
  (`tools/vnlab/repro/xpp-strip-bench.py`, callgrind): 92 % of instructions are `memcpy`, 7 % `memset`; no other hot spot.
  Large gains would need fewer copies (MIT-SHM from DXVK/Wine is not ours to change), not faster code.
- **Guest scheduler** [source]. Cheap: it reads `/proc` every 1.5 s, `maps` only until the 32/64-bit answer is cached.
- **Presets** [source: box64 0.4.4 `docs/USAGE.md`]. Performance (TSO) uses the flags the docs recommend for Wine
  programs (BIGBLOCK=3, FORWARD=512, SAFEFLAGS=1); CALLRET=1 is the highest value that works in WowBox64. FEX variable
  names match. No change without a device measurement.
- **DynaCache** [source]: not usable. `src/tools/dynacache.c` compiles `SerializeMmaplist` to an empty function on
  Windows and `ReadDynaCache` only on Linux, in v0.4.4 and in today's main. So `BOX64_DYNACACHE` does nothing in
  `wowbox64.dll`. It would need Win32 file mapping and relocation work upstream. For the Steins;Gate shader compile the
  cheaper step is to use a preset without `FEX_SMCCHECKS=full` (finding already in docs/FINDINGS.md).
- **esync/fsync** [guess]: the runtime is vanilla Wine, which has neither; `WINEESYNC=1` and `WINE_FAST_YIELD` are Proton
  switches and most likely do nothing. Wine 11 has `ntsync`, which needs `/dev/ntsync`: Android kernels and SELinux are
  unlikely to give it to an app. Not checked in the Android `ntdll.so`.
- **Movie colour conversion**: HD movies already stay NV12 (GPU converts); only SD goes through `videoconvert` to RGB32.

## Box64 commits after v0.4.4 (not added: no ARM64 Wine here to prove a fix)

Upstream main is 943 commits ahead (tags v0.4.5-1/-2 exist). Checked against v0.4.4 plus our six patches:

| commit | what | applies | who could be helped |
|---|---|---|---|
| d74ec762 | block over a "hot" page restarted for ever without progress | yes | packed/self-modifying exes |
| 4df6988c, 25418aa1, 9d5fa888 | SSE/YMM values lost in loops | yes | any game using SSE |
| 691a8304 | native flags at branch targets | yes | any game |
| 8851be92 | GetEnvironmentVariableA in wowbox64 | yes | env settings |
| 52db1d07, a46caf3b, 5055f947 | more SSE/x87 fixes | small conflicts | |
| b954f7d9 | re-check code when pages are recommitted/reset (V8) | no, port by hand (30 lines) | 32-bit NW.js games (Tyrano) |

Already covered by our patches: a489cfe7 (fault state), 3266f6c4 (write faults).

## Ideas, ranked by gain and risk

1. Add the box64 commits above to `0.4.4-vn` after a qemu + ARM64 Wine run of `seh.*`/`cpu.*` (medium gain, low risk).
2. Measure a start on the phone: time from tap to `wine` exec and to first window, in the log. Without it the next step is
   guessing (low risk, needed first).
3. `WineStartMenuCreator` and `WineFontManager` still rewrite things at every start; skip them when their input did not
   change (small gain).
4. Per engine `BOX64_DYNAREC_BIGBLOCK=0` for 32-bit Unity and NW.js (box64 docs advise it for JIT programs; gain not
   measured; it would override the chosen preset, so only with a device test).
5. `BOX64_DYNAREC_PAUSE=1` in the presets for spin locks: maybe less battery use; measure first.

## Owner should check on the phone

- Games start as before; a container keeps its settings (services, fonts, joystick, theme).
- First start after an app update: no freeze on the loading screen, `[patches] ... applied` in the log.
- VN Probe (if its shortcuts are on) still updates.
