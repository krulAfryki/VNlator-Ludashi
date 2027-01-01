# AdvHD / Willplus and other "own renderer filter" engines

Evidence (owner logs, docs/FINDINGS.md "IMHHW on FEXCore"): If My Heart Had Wings (AdvHD) plays `.DAT`
MPEG-1 system streams through DirectShow: source → MPEG-I Stream Splitter → MPEG Video Decoder →
**the game's own renderer filter, which refuses YV12/YUY2/UYVY and accepts RGB24** (1280x720); loops
short clips with `SetPositions(0)` + Pause + Run on EC_COMPLETE.

This is the DirectX SDK "Texture3D9" sample design (`CTextureRenderer : CBaseVideoRenderer`,
`CheckMediaType` accepts only `MEDIATYPE_Video` + `MEDIASUBTYPE_RGB24` + `FORMAT_VideoInfo`, pitch
`(w*3+3)&~3`, graph built as `AddFilter(renderer, L"TEXTURERENDERER")`, `AddSourceFilter(file,
L"SOURCE")`, `FindPin(L"Output")`, `Render(pin)`), widely copied by engines that draw movies into a
D3D texture (unverified which engines beyond AdvHD; the sample is in the DirectX 9 SDK
`Samples/C++/Direct3D/Texture3D9` / DirectShow `Texture3D9`).

`engine.ds.texrenderer24.*` / `texrenderer32.*` re-implement that filter without the base classes
(IBaseFilter + IPin + IMemInputPin + IAMFilterMiscFlags, clock-scheduled Receive, EC_COMPLETE on EOS)
and check: the decoder offered the exact RGB format, sample size = negotiated stride x height, centre
colour, first sample time 0 (frozen first frame otherwise), EC_COMPLETE. For WMV, `FindPin("Output")`
fails on the WM ASF Reader (pins "Raw Video 0"/"Raw Audio 1") on Windows too; the test then renders
every output pin, as WMV-capable engines do.
