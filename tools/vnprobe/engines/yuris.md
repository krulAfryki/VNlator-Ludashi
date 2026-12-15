# YU-RIS

Free engine (https://yu-ris.net/, runtime `yu-ris.exe` in yu-ris_0495_032.zip). Imports: kernel32,
user32, gdi32, shell32, advapi32, comctl32, ole32 (CoCreateInstance), **winmm (mciSendStringA,
mciSendCommandA)**, msacm32, imm32, version, **d3d9**, **dsound**. Statically linked libogg/libvorbis
(BGM/voice decoded in-engine, played through DirectSound). Own `.ymv` image-sequence movie format
(YSYmv tool). Real movies: MCI, alias `ysmcimovie`.

Disassembly of yu-ris.exe (capstone, call sites of mciSendCommandA at 0x44b73f/0x44b791/0x44b7af):
```
MCI_OPEN  flags 0x32600 = TYPE | ELEMENT | ALIAS | MCI_DGV_OPEN_PARENT | MCI_DGV_OPEN_WS
          lpstrDeviceType "MPEGVideo", alias "ysmcimovie", hWndParent = game window,
          dwStyle 0x56000000 = WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS | WS_CLIPCHILDREN
MCI_PUT   flags 0x50000 = MCI_DGV_PUT_DESTINATION | MCI_DGV_RECT, rc = {x, y, x+w, y+h}
MCI_PLAY  flags MCI_NOTIFY, dwCallback = game window   -> waits for MM_MCINOTIFY
strings:  "stop ysmcimovie", "close ysmcimovie", "setaudio ysmcimovie volume to %d"
```
Note YU-RIS fills the MCI_PUT rect as left/top/right/bottom, HSP as x/y/width/height; both
normally use x = y = 0.

Wine: `mciqtz32` (DirectShow). With a parent, `create_window` makes a child of the game window and
puts quartz's video window inside it. Lab: `engine.yuris.mci_notify.wmv2_wma.wmv` passes (notify
after 3.2 s for a 3 s clip).

Tests: `engine.yuris.mci_notify.*`.
