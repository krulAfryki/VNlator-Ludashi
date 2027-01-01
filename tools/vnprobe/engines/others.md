# Other engines

| Engine | Media path | Evidence |
|---|---|---|
| SiglusEngine (Key, Visual Arts) | own `.omv` (Ogg Theora based) decoder, DirectSound, D3D9 | Hoshi Ori/Summer Pockets work with a clean log (Status); format: community tools (unverified here) |
| RealLive (Key, older) | `.mpg`/`.avi` movies; rlvm does not implement movies | Kanon works (Status); API unverified |
| CatSystem2 | D3D9 + GDI on one window (from logs); movies work on device | Grisaia/Cyanotype (Status); movie API not traced |
| BGI / Ethornell | DirectShow `.mpg` (community reports) | unverified |
| AdvHD | see advhd-texrenderer.md | from logs |
| Ren'Py | SDL2 + bundled FFmpeg: no Windows media API | Ren'Py source (renpysound uses libav) |
| TyranoScript | NW.js/Electron (Chromium, own FFmpeg): needs GPU/WebGL only | tyrano.jp downloads |
| Unity VNs (Naninovel, Utage, Fungus) | VideoPlayer on Windows uses Media Foundation (source reader, D3D11 when available) | Wine bug discussions (bugs 52518/56614/59432); not covered by a dedicated engine test yet (MF covered by `mf.*`) |
| Artemis | unverified (docs not reachable) | - |
| Old VfW engines (KiriKiri 2 non-krmovie path, 1990s/2000s) | AVIFile + DrawDib, or DrawDib on compressed frames (DrawDib runs ICDecompress) | G-senjou log shows DrawDib only (docs/FINDINGS.md); `engine.vfw.drawdib*`. Compressed frames were drawn black: `DrawDibDraw` compared headers including `biSizeImage` (per-frame data size, `dlls/msvfw32/drawdib.c` "Something changed" reason 3), re-ran `DrawDibBegin` and reset the decompressor every frame → `msvfw32/0001` |
