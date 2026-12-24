# Base layer as VNs use it (kernel32, kernelbase, CRTs, advapi32, version, locale)

2026-12-24. Lab: Wine 11.9 wow64 with our patches, i386 programs, `en_US` and `ja_JP.UTF-8` (ACP 932).

## Result

**The base layer is in good shape. No bug that plausibly stops a VN was found.** One small upstream
crash fix is prepared (not enabled).

## What was compared [tested]

* Code page 932: every single byte and every 2-byte sequence against CPython's cp932 table, both directions.
  All differences are expected: (a) CPython picks the NEC-selected IBM code (0xEDxx/0xEExx) where
  Windows picks the IBM code (0xFAxx, Microsoft KB170559); (b) `MB_ERR_INVALID_CHARS` refuses 0xA0 and
  0xFD-0xFF, which Wine's test `codepage.c` expects for 0xFE. User defined area, halfwidth kana and
  invalid sequences (default U+30FB) behave.
* `LCMapStringA/W` (kana, width, case), `CompareStringW` with Japanese flags, `GetStringType`,
  `CharNext/Prev/Upper/Lower`, `lstrcmpi` on Shift-JIS: fine. Trail bytes are not case-changed.
* CRTs msvcrt, msvcr71/80/90/100/110/120, ucrtbase: `setlocale` with `""`, `japanese`, `.932`, `jpn`,
  `Japanese_Japan.932`, `.ACP`, `.OCP`; `mbstowcs`/`wcstombs`; `_getmbcp`; `_mbs*`; `fopen` with a
  Shift-JIS name. Old CRTs refuse `ja-JP`, new ones accept it, as on Windows.
* INI functions (Shift-JIS names, spaces, quotes, long values, BOM), `FindFirstFile` patterns and order
  (NTFS order, `*.` and `??` rules), sharing and delete errors, `GetFullPathName`, `GlobalMemoryStatus`
  (capped at 2 GB without large-address-aware: fine with 16 GB RAM), `GetVersionEx` (6.2 without a
  manifest), `QueryPerformanceFrequency`, process start with spaces and Japanese names, short and long
  paths, `SearchPath`, registry ANSI round trip, version resources with Japanese text, psapi.
* Wine's tests: kernel32 (codepage, locale, profile, file, path, volume, heap, time, sync, process,
  module) and msvcrt (locale, string, file). **Japanese locale gives the same result as English** (the one
  extra line is a follow-on of the lab running as root). msvcrt: 0 failures. kernel32: 11 failures in
  file/profile, which are permission checks that root passes. `virtual` timed out on the loaded machine:
  not judged.
* Lab logs of earlier game runs: no kernel32/CRT fixme that matters (advapi event log, UI languages).
* Upstream 11.9..master for these DLLs: nearly all irrelevant to VNs. The `CharPrevExA` fix there repairs
  a regression made **after** 11.9; 11.9 is correct. Do not backport 9c62f14e.

## Fixed (prepared)

`wine-patches/msvcrt/0001`: `fscanf`/`fwscanf` with a NULL file page-faulted; Windows returns EOF
(upstream 62621e50, its test included). Before: `tools/vnlab/repro/base-fscanf-null.c` faults, msvcrt
`scanf` unit crashes. After: -1, `scanf` 152 tests, 0 failures. Reach: VC6/MinGW programs that read a
missing file without checking; VC2005+ programs use their own CRT and abort on Windows too.
**Needs runtime check; `msvcrt` is not in `MODULES`,** so it changes nothing until added. msvcrt is loaded
by every program, so compare the runtime's copy first. It cannot live in a less used DLL.

## Seen, not changed

* A UTF-8 INI with BOM is decoded as UTF-8; Windows treats it as ANSI. Rare, unclear which games would
  notice; left.
* `GetShortPathName` of a Japanese name gives `____~4PP` (Windows keeps the kana). The path works.
* Profile todo_wine: odd cases (NULL key writes, truncated section name buffers, struct error codes).
* msvcp60 crash fixes upstream (empty `basic_string::replace`, NULL `rdbuf`): too unlikely to add a DLL.
* MFC, VB runtime and codec gaps: already in `05-dll-audit.md`.

## App compatibility behaviours of Windows

Done by Wine or by the app: version lie without manifest, 2 GB memory values for old programs, DEP off for
old executables, single-core affinity (app setting), Japanese locale (app). Not in Wine and not needed by
any VN seen so far: the 2 GB free-disk-space shim for old installers, heap tolerance shims. If an old
installer says "not enough space" on a phone with much free storage, that shim is the suspect [guess].

## Phone

Nothing to test unless `msvcrt` is enabled: then containers start and a 32-bit game still runs.
