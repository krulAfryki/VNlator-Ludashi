# Wine patches

Patches against upstream Wine (tag set in `.github/scripts/build-wine-patches.sh`).
CI builds the affected builtin DLLs from source, stages them under
`app/src/main/assets/wine_patches/<runtime>/`, and the app overlays them onto the
bundled runtime before launch (`WinePatchOverlay.java`).

| Patch | Fixes |
|---|---|
| `quartz/0001-quartz-vmr9-rgb-only-in-mixing-mode.patch` | VMR9 renderless + mixing mode received YUV (NV12) surfaces; custom presenters such as KiriKiri `krmovie.dll` sample them as RGB, giving black movies (Sabbat of the Witch). Native hands the presenter RGB from its mixer, so refuse YUV and let the decoder output RGB. |
| `qasf/0001-qasf-deliver-each-stream-on-its-own-thread.patch` | The WM ASF Reader delivered video and audio from one callback thread. A paused video renderer holds that thread while the graph waits for the audio renderer to preroll, so the graph never starts (White Album 2 movies: black, unskippable, game stuck). Each output pin now has its own delivery queue/thread, as on native. |
| `winegstreamer/0001-winegstreamer-wm-reader-pick-next-sample-by-chunk-pts.patch` | The WM reader delivers audio in 16 KiB chunks but chose the next stream by the PTS of the whole GStreamer buffer, so a large, partly read audio buffer kept winning and the video waited until it was used up. With real-time delivery this froze the video ~0.4-0.6 s every ~0.6 s (White Album 2: "plays, stutters, plays"; any WMV/ASF movie with WMA audio). Now picks the stream by the PTS of its next chunk. Only the PE DLL is rebuilt; the runtime's `winegstreamer.so` call table matches vanilla 11.9 (37 entries). |
| `evr/0001-evr-forward-video-sample-ConvertToContiguousBuffer.patch` | EVR video samples returned E_NOTIMPL from `ConvertToContiguousBuffer`. Media Foundation playback through the EVR with a format conversion (the video processor writes into renderer-allocated D3D9 surface samples) then failed every `ProcessOutput`, so the session never requested video from the source and spun on the allocator: white screen during movies (Senren＊Banka, KiriKiri Z `krmovie` with an MP4 opening). Now forwarded to the wrapped sample, which returns its surface buffer. |
| `wmp/0001-wmp-report-play-and-open-state.patch` | The Windows Media Player control's `get_playState`/`get_openState` were E_NOTIMPL although the control already sends those states to event sinks. Games that embed WMP and poll the state (instead of subscribing to events) never saw a movie start or end (VNprobe `wmp.play.*`: "never started"). The last state sent is now stored and returned. |
| `winmm/0001-winmm-mci-map-modern-video-extensions.patch` | `mciSendString("open movie.mp4 ...")` failed with MCIERR_EXTENSION_NOT_FOUND: wine.inf's MCI Extensions list has no mp4/m4v/mov/mkv/ogv/... (Windows 7+ maps them to MPEGVideo). When the registry has no entry, those extensions now map to MPEGVideo (mciqtz, i.e. DirectShow/GStreamer). |
| `quartz/0002-quartz-move-video-window-asynchronously-from-other-threads.patch` | The video renderer window belongs to the filter graph's window thread. `IVideoWindow::SetWindowPosition` (and show/hide, style, foreground) from another thread called `SetWindowPos` synchronously while the graph lock was held; the window thread was meanwhile stuck behind the first VMR7 frame being presented to that window (DirectDraw → wined3d), the graph's async Run thread waited on the graph lock: deadlock, movie never plays (Majikoi opening: MPEG-1, resized right after `Run()`). Cross-thread calls now use `SWP_ASYNCWINDOWPOS`/`ShowWindowAsync`; `put_Left/Top/Width/Height` stay synchronous because they read the current rectangle first. VNprobe: `ds.play.default_move_after_run.*`. |
| `gdi32/0001-gdi32-vn-font-scale-face-override-missing-font-report.patch` | Per-game font settings for VNs that draw text with GDI (shortcut → Text size / Game font). `WINE_VN_FONT_SCALE=<50..400>` (percent): `CreateFontIndirectExW` (every CreateFont* path and D3DX fonts) scales `lfHeight`; an explicit `lfWidth` is kept (fixed-grid engines such as BGI ask for width = height/2 and would overlap/clip wider glyphs); `GetObjectW` reports the requested height. `WINE_VN_FONT_FACE=<face>`: every font except symbol fonts (Marlett, Wingdings, SYMBOL_CHARSET…) uses that face (`@` vertical prefix kept); when the face lacks the requested charset the request becomes DEFAULT_CHARSET (the font mapper otherwise ignores the name: Comic Sans for SHIFTJIS_CHARSET gave Noto). Without a forced face, the first request for a face that no font, substitute or replacement provides prints `vnfont: missing L"<face>"` (`MESSAGE`, independent of WINEDEBUG) so the app can name missing fonts. Unset: vanilla behaviour apart from that one-time check. Subarashiki Hibi (BGI) asks for `MS Gothic` by cell height with a half-width `lfWidth`, so metrics matter (see WineFontManager / IPA fonts). |

## Binary patches

Unix-side `.so` files in the bundled runtime are built with the Android NDK against Termux
libraries, so CI cannot rebuild them from source. Fixes there can be shipped as byte patches in
`app/src/main/assets/wine_binary_patches/<runtime>.json`: `WinePatchOverlay` applies a patch only
when the file matches `sha256`, checks every original byte, and verifies `sha256_patched`.

Current entry: **reverts** an earlier `winex11.so` patch (child windows not rendered offscreen).
That patch was wrong: child HWNDs have no X window to attach to, so it hid the video entirely.
The white-rectangle bug was actually in our X server (see CLAUDE.md, "Presented-frame readback").
