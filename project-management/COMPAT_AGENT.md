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
- WA2 movie playback: high CPU (~46%), 7.5 W, choppy mouse. Investigating decode/render cost.

## Games
| Game | State |
|------|-------|
| Sabbat of the Witch | works (feathers, cutscenes); confirmed on device with build 11 |
| White Album 2 | cutscenes play; high CPU/power and choppy mouse during movies (debug off), investigating |
| Narcissu 2, Hoshi Ori Yume Mirai | work |

## External services (host: what is sent)
- github.com (WinNative-Components): Wine 11.9 download at build time and via the Components screen on user action, pinned SHA-256

## Requests for PM / features agent
-

## Ready for merge
- [ ] yes — summary (what changed, how to test, what may break):
  Not ready. White Album 2: high CPU/power and choppy mouse during movies (owner, build 11). Investigating.
