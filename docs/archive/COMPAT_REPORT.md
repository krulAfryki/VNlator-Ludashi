# VNnlator compatibility report

Every game tested so far: by the owner on the phone (Adreno 830, Turnip/Zink, X++ display server), or by us in the
Linux VN lab (Wine 11.9 + our patches, no GPU/emulator). For each one it lists the engine and movie path, the result,
and which fixes it needed. The evidence behind each fix is in `CLAUDE.md` → Key findings. Last update: 2026-12-18.

States: **Works** = plays fully incl. movies · **Works (setting)** = works with the noted setting ·
**Partial** = runs with a known problem · **Broken** = does not run.

## 1. Tested on the phone by the owner

| # | Game | Engine / movie path | State | What it needed (fixes found through this game) |
|---|---|---|---|---|
| 1 | Narcissu 2 | NScripter-family | Works | Nothing |
| 2 | Hoshi Ori Yume Mirai | SiglusEngine (own movie decoder) | Works | Nothing |
| 3 | Sabbat of the Witch | KiriKiri, krmovie → VMR9 renderless on a child window | Works | `quartz/0001` (VMR9 mixing mode RGB only: black movies); X++ presented-frame readback (white rectangle over movies); Proton → vanilla Wine 11.9 (Proton's WM reader spun forever) |
| 4 | White Album 2 | DirectShow `RenderFile`, WM ASF Reader → VMR7 → DirectDraw | Works | `qasf/0001` (per-stream threads: black, unskippable movies); `winegstreamer/0001` (WM reader sample order: stutter); X++ GPU alias copies and pixmap frames (CPU-bound copies, choppy mouse) |
| 5 | Senren＊Banka | KiriKiri Z, krmovie → Media Foundation (MP4) → EVR | Works | `evr/0001` (`ConvertToContiguousBuffer`: white opening movie). Colours may be slightly off on DXVK < 3.2 (open) |
| 6 | Grisaia no Kajitsu | CatSystem2 (D3D9 + GDI on one window) | Works (DXVK 2.7.1) | X++ GDI paint-through over D3D child windows, dirty-row uploads, copy-on-write and late-latch fixes (static CGs at 1 fps, stutter). Settings property sheet overflows (Japanese font metrics; real Windows font pack helps). DXVK 1.9.4 cannot work (draws only changed rects) |
| 7 | Cyanotype Daydream | CatSystem2 | Works | Same X++ fixes as Grisaia |
| 8 | Making Lovers | smee | Works | Nothing |
| 9 | Majikoi | DirectShow `RenderFile` MPEG-1 → VMR7, window resized after Run | Works | `quartz/0002` (async cross-thread window moves: opening-movie hang); X++ alias retirement on Present (screen stuck on the last movie frame) |
| 10 | Rance 7 | AliceSoft System | Works | Nothing |
| 11 | School Days HQ | Overflow, 2-disc installer | Works | Virtual CD drives + link-only disc swap (redefining a drive crashed the installer) |
| 12 | Kanon (HD / English patch) | RealLive | Works | Automatic Japanese locale + ntdll.so `LC_ALL` byte patch (Android ignored the locale: "Font setup" every start, `????` dialogs); `gdi32/0002` (Shift-JIS font names) |
| 13 | Saya no Uta | Siglus | Works | Nothing |
| 14 | ATRI | Siglus | Works | Nothing |
| 15 | Fureraba | Siglus | Works | Nothing |
| 16 | Summer Pockets (Steam) | Siglus | Works | Nothing |
| 17 | 5-toubun no Hanayome (Steam) | — | Works | Nothing |
| 18 | Kara no Shoujo | — | Works | Nothing |
| 19 | Futamata | — | Works | Nothing |
| 20 | Find Love or Die Trying | — | Works | Nothing |
| 21 | If My Heart Had Wings (Steam English) | AdvHD; MPEG-1 `.DAT` loops → game's own RGB24 renderer | Works (FEXCore, default locale) | ntdll.so noexec `mprotect` retry (games on D: could not patch code); `winegstreamer/0003-0005` (looping movies froze 0.4 s per loop, then stopped); CPU affinity default off the little cores (3D scene 14 → 25-39 fps). Hangs at start on WoWBox64; crashes with the Japanese locale |
| 22 | Ever17 (2002 PC + English patch) | KID engine, DirectDraw; MPEG-1 via `RenderFile` → VMR7 owned child window | Works (no wrapper needed) | `quartz/0003` (blit clipping: white movies), `quartz/0004` (presenter draws via GDI), `quartz/0005` (owned video window coordinates: white bar), `winegstreamer/0002` (QoS frame dropping: 10 fps movies), `gdi32/0002` (font name), `ddraw/0001` (windowed primary: choppy without wrapper). Use a container screen > 800x600 + X++ "Fit game window". Himmel Edition "fit font" popup: click OK |
| 23 | Tsukihime (ONScripter build) | ONScripter | Works | Nothing (apparent freeze was ONScripter scaling) |
| 24 | AIR (Steam, 64-bit) | Engine-internal movie decode | Works (FEX Performance preset) | Nothing on our side; cutscene lag was the TSO FEX preset + debug logging; a third-party `WINMM.dll` hook in the folder broke startup |
| 25 | Hoshizora no Memoria | FVP | Works | Nothing |
| 26 | Nekopara | KiriKiri Z + E-mote | Works | Nothing |
| 27 | ReLord 1 | — | Works incl. movies | Nothing |
| 28 | ReLord 2 | — | Works incl. movies | Nothing |
| 29 | ReLord 3 | — | Works incl. movies | Nothing |
| 30 | Amizone Revenger | — | Works incl. movies | Nothing |
| 31 | Baldr Sky | NeXAS | Works | Nothing |
| 32 | Dies irae | malie | Works | Nothing |
| 33 | Akatsuki no Goei Trinity CE | KiriKiri 2, DirectDraw drawer | Works (dd7to9 or cnc-ddraw) | Builtin ddraw (and wrappers forwarding to it) hangs in the full-screen switch: black window, FPS 0 (open bug) |
| 34 | Sharin no Kuni | KiriKiri 2 | Works (DirectDraw wrapper) | Lab: works with GDI/DrawDib; may work without a wrapper since `ddraw/0001` (not retested) |
| 35 | ef - the first tale | minori | Works on FEXCore | Crashed sometimes on WoWBox64 (no log yet). Same engine as BSF (`ddraw/0001`) |
| 36 | Fate/hollow ataraxia (Steam, 64-bit) | OpenGL, fuzz smash::fw | Partial | Runs; ~20 fps in gameplay on every GL driver, not CPU-bound (timing suspected, open) |
| 37 | Muv-Luv (`muvluv16.exe`) | MFC app | Fix pending retest | Needs `mfc140u.dll`: missing-runtime detection now offers "Install & close" for VC++ 2015-2022 |
| 38 | If My Heart Had Wings RE_EN (English patch) | AdvHD | Pending retest | `[...START]` script open error: noexec patch + re-run the English patch; `MS ゴシック` (half-width MS) font names added |
| 39 | Yume Miru Kusuri | — | Pending retest | "Registry error" at start; noexec patch may fix it; next log shows registry lookups |
| 40 | G-senjou no Maou | KiriKiri 2 | Partial | Runs, movies missing: `krmovie.dll` never loaded (missing file or failed load; needs a VN-debug log) |
| 41 | Daitoshokan no Hitsujikai (abandonware JP copy) | BGI; `BGI.exe` packed/patched + `kDays.dll` (ACProtect-packed no-CD crack) | Broken (this copy) | Spins on WoWBox64 / stack overflow on FEXCore before any Windows call, also with full FEX SMC checks: the crack's anti-emulation packer, not Wine or BGI. Try the official trial or an uncracked copy |
| 42 | Subahibi FVHD (legit copy) | BGI | Works incl. movies | Nothing: proves the BGI engine itself is fine |

## 2. Tested in the Linux VN lab (free/official trials, SDKs)

| Game | Engine / movie path | Result | Fixes found through it |
|---|---|---|---|
| Ikikoi | CatSystem2 | Works | Config dialog labels clipped by IPA font metrics (font issue, not Wine) |
| Mizuchi | Liar-soft; MPEG-1 1280x720@60 via `RenderFile` → VMR7 | Works, all 236 frames shown | — |
| Sharin no Kuni | KiriKiri 2, windowed GDI/DrawDib | Works | — |
| AmbivalenZ | AliceSoft System 3 | Works | — |
| BSF | minori, windowed DirectDraw | Works after fix | `ddraw/0001` (only the newest glyph visible: Wine's EGL front-buffer emulation read back black) |
| Yakimochi Stream | KiriKiri, krmovie Buffer Renderer | Works, 29.94 fps | — |
| Sakura-iro Mau Koro ni | AdvHD | Works | — |
| Tri Anthology | NScripter | Works | — |
| Hoshizora no Memoria | FVP | Works (owner confirmed on the phone) | — |
| anemoi | Siglus | Works up to the opening movie | Opening `anemoi_op.wmv` not reached yet |
| KiriKiri 2 SDK (`krkr.exe` + `krmovie.dll`) | All krmovie modes: overlay, layer, mixer (VMR9 renderless) | 11/11 `engine.krkr.*` tests pass (0/11 on vanilla Wine) | `winegstreamer/0007-0009` (MPEG1Video/VideoCD input, seek to the right frame, seek on all pins), `quartz/0010` (position follows the shown frame), `quartz/0011` (mixer RGB32 only: crash), `quartz/0012` (mixer settings: script errors), `quartz/0013` (DirectSound EOS race: loops stopped), `strmbase/0001` (movie-end deadlock) |
| Engine replays (VNprobe `engine.*`: HSP3, YU-RIS, MCI idioms, AdvHD renderer, RenderFile engines, NScripter, System 4…) | MCI, DrawDib, DirectShow | 20 → 31 of 36 pass | `mciqtz32/0001-0002` (`play wait`, replay notify, `seek to`, `put destination`), `msvfw32/0001` (DrawDib black), `quartz/0007-0009` (seek caps, key forwarding, MCI movies invisible inside game windows) |

## 3. VNprobe API coverage (on the phone)

What works on the phone: D3D8/9/9Ex/11, DirectDraw (incl. 8/16-bit exclusive), every audio API (waveOut, DirectSound,
XAudio2, DirectMusic, MIDI), ACM, VfW, every DirectShow renderer incl. VMR9 renderless, MFPlay, MCI (wmv/mpg/avi/mp3/
wav/midi/mp4), WMP control, display mode changes, timers, Shift-JIS, registry, 4 GB address space.
Fixed through it: `wmp/0001`, `winmm/0001` (MCI mp4), `mfreadwrite/0001` (RGB32 stride), `msrle32/0001` (RGB24→RGB32),
`winegstreamer/0006` (raw AVI), GStreamer `jpegdec`/`pngdec` disabled (MJPEG movies aborted the whole process).
A full VNprobe run on the newest patch set is still pending.

## 4. Summary

- **Owner-tested:** 42 games: 36 work (7 of them need a setting: DirectDraw wrapper, FEXCore, FEX preset or DXVK
  version), 2 partial (Fate/hollow ataraxia fps, G-senjou movies), 3 pending retest after fixes (Muv-Luv, IMHHW RE_EN,
  Yume Miru), 1 broken (Daitoshokan: this copy's crack/packer vs. emulator).
- **Lab-tested:** 10 games + KiriKiri SDK + 36 engine replays.
- **Fixes produced:** 34 Wine source patches (quartz, qasf, winegstreamer, evr, mfreadwrite, wmp, winmm, mciqtz32,
  msvfw32, msrle32, gdi32, ddraw, strmbase), 2 ntdll.so byte patches (Japanese locale, noexec code patching), and
  X++ display-server fixes (readback, GPU alias, paint-through, pixmap frames, dirty rows, copy-on-write, fence wait).
- **Open:** Akatsuki builtin ddraw hang, mouse not scaled in full-screen modes smaller than the desktop,
  Fate/hollow ataraxia 20 fps, DXVK < 3.2 movie colours, KiriKiri mixer overlays not drawn. See `HANDOFF_COMPAT.md` §5.
