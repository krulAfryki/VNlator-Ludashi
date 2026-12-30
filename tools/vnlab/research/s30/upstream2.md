# Upstream changes we do not have (2026-12-30)

Compared: Wine 11.9 + our patches against upstream master (12.0-rc3+, 4b6832c7); DXVK v2.3.1..v3.2.1; FEX 2611..2612.1; bundled Mesa.

## Result
Little is left in Wine for VNs. Three small patches taken (below). Do not change the DXVK, FEX or driver defaults on this evidence.

## Method [tested]
1,255 non-test commits touch DLLs a game or installer loads. For 767 of them (not msxml3, mshtml, winex11, cmd, d3dx9 and a few other
modules) `git apply --check` against the patched tree: 116 already in, 456 apply, 195 conflict (many conflicts are work our backports
already hold in another form). Subjects were read and candidates picked by symptom; the release-note bug lists 11.10..12.0-rc3 were
matched to commits. This was not a line by line review of every diff.

## Taken (not run on a phone, and not built as arm64ec here; no new exports)
| Patch | Upstream | Symptom | Who | Proof (before -> after) | Risk |
|---|---|---|---|---|---|
| `user32/0007` | 8ab37b5e, bug 60241 | `CharToOemBuffW` cuts off Japanese text | old installers/tools under cp932 [guess] | upstream test in user32 `text`: 259232 failures -> 0 | low, one line |
| `gdiplus/0003` | a5790048 | two lines drawn/measured as one | GDI+ text (KiriKiri layerExDraw, .NET tools) [guess] | `graphics`, `--windows`: 312 -> 310 failures | low |
| `gdiplus/0003` | 1fc89cc9, bug 60057 | 1/4 bpp bitmap clone loses last pixels | rare | `image`, `--windows`: 52 -> 26 failures (with the next row) | low |
| `gdiplus/0003` | deacf31e, 76be398f | wrong status for a missing file / empty stream | rare | same | low |
| `kernelbase/0002` | bug 59926 (own two-line form) | `CharPrevA(NULL, NULL)` page fault | reported for one online game | `repro/charprev-null.c`: fault -> 0 | very low |

Regression: all 12 gdiplus test units, with and without the patch: no new failure; the only difference is 5 todo_wine checks that now pass.
user32 `text`/`wsprintf` and shlwapi `string`: 0 failures.

## Rejected
| Upstream | What | Why not |
|---|---|---|
| 9c62f14e, 4dc910bb | new `CharPrevExA` search | changes results for real Shift-JIS strings; only the NULL crash was wanted |
| e6e9d762 | GDI+ family lookup after substitution | 17 names tried in a lab prefix with our fonts: the same ones succeed before and after |
| 7c7438bd, 3b8a6501 | endless loop on odd Bezier curves | upstream test does not apply to 11.9; no hang reproduced |
| 5909e907 | path ellipsis without a slash | my repro printed the same before and after |
| d1737538, 2f66b17d | list box top index | no test changed |
| a744bc15 and 4 more | GDI+ vertical text | needs several commits; engines draw vertical text with GDI `@` fonts [guess] |
| 6d3de83a, a04296fa, 89b35d3f | WIC 32bppRGB / 8bppAlpha conversion, GIF | test converter 77 -> 72, but a new DLL in the set for formats VNs hardly use |
| 15fc3196.. 71d1438e, d48d3ef1 | new DirectShow Color Space Converter (missing in 11.9) | large, needs upstream's bundled FFmpeg libs. A graph that creates `CLSID_Colour` by hand fails here |
| c209164d, 6b486ec7, 6b17d73c, 365e6101, 6f7ad1e1 | ddraw 3D (execute buffers, depth, flip chains) | old 3D games, not VNs |
| 4534f6cd | source reader 1:1 pixel aspect | only with advanced video processing; conflicts |
| 069ed029, 80cb420c, 5b7db73f, wg_parser leaks | media | need the unix `winegstreamer.so` |
| 1f8d7f1c, 3f5e40dc | media source / video processor descriptors | no symptom known |
| a011ce57, a4df3445, 16931061, 788054c2 | jscript replace/regex, vbscript BOM, UTF-16 .vbs | real, but new modules for rare installer scripts. 788054c2 is the first to take if a patch installer's .vbs fails |
| 0497d0ff | cheaper `time()` | msvcrt is not in the set (loaded by every program) |
| amstream Render, dmime/dmusic, dsound, FAudio, mf session fixes | | already in our backports |
| imm32 (10) | IME | there is no Windows IME on the phone |
| comctl32, comdlg32, shell32, msi, setupapi, ole32, oleaut32, winhttp, wininet, dwrite, d2d1, xinput, winmm joystick | | robustness or unrelated features; no VN symptom found. xinput/winmm also touch gamepad behaviour that works |

