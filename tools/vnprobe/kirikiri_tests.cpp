// KiriKiri 2 / KiriKiri Z movie playback (krmovie.dll, VideoOverlay), as documented in
// tools/vnprobe/engines/kirikiri.md. Each test replays krmovie's call sequence:
//   engine.krkr.layer.*      "layer" mode: krkr's async reader (MEDIATYPE_Stream, subtype chosen by file
//                            extension) -> MPEG-I splitter -> MPEG video decoder -> krkr's own RGB32 buffer
//                            renderer (TBufferRenderer), graph built with ConnectDirect; AVI: Render() and
//                            then swap the video renderer for the buffer renderer. The renderer posts
//                            EC_UPDATE (EC_USER+1) with the frame number for every frame; the engine compares
//                            it with the graph position. Loops by put_CurrentPosition(0) while running.
//   engine.krkr.seek.*       VideoOverlay.frame = 45 before play(): SetPositions(Absolute|SeekToKeyFrame)
//                            while paused, then Run: the first frame must be frame 45.
//   engine.krkr.pause.*      pause/resume twice: the graph position must match the frame on screen.
//   engine.krkr.mixer.*      "mixer" mode (KAG3 Movie.tjs default for overlay movies): VMR9 renderless +
//                            SetNumberOfStreams(1) + own allocator-presenter (texture surfaces, own D3D9
//                            device SOFTWARE_VP|MULTITHREADED, SwapEffect COPY), IVMRMixerControl9 /
//                            IVMRMixerBitmap9 calls (mixingMovieAlpha, mixingMovieBGColor, setMixingLayer,
//                            contrast/brightness), Stop() right on EC_COMPLETE (the engine's own handling),
//                            three times in a row.
#include "common.h"
#include <dshow.h>
#include <d3d9.h>
#include <vmr9.h>
#include <cstring>
#include <cmath>
#include <algorithm>

static const long KR_EC_UPDATE = EC_USER + 1;   // krmovie: #define EC_UPDATE (EC_USER+1)

static void krFreeMT(AM_MEDIA_TYPE& mt) {
    if (mt.cbFormat) CoTaskMemFree(mt.pbFormat);
    if (mt.pUnk) mt.pUnk->Release();
    mt.cbFormat = 0; mt.pbFormat = NULL; mt.pUnk = NULL;
}

static std::vector<IPin*> krPins(IBaseFilter* f, PIN_DIRECTION dir) {
    std::vector<IPin*> v;
    CP<IEnumPins> e;
    if (FAILED(f->EnumPins(&e))) return v;
    IPin* p;
    while (e->Next(1, &p, NULL) == S_OK) {
        PIN_DIRECTION d; p->QueryDirection(&d);
        if (d == dir) v.push_back(p); else p->Release();
    }
    return v;
}
static void krRelease(std::vector<IPin*>& v) { for (IPin* p : v) p->Release(); v.clear(); }

static GUID krPinMajor(IPin* p) {
    GUID g = GUID_NULL;
    AM_MEDIA_TYPE mt = {};
    if (p->ConnectionMediaType(&mt) == S_OK) { g = mt.majortype; krFreeMT(mt); return g; }
    CP<IEnumMediaTypes> e;
    if (SUCCEEDED(p->EnumMediaTypes(&e))) {
        AM_MEDIA_TYPE* m = NULL;
        if (e->Next(1, &m, NULL) == S_OK && m) { g = m->majortype; krFreeMT(*m); CoTaskMemFree(m); }
    }
    return g;
}

static std::string krFilters(IGraphBuilder* g) {
    std::string s;
    CP<IEnumFilters> e;
    if (FAILED(g->EnumFilters(&e))) return s;
    IBaseFilter* f;
    while (e->Next(1, &f, NULL) == S_OK) {
        FILTER_INFO fi = {};
        if (SUCCEEDED(f->QueryFilterInfo(&fi))) { if (fi.pGraph) fi.pGraph->Release(); if (!s.empty()) s += ", "; s += utf8(fi.achName); }
        f->Release();
    }
    return s;
}

// ---------------------------------------------------------------------------------------------
// TBufferRenderer: CBaseVideoRenderer that accepts RGB32/ARGB32 only, renders on the graph clock and
// posts EC_UPDATE(frame) after each frame.
struct KrRenderer;
struct KrPin : IPin, IMemInputPin {
    KrRenderer* f;
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override;
    STDMETHODIMP_(ULONG) AddRef() override;
    STDMETHODIMP_(ULONG) Release() override;
    STDMETHODIMP Connect(IPin*, const AM_MEDIA_TYPE*) override { return E_UNEXPECTED; }
    STDMETHODIMP ReceiveConnection(IPin* pin, const AM_MEDIA_TYPE* mt) override;
    STDMETHODIMP Disconnect() override;
    STDMETHODIMP ConnectedTo(IPin** p) override;
    STDMETHODIMP ConnectionMediaType(AM_MEDIA_TYPE* mt) override;
    STDMETHODIMP QueryPinInfo(PIN_INFO* pi) override;
    STDMETHODIMP QueryDirection(PIN_DIRECTION* d) override { *d = PINDIR_INPUT; return S_OK; }
    STDMETHODIMP QueryId(LPWSTR* id) override { *id = (LPWSTR)CoTaskMemAlloc(8); memcpy(*id, L"In", 6); return S_OK; }
    STDMETHODIMP QueryAccept(const AM_MEDIA_TYPE* mt) override;
    STDMETHODIMP EnumMediaTypes(IEnumMediaTypes**) override { return E_NOTIMPL; }
    STDMETHODIMP QueryInternalConnections(IPin**, ULONG*) override { return E_NOTIMPL; }
    STDMETHODIMP EndOfStream() override;
    STDMETHODIMP BeginFlush() override;
    STDMETHODIMP EndFlush() override;
    STDMETHODIMP NewSegment(REFERENCE_TIME start, REFERENCE_TIME, double) override;
    STDMETHODIMP GetAllocator(IMemAllocator**) override { return VFW_E_NO_ALLOCATOR; }
    STDMETHODIMP NotifyAllocator(IMemAllocator*, BOOL) override { return S_OK; }
    STDMETHODIMP GetAllocatorRequirements(ALLOCATOR_PROPERTIES*) override { return E_NOTIMPL; }
    STDMETHODIMP Receive(IMediaSample* s) override;
    STDMETHODIMP ReceiveMultiple(IMediaSample** s, long n, long* done) override {
        HRESULT hr = S_OK; *done = 0;
        for (long i = 0; i < n && hr == S_OK; i++) if ((hr = Receive(s[i])) == S_OK) (*done)++;
        return hr;
    }
    STDMETHODIMP ReceiveCanBlock() override { return S_OK; }
};

