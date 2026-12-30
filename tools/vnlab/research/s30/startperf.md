# Start time: from the tap to the game's first window (2026-12-30)

No phone here. Times are from an x86 lab machine with load 10-20: only differences between alternating runs mean anything.

## Changed

1. **Phase timings in the game log** (`core/StartPhases.kt`, written when any log is on):
   - `[start] phases: Wine started after N ms (ms per step: open, setup, ui, patches, prefix, driver, fonts, game, environment, launch)`
   - `[start] phases: first picture after N ms (M ms after Wine started)`: the loading screen goes.
   - `[start] phases: first game window after ...`: first window that is not a Wine helper.
   `open` is from the tap (pause of the screen that started the game) to `onCreate`; 0 for a start from outside the app.
   `launch` holds the emulator DLL extraction, the sound component and the exec. There was nothing like it before.
2. **winemenubuilder no longer runs with every session** (`WineUtils.changeServicesStatus`, set at every start). wineboot
   ran `winemenubuilder -a -r` from `HKLM\...\RunServices`: Linux file associations (no use on Android) and removal of
   shortcuts of uninstalled programs. The value is removed; once `user.reg` lists shortcuts a program made
   (`Software\Wine\MenuFiles`) it is `winemenubuilder.exe -r`, so icons of uninstalled games still go.
   shell32 starts winemenubuilder itself when an installer makes a shortcut [source: `shell32/shelllink.c`].
3. **Eventlog service starts on demand** (was automatic). services.exe starts automatic services one after another and
   explorer waits, so its `svchost.exe` was on the path to the game. `ReportEvent` is a stub in Wine 11.9 [source].

## Measured [tested, lab]

One start: `wine explorer /desktop=shell,1280x720 entry.exe`, prefix with the app's service list, alternating, new
wineserver each time. CPU = all processes of the start (cpuacct cgroup, until 2 s after the program's entry).

| run | n | before | after both |
|---|---|---|---|
| 1, CPU ms (median) | 12 | 1142 | 956 (menubuilder alone 990, Eventlog alone 1086) |
| 2, CPU ms | 12 | 1141 | 971 (menubuilder alone 1190: no gain in this run) |
| 3, CPU ms | 14 | 918 | 726 |
| 3, wineboot start to explorer start, ms | 14 | 1061 | 730 (paired median -272, faster in 10 of 14) |

So about 15-20 % less CPU for Wine's own start and two processes fewer; menubuilder alone is within the noise.
The lab measured the value removed; the `-r` form (containers with installed programs) was not timed.
The phone's system processes are native ARM64, so no number for the phone: the new log lines will tell.

## Where Wine's time goes (lab trace)

wineboot -> winemenubuilder (beside) -> services.exe -> winedevice (MountMgr, nsiproxy, NDIS) -> PlugPlay (disabled by
the app's list) -> Eventlog svchost -> second winedevice (winebus, winehid: gamepads) -> explorer -> the program
(rpcss, conhost on demand). Services are the longest part (about half of 0.8-1 s). No sleeps or time-outs were seen.
NDIS and winebus stay: network adapter queries and gamepads.

## App side, step by step (read, not timed)

| step | skipped when unchanged? | note |
|---|---|---|
| VN Probe / helpers install (UI thread) | yes, marker | |
| MIDI SoundFont load | own thread | `gm.dls` copy is marked |
| Wine patch overlay | yes, fingerprint from manifest | |
| container common pattern, system tweaks | yes, ImageFS version | |
| DXVK/VKD3D/ddraw, wincomponents, theme | yes, container extras | a shortcut with other values re-extracts at each switch |
| start menu `.lnk`, dosdevices links | rewritten | a few small files |
| registry edits (services, joystick, X11, fonts) | `system.reg` only written on change | read 2-3 times (3.3 MB); `user.reg` rewritten each start (small) |
| font copies / DirectWrite list | yes (size/time) | reads and splits all of `system.reg` every start: could scan only the Fonts key |
| graphics wrapper archives | yes, marker | Vulkan driver version query runs every start |
| game folder checks (locale, engine, patch DLLs) | cached in part | a few file reads; exe resolved 4 times |
| WoWBox64 0.4.5-vn | copied every start | 1 MB archive; stock builds are marked |
| PulseAudio (not default) | marked, but hashes its two assets each start | |
| GPU name query before exec | per process | creates a Vulkan instance |

None waits or sleeps on the way (the only sleeps are in log helper threads and at exit). I changed none of these:
nothing showed that one costs enough to risk a wrong skip. Read the `[start] phases` lines of a few games first.

## Owner should check

- A game log: the three `[start] phases` lines (send them for 2-3 games, second start of each).
- An installer still puts its shortcut on the desktop; after uninstalling it the icon is gone at the start after next.
- Gamepad and MIDI as before.

## Not done

- No app run on a device or emulator; the activity's mark points are compiled, not executed.
- `VnLogSpeedTest.suppressedLinesAreCheap` failed once in a filtered run at load 11 (a timing test, untouched code).
- No test of a .NET program that writes to the event log.
