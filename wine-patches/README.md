# Wine patches

Patches against upstream Wine (tag set in `.github/scripts/build-wine-patches.sh`).
CI builds the affected builtin DLLs from source, stages them under
`app/src/main/assets/wine_patches/<runtime>/`, and the app overlays them onto the
bundled runtime before launch (`WinePatchOverlay.java`).

| Patch | Fixes |
|---|---|
| `quartz/0001-quartz-vmr9-rgb-only-in-mixing-mode.patch` | VMR9 renderless + mixing mode received YUV (NV12) surfaces; custom presenters such as KiriKiri `krmovie.dll` sample them as RGB, giving black movies (Sabbat of the Witch). Native hands the presenter RGB from its mixer, so refuse YUV and let the decoder output RGB. |