struct KrPinEnum : IEnumPins {
    LONG ref = 1; IPin* p; ULONG pos = 0;
    explicit KrPinEnum(IPin* pin) : p(pin) { p->AddRef(); }
    virtual ~KrPinEnum() { p->Release(); }
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == IID_IEnumPins) { *ppv = this; AddRef(); return S_OK; }
        *ppv = NULL; return E_NOINTERFACE;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return InterlockedIncrement(&ref); }
    STDMETHODIMP_(ULONG) Release() override { LONG n = InterlockedDecrement(&ref); if (!n) delete this; return n; }
    STDMETHODIMP Next(ULONG n, IPin** out, ULONG* got) override {
        ULONG k = 0;
        if (n && pos == 0) { out[0] = p; p->AddRef(); pos = 1; k = 1; }
        if (got) *got = k;
        return k == n ? S_OK : S_FALSE;
    }
    STDMETHODIMP Skip(ULONG n) override { pos += n; return pos <= 1 ? S_OK : S_FALSE; }
    STDMETHODIMP Reset() override { pos = 0; return S_OK; }
    STDMETHODIMP Clone(IEnumPins** e) override { auto* c = new KrPinEnum(p); c->pos = pos; *e = c; return S_OK; }
};

// CRendererPosPassThru stand-in: the renderer's IMediaSeeking forwards to the upstream pin, so the
// graph seeks (and counts EC_COMPLETE for) this renderer like krmovie's CBaseVideoRenderer.
struct KrSeeking : IMediaSeeking {
    KrRenderer* f;
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override;
    STDMETHODIMP_(ULONG) AddRef() override;
    STDMETHODIMP_(ULONG) Release() override;
    HRESULT up(IMediaSeeking** s);
#define KRFWD(decl, call) STDMETHODIMP decl override { IMediaSeeking* s; HRESULT hr = up(&s); if (FAILED(hr)) return hr; hr = s->call; s->Release(); return hr; }
    KRFWD(GetCapabilities(DWORD* c), GetCapabilities(c))
    KRFWD(CheckCapabilities(DWORD* c), CheckCapabilities(c))
    KRFWD(IsFormatSupported(const GUID* g), IsFormatSupported(g))
    KRFWD(QueryPreferredFormat(GUID* g), QueryPreferredFormat(g))
    KRFWD(GetTimeFormat(GUID* g), GetTimeFormat(g))
    KRFWD(IsUsingTimeFormat(const GUID* g), IsUsingTimeFormat(g))
    KRFWD(SetTimeFormat(const GUID* g), SetTimeFormat(g))
    KRFWD(GetDuration(LONGLONG* d), GetDuration(d))
    KRFWD(GetStopPosition(LONGLONG* p), GetStopPosition(p))
    KRFWD(GetCurrentPosition(LONGLONG* p), GetCurrentPosition(p))
    KRFWD(ConvertTimeFormat(LONGLONG* t, const GUID* tf, LONGLONG s2, const GUID* sf), ConvertTimeFormat(t, tf, s2, sf))
    KRFWD(SetPositions(LONGLONG* c, DWORD cf, LONGLONG* st, DWORD sf), SetPositions(c, cf, st, sf))
    KRFWD(GetPositions(LONGLONG* c, LONGLONG* st), GetPositions(c, st))
    KRFWD(GetAvailable(LONGLONG* e, LONGLONG* l), GetAvailable(e, l))
    KRFWD(SetRate(double r), SetRate(r))
    KRFWD(GetRate(double* r), GetRate(r))
    KRFWD(GetPreroll(LONGLONG* p), GetPreroll(p))
#undef KRFWD
};

struct KrRenderer : IBaseFilter {
    LONG ref = 1;
    KrPin pin;
    KrSeeking seeking;
    bool exposeSeeking = true;
    CRITICAL_SECTION cs;
    IFilterGraph* graph = NULL;
    IReferenceClock* clock = NULL;
    FILTER_STATE state = State_Stopped;
    REFERENCE_TIME tStart = 0, segStart = 0, avg = 333667;
    IPin* peer = NULL;
    AM_MEDIA_TYPE mt = {};
    HANDLE wake;
    volatile LONG flushing = 0;
    bool eosPending = false, eosSent = false;
    int w = 0, h = 0, r = -1, g = -1, b = -1;
    std::vector<double> times;       // segment start + sample start of every rendered frame (s)
    double firstTs = -1, firstSeg = -1;   // raw sample start / segment start of the first frame after clear()
    std::wstring name;
    explicit KrRenderer(bool withSeeking = true) : exposeSeeking(withSeeking) { pin.f = this; seeking.f = this; InitializeCriticalSection(&cs); wake = CreateEventW(NULL, TRUE, FALSE, NULL); }
    virtual ~KrRenderer() { if (clock) clock->Release(); if (peer) peer->Release(); krFreeMT(mt); CloseHandle(wake); DeleteCriticalSection(&cs); }
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == IID_IBaseFilter || riid == IID_IMediaFilter || riid == IID_IPersist) { *ppv = this; AddRef(); return S_OK; }
        if (riid == IID_IMediaSeeking && exposeSeeking) { *ppv = &seeking; AddRef(); return S_OK; }
        *ppv = NULL; return E_NOINTERFACE;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return InterlockedIncrement(&ref); }
    STDMETHODIMP_(ULONG) Release() override { LONG n = InterlockedDecrement(&ref); if (!n) delete this; return n; }
    STDMETHODIMP GetClassID(CLSID* id) override { *id = GUID_NULL; return S_OK; }
    void notify(long code, LONG_PTR p1) {
        IMediaEventSink* sink = NULL;
        if (graph && SUCCEEDED(graph->QueryInterface(IID_IMediaEventSink, (void**)&sink))) { sink->Notify(code, p1, 0); sink->Release(); }
    }
    volatile LONG eosCount = 0;      // EC_COMPLETE sent by this renderer
    void sendEos() { if (!eosSent) { eosSent = true; InterlockedIncrement(&eosCount); notify(EC_COMPLETE, S_OK); } }
    STDMETHODIMP Stop() override { EnterCriticalSection(&cs); state = State_Stopped; eosPending = eosSent = false; SetEvent(wake); LeaveCriticalSection(&cs); return S_OK; }
    STDMETHODIMP Pause() override { EnterCriticalSection(&cs); if (state == State_Stopped) eosSent = false; state = State_Paused; ResetEvent(wake); LeaveCriticalSection(&cs); return S_OK; }
    STDMETHODIMP Run(REFERENCE_TIME t) override {
        EnterCriticalSection(&cs);
        tStart = t; state = State_Running; SetEvent(wake);
        if (eosPending) { eosPending = false; sendEos(); }
        LeaveCriticalSection(&cs);
        return S_OK;
    }
    STDMETHODIMP GetState(DWORD, FILTER_STATE* s) override { *s = state; return S_OK; }
    STDMETHODIMP SetSyncSource(IReferenceClock* c) override { EnterCriticalSection(&cs); if (clock) clock->Release(); clock = c; if (c) c->AddRef(); LeaveCriticalSection(&cs); return S_OK; }
    STDMETHODIMP GetSyncSource(IReferenceClock** c) override { *c = clock; if (clock) clock->AddRef(); return S_OK; }
    STDMETHODIMP EnumPins(IEnumPins** e) override { *e = new KrPinEnum(&pin); return S_OK; }
    STDMETHODIMP FindPin(LPCWSTR id, IPin** p) override { if (!wcscmp(id, L"In")) { *p = &pin; pin.AddRef(); return S_OK; } *p = NULL; return VFW_E_NOT_FOUND; }
    STDMETHODIMP QueryFilterInfo(FILTER_INFO* fi) override { lstrcpynW(fi->achName, name.c_str(), MAX_FILTER_NAME); fi->pGraph = graph; if (graph) graph->AddRef(); return S_OK; }
    STDMETHODIMP JoinFilterGraph(IFilterGraph* gr, LPCWSTR n) override { graph = gr; name = n ? n : L""; return S_OK; }
    STDMETHODIMP QueryVendorInfo(LPWSTR*) override { return E_NOTIMPL; }
    bool accept(const AM_MEDIA_TYPE* m) {
        return m && m->majortype == MEDIATYPE_Video && (m->subtype == MEDIASUBTYPE_RGB32 || m->subtype == MEDIASUBTYPE_ARGB32) &&
               m->formattype == FORMAT_VideoInfo && m->pbFormat && m->cbFormat >= sizeof(VIDEOINFOHEADER);
    }
    void setType(const AM_MEDIA_TYPE* m) {
        krFreeMT(mt); mt = *m;
        if (m->cbFormat) { mt.pbFormat = (BYTE*)CoTaskMemAlloc(m->cbFormat); memcpy(mt.pbFormat, m->pbFormat, m->cbFormat); }
        if (mt.pUnk) mt.pUnk->AddRef();
        auto* vih = (VIDEOINFOHEADER*)mt.pbFormat;
        w = vih->bmiHeader.biWidth; h = abs(vih->bmiHeader.biHeight);
        if (vih->AvgTimePerFrame > 0) avg = vih->AvgTimePerFrame;
    }
    std::vector<double> snapshot() { EnterCriticalSection(&cs); auto v = times; LeaveCriticalSection(&cs); return v; }
    double last() { EnterCriticalSection(&cs); double t = times.empty() ? -1 : times.back(); LeaveCriticalSection(&cs); return t; }
    void clear() { EnterCriticalSection(&cs); times.clear(); LeaveCriticalSection(&cs); }
};

