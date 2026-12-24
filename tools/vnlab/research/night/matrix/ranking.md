# Ranking: Windows functions VN engines use that Wine 11.9 (+ patches) does not fully implement

Static data: 625 PE files, 27 engines (import tables + GetProcAddress name strings; Microsoft/redist DLLs skipped). Kind: STUB = body only FIXME/error, MISSING = not exported, semi = semi-stub, partial = FIXME for some flags. A name in the list means the engine *references* it, not that it calls it.

| dll!function | engines | kind | note / Wine FIXME |
|---|---|---|---|
| user32!GetTouchInputInfo | 13 | STUB | harmless |
| user32!RegisterTouchWindow | 13 | STUB | harmless (no touch) |
| kernel32!GetCurrentPackageId | 12 | STUB | ok: unpackaged app answer |
| user32!CloseTouchInputHandle | 12 | STUB | harmless |
| user32!UnregisterTouchWindow | 9 | STUB | harmless |
| user32!WINNLSEnableIME | 9 | STUB | hwnd %p enable %d: stub! |
| user32!CloseGestureInfoHandle | 8 | STUB | harmless |
| user32!GetGestureInfo | 8 | STUB | harmless |
| kernel32!AppPolicyGetWindowingModel | 6 | STUB | %p, %p |
| d3d9!Direct3DShaderValidatorCreate9 | 5 | STUB | Returning stub validator %p. |
| dwmapi!DwmSetWindowAttribute | 5 | STUB | (%p, %lx, %p, %lx) stub |
| kernel32!CompareStringEx | 15 | partial | unexpected version parameter |
| kernel32!LCMapStringEx | 15 | partial | unsupported version structure %p |
| dwmapi!DwmEnableComposition | 4 | STUB | (%d) stub |
| kernel32!CreateSymbolicLinkW | 12 | partial | ignoring unknown flags %#lx |
| kernel32!FindFirstFileExW | 12 | partial | flags not implemented 0x%08lx |
| kernel32!GetCurrentProcessorNumber | 12 | partial | need multicore support (%d processors) |
| kernel32!GetCurrentProcessorNumberEx | 4 | STUB | (%p) :semi-stub |
| kernel32!GetNumaHighestNodeNumber | 4 | STUB | semi-stub: %p |
| ole32!CoResumeClassObjects | 4 | STUB | stub |
| ole32!CoSuspendClassObjects | 4 | STUB |  |
| user32!IsTouchWindow | 4 | STUB | hwnd %p, flags %p stub! |
| user32!SetGestureConfig | 4 | STUB | handle %p, reserved %#lx, count %u, config %p, size %u stub! |
| winmm!mciSendCommandA | 12 | partial | message %04x mapping failed |
| advapi32!GetTraceEnableFlags | 3 | STUB | (%s) stub |
| advapi32!GetTraceEnableLevel | 3 | STUB | (%s) stub |
| advapi32!GetTraceLoggerHandle | 3 | STUB | (%p) stub |
| advapi32!RegCreateKeyTransactedW | 3 | STUB | (%p,%s,%lu,%s,%lu,%lu,%p,%p,%p,%p,%p): stub |
| advapi32!RegisterTraceGuidsW | 3 | STUB |   register trace class %s |
| advapi32!TraceEvent | 3 | STUB | %s %p |
| dwmapi!DwmDefWindowProc | 3 | STUB | stub |
| dwmapi!DwmExtendFrameIntoClientArea | 3 | STUB | (%p, %p) stub |
| dwmapi!DwmInvalidateIconicBitmaps | 3 | STUB | (%p) stub |
| dwmapi!DwmSetIconicLivePreviewBitmap | 3 | STUB | (%p %p %p %lx) stub |
| dwmapi!DwmSetIconicThumbnail | 3 | STUB | (%p %p %lx) stub |
| kernel32!ApplicationRecoveryFinished | 3 | STUB | : stub |
| kernel32!ApplicationRecoveryInProgress | 3 | STUB | :%p stub |
| kernel32!RegisterApplicationRecoveryCallback | 3 | STUB | %p, %p, %ld, %ld: stub, faking success |
| kernel32!RegisterApplicationRestart | 3 | STUB | (%s,%ld) |
| ole32!CoInitializeSecurity | 3 | STUB | %p, %ld, %p, %p, %ld, %ld, %p, %ld, %p stub |
| user32!ChangeWindowMessageFilter | 3 | STUB | %x %08lx |
| uxtheme!BufferedPaintInit | 3 | STUB | Stub () |
| uxtheme!BufferedPaintUnInit | 3 | STUB | Stub () |
| uxtheme!HitTestThemeBackground | 3 | STUB | %d %d 0x%08lx: stub |
| kernel32!GetFileInformationByHandleEx | 8 | partial | %p, %u, %p, %lu |
| kernel32!SetFileInformationByHandle | 8 | partial | %p, %u, %p, %lu |
| combase!RoInitialize | 7 | partial | type %d |
| msacm32!acmStreamPrepareHeader | 7 | partial |  |
| msacm32!acmStreamUnprepareHeader | 7 | partial |  |
| advapi32!CreateProcessWithTokenW | 2 | STUB | %p 0x%08lx %s %s 0x%08lx %p %s %p %p - semi-stub |
| advapi32!DeregisterEventSource | 2 | STUB | (%p) stub |
| advapi32!EventWriteTransfer | 2 | STUB | %s, %p, %s, %s, %lu, %p: stub |
| advapi32!RegCreateKeyTransactedA | 2 | STUB | (%p,%s,%lu,%s,%lu,%lu,%p,%p,%p,%p,%p): stub |
| advapi32!RegQueryInfoKeyA | 6 | partial | security argument not supported. |
| advapi32!RegQueryInfoKeyW | 6 | partial | security argument not supported. |
| gdiplus!GdipBitmapLockBits | 6 | partial | cannot read bitmap from %x to %x |
| gdiplus!GdipBitmapUnlockBits | 6 | partial | Cannot copy rows that don't start at a whole byte. |
| imm32!ImmDisableTextFrameService | 2 | STUB | Stub |
| kernel32!CreateFileTransactedA | 2 | STUB | (%s %lx %lx %p %lx %lx %p %p %p %p): semi-stub |
| kernel32!CreateFileTransactedW | 2 | STUB | (%s %lx %lx %p %lx %lx %p %p %p %p): semi-stub |
| kernel32!CreateToolhelp32Snapshot | 6 | partial | flags %lx not implemented |
| kernel32!GetFileAttributesTransactedA | 2 | STUB | (%s %p): semi-stub |
| kernel32!GetFileAttributesTransactedW | 2 | STUB | (%s %p): semi-stub |
| kernel32!GetTempPath2W | 2 | STUB | (%lu, %p) semi-stub |
| kernel32!Heap32First | 2 | STUB |  |
| kernel32!Heap32ListFirst | 2 | STUB | : stub |
| kernel32!Heap32ListNext | 2 | STUB |  |
| kernel32!Heap32Next | 2 | STUB |  |
| kernel32!WinExec | 6 | partial | Strange error set by CreateProcess: %d |
| msvcr80!?_type_info_dtor_internal_method@type_info@@QAEXXZ | 2 | STUB |  |
| oleaut32!VarBstrFromDate | 6 | partial | VAR_CALENDAR_HIJRI/VAR_CALENDAR_GREGORIAN not handled |
| oledlg!OleUIBusyA | 2 | STUB | (%p): stub |
| shell32!InitNetworkAddressControl | 2 | STUB | stub |
| shell32!SHGetKnownFolderPath | 6 | partial | flags 0x%08lx not supported |
| uxtheme!BufferedPaintSetAlpha | 2 | STUB | Stub (%p %p %u) |
| uxtheme!GetThemePartSize | 6 | partial | Unknown background type |
| ws2_32!WSACancelAsyncRequest | 2 | STUB | (%p),stub |
| ws2_32!bind | 6 | partial | unknown protocol %u |
| kernel32!CreateFile2 | 5 | partial | Ignoring extended parameters %p |
| uxtheme!BeginBufferedPaint | 5 | partial | painting parameters are ignored |
| uxtheme!DrawThemeTextEx | 5 | partial | unsupported flags 0x%08lx |
| winmm!mixerSetControlDetails | 5 | partial |  |
| ws2_32!setsockopt | 5 | partial | SO_ERROR, stub. |

