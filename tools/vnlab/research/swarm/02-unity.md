# Unity visual novels: VideoPlayer and other Unity-on-Wine topics

2026-12-22. Method: symbols and disassembly of the free official Unity 2022.3.62f3 Windows player (it ships a PDB), Wine 11.9
and DXVK 2.7.1 / 3.2.1 source, and a C program replaying Unity's calls in the lab (x86, lavapipe and wined3d). No real Unity
game was run. Nothing was run on a phone.

## Summary
1. **Our own patch breaks end-of-stream in 32-bit async source readers** (`wine-patches/mfreadwrite/0002`): the last
   `ReadSample` never calls back. Vanilla is fine. Unity videos would never finish or loop; other 32-bit MF games too.
2. **Unity VideoPlayer is expected to be black (sound only) in D3D11 games on Adreno**: the decoded texture is not shared
   (`GetSharedHandle` gives NULL), and sharing between two devices fails with DXVK 2.7.1 on vanilla Wine anyway.
3. **Probable one-setting fix**: `DXVK_CONFIG="dxgi.customVendorId = 1002"` for Unity games. Unity then tests texture
   sharing itself and falls back to software decoding if it fails, or (64-bit + DXVK 3.x) uses the now working path.
4. Our Wine patches are i386 only, so no DLL patch reaches 64-bit (arm64ec) Unity games; fix 2 with settings.

## Findings

### 1. 32-bit end-of-stream hang (our regression) **[tested]**
- `uv-i686.exe h264_aac.mp4 nod3d noaudio` (async reader): 90 frames arrive, the 91st `ReadSample` times out after 8 s;
  `SetCurrentPosition` then returns MF_E_INVALIDREQUEST (0xc00d36b2). Same every run, with/without audio and D3D11.
- Clones of vanilla 11.9 with one patched DLL: patched `mfreadwrite.dll` hangs; patched `mfplat` or `winegstreamer` and
  plain vanilla get EOS. So it is `mfreadwrite` (0001 only changes stride; 0002 rewrites the drain).
- **[source]** 0002, `source_reader_media_stream_state_handler`, `MEEndOfStream`: with transforms present it only drains and
  no longer queues an EOS response; it wakes only synchronous readers. If the drain yields no frame, an async request dangles.
- Fix (untested): after the drain, `if (reader->async_callback) while (stream->requests) source_reader_queue_response(reader,
  stream, S_OK, MF_SOURCE_READERF_ENDOFSTREAM, 0, NULL);` (frames drained before have already lowered `requests`).
  A few lines; rebuild, rerun the command above, then the mfreadwrite/mfplat tests. Do this before the next patch set.
- Phone: a 32-bit Unity (or other MF) game whose opening movie stays on the last frame / never loops.

### 2. What UnityPlayer 2022.3 calls (WindowsVideoMedia) **[tested: disassembly + PDB]**
- Reader attributes: DISABLE_DXVA=0, HARDWARE_TRANSFORMS=1, ADVANCED_VIDEO_PROCESSING=1, D3D11_BIND_FLAGS=8,
  XVP_DISABLE_FRC=1, D3D_MANAGER (a second, dedicated D3D11 device), ASYNC_CALLBACK, and
  `MF_SA_D3D11_SHARED_WITHOUT_MUTEX=1` **only if** the adapter vendor is 0x1002 (AMD) or 0x1ab8 (Parallels).
- Hardware path only if the game renders with D3D11/D3D12 and the second device can be made; otherwise software decoding
  (no device manager, ARGB32/NV12 memory buffers).
- Source: `MFCreateSourceReaderFromURL`, or `MFCreateFile` / Unity's `ResourceByteStream` (plain IMFByteStream) ->
  `CreateObjectFromByteStream(stream, path, MF_RESOLUTION_MEDIASOURCE)` -> `MFCreateSourceReaderFromMediaSource`.
