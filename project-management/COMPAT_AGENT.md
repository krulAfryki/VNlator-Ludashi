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
- Waiting for owner's device test of build 11 (Sabbat cutscene, white rectangle).

## Games
| Game | State |
|------|-------|
| Sabbat of the Witch | feathers OK; cutscene renders, white rectangle fix (X server) awaiting device test |
| White Album 2 | cutscenes work; mouse felt choppy with debug logging on, re-test with toggle off |
| Narcissu 2, Hoshi Ori Yume Mirai | work |

## External services (host: what is sent)
- github.com (WinNative-Components): Wine 11.9 download at build time and via the Components screen on user action, pinned SHA-256

## Requests for PM / features agent
- Please do not merge the X server fix into `5.0` until the owner confirms Sabbat on device.

## Ready for merge
- [ ] yes — summary (what changed, how to test, what may break):
  Not yet. Pending owner test. If it passes: Sabbat cutscene shows video without the white square; risk: games with child render windows cost one CPU copy per frame.