STDMETHODIMP KrSeeking::QueryInterface(REFIID riid, void** ppv) { return f->QueryInterface(riid, ppv); }
STDMETHODIMP_(ULONG) KrSeeking::AddRef() { return f->AddRef(); }
STDMETHODIMP_(ULONG) KrSeeking::Release() { return f->Release(); }
HRESULT KrSeeking::up(IMediaSeeking** s) {
    *s = NULL;
    EnterCriticalSection(&f->cs);
    IPin* p = f->peer; if (p) p->AddRef();
    LeaveCriticalSection(&f->cs);
    if (!p) return VFW_E_NOT_CONNECTED;
    HRESULT hr = p->QueryInterface(IID_IMediaSeeking, (void**)s);
    p->Release();
    return FAILED(hr) ? E_NOTIMPL : hr;
}

STDMETHODIMP KrPin::QueryInterface(REFIID riid, void** ppv) {
    if (riid == IID_IUnknown || riid == IID_IPin) *ppv = static_cast<IPin*>(this);
    else if (riid == IID_IMemInputPin) *ppv = static_cast<IMemInputPin*>(this);
    else { *ppv = NULL; return E_NOINTERFACE; }
    AddRef(); return S_OK;
}
STDMETHODIMP_(ULONG) KrPin::AddRef() { return f->AddRef(); }
STDMETHODIMP_(ULONG) KrPin::Release() { return f->Release(); }
STDMETHODIMP KrPin::ReceiveConnection(IPin* p, const AM_MEDIA_TYPE* mt) {
    if (!p || !mt) return E_POINTER;
    EnterCriticalSection(&f->cs);
    HRESULT hr = S_OK;
    if (f->peer) hr = VFW_E_ALREADY_CONNECTED;
    else if (!f->accept(mt)) hr = VFW_E_TYPE_NOT_ACCEPTED;
    else { f->peer = p; p->AddRef(); f->setType(mt); }
    LeaveCriticalSection(&f->cs);
    return hr;
}
STDMETHODIMP KrPin::Disconnect() { EnterCriticalSection(&f->cs); HRESULT hr = f->peer ? S_OK : S_FALSE; if (f->peer) { f->peer->Release(); f->peer = NULL; } LeaveCriticalSection(&f->cs); return hr; }
STDMETHODIMP KrPin::ConnectedTo(IPin** p) { *p = f->peer; if (!f->peer) return VFW_E_NOT_CONNECTED; f->peer->AddRef(); return S_OK; }
STDMETHODIMP KrPin::ConnectionMediaType(AM_MEDIA_TYPE* mt) {
    if (!f->peer) { memset(mt, 0, sizeof *mt); return VFW_E_NOT_CONNECTED; }
    *mt = f->mt;
    if (f->mt.cbFormat) { mt->pbFormat = (BYTE*)CoTaskMemAlloc(f->mt.cbFormat); memcpy(mt->pbFormat, f->mt.pbFormat, f->mt.cbFormat); }
    if (mt->pUnk) mt->pUnk->AddRef();
    return S_OK;
}
STDMETHODIMP KrPin::QueryPinInfo(PIN_INFO* pi) { pi->pFilter = f; f->AddRef(); pi->dir = PINDIR_INPUT; memcpy(pi->achName, L"In", 6); return S_OK; }
STDMETHODIMP KrPin::QueryAccept(const AM_MEDIA_TYPE* mt) { return f->accept(mt) ? S_OK : S_FALSE; }
STDMETHODIMP KrPin::EndOfStream() {
    EnterCriticalSection(&f->cs);
    if (f->state == State_Running) f->sendEos(); else if (f->state == State_Paused) f->eosPending = true;
    LeaveCriticalSection(&f->cs);
    return S_OK;
}
STDMETHODIMP KrPin::BeginFlush() { InterlockedExchange(&f->flushing, 1); SetEvent(f->wake); return S_OK; }
STDMETHODIMP KrPin::EndFlush() {
    InterlockedExchange(&f->flushing, 0);
    EnterCriticalSection(&f->cs); f->eosSent = f->eosPending = false; if (f->state != State_Running && f->state != State_Stopped) ResetEvent(f->wake); LeaveCriticalSection(&f->cs);
    return S_OK;
}
STDMETHODIMP KrPin::NewSegment(REFERENCE_TIME start, REFERENCE_TIME, double) { EnterCriticalSection(&f->cs); f->segStart = start; LeaveCriticalSection(&f->cs); return S_OK; }
STDMETHODIMP KrPin::Receive(IMediaSample* s) {
    if (f->flushing) return S_FALSE;
    if (f->state == State_Stopped) return VFW_E_WRONG_STATE;
    while (f->state == State_Paused && !f->flushing) WaitForSingleObject(f->wake, 20);   // preroll: hold until Run
    if (f->flushing || f->state == State_Stopped) return S_FALSE;
    REFERENCE_TIME ts = 0, te = 0;
    bool timed = SUCCEEDED(s->GetTime(&ts, &te));
    if (timed && f->clock) {
        for (;;) {
            REFERENCE_TIME now = 0; f->clock->GetTime(&now);
            LONGLONG due = f->tStart + ts - now;
            if (due <= 0) break;
            WaitForSingleObject(f->wake, (DWORD)(due / 10000) + 1);
            if (f->flushing || f->state != State_Running) return S_FALSE;
        }
    }
    BYTE* p = NULL; s->GetPointer(&p);
    EnterCriticalSection(&f->cs);
    double t = (f->segStart + (timed ? ts : 0)) / 1e7;
    if (f->times.empty()) { f->firstTs = timed ? ts / 1e7 : -1; f->firstSeg = f->segStart / 1e7; }
    f->times.push_back(t);
    size_t n = f->times.size();
    if ((n == 45 || (f->r < 0 && n > 45)) && p && f->w > 0 && s->GetActualDataLength() >= f->w * f->h * 4) {
        auto* vih = (VIDEOINFOHEADER*)f->mt.pbFormat;
        int y = f->h / 2;
        const BYTE* q = p + (size_t)y * f->w * 4 + (size_t)(f->w / 2) * 4;
        (void)vih;
        f->b = q[0]; f->g = q[1]; f->r = q[2];
    }
    LONG frame = (LONG)(t * 1e7 / f->avg + 0.5);
    LeaveCriticalSection(&f->cs);
    f->notify(KR_EC_UPDATE, frame);
    return S_OK;
}

