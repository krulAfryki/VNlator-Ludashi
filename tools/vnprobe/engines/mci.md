# Generic MCI idioms (old engines, HSP, YU-RIS, NScripter-era tools)

Reference: MSDN "MCI command strings" / MCIAVI "Playing the AVI file", "Setting up the playback
window" (https://learn.microsoft.com/en-us/windows/win32/multimedia/playing-the-avi-file).

| Idiom | Wine 11.9 | VNprobe |
|---|---|---|
| `play x from 0 notify`, replay from the MM_MCINOTIFY handler (loop) | mpegvideo: second round never notified (notify thread exited but stayed recorded; `MCIQTZ_mciPlay` only starts one `if (!wma->thread)`) → fixed by `mciqtz32/0001` | `engine.mci.notify_replay.*` |
| `play x wait` | mpegvideo ignored MCI_WAIT → `mciqtz32/0001`; avivideo, waveaudio fine | `engine.hsp.mmplay_wait.*` |
| `seek x to <ms>`, `seek x to end` | mpegvideo: MCIERR_INTERNAL (FIXMEs in `MCIQTZ_mciSeek`) → `mciqtz32/0001`; avivideo fine | `engine.mci.seek.*` |
| `play x repeat` | implemented in mciqtz32 notify thread | - |
| `put x destination at ...` | mciqtz32 moves the video window; treated the rect as left/top/right/bottom, unlike mciavi32 → `mciqtz32/0002` (see hsp.md) | `engine.hsp.put_destination.*` |
| `window x handle <hwnd>` (movie inside the game window) | mpegvideo window stayed hidden with our `quartz/0002` (async show raced the style change in `put_Owner`) → `quartz/0009` | `engine.hsp.put_destination.mpeg1_mp2.mpg` |
| `where x source` | ok | (used by HSP test) |
| MCIWnd (`MCIWndCreate`, `MCIWNDF_NOTIFYMODE`) | msvfw32 MCIWnd on top of MCI | `engine.vfw.mciwnd.*` |
| MCI_WHERE frame/video, MCI_SET audio/video on/off, MCI_STATUS media present/ready | FIXME in mciqtz32 (rarely used by VNs) | - |
