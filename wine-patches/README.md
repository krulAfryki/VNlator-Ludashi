# Wine patches

Patches against upstream Wine (tag set in `.github/scripts/build-wine-patches.sh`).
CI builds the affected builtin DLLs from source, stages them under
`app/src/main/assets/wine_patches/<runtime>/`, and the app overlays them onto the
bundled runtime before launch (`WinePatchOverlay.java`).

| Patch | Fixes |
|---|---|
| `quartz/0001-quartz-vmr9-rgb-only-in-mixing-mode.patch` | VMR9 renderless + mixing mode received YUV (NV12) surfaces; custom presenters such as KiriKiri `krmovie.dll` sample them as RGB, giving black movies (Sabbat of the Witch). Native hands the presenter RGB from its mixer, so refuse YUV and let the decoder output RGB. |
| `qasf/0001-qasf-deliver-each-stream-on-its-own-thread.patch` | The WM ASF Reader delivered video and audio from one callback thread. A paused video renderer holds that thread while the graph waits for the audio renderer to preroll, so the graph never starts (White Album 2 movies: black, unskippable, game stuck). Each output pin now has its own delivery queue/thread, as on native. |
