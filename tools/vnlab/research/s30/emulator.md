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
offline, Wine desktop, our x86_64 / i386 / Direct3D 9 test programs (`testwin.c`: they write to
D:\vntest-*.txt, so "it ran", "it draws ticks", "taps and keys arrive", "pause really stops it" are read from
files, not guessed), sidebar, HUD switches, pause, Home, exit (no process left), file manager
copy/move/replace/rename/delete, links in Drive C: (target must survive), cp932 zip, container
create/duplicate/edit/remove, rotation, dark mode, Back, process death, crawlers for game page, game menu,
VNDB offline, settings, input controls, container editor, and a second first start with the theme
switching during the system file installation.

Fails: exit 1 for a crash or ANR of `com.winlator.cmod` (ApplicationExitInfo and logcat), 2 for a failed step.
Native crashes of guest processes are only listed (`guest-native-crashes.txt`).

## Translation: what is known
- [reported] ARM apps run on Google APIs / Play x86 images from Android 11; translation is per process
  (https://android-developers.googleblog.com/2020/03/run-arm-apps-on-android-emulator.html); x86_64 images add
  arm64-v8a (https://mas.owasp.org/MASTG/0x05b-Android-Security-Testing/). API 34 specifically: not confirmed by a
  source (run 2 shows it does); the first step prints `ro.product.cpu.abilist` and fails if arm64-v8a is missing (then try `api` 30 or 33).
- Unknown: whether the translator runs the guest's executables (Wine is started with exec, not loaded as a
  library), whether Wine's address-space layout and FEX/WoWBox64 code generation survive it, and whether X++ /
  DXVK work on SwiftShader. The desktop step answers the first.
- Not done: an x86_64 build of the app or Robolectric fallback; only worth it if the image cannot run the APK.

## Limits
- No StrictMode findings: the debug APK is not debuggable and the app sets no StrictMode policy. Only what
  logcat shows (`denials.txt`).
- Speed on the emulator says nothing about the phone. GPU, Turnip, Adreno behaviour are not tested.
- The UI selectors come from reading the source; expect some FAIL steps in the first run that are the test's
  own fault. Each failed step leaves a screenshot `fail_*` and `ui_*.txt`.
