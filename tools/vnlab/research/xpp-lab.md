# X++ (the app's X server) in the Linux lab

Status: in progress (2026-12-23).

## Setup [tested]

`tools/vnlab/xpp.sh [run.sh options] game.exe` runs a lab game on X++ instead of Xvfb.
`tools/vnlab/xpp.sh --probe -- <ids>` runs VNprobe on it.

| Part | How |
|---|---|
| Server | `ludashix11_host` (host build of the app's server); `tools/vnlab/xpp/server.py` listens on `/tmp/.X11-unix/Xn` and hands each client socket over |
| Picture | the test renderer (`tests/host_backend.cpp`) composes what the app's renderer would show: scene order, cursor, fit-window crop |
| Input | the server's own injection (the app's `nativeInput`): pointer, buttons, key codes, keysym text |
| Shared memory | `tools/vnlab/xpp/shm.c` (LD_PRELOAD) does the job of the phone's sysvshm service |
| As on the phone | GLX, `ClientSideWithRender=N`, XRandR/XComposite hidden (`--egl`, `--all-ext`, `--no-shm` change it) |

Differences left: x86 Wine and llvmpipe, no GPU, no DRI3 hardware buffers, no Vulkan/DXVK present.

## First results

| Check | Result |
|---|---|
| Notepad: window, text typed as keysyms | works [tested] |
| VNprobe full, ja: Xvfb 172 pass/13 warn/5 fail; X++ 172/11/7 | differences were timing under load; MPEG loop tests pass 3/3 alone [tested] |
| One `mmplay_wait` MPEG run on X++ "process died", not seen in 3 reruns | unexplained [tested] |
| X errors from Wine (ChangeWindowAttributes BadWindow, SetInputFocus BadMatch) | Wine ignores these on any server [source] |

## Found with `repro/xpp-scenes.c` (same script on both servers) [tested]

| Difference | State |
|---|---|
| No SHAPE extension: window regions, colour-key and per-pixel-alpha layered windows are not cut out (magenta/black boxes) | open |
| Virtual desktop background black on X++, blue on Xvfb | open |
| GDI drawing, message box, 800x600 full screen (enlarged by the fit mode), screen read-back | same |