// ---------------------------------------------------------------------------------------------
// Graph building like krmovie's CDShowMovie / CDShowLayerMovie: krkr's async reader stand-in is the
// File Source (Async.) loaded with the media type krmovie picks by extension.
static const GUID& krSubtype(const char* file) {
    const char* e = strrchr(file, '.');
    if (e && !_stricmp(e, ".mpv")) return MEDIASUBTYPE_MPEG1Video;
    if (e && (!_stricmp(e, ".m1v"))) return MEDIASUBTYPE_MPEG1Video;
    if (e && !_stricmp(e, ".dat")) return MEDIASUBTYPE_MPEG1VideoCD;
    if (e && !_stricmp(e, ".avi")) return MEDIASUBTYPE_Avi;
    return MEDIASUBTYPE_MPEG1System;
}

struct KrGraph {
    CP<IGraphBuilder> g; CP<IMediaControl> mc; CP<IMediaEventEx> ev; CP<IMediaSeeking> ms; CP<IMediaPosition> mp;
    CP<IBaseFilter> src;
    std::string note;
    void reset() { src.reset(); mp.reset(); ms.reset(); ev.reset(); mc.reset(); g.reset(); }
};

// Source + (for MPEG) splitter/decoders connected with ConnectDirect, video into `rend`.
static HRESULT krBuild(KrGraph& kg, const std::wstring& path, const GUID& subtype, IBaseFilter* rend, IPin* rendIn) {
    HRESULT hr = CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, PPV(kg.g));
    if (FAILED(hr)) { kg.note = "FilterGraph " + hrs(hr); return hr; }
    kg.g->QueryInterface(IID_IMediaControl, PPV(kg.mc)); kg.g->QueryInterface(IID_IMediaEventEx, PPV(kg.ev));
    kg.g->QueryInterface(IID_IMediaSeeking, PPV(kg.ms)); kg.g->QueryInterface(IID_IMediaPosition, PPV(kg.mp));
    if (FAILED(hr = CoCreateInstance(CLSID_AsyncReader, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(kg.src)))) { kg.note = "AsyncReader " + hrs(hr); return hr; }
    kg.g->AddFilter(kg.src, L"Stream Reader");
    CP<IFileSourceFilter> fs; kg.src->QueryInterface(IID_IFileSourceFilter, PPV(fs));
    AM_MEDIA_TYPE mt = {}; mt.majortype = MEDIATYPE_Stream; mt.subtype = subtype;
    if (FAILED(hr = fs->Load(path.c_str(), &mt))) { kg.note = "Load " + hrs(hr); return hr; }
    auto srcOut = krPins(kg.src, PINDIR_OUTPUT);
    if (srcOut.empty()) { kg.note = "no source pin"; return E_FAIL; }
    if (subtype == MEDIASUBTYPE_Avi) {
        // krmovie: Render() the source, then replace the video renderer with its own.
        hr = kg.g->Render(srcOut[0]);
        krRelease(srcOut);
        if (FAILED(hr)) { kg.note = "Render " + hrs(hr); return hr; }
        if (FAILED(hr = kg.g->AddFilter(rend, L"Video Renderer"))) { kg.note = "AddFilter renderer " + hrs(hr); return hr; }
        CP<IEnumFilters> e; kg.g->EnumFilters(&e);
        IBaseFilter* f; IBaseFilter* vr = NULL;
        while (e->Next(1, &f, NULL) == S_OK) {
            CP<IBasicVideo> bv;
            if (f != rend && SUCCEEDED(f->QueryInterface(IID_IBasicVideo, PPV(bv))) && !vr) vr = f; else f->Release();
        }
        if (!vr) { kg.note = "no video renderer after Render"; return E_FAIL; }
        auto in = krPins(vr, PINDIR_INPUT);
        IPin* up = NULL;
        if (!in.empty()) in[0]->ConnectedTo(&up);
        if (up) { kg.g->Disconnect(up); kg.g->Disconnect(in[0]); }
        krRelease(in);
        kg.g->RemoveFilter(vr); vr->Release();
        if (!up) { kg.note = "video renderer not connected"; return E_FAIL; }
        hr = kg.g->ConnectDirect(up, rendIn, NULL);
        PIN_INFO pi = {}; up->QueryPinInfo(&pi);
        if (pi.pFilter) { FILTER_INFO fi = {}; pi.pFilter->QueryFilterInfo(&fi); if (fi.pGraph) fi.pGraph->Release(); kg.note += "decoder " + utf8(fi.achName) + " "; pi.pFilter->Release(); }
        up->Release();
        if (FAILED(hr)) kg.note += "ConnectDirect(decoder, renderer) " + hrs(hr);
        return hr;
    }
    if (FAILED(hr = kg.g->AddFilter(rend, L"Video Renderer"))) { krRelease(srcOut); kg.note = "AddFilter renderer " + hrs(hr); return hr; }
    CP<IBaseFilter> split, vdec, adec, dsr;
    CoCreateInstance(CLSID_MPEG1Splitter, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(split));
    CoCreateInstance(CLSID_CMpegVideoCodec, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(vdec));
    if (!split || !vdec) { krRelease(srcOut); kg.note = "MPEG-I splitter / video decoder missing"; return E_FAIL; }
    kg.g->AddFilter(split, L"MPEG-I Stream Splitter");
    kg.g->AddFilter(vdec, L"MPEG Video Codec");
    auto splitIn = krPins(split, PINDIR_INPUT);
    // krkr's own reader offers (and accepts) only the subtype it picked from the extension.
    AM_MEDIA_TYPE smt = {}; smt.majortype = MEDIATYPE_Stream; smt.subtype = subtype; smt.bFixedSizeSamples = TRUE; smt.lSampleSize = 1;
    hr = kg.g->ConnectDirect(srcOut[0], splitIn[0], &smt);
    krRelease(srcOut); krRelease(splitIn);
    if (FAILED(hr)) { kg.note = "ConnectFilters(source, splitter) " + hrs(hr); return hr; }
    auto outs = krPins(split, PINDIR_OUTPUT);
    bool video = false;
    for (IPin* o : outs) {
        GUID major = krPinMajor(o);
        if (major == MEDIATYPE_Video && !video) {
            auto vin = krPins(vdec, PINDIR_INPUT), vout = krPins(vdec, PINDIR_OUTPUT);
            hr = kg.g->ConnectDirect(o, vin[0], NULL);
            if (SUCCEEDED(hr)) { hr = kg.g->ConnectDirect(vout[0], rendIn, NULL); if (FAILED(hr)) kg.note = "ConnectDirect(decoder, renderer) " + hrs(hr); }
            else kg.note = "ConnectDirect(splitter, decoder) " + hrs(hr);
            krRelease(vin); krRelease(vout);
            if (FAILED(hr)) { krRelease(outs); return hr; }
            video = true;
        } else if (major == MEDIATYPE_Audio && !adec) {
            // Audio failures are not fatal for krmovie (movies without sound card still play).
            CoCreateInstance(CLSID_CMpegAudioCodec, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(adec));
            CoCreateInstance(CLSID_DSoundRender, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(dsr));
            if (adec && dsr) {
                kg.g->AddFilter(adec, L"MPEG Audio Codec"); kg.g->AddFilter(dsr, L"Sound Renderer");
                auto ain = krPins(adec, PINDIR_INPUT), aout = krPins(adec, PINDIR_OUTPUT), din = krPins(dsr, PINDIR_INPUT);
                HRESULT ah = kg.g->ConnectDirect(o, ain[0], NULL);
                if (SUCCEEDED(ah)) ah = kg.g->ConnectDirect(aout[0], din[0], NULL);
                if (FAILED(ah)) kg.note += "audio " + hrs(ah) + " ";
                krRelease(ain); krRelease(aout); krRelease(din);
            }
        }
    }
    krRelease(outs);
    if (!video) { kg.note = "splitter has no video pin"; return E_FAIL; }
    return S_OK;
}

