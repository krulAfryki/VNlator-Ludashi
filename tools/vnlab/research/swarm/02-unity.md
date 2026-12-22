# Unity visual novels: VideoPlayer and other Unity-on-Wine topics

2026-12-22. Method: symbols and disassembly of the free official Unity 2022.3.62f3 Windows player (Mono, has a PDB),
Wine 11.9 and DXVK 2.7.1 source, web reports, and a C replay program in the lab (x86, lavapipe/llvmpipe).

## Summary
(work in progress)
1. **Black video in D3D11 Unity games on non-AMD GPUs (likely)**: Unity asks Wine's source reader for shared textures only
   on AMD/Parallels vendor ids; Wine copies each frame into its own non-shared texture, so `GetSharedHandle` is NULL.

## Findings
### 1. What UnityPlayer 2022.3 calls (WindowsVideoMedia) **[tested: disassembly of UnityPlayer.dll + PDB]**
- Reader attributes (`SetSourceReaderAttributes`): DISABLE_DXVA=0, HARDWARE_TRANSFORMS=1, ADVANCED_VIDEO_PROCESSING=1,
  D3D11_BIND_FLAGS=8, XVP_DISABLE_FRC=1, `MF_SA_D3D11_SHARED_WITHOUT_MUTEX=1` **only if a "legacy sharing" flag is set**,
  D3D_MANAGER (a dedicated second D3D11 device), ASYNC_CALLBACK.
- `InitializeVideoDevice`: the flag is set only for DXGI vendor 0x1002 (AMD) or 0x1ab8 (Parallels). Hardware decoding only
  when Unity renders with D3D11/D3D12; otherwise, or if the second device fails, software decoding.
- Source: `MFCreateSourceReaderFromURL`, or `MFCreateFile` / own `ResourceByteStream` (IMFByteStream only) ->
  `CreateObjectFromByteStream(stream, path, MF_RESOLUTION_MEDIASOURCE)` -> `MFCreateSourceReaderFromMediaSource`.
- `InitVideoStream`: ARGB32 (NV12/RGB32 in software modes), ROTATION=0, `SetCurrentMediaType`, then
  `GetServiceForStream(IMFTransform)` and on its output stream attributes USAGE=0, BINDFLAGS=0x208, SHARED_WITHOUT_MUTEX=1.
  H.264 High10/4:2:2/4:4:4 tracks are ignored by Unity itself. Audio is requested as Float.
- Samples are opened on the game's device with `GetSharedHandle` / `OpenSharedResource`.