- Video: `SetCurrentMediaType` (ARGB32, rotation 0), then `GetServiceForStream(IMFTransform)`, set USAGE=0,
  BINDFLAGS=0x208, SHARED_WITHOUT_MUTEX=1 on the processor's output. Audio as Float. Unity skips H.264 High10/4:2:2/4:4:4.
- AMD vendor only: `VerifyD3DTextureSharingCallback` shares a test texture; on failure it drops the video device, so later
  videos use software decoding.
- The same "Got null handle from IDXGIResource::GetSharedHandle." and "legacy texture sharing" strings are in 2019.4;
  its logic was not disassembled. Unity 6 was not checked.

### 3. Black video: sharing decoded textures **[tested, lab]** (test program below)
| setup | `GetSharedHandle` on a decoded frame | open on the game's device |
|---|---|---|
| wined3d (64-bit) | E_NOTIMPL | - |
| DXVK 2.7.1 or 3.2.1, no vendor flag (Adreno case) | S_OK, **NULL** | - |
| DXVK 2.7.1, flag set, 64-bit | handle | fails, E_INVALIDARG "Handle not found" |
| DXVK 3.2.1, flag set, 64-bit | handle | **works**, right pixel (first frame read back as 0) |
| either DXVK, flag set, 32-bit | E_INVALIDARG, "VK_KHR_EXTERNAL_MEMORY_WIN32 not supported" | - |
- **[source]** Wine `mfreadwrite/reader.c` `media_stream_pop_response` copies every frame into its own allocator sample,
  shared only if the flag is in the reader's creation attributes. DXVK 2.7.1 opens handles through Proton's
  `\\.\SharedGpuResource` (`util_shared_res.cpp`), absent in vanilla Wine; DXVK master uses D3DKMT. `win32u/vulkan.c` hides
  external_memory_win32 from 32-bit processes unless the driver has VK_EXT_map_memory_placed (Turnip: not checked).
- **[reported]** Same symptom and cause on Wine 11 + DXMT: https://github.com/frankea/Whisky/issues/308,
  https://github.com/FurkanDGN/wine-mfplat-shared-textures ; related Proton-GE fix:
  https://github.com/GloriousEggroll/proton-ge-custom/pull/1116
- The default DXVK in the code is **2.3.1** on Adreno (`core/DefaultVersion.java`), 1.10.3 on Mali, not 2.7.1.
- Fix A (app, small): `VnEngine` already detects `unity`; for such games add `dxgi.customVendorId = 1002` to DXVK_CONFIG.
  `contentdialog/DXVKConfigDialog.setEnvVars` writes DXVK_CONFIG, so append there, not as a user env var. Offer it as a
  per-game toggle "Unity video fix" with a hint. Risks: the game thinks the GPU is AMD (shader paths, DXVK quirks);
  software decoding costs CPU for 1080p; 1.10.3 may ignore DXVK_CONFIG.
  **Not tested**: that a real Unity game then shows video. The pieces tested: each failing call above, and software-style
  reading (no device manager) returns good frames from URL and from a byte stream at an offset.
- Fix B (not recommended now): default shared textures in `mfplat` + skip the copy in `mfreadwrite` (the report above).
  Needs arm64ec builds and DXVK 3.x; does nothing for 32-bit without external memory.
- Not a fix: `-force-glcore` / `-force-vulkan` also switch Unity to software decoding, but most Windows builds ship only
  D3D shaders, so the game may not start **[guess]**.
- Phone check: Settings -> Logs, start the game, open the Unity `Player.log` under
  `AppData\LocalLow\<company>\<game>` and look for "Got null handle" / "Failed opening shared handle" /
  "Dedicated video D3D11 device"; then try the DXVK_CONFIG line.

### 4. Seek after end of stream is flaky (vanilla, 64-bit) **[tested]**
- After reading to EOS, `SetCurrentPosition(0)` + `ReadSample` sometimes returns ENDOFSTREAM with no sample (3 of about 15
  runs, only in no-D3D runs so far; a seek to 1 s right after works). This is Unity's loop sequence, so a looping video may
  stop now and then. Root cause unknown; `mfreadwrite/0002` may change it (arm64ec games do not get it).