static double krGraphPos(KrGraph& kg) { LONGLONG p = 0; return SUCCEEDED(kg.ms->GetCurrentPosition(&p)) ? p / 1e7 : -1; }

// Waits for EC_COMPLETE; tracks EC_UPDATE frames against the graph position like VideoOvlImpl.
struct KrEvents { int updates = 0, mismatch = 0, maxLead = 0; bool complete = false; std::string errors; };
static void krPoll(KrGraph& kg, KrEvents& e, double avg) {
    long code; LONG_PTR p1, p2;
    while (kg.ev->GetEvent(&code, &p1, &p2, 0) == S_OK) {
        if (code == KR_EC_UPDATE) {
            e.updates++;
            double pos = krGraphPos(kg);
            int gf = (int)(pos / avg + 0.5), d = gf - (int)p1;
            if (abs(d) > 1) e.mismatch++;
            if (abs(d) > abs(e.maxLead)) e.maxLead = d;
        } else if (code == EC_COMPLETE) e.complete = true;
        else if ((code == EC_ERRORABORT || code == EC_ERRORABORTEX) && e.errors.size() < 80) e.errors += "error " + hrs((long)p1) + " ";
        kg.ev->FreeEventParams(code, p1, p2);
    }
}
static bool krWaitComplete(KrGraph& kg, KrEvents& e, double avg, double ms) {
    double t0 = nowMs();
    e.complete = false;
    while (!e.complete && nowMs() - t0 < ms) { krPoll(kg, e, avg); pump(5); }
    return e.complete;
}

static std::string krFirstFrames(const std::vector<double>& t, double avg, size_t from, size_t n) {
    std::string s;
    for (size_t i = from; i < t.size() && i < from + n; i++) s += fmt("%d ", (int)(t[i] / avg + 0.5));
    return s;
}

