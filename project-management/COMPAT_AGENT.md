# Compat Agent Journal

Keep entries short: what was done, commit, status.

## Done
- Bundled Wine 11.9 as default; VN media debug toggle (`f5acae2`, x11drv channel `418d481`)
- quartz VMR9 patch, KiriKiri movies (`e422b2d`): cutscene now decodes and renders
- qasf per-stream threads, White Album 2 (`2c67049`): cutscenes confirmed working on device
- Fixed debug signing key; debug APK workflow (`3eeaf30`, `7cb44c4`)
- Native X server: presented frames readable via CopyArea/GetImage; opacity-0 windows not composited (`f1c4f8a`). Fixes the white rectangle over Sabbat cutscenes. Host test added and run in CI.

## Reverted
- winex11.so byte patch (`c7a1780`): wrong fix, it hid child-window video. The overlay restores the original file on devices that got it.

## In progress
-

## Games
| Game | State |
|------|-------|
| Sabbat of the Witch | works (feathers, cutscenes); confirmed on device with build 11 |
| White Album 2 | cutscenes work; mouse felt choppy with debug logging on, re-test with toggle off |
| Narcissu 2, Hoshi Ori Yume Mirai | work |

## External services (host: what is sent)
- github.com (WinNative-Components): Wine 11.9 download at build time and via the Components screen on user action, pinned SHA-256

## Requests for PM / features agent
-

## Ready for merge
- [x] yes — branch `claude/visual-novel-winlator-compat-2xmuv8`, head after this commit.
  - **What changed:** default runtime is vanilla Wine 11.9; source patches for `quartz` (VMR9 RGB in mixing mode) and `qasf` (per-stream delivery threads), built in CI and overlaid at launch; native X server returns presented frames for window reads and skips opacity-0 windows; VN media debug toggle; fixed debug signing key; debug APK workflow with native X server host tests.
  - **Verified:** owner tested build 11 on device: Sabbat of the Witch cutscenes work, White Album 2 cutscenes work. Native X server tests pass, also under ASan/UBSan, and run in CI.
  - **How to test:** play Sabbat cutscenes (no white square), White Album 2 opening movie (plays, can skip), a game without movies (unchanged).
  - **What may break:** games that render into child windows cost one CPU copy per frame; White Album 2 mouse choppiness not re-tested with the debug toggle off; the Java (non-native) X server lacks the readback fix; the first launch after update applies patches and restores the original `winex11.so`.
  - **Privacy:** no new network use, no telemetry. External hosts unchanged (see above).
