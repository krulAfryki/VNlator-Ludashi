# Wine patches

Patches against upstream Wine (tag set in `.github/scripts/build-wine-patches.sh`).
CI builds the affected builtin DLLs from source, stages them under
`app/src/main/assets/wine_patches/<runtime>/`, and the app overlays them onto the
bundled runtime before launch (`WinePatchOverlay.java`).

| Patch | Fixes |
|---|---|
| `quartz/0001-quartz-vmr9-rgb-only-in-mixing-mode.patch` | VMR9 renderless + mixing mode received YUV (NV12) surfaces; custom presenters such as KiriKiri `krmovie.dll` sample them as RGB, giving black movies (Sabbat of the Witch). Native hands the presenter RGB from its mixer, so refuse YUV and let the decoder output RGB. |
| `qasf/0001-qasf-deliver-each-stream-on-its-own-thread.patch` | The WM ASF Reader delivered video and audio from one callback thread. A paused video renderer holds that thread while the graph waits for the audio renderer to preroll, so the graph never starts (White Album 2 movies: black, unskippable, game stuck). Each output pin now has its own delivery queue/thread, as on native. |
| `winex11.drv/0001-winex11-render-child-windows-directly-without-xcomposite.patch` | Wine 11 renders child-window Vulkan/GL offscreen into a detached X window and copies it to the toplevel. Without XComposite (this Android build has none) that window is not redirected, so the copy is blank → white rectangle over videos presented into a child window (Sabbat of the Witch: krmovie creates its own D3D9 device on a child window). Without XComposite, render into an attached child X window like Wine 10. **Shipped as a binary patch** (see below), because the unix side is built with the Android NDK and is not rebuilt in CI. |

## Binary patches

Unix-side `.so` files in the bundled runtime are built with the Android NDK against Termux
libraries, so CI cannot rebuild them from source. For those, the same fix is shipped as a
byte patch in `app/src/main/assets/wine_binary_patches/<runtime>.json`. `WinePatchOverlay`
applies it only when the file matches the original SHA-256, checks every original byte, and
verifies the patched SHA-256. Keep the source `.patch` here as the reference/upstream version.

Current: `winex11.so` `needs_offscreen_rendering`, the child-window branch, `mov w8,#1` → `mov w8,#0`
(file offset `0x40b3c`; the build is `-O0` so the function maps 1:1 to source).
