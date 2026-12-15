# NScripter / ONScripter family

- NScripter (Windows, closed): commands `avi "file",skip` (AVI), `mpegplay "file",skip` (MPEG, since
  1.97) and `movie "file"[,pos,x,y,w,h][,click][,loop][,async]` (since 2.49), per the NScripter API
  reference (https://kaisernet.org/onscripter/api/NScrAPI.html). The Windows API behind them is not
  documented there (unverified: MCI/DirectShow). Some games ship movie plugins (e.g. the 07th Expansion
  trial "trt" has `wcmpg.dll`, from the lab catalogue notes).
- ONScripter / ONScripter-EN / ONScripter-RU / PONScripter: SDL-based. ONScripter-EN
  (https://github.com/Galladite27/ONScripter-EN) maps `mpegplay` and `movie` to `movieCommand`
  (SMPEG) and `avi` to `aviCommand` (`AVIWrapper`, avifile): no Windows media API, only SDL audio
  (DirectSound/WinMM/WASAPI) and SDL video (GDI/D3D/OpenGL). Tsukihime (ONScripter) works (Status).