### 5. Other Unity topics (short, mostly not tested)
- `.webm`/VP8 videos use Unity's own decoder, not Media Foundation **[reported, Unity docs, not re-read]**.
- Unity 4 / early 5 "MovieTexture" is Ogg Theora inside the player, no Media Foundation; D3D9 goes to DXVK d3d9 **[guess]**.
- Screen settings: registry values "Screenmanager Resolution Width/Height", "Screenmanager Fullscreen mode" (strings in
  the player **[tested]**); arguments `-screen-width/-screen-height/-screen-fullscreen 0` **[reported, Unity docs]**.
- Command arguments `-force-d3d11`, `-force-feature-level-11-0`, `-force-glcore`, `-force-vulkan` exist in the player
  **[tested: strings]**; the shortcut editor already offers several. No preset needed by default.
- Box64: Stability and Compatibility presets set `BOX64_UNITYPLAYER=1`, the others (including the default Performance TSO)
  set 0 **[source]** `box64/Box64PresetManager.java:49-97`. If a 32-bit IL2CPP/Mono Unity game hangs, try Compatibility or
  FEXCore **[guess]**.
- Text input: Unity text fields should get "Type text into the game" (WM_CHAR); IME composition not tested **[guess]**.
- `UnityCrashHandler64.exe` is a helper process; no known problem, not tested.
- A free Unity VN was not tried; the official player plus the replay program was used instead.

## Test program
Kept only in scratch (may be wiped): `/tmp/claude-0/s/669247409856/scratchpad/swarm/2/t/unityvid.c`. Build:
`i686|x86_64-w64-mingw32-gcc unityvid.c -lmfplat -lmfreadwrite -lmfuuid -ld3d11 -ldxguid -lole32 -luuid`; arguments
`clip [nod3d] [legacy] [noaudio] [res=OFFSET]`. DXVK runs: copy DXVK DLLs into a lab prefix, WINEDLLOVERRIDES
`d3d11,dxgi,d3d10core=n`; lavapipe came from `apt-get download mesa-vulkan-drivers` + `VK_ICD_FILENAMES`. Key part:
```c
attrs: DISABLE_DXVA=0, HW_TRANSFORMS=1, ADVANCED_PROCESSING=1, D3D11_BIND_FLAGS=8, XVP_DISABLE_FRC=1,
       [legacy: SA_D3D11_SHARED_WITHOUT_MUTEX=1], D3D_MANAGER=mgr(second device), ASYNC_CALLBACK=cb;
SetStreamSelection(all, FALSE); SetCurrentMediaType(video, ARGB32 + ROTATION 0);
GetServiceForStream(video, GUID_NULL, IMFTransform) -> GetOutputStreamAttributes(0): USAGE=0, BIND=0x208, SHARED_NOMUTEX=1;
SetCurrentMediaType(audio, Float); ReadSample(async) x12; per frame: IMFDXGIBuffer -> GetSharedHandle ->
OpenSharedResource on device 1 -> read centre pixel; read to EOS; SetCurrentPosition(0 / 1 s / 0) + ReadSample; Flush.
```

## Checked and fine (lab)
- Reader from URL and from a custom IMFByteStream at an offset inside a `.resource` file (content sniffing works).
- ARGB32 output with advanced processing, Float audio, duration, seek in the middle, `Flush` callback.
- `GetServiceForStream` and the processor's output attributes exist. Both lab D3D11 implementations allow the second device.
- H.264 + AAC decoding and colour (centre about BGRA 36,70,211 for a 40,60,200 target).

Test program: `tools/vnlab/repro/unity-video-reader.c`.

## Open questions
- Does Turnip give 32-bit processes external memory (VK_EXT_map_memory_placed)? Does sharing work on Turnip with DXVK 3.x?
- Does Unity's sharing test run before the first video (boot logos)? Do 2019.4 and Unity 6 behave the same?
- Root cause of finding 4.
