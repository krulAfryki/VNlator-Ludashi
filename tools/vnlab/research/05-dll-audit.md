# 05 DLL / runtime coverage audit (2026-12-20, branch worktree-agent-ac9c88fe05fcf779a)

Scope: what Windows DLLs VNs import and whether the lab build, the phone's Wine build and the phone's
MissingRuntime + component catalogue provide them. Every row below was checked by a command; raw output is in
`tools/vnlab/research/dll-audit/` (`loadtest-results.txt`, `exports-results.txt`, `imports-classified.tsv`).

## Method and limits
- Lab Wine = WineHQ 11.9 wow64 + our patches (`/opt/vnlab/wine`). Phone Wine = `wine-11.9-arm64ec.wcp` (WinNative,
  pinned SHA-256 `a20b6726…` verified by download). The phone's 64-bit PE dir is `aarch64-windows` (arm64ec); there is
  no x86_64 tree, so lab x86_64 results do not transfer. Phone i386 set was compared by listing, not by running.
- Phone component catalogue = `components.json` from `Other-backup/winlator-imagefs-v2@ludashi-components` (fetched, 124
  entries). Component archives were downloaded from `ludashi-system-libraries-v1` and listed with `tar -tJf`.
- Probes: `audit-loadtest.exe` (LoadLibraryA + module path, ICInfo, acmDriverEnum) and `audit-exports.exe`
  (GetProcAddress), built with i686-w64-mingw32-gcc, run with `tools/vnlab/run.sh --prefix audit-dll`.

## 1. Game imports (203 PE files in /opt/vnlab/dl and /opt/vnlab/var, prefixes excluded)
Command: `python3 -I imports.py $(cat binaries.txt)` (pefile, import + delay tables), classified against the lab Wine tree.
Result: 58 unique import names = 44 Wine builtin, 11 api-ms-win apisets (ntdll), 3 shipped with the game
(`emotedriver.dll`, `lua5.3.dll`, `nslua.dll`). **0 unresolved.** Caveat: sample is 12 trial/SDK sets, not the owner's library.

## 2. Coverage table (lab = lab Wine i386 probe; phone = phone Wine i386 listing; MR = MissingRuntime.kt; cat = phone catalogue)

| DLL | Lab load | Phone Wine | MR maps to | Catalogue component ships it? | Verdict |
|---|---|---|---|---|---|
| d3dx9_24…43 | OK (320-329 exports) | yes | – | `d3dx9` (MS) | OK, not stub |
| d3dx10_33/41/43, d3dx11_42/43, d3dxof | OK | yes | – | `d3dx10`/`d3dx11` in wincomponents | OK |
| d3dcompiler_33/39/43/47 | OK | yes | – | `d3dcompiler_*` | OK |
| xinput1_1/1_3/1_4, xinput9_1_0 | OK | yes | – | builtin | OK |
| xaudio2_0/7 (`XAudio2Create` MISS) | 4 exports (COM only) | yes | – | `xact`/`xaudio` | **Not a gap**: the phone's MS `xaudio2_7.dll` (from wincomponents `xaudio.tzst`) also has 4 exports; `XAudio2Create` is in xaudio2_8/9 (both OK) |
| dinput8, DirectInput8Create | OK | yes | – | builtin | OK |
| msvcr70/71, msvcp70/71, msvcp60, msvcrt40, msvcr80/90/100/110/120, msvcp140, vcruntime140 | OK | yes | 2005-2022 `_dll` | see §3 | OK builtin (80-120 also in `_dll` archives) |
| vcomp90/100/110/120/140, atl80/90/100/110 | OK | yes | vcomp → `_dll` | **see §3 (vcomp90-120 not shipped)** | OK in Wine; vcomp 90-120 only via MR path |
| atl120, atl140 | **FAIL** (err 126) | no | none | not in 2013/2015 archives | **GAP (unmapped)** |
| mfc42.dll | **FAIL** | no | `mfc42` | `mfc42` archive has **only mfc42u.dll** | **GAP: install does not satisfy mfc42.dll** |
| mfc42u, mfc40/40u | FAIL / n/a | no | mfc40 → `mfc40` | `mfc40` ships mfc40.dll + mfc40u.dll | mfc40 OK; mfc42u only via `mfc42` |
| mfc70/70u, mfc71/71u | **FAIL** | no | none | none | **GAP (no source at all)** |
| mfc80/80u, mfc90/90u, mfc100u, mfc110u, mfc120u, mfc140u | FAIL | no | `_dll` of same year | 2005/08/10/12/13 `_dll` archives lack them (§3); 2022 `_dll` ships mfc140u | **GAP for 2005-2013** |
| msvbvm50 | **FAIL** | no | none | none | GAP (rare, no source) |
| msvbvm60 | **FAIL** | no | `vbrun6` | `vbrun6` is **pending-manual** (dlo4d.com mirror, `"pending": true`) | **GAP: offer is a dead end** (§4) |
| physxloader | FAIL | no | `physx` | `physx` (install_msi, ready) | Mapped; not tested |
| vcruntime140_1 | FAIL (x64-only) | yes (arm64) | 2022 | `vcredist2022_dll` ships it | OK |
| ir32_32, ir41_32 (Indeo 3.2/4.1) | **FAIL** | no | – | none | **GAP** (no Wine codec, no catalogue entry; `ir50_32` OK) |
| mpg4c32 (MS-MPEG4 v3), msh261/263, tsccvid, divx, xvid | **FAIL** | no | – | none; ffdshow/LAV/K-Lite are in cat but not mapped | **GAP** (VfW); see §5 |
| wmvds32.ax, mpg2splt.ax, mpeg2data.ax, msyuv, vfwwdm32, msvidctl | FAIL | no | – | none | low; not verified in games |
| l3codeca.acm, imaadp32.acm, msadp32.acm, msgsm32, msg711 | FAIL as files | no (not files) | – | – | **false positive**: ACM drivers are builtin (see §5) |
| dsetup.dll / dsetup32 | FAIL | no | – | – | low; game-shipped DirectX setup copies used |
| binkw32, smackw32, bink2w32, ijl15/20 | FAIL | no | – | – | middleware, shipped with the game: not Wine's job |
| opencl.dll, winscard.dll, wpcap.dll | present in lab | **absent** in phone | – | – | low (phone build lacks them) |

