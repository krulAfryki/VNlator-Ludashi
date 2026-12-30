# Device test in an Android emulator

## Runs
- Run 1: stopped before the boot (the runner's AVD folder), fixed in the workflow.
- Run 2 (build 125, ce2ebe9, API 34): [tested] image reports `x86_64,arm64-v8a`; `libndk_translation.so`, and
  binfmt_misc `arm64_exe`/`arm64_dyn` are enabled (so programs started with exec can be translated too, not
  yet seen with Wine); APK installs in 13 s; OnboardingActivity shown 2.2 s after the start; 0 crashes or ANRs,
  no exception or SELinux denial of the app in logcat. The system file install ran behind the theme page: its
  last step (driver unpack) is logged 27 s after the first start. Then the test sat 1216 s on Android's
  "Viewing full screen" hint and tried nothing else. Test fault, not the app's.

## Since run 2
The hint is switched off before the first start; it, permission questions and "not responding" boxes are also
closed wherever a screen is read (ours count as a failure). Every step has a time limit. The first start fails
after 120 s without any change of page or of the unpacked size (8 min at most), and the run then marks it done
and goes on. Tested against `fake_adb.py`, which puts those windows over the pages (`test_device.py`).

## What runs
`.github/workflows/device-test.yml` (push to `experimental` touching it or `tools/devicetest/**`, or by hand
with `apk_run`, `api`): KVM, `system-images;android-34;google_apis;x86_64` (8 GB RAM, 16 GB data),
`adb root`, the APK of the newest green "Build debug APK" run, then `tools/devicetest/smoke.py` (38 min).
Artifact `device-test-<run>`: report.md (also the job summary), results.json, logcat, screenshots,
app logs, tombstones, exit-info, per-session process lists. No third-party actions.

Steps: arm64 ABI check, install, onboarding and permission dialogs, first container, add three games
offline, Wine desktop, the X server with the stand-in game, our x86_64 / i386 / Direct3D 9 test programs (`testwin.c`: they write to
D:\vntest-*.txt, so "it ran", "it draws ticks", "taps and keys arrive", "pause really stops it" are read from
files, not guessed), sidebar, HUD switches, pause, Home, exit (no process left), file manager
copy/move/replace/rename/delete, links in Drive C: (target must survive), cp932 zip, container
create/duplicate/edit/remove, rotation, dark mode, Back, process death, crawlers for game page, game menu,
VNDB offline, settings, input controls, container editor, and a second first start with the theme
switching during the system file installation.

Fails: exit 1 for a crash or ANR of `com.winlator.cmod` (ApplicationExitInfo and logcat), 2 for a failed step.
Native crashes of guest processes are only listed (`guest-native-crashes.txt`).

## Run 3 (build 125): 0 crashes; what the failures were
- [tested] Wine never started: `CANNOT LINK EXECUTABLE "/system/bin/ndk_translation_program_runner_binfmt_misc_arm64":
  ".../libandroid-sysvshm.so" is for EM_AARCH64 instead of EM_X86_64` for the desktop and all three programs. The
  translator does start standalone programs, but its own x86_64 loader inherits the guest's arm64 `LD_PRELOAD`.
  Not a phone problem. App gaps seen there: a desktop that closed said nothing (games did). Fixed in the app.
- [tested] folder with a link "not deleted": test fault. The link made by root had label `s0` without the app's
  categories (avc `denied { read } / { unlink }`). Now labelled like drive_c.
- [tested] zip "not decoded": test fault. The preview showed both Japanese names; the test never tapped Extract.
- [seen on a screenshot, not proven] rename unchanged: the field had no focus, the test typed into nothing. Now taps it.
- Permissions: the switch did grant all-files access (appops uid mode `allow`). A refusal reopened the settings
  page at once (unit test fails before the fix); fixed in the app.

## Run 4 (build 127, e844568)
- [tested] File manager, cp932 zip and "why the session ended" pass; 0 crashes.
- [tested] The stand-in client ran (exec from the app's folder allowed, 1280x720 window, 24 ticks) and X++ created
  its swapchain on the emulator's Vulkan. "Starting up..." stayed because the client set no `WM_HINTS`
  window group: the app waits for a window that is its own group, as Wine's windows are. Test fault. The test's
  next Back then cancelled the launch, which is what Back does there.
- Could a user hang there? Only if a game never creates a window; Back cancels, and a shortcut gets the
  "no window" offer after 45 s.
- [tested] `LD_PRELOAD=` did take effect (the log line is printed before the user's variables are applied); the
  translator's loader then tripped over `LD_LIBRARY_PATH` (imagefs `libxml2`). The probe now asks
  `wine --version` from a shell with `/system/lib64` first and tries a session only if Wine answers.
- The X server steps now run before the desktop.

## Stand-in game for the X server (`xclient.c`)
The container's own `GUEST_PROGRAM_LAUNCHER_COMMAND` variable starts a static x86_64 X11 client instead of Wine.
It draws one still picture and redraws only on Expose or a click, so a picture the app loses stays lost. Screen
captures are judged by colour after: start, tap/keys, sidebar, HUD, pause, rotation, Home (5 s, 30 s), screen
off/on; then screenshot and exit. [tested here] client against `ludashix11_host`: 1280x720, centre red, corner blue.
[not run] on the emulator.

## Wine under translation
A probe clears `LD_PRELOAD` in the container and tries the desktop once more (plus `wine --version` from a shell).
[unknown] whether it gets further; without the preloads there is no System V shared memory or controller input.
If it does not run, the program steps are SKIP with the reason. Speed there would mean nothing either way.
Not tried: a redroid container on `ubuntu-24.04-arm` (real arm64); whether those runners have `binder_linux` is unknown.

## Limits
- No StrictMode findings: the debug APK is not debuggable and the app sets no StrictMode policy. Only what
  logcat shows (`denials.txt`).
- Speed on the emulator says nothing about the phone. GPU, Turnip, Adreno behaviour are not tested.
- The UI selectors come from reading the source; expect some FAIL steps in the first run that are the test's
  own fault. Each failed step leaves a screenshot `fail_*` and `ui_*.txt`.