## DXVK (app default 2.3.1; Mali 1.10.3; bundled: these two) [source]
Fixes of VN interest after 2.3.1, first release that has them:
- 2.4: d3d8 is DXVK's own (today we bundle d8vk 1.0); present without a window no longer breaks. 2.4.1: GDI present fix (903f1af1),
  d3d8 windowed viewport (4fad20d7). 2.6: no double present with interval > 1. 2.7.1: crash with system memory textures.
- 3.0: full screen device activates the focus window; less 32-bit address space used by buffers; a gallery fix for Witch on the Holy Night.
  3.2: full screen reset with a new window; correct YUY2/YUV colours (9c5551cb; our evr/quartz patches already avoid that path).
- Needs: 2.x is Vulkan 1.3. 3.x needs Vulkan 1.4 + maintenance5/6 (DXVK wiki "Driver support").
  Our containers default to `vulkanVersion=1.3` (`WRAPPER_VK_VERSION`, Container.java), and the graphics driver default is "System".

Recommendation: keep 2.3.1. 3.x cannot be a default with those two settings. 2.7.1 is the useful second choice to offer per game
(d3d8 games, full screen trouble). CatSystem2 is known good on 2.3.1 and 2.7.1; the older logs show 2.7.1 using the slow GDI path
for partial presents, fixed by our X server work. Not measured: anything on Adreno.

## FEX (bundled 2611, latest 2612.1; 2612 is downloadable in the app) [source]
For 32-bit games: fixes a hang when a process ends while other threads are inside FEX (71444c94b), 8 MB more 32-bit address space
(503968891), `int 0x81`, reserve-only memory tracking, CPU count report (2612.1). Also changes behaviour: AVX for 32-bit programs
(5009290f7) and a new synchronous exception path (5b5ac681f), both risky for old packed games.
Recommendation: offer 2612.1 as a download and try it on a game that hangs on exit or runs out of address space; keep 2611 bundled until
the owner has compared a few games.

## Mesa [tested: version strings in the assets; docs.mesa3d.org/relnotes.html]
- Turnip `adrenotools-turnip27.0.0`: Mesa 27.0.0-devel (git 2648b2059f), already newer than the latest release series (26.3). No change.
- `opengl_zink.tzst`: Mesa 24.3.0, two years old (latest 26.3.3). It serves OpenGL games and wined3d (old DirectDraw). An update is
  worth a try as an optional component [guess]; it needs an NDK build and a phone comparison. I did not review Zink's commit history.

## Owner: check on the phone
Nothing special: with the next patch set, a KiriKiri game that draws flow charts or menus with GDI+ should look as before.

## Round 2

Taken (all lab only, nothing run on a phone):
- `cmd/0003` [tested]: quoted redirection in a pipe wrote the wrong file, `type *.txt` failed, long PATH entries. Repro `repro/cmd-upstream.bat`; `cmd` batch/directory tests unchanged.
- `quartz/0035` [tested]: CLSID_Colour. 90/90 pairs (`repro/colour-convert.c`), quartz filtergraph/filtermapper/avisplit/videorenderer 10 failures before and after, VNprobe `ds.*` 52/52 with the same filters.
  Plain C in quartz, not on winegstreamer (no codec involved). No RGB8 input. 16-bit input only checked behind a first converter: the AVI splitter cannot read 16-bit raw AVI. Registered by the first filter graph (the overlay cannot register DLLs).
- `comdlg32/0002` [tested]: itemdlg 29 -> 27.
- shell32 (branch `s30/upstream2-shell32`, on top of winref2's `shell32/0001`): 50f326a4 (crash -> returns, `repro/browse-csidl.c`), ad7a877d (2 test failures gone), 6a1df412 (source only).
  Effect is small; my advice is to leave shell32 out until a VN needs it. Stripped i386 DLL 9.2 MB, 4.5 MB deflated; 7.6 MB of it is icons (RT_ICON). The build already strips it.
  Packaging cannot shrink it without changing its resources, unless the app rebuilds them from the installed DLL (not checked whether they are identical) [guess].

Not taken: jscript/vbscript (11 changes of behaviour, no VN symptom; jscript:run 40 -> 38, vbscript:run crashed with the new tests before and had 9 failures after, not all commits applied);
msxml3 (post-11.9 parser rewrite), d3dx9 (native DLLs on the phone), imm32 (no IME), advpack/inseng/itss (no commits), windowscodecs (rejected in round 1), msi, riched20, ole32, oleaut32, comctl32 (candidates, not tested);
wscript 788054c2 (UTF-16 .vbs) is the first to take if a patch installer's script fails; comdlg32 d29b7e9e/ac9f5c4c (doubled path in CDM_GETFILEPATH, not reproduced: my test hung).

Public bug lists (WineHQ quicksearches for "visual novel", "kirikiri", "rpg maker"): no open regression I could reproduce without the game. To watch: 59748 (winegstreamer assertion on a KiriKiri WMV opening, desktop GStreamer, unconfirmed),
52755 (Clockwork Ley-Line, black screen, old), 56249 (dsound, Mashiroiro Symphony), 56891 (Tanuki Soft crash at start, 9.12, a fix was posted). Only the lists and these four reports were read; none was run.
