# 05 DLL / runtime coverage audit (2026-12-20; §2-4 redone 2026-12-29, branch fix/runtimes)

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

## 2. Redistributable DLLs: Wine, package, result (re-checked 2026-12-29)
How: file list of the pinned phone Wine (`wine-11.9-arm64ec.wcp`, SHA-256 a20b6726…, i386-windows); every catalog
archive listed with `tar -tJf`; every catalog installer laid out on the host with the app's own
`PackageInstaller` (Java, 7-Zip behind `OfflineTools`); manifest and mfc42 programs run in the lab Wine.

| DLL | Phone Wine 11.9 (32-bit) | Component | Result |
|---|---|---|---|
| mfc140/140u, mfcm140, vcamp140 | no | `vcredist2022_dll` | works (in archive) |
| msvcp140*, vcruntime140, concrt140, vcomp140, vccorlib140 | builtin | `vcredist2022_dll` | builtin |
| mfc120/120u, mfcm120, vcamp120, vccorlib120 | no (vcomp120 builtin) | `vcredist2013` | in the installer's layout (not run on a phone) |
| mfc110/110u, vcamp110 | no (atl110, vcomp110 builtin) | none: catalog `vcredist2012` x86 is byte for byte the **2010** installer (same MD5 and size) | **no package**: message says so |
| mfc100/100u, mfcm100 | no (atl100, vcomp100 builtin) | `vcredist2010` | in the layout |
| mfc90/90u, mfcm90 | no (atl90, vcomp90 builtin; VC90 CRT/ATL assemblies builtin) | `vcredist2008` | works in the lab: winsxs + manifests, manifest program starts |
| mfc80/80u, mfcm80 | no (atl80, vcomp builtin) | `vcredist2005` | works in the lab, same way (8.0.50727.762 asked, .6195 installed) |
| mfc42.dll | no | `mfc42` archive has only mfc42u; `vcredist6` archive has both | fixed: `ComponentCatalog.withFixes` (lab: program importing mfc42.dll starts) |
| mfc42u | no | same | works |
| mfc40/40u | no | `mfc40` | works (in archive) |
| mfc70/71, atl70/71 | no | none | no package |
| atl120, atl140 | no | none (no such DLL in the 2013/2015 installers) | no package |
| msvbvm60 | no | `vbrun6` is `pending-manual` | manual |
| msvbvm50 | no | none | no package |
| OpenAL32 | no | `oalinst_dll` (`oalinst` is its own setup program: cannot be run offline) | **was unmapped**, now mapped |
| PhysXLoader | no | `physx` (MSI; DLL goes to PhysX\Common, added to PATH) | in the layout, PATH not tried in Wine |
| xlive | no | `XLiveRedist` | in the layout |
| msvcr70-120, msvcp60-120, ucrtbase | builtin | `_dll` packages | builtin |
| d3dx9_24-43, d3dx10/11, d3dcompiler_33-47, xinput*, xaudio2_*, x3daudio*, xapofx*, xact* | builtin | (packages exist) | builtin: no import failure possible |
| mscoree (.NET) | builtin, needs Mono | `mono-10.4.1` (Wine's own line) | mapped |
| quartz, wmv* and codecs | builtin / none | ffdshow, LAV (not mapped) | see §5 |

## 3. Side-by-side (manifest) programs
Lab, `WINEDEBUG=-all,err+module`: Wine 11.9 does **not** stop a program whose manifest names a missing assembly
(Microsoft.VC90.OpenMP, a made-up one): it starts. When a DLL of that assembly is imported, the usual
`import_dll … not found` line follows. So there is no extra message to recognise (no 0xc0150002 line).

## 4. Left as it is
- A plugin loaded with `LoadLibrary` that fails prints nothing at this log level (only `warn+module`, VN debug).
- External catalog: `vcredist2012` should get the real 2012 x86 installer (then map mfc110 to it); VB6 needs a ready entry.
- `vcredist2008`'s override list names the 2005 DLLs; harmless for MFC.

## 5. Codecs (VfW / ACM / DirectShow)
- `ICInfo` enumeration, lab Wine: VFW video = MRLE, MSVC (Msvideo1), CVID (Cinepak), IV50, I420, IYUV. **Missing:** Indeo 3.2/4.1,
  MS-MPEG4 v1-3 (MP42/MPG4/DIV3), H.263, TSCC, MJPG, DivX/Xvid (no Wine implementation; no catalogue entry for the VfW codec).
- ACM (`acmDriverEnum`): IMA ADPCM, MS-ADPCM, G.711, MPEG Layer-3, GSM 6.10, PCM registered. The "FAIL" on `imaadp32.acm` etc.
  above is a probe artefact: those are builtin drivers, not files.
- DirectShow: quartz, qasf, qcap, qedit, amstream, wmvcore/wmvdecod/wmadmod (DMO), msmpeg2vdec all load. Whether an MS-MPEG4 AVI
  plays through DirectShow via winegstreamer was **not tested** (no clip, no run).
- Important: a missing codec does not print `import_dll ... not found`, so MissingRuntime cannot detect it. The catalogue has
  `ffdshow`, `lavfilters702/741`, `K-Lite` (ready) as a fallback; nothing suggests them. Not fixed.