Thin-export check (static, `pefile`): no Wine DLL that loads is a stub except xaudio2_0/7, which match the MS binary.
Video VfW drivers export only `DriverProc` (correct for VfW).

## 3. Component archives vs what MissingRuntime asks for (MAP in MissingRuntime.kt)
Checked by downloading each `*__libs.tar.xz` and listing DLLs (`tar -tJf | grep dll$`):

| Component (MR target) | DLLs in archive | MR maps to it but archive lacks |
|---|---|---|
| mfc42 | mfc42u.dll | **mfc42.dll** |
| mfc40 | mfc40.dll, mfc40u.dll | – |
| vcredist2005_dll | msvcr80, msvcp80, msvcm80 | mfc80, mfc80u, vcomp (MR pattern `vcomp`) |
| vcredist2008_dll | msvcr90, msvcp90, msvcm90 | mfc90, mfc90u, vcomp90 |
| vcredist2010_dll | msvcr100, msvcp100 | mfc100u, vcomp100 |
| vcredist2012_dll | msvcr110, msvcp110 | mfc110u, vcomp110 |
| vcredist2013_dll | msvcr120, msvcp120 | mfc120u, vcomp120 |
| vcredist2022_dll | 22 DLLs incl. mfc140u, vcomp140, vcruntime140_1 | – (OK) |

Full-installer components (`vcredist2005/2010/2012/2013`, `install_exe` of MS `vcredist_x86.exe`, https `.exe` URLs) are
the candidate source. By code reading, `canInstall` accepts them: `install_exe` with https `.exe` passes `isPackage`
(OfflineComponentInstaller.kt:53), `override_dll` passes `fileStepOk` (falls to `else -> true`, line 67), and they are not in `RUNS_OWN_SETUP`.
**Not verified on a device** (no run of their installers in the lab).

**Proposed MissingRuntime change (not applied, needs APK + device test):** route the 2005-2013 MFC/vcomp/ATL names to the
full components instead of the `_dll` ones, and add `atl120`→`vcredist2013`, `atl140`→`vcredist2015`:
```kotlin
Triple(Regex("^(mfc120|mfcm120|msvcp120|msvcr120|vcomp120|atl120)", RegexOption.IGNORE_CASE), "vcredist2013", "Visual C++ 2013 runtime"),
Triple(Regex("^(mfc110|mfcm110|msvcp110|msvcr110|vcomp110)", RegexOption.IGNORE_CASE), "vcredist2012", "Visual C++ 2012 runtime"),
// same pattern for 2010 (vcredist2010), 2008 (vcredist2008), 2005 (vcredist2005)
```
`mfc42.dll` (ANSI) cannot be fixed in this repo: its archive lacks it. Needs `mfc42.dll` in the external archive, or
`vcredist6sp6` (VC6 SP6 installer, but listed in `RUNS_OWN_SETUP` so `canInstall` is false).

## 4. VB6 (msvbvm60)
`vbrun6` status is `pending-manual`; `OfflineComponentInstaller.ownOffline` returns false for `!c.ready`, so `canInstall` is
false and `installAfterExit` refuses with "can't be installed without opening the container" (OfflineComponentInstaller.kt:146).
The MR card therefore offers an install that cannot run. Fix belongs in the catalogue (a ready, offline-capable VB6 runtime)
or the card should say "needs manual install" for this name.

## 5. Codecs (VfW / ACM / DirectShow)
- `ICInfo` enumeration, lab Wine: VFW video = MRLE, MSVC (Msvideo1), CVID (Cinepak), IV50, I420, IYUV. **Missing:** Indeo 3.2/4.1,
  MS-MPEG4 v1-3 (MP42/MPG4/DIV3), H.263, TSCC, MJPG, DivX/Xvid (no Wine implementation; no catalogue entry for the VfW codec).
- ACM (`acmDriverEnum`): IMA ADPCM, MS-ADPCM, G.711, MPEG Layer-3, GSM 6.10, PCM registered. The "FAIL" on `imaadp32.acm` etc.
  above is a probe artefact: those are builtin drivers, not files.
- DirectShow: quartz, qasf, qcap, qedit, amstream, wmvcore/wmvdecod/wmadmod (DMO), msmpeg2vdec all load. Whether an MS-MPEG4 AVI
  plays through DirectShow via winegstreamer was **not tested** (no clip, no run).
- Important: a missing codec does not print `import_dll ... not found`, so MissingRuntime cannot detect it. The catalogue has
  `ffdshow`, `lavfilters702/741`, `K-Lite` (ready) as a fallback; nothing suggests them. Not fixed.

## 6. What to do next (ranked)
1. Catalogue (external repo `Other-backup/winlator-imagefs-v2`, not this repo): `mfc42.dll` (ANSI), `mfc70/71` family,
   and MFC/vcomp DLLs for 2005-2013 in the `_dll` archives, or point MR at the full installers (§3 diff).
2. `atl120`/`atl140` mapping (§3 diff) and the VB6 dead end (§4).
3. Codec detection (§5): a DirectShow/VfW failure signature in the log plus a catalogue suggestion (ffdshow/LAV).
4. No Wine PE patch proposed: every missing DLL above is a redistributable or proprietary codec, not a Wine bug.
