# RenderFile engines (KID, Leaf/Aquaplus, Majikoi's engine, BGI/CIRCUS-era players)

From owner logs (docs/FINDINGS.md): Ever17 (KID engine): `RenderFile` MPEG-1 → default renderer (VMR7),
`put_Owner`, `WS_CHILD`, `put_Left/Top/Width/Height`. Majikoi: `RenderFile` MPEG-1 → VMR7,
`SetWindowPosition` right after `Run()`. White Album 2 (Leaf): `RenderFile` WMV → WM ASF Reader →
VMR7 child window. BGI/CIRCUS are reported by players to use DirectShow `.mpg`/`.wmv` (unverified).

Typical code around it (DirectShow SDK "PlayWnd" sample pattern): `IMediaEventEx::SetNotifyWindow
(hwnd, WM_GRAPHNOTIFY)` and reading events only on that message; `IVideoWindow::put_MessageDrain(hwnd)`
so clicks/keys on the movie reach the game (skip); `HideCursor(OATRUE)`; skip = `Stop()`, replay later
with `put_CurrentPosition(0)`; background loops via `IMediaPosition::put_CurrentPosition(0)` on
EC_COMPLETE, sometimes after checking `CanSeekBackward`.

Wine 11.9 gaps on this path (dlls/quartz):
- `window.c` drain forwarding lacks WM_CHAR/WM_DEADCHAR/WM_SYS* (the base classes' `PossiblyEatMessage`
  posts them) → `quartz/0008`.
- `window.c` `HideCursor`/`IsCursorHidden` stubs → `quartz/0008`.
- `filtergraph.c` `IMediaPosition::CanSeekForward/CanSeekBackward/get_PrerollTime` E_NOTIMPL,
  `IMediaSeeking::GetPreroll` writes nothing → `quartz/0007`.
- Stubs, status after `quartz/0014`/`0015` (VNprobe `engine.ds.seekapi.*`, `engine.ds.restore_position.*`, `engine.ds.rate_playback.*`):
  `GetAvailable` fixed (graph forwards to the seeking filters); `GetRestorePosition` fixed. Still open: `IMediaSeeking::SetRate`
  (accepted, GetRate stays 1.0, playback unchanged; forwarding it to the GStreamer parser made a 3 s clip take ~6 s, see docs/FINDINGS.md),
  `IMediaControl::AddSourceFilter`/`get_FilterCollection` (now E_NOTIMPL: IDispatch automation objects not implemented),
  `IVideoFrameStep` (CanStep E_NOTIMPL), `put_BackgroundPalette`, `get_BorderColor`.
- `put_FullScreenMode` was E_NOTIMPL → `quartz/0006` (other agent).

Tests: `engine.ds.notifywindow.*`, `engine.ds.click_skip.*`, `engine.ds.position_loop.*`, plus the
existing `ds.play.*` (`default_move_after_run` = Majikoi).