// layer mode: play, loop twice with put_CurrentPosition(0) while running (VideoOvlImpl::Rewind).
static Result krLayer(const char* file, const GUID& subtype, const char* srcClip) {
    std::wstring path = mediaPath(file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing (%s, made from %s by media.sh)", file, srcClip);
    auto* r = new KrRenderer();
    KrGraph kg;
    HRESULT hr = krBuild(kg, path, subtype, r, &r->pin);
    std::string chain = kg.g ? krFilters(kg.g) : "";
    if (FAILED(hr)) { std::string n = kg.note; kg.reset(); r->Release(); return res(ST_FAIL, "%s; filters: %s", n.c_str(), chain.c_str()); }
    double avg = r->avg / 1e7, dur = 0;
    LONGLONG d = 0; if (SUCCEEDED(kg.ms->GetDuration(&d))) dur = d / 1e7;
    KrEvents ev;
    std::vector<size_t> loopStart = {0};
    hr = kg.mc->Run();
    bool ok = SUCCEEDED(hr);
    for (int loop = 0; ok && loop < 3; loop++) {
        if (!krWaitComplete(kg, ev, avg, dur * 1000 + 8000)) { ok = false; break; }
        if (loop < 2) { loopStart.push_back(r->snapshot().size()); kg.mp->put_CurrentPosition(0); }
    }
    kg.mc->Stop();
    auto t = r->snapshot();
    int backsteps = 0;
    for (size_t i = 1; i < t.size(); i++) if (t[i] < t[i - 1] && std::find(loopStart.begin(), loopStart.end(), i) == loopStart.end()) backsteps++;
    std::string firsts;
    bool loopsAt0 = true;
    for (size_t k = 1; k < loopStart.size(); k++) {
        size_t i = loopStart[k];
        double ft = i < t.size() ? t[i] : -1;
        firsts += fmt("%.3f ", ft);
        if (ft < 0 || ft > 0.1) loopsAt0 = false;
    }
    std::string msg = fmt("%s%dx%d avg=%.4fs duration=%.3fs frames=%zu (expected ~%d x3) video EOS=%ld first=%s loop starts=%s backsteps=%d EC_UPDATE=%d graph/frame mismatch=%d max lead=%d frames colour=%s(%s) %sfilters: %s",
                          kg.note.c_str(), r->w, r->h, avg, dur, t.size(), (int)(dur / avg + 0.5), r->eosCount, krFirstFrames(t, avg, 0, 4).c_str(), firsts.c_str(), backsteps,
                          ev.updates, ev.mismatch, ev.maxLead, rgbStr(r->r, r->g, r->b).c_str(), judgeColor(r->r, r->g, r->b), ev.errors.c_str(), chain.c_str());
    int rr = r->r, gg = r->g, bb = r->b;
    size_t n = t.size();
    double first = n ? t[0] : -1;
    kg.reset();
    r->Release();
    if (!ok) return res(ST_FAIL, "%s; %s", FAILED(hr) ? ("Run " + hrs(hr)).c_str() : "no EC_COMPLETE (krmovie waits forever)", msg.c_str());
    if (!n || strcmp(judgeColor(rr, gg, bb), "ok")) return res(ST_FAIL, "%s", msg.c_str());
    if (!loopsAt0 || first > 0.1) return res(ST_FAIL, "loop/first frame not at 0 (frozen frame); %s", msg.c_str());
    if (ev.mismatch > ev.updates / 10) return res(ST_FAIL, "graph position runs ahead of the presented frame: krmovie renumbers frames; %s", msg.c_str());
    if (backsteps || n < (size_t)(3 * dur / avg * 0.8)) return res(ST_WARN, "%s", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// VideoOverlay.frame = 45 before play(): SetPositions(Absolute | SeekToKeyFrame) on the paused graph.
static Result krSeek(bool withSeeking) {
    std::wstring path = mediaPath("mpeg1_mp2.mpg");
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    auto* r = new KrRenderer(withSeeking);
    KrGraph kg;
    HRESULT hr = krBuild(kg, path, MEDIASUBTYPE_MPEG1System, r, &r->pin);
    if (FAILED(hr)) { std::string n = kg.note; kg.reset(); r->Release(); return res(ST_FAIL, "%s", n.c_str()); }
    double avg = r->avg / 1e7;
    kg.mc->Pause();
    OAFilterState st; kg.mc->GetState(2000, &st);
    LONGLONG cur = (LONGLONG)(45 * r->avg), stop = 0;
    HRESULT sh = kg.ms->SetPositions(&cur, AM_SEEKING_AbsolutePositioning | AM_SEEKING_SeekToKeyFrame, &stop, AM_SEEKING_NoPositioning);
    double posAfterSeek = krGraphPos(kg);
    r->clear();
    kg.mc->Run();
    KrEvents ev;
    bool done = krWaitComplete(kg, ev, avg, 10000);
    kg.mc->Stop();
    auto t = r->snapshot();
    int first = t.empty() ? -1 : (int)(t[0] / avg + 0.5);
    std::string msg = fmt("SetPositions(45 frames)=%s position after seek=%.3fs first frames: %s(of %zu; segment start %.3fs + sample time %.3fs) end=%s",
                          hrs(sh).c_str(), posAfterSeek, krFirstFrames(t, avg, 0, 5).c_str(), t.size(), r->firstSeg, r->firstTs, done ? "EC_COMPLETE" : "none");
    kg.reset();
    r->Release();
    if (FAILED(sh) || !done || first < 0) return res(ST_FAIL, "%s", msg.c_str());
    // A keyframe seek may land a few frames early (GOP), never later.
    if (first > 46 || first < 30) return res(ST_FAIL, "first frame %d, not frame 45; %s", first, msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// VideoOverlay.pause()/play() twice: krmovie shows VideoOverlay.frame = graph position / AvgTimePerFrame.
static Result krPause() {
    std::wstring path = mediaPath("mpeg1_mp2.mpg");
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    auto* r = new KrRenderer();
    KrGraph kg;
    HRESULT hr = krBuild(kg, path, MEDIASUBTYPE_MPEG1System, r, &r->pin);
    if (FAILED(hr)) { std::string n = kg.note; kg.reset(); r->Release(); return res(ST_FAIL, "%s", n.c_str()); }
    double avg = r->avg / 1e7;
    KrEvents ev;
    kg.mc->Run();
    std::string msg; int worst = 0; bool stuck = false;
    for (int i = 0; i < 2; i++) {
        size_t want = i == 0 ? 20 : 50;
        double t0 = nowMs();
        while (r->snapshot().size() < want && nowMs() - t0 < 5000) { krPoll(kg, ev, avg); pump(2); }
        kg.mc->Pause();
        pump(100);
        double shown = r->last(), p1 = krGraphPos(kg);
        pump(700);
        double p2 = krGraphPos(kg);
        int d = (int)std::lround((p1 - shown) / avg);
        if (abs(d) > abs(worst)) worst = d;
        if (fabs(p2 - p1) > 0.02) stuck = true;
        msg += fmt("pause %d: frame shown %d, graph %d, after 0.7 s %d; ", i + 1, (int)(shown / avg + 0.5), (int)(p1 / avg + 0.5), (int)(p2 / avg + 0.5));
        kg.mc->Run();
    }
    bool done = krWaitComplete(kg, ev, avg, 10000);
    kg.mc->Stop();
    kg.reset();
    r->Release();
    msg += done ? "EC_COMPLETE" : "no EC_COMPLETE";
    if (!done || stuck || abs(worst) > 2) return res(ST_FAIL, "%s%s", stuck ? "position moves while paused; " : "", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// ---------------------------------------------------------------------------------------------
// mixer mode (dsmixer.cpp): VMR9 renderless + mixing, own allocator-presenter on krmovie's device.
struct KrPresenter : IVMRSurfaceAllocator9, IVMRImagePresenter9 {
    LONG ref = 1;
    IDirect3DDevice9* dev;
    HWND hwnd;
    IVMRSurfaceAllocatorNotify9* notify = NULL;
    std::vector<IDirect3DSurface9*> surfs;
    CRITICAL_SECTION cs;
    D3DFORMAT fmt_ = D3DFMT_UNKNOWN;
    HRESULT allocHr = S_FALSE;
    volatile LONG presents = 0;
    KrPresenter(IDirect3DDevice9* d, HWND h) : dev(d), hwnd(h) { InitializeCriticalSection(&cs); }
    virtual ~KrPresenter() { DeleteCriticalSection(&cs); }
    void freeSurfaces() { for (auto* s : surfs) if (s) s->Release(); surfs.clear(); }
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == IID_IVMRSurfaceAllocator9) *ppv = static_cast<IVMRSurfaceAllocator9*>(this);
        else if (riid == IID_IVMRImagePresenter9) *ppv = static_cast<IVMRImagePresenter9*>(this);
        else { *ppv = NULL; return E_NOINTERFACE; }
        AddRef(); return S_OK;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return InterlockedIncrement(&ref); }
    STDMETHODIMP_(ULONG) Release() override {
        LONG n = InterlockedDecrement(&ref);
        if (!n) { freeSurfaces(); if (notify) notify->Release(); delete this; }
        return n;
    }
    STDMETHODIMP InitializeDevice(DWORD_PTR, VMR9AllocationInfo* info, DWORD* count) override {
        EnterCriticalSection(&cs);
        info->dwFlags |= VMR9AllocFlag_TextureSurface;   // krmovie draws the movie as a texture
        fmt_ = info->Format;
        freeSurfaces();
        surfs.assign(*count, NULL);
        allocHr = notify->AllocateSurfaceHelper(info, count, surfs.data());
        LeaveCriticalSection(&cs);
        return allocHr;   // krmovie throws a C++ exception when this fails
    }
    STDMETHODIMP TerminateDevice(DWORD_PTR) override { EnterCriticalSection(&cs); freeSurfaces(); LeaveCriticalSection(&cs); return S_OK; }
    STDMETHODIMP GetSurface(DWORD_PTR, DWORD i, DWORD, IDirect3DSurface9** out) override {
        EnterCriticalSection(&cs);
        HRESULT hr = E_FAIL;
        if (i < surfs.size() && surfs[i]) { *out = surfs[i]; (*out)->AddRef(); hr = S_OK; }
        LeaveCriticalSection(&cs);
        return hr;
    }
    STDMETHODIMP AdviseNotify(IVMRSurfaceAllocatorNotify9* n) override {
        if (notify) notify->Release();
        notify = n; n->AddRef();
        return n->SetD3DDevice(dev, MonitorFromWindow(hwnd, MONITOR_DEFAULTTOPRIMARY));
    }
    STDMETHODIMP StartPresenting(DWORD_PTR) override { return S_OK; }
    STDMETHODIMP StopPresenting(DWORD_PTR) override { return S_OK; }
    STDMETHODIMP PresentImage(DWORD_PTR, VMR9PresentationInfo* info) override {
        InterlockedIncrement(&presents);
        CP<IDirect3DSurface9> bb;
        if (info && info->lpSurf && SUCCEEDED(dev->GetBackBuffer(0, 0, D3DBACKBUFFER_TYPE_MONO, &bb)))
            dev->StretchRect(info->lpSurf, NULL, bb, NULL, D3DTEXF_LINEAR);
        dev->Present(NULL, NULL, NULL, NULL);
        return S_OK;
    }
};

static const char* krFmt(D3DFORMAT f) {
    switch ((DWORD)f) {
        case D3DFMT_X8R8G8B8: return "X8R8G8B8"; case D3DFMT_A8R8G8B8: return "A8R8G8B8"; case D3DFMT_R8G8B8: return "R8G8B8";
        case D3DFMT_R5G6B5: return "R5G6B5"; case D3DFMT_X1R5G5B5: return "X1R5G5B5"; case D3DFMT_UNKNOWN: return "none";
    }
    return "other";
}

static Result krMixer(const char* file) {
    std::wstring path = mediaPath(file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    const int W = 640, H = 360;
    HWND hwnd = makeWindow(fmt("VNprobe krmovie mixer %s", file).c_str(), W, H);
    CP<IDirect3D9> d3d; d3d.p = Direct3DCreate9(D3D_SDK_VERSION);
    D3DPRESENT_PARAMETERS pp = {}; pp.Windowed = TRUE; pp.SwapEffect = D3DSWAPEFFECT_COPY; pp.BackBufferWidth = W; pp.BackBufferHeight = H;
    pp.BackBufferFormat = D3DFMT_UNKNOWN; pp.hDeviceWindow = hwnd;
    CP<IDirect3DDevice9> dev;
    HRESULT hr = d3d ? d3d->CreateDevice(0, D3DDEVTYPE_HAL, hwnd, D3DCREATE_SOFTWARE_VERTEXPROCESSING | D3DCREATE_MULTITHREADED, &pp, &dev) : E_FAIL;
    if (FAILED(hr)) { closeWindow(hwnd); return res(ST_FAIL, "D3D9 device %s", hrs(hr).c_str()); }
    CP<IBaseFilter> vmr;
    hr = CoCreateInstance(CLSID_VideoMixingRenderer9, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(vmr));
    if (FAILED(hr)) { closeWindow(hwnd); return res(ST_FAIL, "VMR9 %s", hrs(hr).c_str()); }
    CP<IVMRFilterConfig9> cfg; vmr->QueryInterface(IID_IVMRFilterConfig9, PPV(cfg));
    HRESULT h1 = cfg->SetRenderingMode(VMR9Mode_Renderless), h2 = cfg->SetNumberOfStreams(1);
    CP<IVMRSurfaceAllocatorNotify9> notify; vmr->QueryInterface(IID_IVMRSurfaceAllocatorNotify9, PPV(notify));
    auto* ap = new KrPresenter(dev, hwnd);
    HRESULT h3 = notify->AdviseSurfaceAllocator(0xACE, ap), h4 = ap->AdviseNotify(notify);
    std::string setup = fmt("mode=%s streams=%s advise=%s/%s ", hrs(h1).c_str(), hrs(h2).c_str(), hrs(h3).c_str(), hrs(h4).c_str());

    KrGraph kg;
    bool mpeg = strstr(file, ".mpg") != NULL;
    std::string chain;
    auto vin = krPins(vmr, PINDIR_INPUT);
    if (mpeg) hr = krBuild(kg, path, MEDIASUBTYPE_MPEG1System, vmr, vin[0]);
    else {
        // Other formats: krmovie renders the source with the VMR9 already in the graph.
        hr = CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, PPV(kg.g));
        if (SUCCEEDED(hr)) {
            kg.g->QueryInterface(IID_IMediaControl, PPV(kg.mc)); kg.g->QueryInterface(IID_IMediaEventEx, PPV(kg.ev));
            kg.g->QueryInterface(IID_IMediaSeeking, PPV(kg.ms)); kg.g->QueryInterface(IID_IMediaPosition, PPV(kg.mp));
            kg.g->AddFilter(vmr, L"Video Mixing Renderer 9");
            hr = kg.g->RenderFile(path.c_str(), NULL);
            if (FAILED(hr)) kg.note = "RenderFile " + hrs(hr);
        }
    }
    if (kg.g) chain = krFilters(kg.g);
    AM_MEDIA_TYPE cmt = {};
    std::string sub = "not connected";
    if (vin[0]->ConnectionMediaType(&cmt) == S_OK) {
        sub = cmt.subtype == MEDIASUBTYPE_RGB32 ? "RGB32" : cmt.subtype == MEDIASUBTYPE_ARGB32 ? "ARGB32" : cmt.subtype == MEDIASUBTYPE_RGB24 ? "RGB24" :
              cmt.subtype == MEDIASUBTYPE_RGB565 ? "RGB565" : cmt.subtype == MEDIASUBTYPE_RGB555 ? "RGB555" : "YUV/other";
        krFreeMT(cmt);
    }
    krRelease(vin);
    auto finish = [&](Status st, const std::string& m) {
        if (kg.mc) kg.mc->Stop();
        kg.reset(); vmr.reset(); cfg.reset(); notify.reset();
        ap->Release(); dev.reset(); d3d.reset();
        closeWindow(hwnd);
        return res(st, "%s", m.c_str());
    };
    if (FAILED(hr)) return finish(ST_FAIL, setup + kg.note + "; filters: " + chain);

    // Mixer calls krmovie makes for VideoOverlay properties (each failure is a TJS exception).
    std::string calls;
    int callFails = 0;
    auto call = [&](const char* name, HRESULT h) { if (FAILED(h)) { callFails++; calls += fmt("%s=%s ", name, hrs(h).c_str()); } };
    CP<IVMRMixerControl9> mix; CP<IVMRMixerBitmap9> bmp;
    call("QI(IVMRMixerControl9)", vmr->QueryInterface(IID_IVMRMixerControl9, PPV(mix)));
    call("QI(IVMRMixerBitmap9)", vmr->QueryInterface(IID_IVMRMixerBitmap9, PPV(bmp)));

    KrEvents ev;
    hr = kg.mc->Run();
    double dur = 0; LONGLONG d = 0; if (SUCCEEDED(kg.ms->GetDuration(&d))) dur = d / 1e7;
    int completes = 0;
    for (int i = 0; i < 3 && SUCCEEDED(hr); i++) {
        if (i == 0 && mix && bmp) {
            pump(500);
            float a = 0; COLORREF c = 0;
            call("SetAlpha(0.5)", mix->SetAlpha(0, 0.5f)); call("GetAlpha", mix->GetAlpha(0, &a));
            call("SetBackgroundClr", mix->SetBackgroundClr(RGB(0x20, 0x20, 0x20))); call("GetBackgroundClr", mix->GetBackgroundClr(&c));
            VMR9ProcAmpControl pa = {}; pa.dwSize = sizeof pa;
            call("GetProcAmpControl", mix->GetProcAmpControl(0, &pa));
            VMR9ProcAmpControlRange rg = {}; rg.dwSize = sizeof rg; rg.dwProperty = ProcAmpControl9_Contrast;
            call("GetProcAmpControlRange", mix->GetProcAmpControlRange(0, &rg));
            pa.dwFlags = ProcAmpControl9_Brightness; pa.Brightness = 10.0f;
            call("SetProcAmpControl", mix->SetProcAmpControl(0, &pa));
            // setMixingLayer: the layer's bitmap through a memory DC.
            HDC sdc = GetDC(hwnd), mdc = CreateCompatibleDC(sdc);
            HBITMAP hb = CreateCompatibleBitmap(sdc, 64, 64), old = (HBITMAP)SelectObject(mdc, hb);
            VMR9AlphaBitmap ab = {}; ab.dwFlags = VMR9AlphaBitmap_hDC; ab.hdc = mdc; ab.rSrc = {0, 0, 64, 64};
            ab.rDest = {0.f, 0.f, 0.1f, 0.1f}; ab.fAlpha = 1.0f;
            call("SetAlphaBitmap", bmp->SetAlphaBitmap(&ab));
            VMR9AlphaBitmap got = {};
            call("GetAlphaBitmapParameters", bmp->GetAlphaBitmapParameters(&got));
            got.fAlpha = 0.5f; got.dwFlags = 0;
            call("UpdateAlphaBitmapParameters", bmp->UpdateAlphaBitmapParameters(&got));
            ab = {}; ab.dwFlags = VMR9AlphaBitmap_Disable;
            call("SetAlphaBitmap(Disable)", bmp->SetAlphaBitmap(&ab));   // resetMixingLayer
            SelectObject(mdc, old); DeleteObject(hb); DeleteDC(mdc); ReleaseDC(hwnd, sdc);
            if (fabs(a - 0.5f) > 0.01f) calls += fmt("alpha read back %.2f ", a);
            if (c != RGB(0x20, 0x20, 0x20)) calls += fmt("colour read back %06lx ", c);
        }
        if (!krWaitComplete(kg, ev, 1.0 / 30, dur * 1000 + 8000)) break;
        completes++;
        // krmovie (non-loop) stops the graph from its EC_COMPLETE handler, then the script rewinds
        // and plays again: Stop -> put_CurrentPosition(0) -> Run.
        double t0 = nowMs();
        kg.mc->Stop();
        double stopMs = nowMs() - t0;
        if (stopMs > 3000) { calls += fmt("Stop() took %.0f ms ", stopMs); break; }
        if (i < 2) { kg.mp->put_CurrentPosition(0); hr = kg.mc->Run(); }
    }
    std::string msg = fmt("%sconnected %s, surfaces %s (alloc %s), presents=%ld, EC_COMPLETE+Stop %d/3 %s%s; filters: %s", setup.c_str(), sub.c_str(),
                          krFmt(ap->fmt_), hrs(ap->allocHr).c_str(), ap->presents, completes, calls.c_str(), ev.errors.c_str(), chain.c_str());
    if (FAILED(ap->allocHr) || (sub != "RGB32" && sub != "ARGB32")) return finish(ST_FAIL, "mixing mode must hand krmovie 32-bit RGB texture surfaces; " + msg);
    if (completes < 3) return finish(ST_FAIL, "graph did not complete/stop three times (hang on Stop at EC_COMPLETE?); " + msg);
    if (callFails || !ap->presents) return finish(ST_FAIL, msg);
    return finish(ST_PASS, msg);
}

void registerKiriKiriTests() {
    addTest("engine.krkr.layer.mpeg1_mp2.mpg", "KiriKiri 2/Z krmovie layer mode (.mpg: MPEG1System, ConnectDirect graph, buffer renderer)", 40000,
            [] { return krLayer("mpeg1_mp2.mpg", MEDIASUBTYPE_MPEG1System, "mpeg1_mp2.mpg"); });
    addTest("engine.krkr.layer.videocd.mpg", "KiriKiri krmovie .dat movies (MEDIASUBTYPE_MPEG1VideoCD)", 40000,
            [] { return krLayer("mpeg1_mp2.mpg", MEDIASUBTYPE_MPEG1VideoCD, "mpeg1_mp2.mpg"); });
    addTest("engine.krkr.layer.mpeg1_es.m1v", "KiriKiri krmovie .mpv/.m1v movies (MEDIASUBTYPE_MPEG1Video, elementary stream)", 40000,
            [] { return krLayer("mpeg1_es.m1v", MEDIASUBTYPE_MPEG1Video, "mpeg1_mp2.mpg"); });
    for (const char* f : {"xvid_mp3.avi", "mjpeg_pcm.avi", "cinepak_pcm.avi"})
        addTest(fmt("engine.krkr.layer.%s", f).c_str(), "KiriKiri krmovie .avi movies (Render, then decoder -> own RGB32 renderer)", 40000,
                [f] { return krLayer(f, MEDIASUBTYPE_Avi, f); });
    addTest("engine.krkr.seek.mpeg1_mp2.mpg", "KiriKiri VideoOverlay.frame set before play()", 20000, [] { return krSeek(true); });
    // Same seek with a video renderer that has no IMediaSeeking (DirectX SDK texture renderers): the
    // graph then seeks only through the DirectSound renderer, i.e. one splitter pin.
    addTest("engine.ds.seek_own_renderer.mpeg1_mp2.mpg", "own video renderers without IMediaSeeking (seek through the audio pin only)", 20000,
            [] { return krSeek(false); });
    addTest("engine.krkr.pause.mpeg1_mp2.mpg", "KiriKiri VideoOverlay pause()/play() (frame property)", 25000, [] { return krPause(); });
    for (const char* f : {"mpeg1_mp2.mpg", "wmv2_wma.wmv"})
        addTest(fmt("engine.krkr.mixer.%s", f).c_str(), "KiriKiri krmovie mixer mode (KAG3 default: VMR9 renderless mixing, mixer properties)", 45000,
                [f] { return krMixer(f); });
}
