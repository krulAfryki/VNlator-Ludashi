# Regression pass: engines missing from regress-109 (2026-12-26)

Lab (Wine 11.9 wow64, llvmpipe, Xvfb, ja locale), our i386 patches against `--wine vanilla`. All-ages titles only (VNDB).

| Title (official trial) | Engine | Result |
|---|---|---|
| とつげき！人間戦車ALTeR 体験版 (yakiniku-banzai.com) | AliceSoft System 4 | Start, opening WMV, Japanese title and menu, story, sound stream, save + load in a new process: pass, as vanilla |
| ISLAND trial (Frontwing) | CatSystem2 | Start, Japanese text, title, menu, story, choices, sound, save + load: pass, as vanilla. Opening movie: two bugs below |
| - | FVP, CMVS, Softpal | **Not run**: no all-ages-only title with a downloadable trial found on VNDB |

## Bugs

1. **Ours, fixed: `ddraw/0001` lost frames** drawn through a clipper on a window other than the cooperative one (CatSystem2 movie:
   sound, black picture). The present passed no window, so wined3d went back to the hidden device window. Fix `ddraw/0003`.
   `repro/ddraw-clipper-child.cpp`: before, only the window background; after, the drawn colour, as vanilla. ISLAND movie: black
   with `ddraw/0001`, visible without it and with 0003. ddraw1/4/7 conformance: same failure lines with and without 0003.
2. **Wine's own (vanilla too), fixed: WebM opening skipped.** The game's Vorbis filter offers float samples only, and the
   DirectSound renderer is registered for PCM, so `Render` gave 0x80040218. Fix `quartz/0030`; `repro/float-audio-render.c`
   fails on vanilla and renders patched; the movie then runs its full 115 s. filtergraph/dsoundrender: same results with and
   without (7 `todo_wine` rate checks pass in both: not from this patch).

Seen on vanilla too, left alone: black save thumbnail and background after loading (ISLAND, checked below); the first click on a title item only
highlights it (System 4); `resource_unload ... while mapped` on opening the CatSystem2 menu.

## ISLAND: black thumbnail and background after loading (checked 2026-12-26)

No rendering bug; nothing changed. The save was made at line 2 of the prologue, where the scene is black: with the message
window hidden (Space) every pixel is 0,0,0, and the thumbnail leaves the message window out. Saves of bright scenes have
correct thumbnails and load correctly in a new process: wined3d and DXVK 2.3.1, each on Xvfb and on X++.

To make a thumbnail the game draws the scene again into a 1280x720 render target, then `GetRenderTargetData` and `LockRect`
(`+d3d9`, wined3d). `repro/d3d9-thumbnail.c` does the same after a partial `Present` and a `Reset`: PASS in all four setups.

Open: at that black line the dim triangle pattern behind the novel-mode text (RGB about 15,18,20) is missing after loading a
save, also two lines later. Same with wined3d and DXVK, so it is not the Direct3D implementation; whether Windows does the
same is not known.

## Not covered

No GPU, DXVK, X++, Box64/FEX or phone; 64-bit builds of the two patches not built; sound judged by stream and log, not by ear.
The other CatSystem2 trials' MPEG/WMV openings were not run.

## Lab note

`/opt/vnlab/wine-orig/i386-windows` holds patched copies (dsound, wined3d, gdiplus, dinput, xaudio2, cmd and others), so
`apply-patches.sh --clone`/`--restore` start from them. `wine-vanilla` matches the WineHQ package, so `--wine vanilla` is sound.