## COM interfaces with stub methods (IIDs found in engine binaries, >=3 engines; binaries that link a whole GUID library ignored)

Format: interface | engines | wine dll/file | stub methods/total | methods (* = partial)
```
IMediaControl | 19 | quartz filtergraph.c | 2/16 | AddSourceFilter* FilterCollection RegFilterCollection
IMediaSeeking | 15 | amstream filter.c | 13/20 | GetCapabilities CheckCapabilities IsFormatSupported* QueryPreferredFormat GetTimeFormat IsUsingTimeFormat SetTimeFormat GetDuration* GetStopPosition* 
IMediaSeeking | 15 | quartz filtergraph.c | 2/20 | QueryPreferredFormat SetTimeFormat* GetDuration* GetStopPosition* ConvertTimeFormat* SetPositions* GetAvailable* SetRate* GetPreroll
IMediaSeeking | 15 | qasf asfreader.c | 1/20 | SetPositions
IVideoWindow | 15 | quartz vmr9.c | 5/46 | BackgroundPalette BackgroundPalette BorderColor FullScreenMode FullScreenMode
IVideoWindow | 15 | quartz videorenderer.c | 3/46 | BackgroundPalette BackgroundPalette BorderColor
IVideoWindow | 15 | quartz vmr7.c | 5/46 | BackgroundPalette BackgroundPalette BorderColor FullScreenMode FullScreenMode
IMediaFilter | 14 | quartz filtergraph.c | 1/10 | GetClassID
IFilterMapper | 13 | quartz filtermapper.c | 2/11 | RegisterFilterInstance UnregisterFilterInstance
IMediaEventSink | 13 | evr evr.c | 1/4 | Notify
IMemAllocator | 13 | amstream ddrawstream.c | 1/9 | ReleaseBuffer
IPin | 13 | amstream audiostream.c | 2/18 | QueryAccept QueryInternalConnections
IPin | 13 | amstream ddrawstream.c | 1/18 | QueryInternalConnections
IQualityControl | 13 | quartz dsoundrender.c | 2/5 | Notify SetSink
IMediaEventEx | 11 | quartz filtergraph.c | 1/16 | FreeEventParams
IMemInputPin | 11 | qedit samplegrabber.c | 1/9 | GetAllocatorRequirements
IMemInputPin | 11 | amstream audiostream.c | 2/9 | GetAllocatorRequirements ReceiveMultiple
IMemInputPin | 11 | amstream ddrawstream.c | 2/9 | GetAllocatorRequirements ReceiveMultiple
IMediaPosition | 10 | quartz filtergraph.c | 2/18 | PrerollTime PrerollTime
IMediaSample | 10 | amstream ddrawstream.c | 3/19 | SetMediaType GetMediaTime SetMediaTime
IQualProp | 10 | evr presenter.c | 5/9 | FramesDroppedInRenderer FramesDrawn* AvgFrameRate Jitter AvgSyncOffset DevSyncOffset
IBasicVideo | 7 | quartz window.c | 1/39 | GetVideoPaletteEntries
IConnectionPointContainer | 6 | wmp events.c | 1/5 | EnumConnectionPoints
IPropertyBag | 6 | winegstreamer wma_decoder.c | 2/5 | Read Write
IPropertyBag | 6 | winegstreamer color_convert.c | 2/5 | Read Write
IPropertyBag | 6 | winegstreamer resampler.c | 2/5 | Read Write
IPropertyBag | 6 | winegstreamer video_decoder.c | 2/5 | Read Write
IDirectSoundBuffer8 | 5 | dsound primary.c | 1/21 | Restore
IDirectSoundBuffer8 | 5 | dsound buffer.c | 2/24 | GetCurrentPosition* Restore AcquireResources
IOleControl | 5 | wmp oleobj.c | 4/7 | GetControlInfo OnMnemonic OnAmbientPropertyChange FreezeEvents
IOleInPlaceObjectWindowless | 5 | wmp oleobj.c | 6/11 | ContextSensitiveHelp InPlaceDeactivate UIDeactivate ReactivateAndUndo OnWindowMessage GetDropTarget
IOleObject | 5 | wmp oleobj.c | 14/24 | SetClientSite* SetHostNames Close* SetMoniker GetMoniker InitFromData GetClipboardData DoVerb* EnumVerbs Update IsUpToDate GetUserClassID GetUserType 
IPersistStreamInit | 5 | wmp oleobj.c | 5/9 | GetClassID IsDirty Load Save GetSizeMax
ISampleGrabber | 5 | qedit samplegrabber.c | 1/10 | GetCurrentSample
IVMRFilterConfig9 | 5 | quartz vmr9.c | 3/10 | SetImageCompositor SetNumberOfStreams* SetRenderingPrefs GetRenderingPrefs
IDirectDraw7 | 4 | ddraw ddraw.c | 5/30 | DuplicateSurface Initialize WaitForVerticalBlank StartModeTest EvaluateMode
IProvideClassInfo2 | 4 | wmp oleobj.c | 1/5 | GetGUID
IMFGetService | 3 | mfplat main.c | 1/4 | GetService
IMFGetService | 3 | mfplat buffer.c | 1/4 | GetService
IVMRMixerControl9 | 3 | quartz vmr9.c | 2/16 | SetMixingPrefs GetMixingPrefs
```
