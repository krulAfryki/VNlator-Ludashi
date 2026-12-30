# s30 environment: what programs ask the system before they start

**Decision: the time zone change (GuestTimeZone) was left out: no known game needs it, and it rests on an unproven reading of bionic.**

Labels: [tested] lab run, [source] read in code, [guess]. Not repeated here: base.md, winui.md, windows-diff.md, swarm/09.
Lab: our patched Wine 11.9 (x86), `ja_JP.UTF-8`; the phone's registry read from the runtime's `prefixPack.txz`. Nothing ran on a phone.
Probe: `tools/winref/probes/w8-env.c`.

## Fixed

1. **A phone in Japan reported "Korea Standard Time"** [tested with `TZ=JST-9`, which leaves Wine without a zone name as Android does].
   - [source] `dlls/ntdll/unix/system.c`: the Windows zone name comes from `TZ` or `/etc/localtime`, and only if
     `TZDIR/<name>` (`/usr/share/zoneinfo`) can be opened. Android has neither, the app set neither. The fallback takes the first
     registry zone with the same offset in alphabetical order.
   - Offset and local time were right; the name (`GetTimeZoneInformation`, CRT `_tzname`) was not. **No game known to care.**
   - `core/GuestTimeZone.java`: `TZ`, `WINE_HOST_TZ`, `TZDIR` (an empty file of the zone's name in our own folder).
   - Trap [tested]: `TZ=Asia/Tokyo` alone (a common Winlator tip) reaches Windows programs, `msvcrt` reads it as POSIX and
     **`localtime()` gives UTC, 9 hours off**, while the Win32 API stays right. `WINE_HOST_TZ` stops that, also for a `TZ` the
     user typed. POSIX values (`JST-9`) are left alone.
   - [source] bionic ignores `TZDIR` (`__bionic_open_tzdata`, `libc/tzcode/localtime.c`), so the empty file affects only Wine's check.
     On glibc it would give UTC: the lab cannot run that combination.
   - Zones missing in Wine's table (`Asia/Kolkata`, `Europe/Kyiv`…) behave as before.
2. **A game installed "for all users" did not appear in the library** [source + tested path].
   - The prefix user is an administrator, so installers use the common desktop: [tested] `CSIDL_COMMON_DESKTOPDIRECTORY` =
     `C:\users\Public\Desktop`, and a link saved there is readable by `MSLink.parseTarget`. `loadShortcuts` looked only at
     `users/xuser/Desktop`.
   - The link is now moved to the user's desktop unless a game of that name is there. An uninstaller no longer finds it,
     so the entry stays in the library until removed by hand.
   - Not run: a real Inno/NSIS/InstallShield installer on a phone.

Tests: `GuestTimeZoneTest`, `PublicDesktopTest`; full `:app:testDebugUnitTest` passed.

## Looked at, nothing changed

| Asked | Answer here | Note |
|---|---|---|
| Version keys | Windows 10 Pro 19045, 22H2; `GetVersionEx` 6.2 without manifest | as Windows |
| DirectX, VC 14, .NET 4.8, WMP 12 keys | present in the prefix | the .NET key is Wine's own; without Mono `MissingRuntime` already says so |
| Mono, Gecko, 16-bit programs | app already reports them | swarm/09 |
| Drives, 251 GB disk | `GetDiskFreeSpace` gives real cluster counts, `...Ex` right | **swarm/09 is wrong**: the 2 GB cap in `volume.c` is only for a Win9x version setting. Windows does not cap either (old installers get its compatibility shim) |
| Memory | 2047 MB to a program without large-address-aware, 16 GB to `Ex` | fine |
| Display | 60 Hz, 32 bpp, 16 bpp modes listed, 96 dpi | fine |
| Adapter, CPU registry | lab values only | phone: [guess] ARM names from `/proc/cpuinfo` (`system.c` `init_cpu_model`), not checked |
| Rights, C:\ writable, known folders | administrator, writable, English folder names | as a Japanese Windows (names are only displayed translated) |
| Printers | none | [guess] no VN needs one |

## Differences left, no program known to break

- Under `ja_JP` the registry keeps `Nls\Language\Default`/`InstallLanguage` 0409 and `Nls\Locale` 00000409 (Japanese Windows: 0411);
  `ACP`/`OEMCP` 932, the APIs and `Geo` JP are right [tested]. A patch installer reading these keys would call the system English.
- Dates: `2004/2/9` and `2004年2月9日月曜日` (windows-diff.md). Could be two values in `Control Panel\International`; no case seen.
- QuickTime and Flash are not there and are not claimed.

## For a Windows run

`w8-env` is in `tests.list` (`-ld3d9 -lshell32 -ladvapi32 -lgdi32`, all in `build.sh`). The runner is English, so it shows API shapes
and the time zone path, not Japanese registry values.

## Phone check

- Install any VN with its setup: it appears in the library.
- A game that prints the time or a save date: still the phone's local time.
