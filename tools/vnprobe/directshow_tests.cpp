// DirectShow: the movie path of most VN engines. Decode checks (sample grabber, no clock)
// and real-time playback through every renderer engines use: default Video Renderer,
// VMR7 (WA2), VMR9 windowed, VMR9 renderless with a custom allocator-presenter (KiriKiri
// krmovie, mixing mode), EVR, and the WM ASF Reader (WMV through wmvcore).
#include "common.h"
#include <dshow.h>
#include <dvdmedia.h>
#include <d3d9.h>
#include <vmr9.h>
#include <evr.h>
#include <mfidl.h>
#include <cstring>

static const GUID kCLSID_SampleGrabber = {0xC1F400A0, 0x3F08, 0x11d3, {0x9F, 0x0B, 0x00, 0x60, 0x08, 0x03, 0x9E, 0x37}};
static const GUID kCLSID_NullRenderer = {0xC1F400A4, 0x3F08, 0x11d3, {0x9F, 0x0B, 0x00, 0x60, 0x08, 0x03, 0x9E, 0x37}};
static const GUID kIID_ISampleGrabber = {0x6B652FFF, 0x11FE, 0x4fce, {0x92, 0xAD, 0x02, 0x66, 0xB5, 0xD7, 0xC7, 0x8F}};
static const GUID kIID_ISampleGrabberCB = {0x0579154A, 0x2B53, 0x4994, {0xB0, 0xD0, 0xE7, 0x73, 0x14, 0x8E, 0xFF, 0x85}};
static const GUID kCLSID_WMAsfReader = {0x187463A0, 0x5BB7, 0x11D3, {0xAC, 0xBE, 0x00, 0x80, 0xC7, 0x5E, 0x24, 0x6E}};
static const GUID kCLSID_EnhancedVideoRenderer = {0xfa10746c, 0x9b63, 0x4b6c, {0xbc, 0x49, 0xfc, 0x30, 0x0e, 0xa5, 0xf2, 0x56}};

// Minimal ISampleGrabber declarations (qedit.h pulls in headers that are not always present).
struct ISampleGrabberCB_ : IUnknown {
    virtual HRESULT STDMETHODCALLTYPE SampleCB(double, IMediaSample*) = 0;
    virtual HRESULT STDMETHODCALLTYPE BufferCB(double, BYTE*, LONG) = 0;
};
struct ISampleGrabber_ : IUnknown {
    virtual HRESULT STDMETHODCALLTYPE SetOneShot(BOOL) = 0;
    virtual HRESULT STDMETHODCALLTYPE SetMediaType(const AM_MEDIA_TYPE*) = 0;
    virtual HRESULT STDMETHODCALLTYPE GetConnectedMediaType(AM_MEDIA_TYPE*) = 0;
    virtual HRESULT STDMETHODCALLTYPE SetBufferSamples(BOOL) = 0;
    virtual HRESULT STDMETHODCALLTYPE GetCurrentBuffer(LONG*, LONG*) = 0;
    virtual HRESULT STDMETHODCALLTYPE GetCurrentSample(IMediaSample**) = 0;
    virtual HRESULT STDMETHODCALLTYPE SetCallback(ISampleGrabberCB_*, LONG) = 0;
};

struct GrabCB : ISampleGrabberCB_ {
    volatile LONG frames = 0;
    long long bytes = 0;
    int w = 0, h = 0, want = 1;
    bool video = true;
    int r = -1, g = -1, b = -1;
    double firstTs = -1, lastTs = 0;
    LONG lastLen = -1;
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == kIID_ISampleGrabberCB) { *ppv = this; return S_OK; }
        *ppv = NULL; return E_NOINTERFACE;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return 2; }
    STDMETHODIMP_(ULONG) Release() override { return 1; }
    STDMETHODIMP SampleCB(double, IMediaSample*) override { return S_OK; }
    STDMETHODIMP BufferCB(double t, BYTE* buf, LONG len) override {
        LONG n = InterlockedIncrement(&frames);
        bytes += len;
        if (firstTs < 0) firstTs = t;
        lastTs = t;
        if (video && n == want) {
            lastLen = len;
            if (w > 0 && h > 0 && len >= (LONG)w * h * 4) {
                LONG stride = len / h;   // decoders may pad rows
                const BYTE* p = buf + (size_t)(h / 2) * stride + (w / 2) * 4;
                b = p[0]; g = p[1]; r = p[2];
            }
        }
        return S_OK;
    }
};

static void freeMT(AM_MEDIA_TYPE& mt) {
    if (mt.cbFormat) CoTaskMemFree(mt.pbFormat);
    if (mt.pUnk) mt.pUnk->Release();
    mt.cbFormat = 0; mt.pbFormat = NULL; mt.pUnk = NULL;
}

static std::vector<IBaseFilter*> filtersOf(IGraphBuilder* g) {
    std::vector<IBaseFilter*> v;
    CP<IEnumFilters> e;
    if (FAILED(g->EnumFilters(&e))) return v;
    IBaseFilter* f;
    while (e->Next(1, &f, NULL) == S_OK) v.push_back(f);
    return v;
}
static std::vector<IPin*> pinsOf(IBaseFilter* f, PIN_DIRECTION dir, bool unconnectedOnly) {
    std::vector<IPin*> v;
    CP<IEnumPins> e;
    if (FAILED(f->EnumPins(&e))) return v;
    IPin* p;
    while (e->Next(1, &p, NULL) == S_OK) {
        PIN_DIRECTION d; p->QueryDirection(&d);
        IPin* other = NULL;
        bool connected = SUCCEEDED(p->ConnectedTo(&other));
        if (other) other->Release();
        if (d == dir && (!unconnectedOnly || !connected)) v.push_back(p); else p->Release();
    }
    return v;
}
static bool inputConnected(IBaseFilter* f) {
    auto pins = pinsOf(f, PINDIR_INPUT, false);
    bool any = false;
    for (IPin* p : pins) { IPin* o = NULL; if (SUCCEEDED(p->ConnectedTo(&o))) { any = true; o->Release(); } p->Release(); }
    return any;
}
static std::string filterNames(IGraphBuilder* g) {
    std::string s;
    for (IBaseFilter* f : filtersOf(g)) {
        FILTER_INFO fi = {};
        if (SUCCEEDED(f->QueryFilterInfo(&fi))) { if (fi.pGraph) fi.pGraph->Release(); if (!s.empty()) s += ", "; s += utf8(fi.achName); }
        f->Release();
    }
    return s;
}
// Connect any unconnected output pin in the graph to `in` (intelligent connect inserts splitters/decoders).
static bool connectAnyTo(IGraphBuilder* g, IBaseFilter* target, IBaseFilter* skip1, IBaseFilter* skip2) {
    auto ins = pinsOf(target, PINDIR_INPUT, true);
    if (ins.empty()) return false;
    std::vector<IPin*> outs;
    for (IBaseFilter* f : filtersOf(g)) {
        if (f != target && f != skip1 && f != skip2) { auto p = pinsOf(f, PINDIR_OUTPUT, true); outs.insert(outs.end(), p.begin(), p.end()); }
        f->Release();
    }
    bool ok = false;
    for (IPin* o : outs) { if (!ok && SUCCEEDED(g->Connect(o, ins[0]))) ok = true; o->Release(); }
    for (IPin* i : ins) i->Release();
    return ok;
}
static bool connectFilters(IGraphBuilder* g, IBaseFilter* a, IBaseFilter* b) {
    auto outs = pinsOf(a, PINDIR_OUTPUT, true), ins = pinsOf(b, PINDIR_INPUT, true);
    bool ok = !outs.empty() && !ins.empty() && SUCCEEDED(g->Connect(outs[0], ins[0]));
    for (IPin* p : outs) p->Release();
    for (IPin* p : ins) p->Release();
    return ok;
}

struct GraphEvents { bool complete = false, error = false; std::string text; };
static void drainEvents(IMediaEventEx* ev, GraphEvents& ge) {
    long code; LONG_PTR p1, p2;
    while (ev->GetEvent(&code, &p1, &p2, 0) == S_OK) {
        if (code == EC_COMPLETE) ge.complete = true;
        else if (code == EC_ERRORABORT || code == EC_ERRORABORTEX || code == EC_ERROR_STILLPLAYING) { ge.error = true; ge.text += fmt("error(0x%lx hr=%s) ", code, hrs((long)p1).c_str()); }
        else if (code == EC_VIDEO_SIZE_CHANGED || code == EC_CLOCK_CHANGED || code == EC_PAUSED || code == EC_STATE_CHANGE ||
                 code == EC_DISPLAY_CHANGED || code == EC_ACTIVATE || code == 0x53 /* EC_PROCESSING_LATENCY */ || code == 0x5a /* EC_SAMPLE_LATENCY */) {}
        else if (ge.text.size() < 160) ge.text += fmt("ev0x%lx ", code);
        ev->FreeEventParams(code, p1, p2);
    }
}

static Result dsDecode(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    CP<IGraphBuilder> g;
    HRESULT hr = CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, PPV(g));
    if (FAILED(hr)) return res(ST_FAIL, "FilterGraph %s", hrs(hr).c_str());
    CP<IBaseFilter> src;
    hr = g->AddSourceFilter(path.c_str(), L"Source", &src);
    if (FAILED(hr)) return res(ST_FAIL, "AddSourceFilter %s", hrs(hr).c_str());
    GrabCB vcb, acb; vcb.want = (int)(c.seconds * 30 / 2); acb.video = false;
    CP<IBaseFilter> vgf, vnull, agf, anull;
    CP<ISampleGrabber_> vsg, asg;
    auto makeGrabber = [&](CP<IBaseFilter>& gf, CP<ISampleGrabber_>& sg, CP<IBaseFilter>& nul, const GUID& major, const GUID& sub, const GUID& ft, GrabCB* cb, const wchar_t* name) {
        if (FAILED(CoCreateInstance(kCLSID_SampleGrabber, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(gf)))) return false;
        gf->QueryInterface(kIID_ISampleGrabber, PPV(sg));
        AM_MEDIA_TYPE mt = {}; mt.majortype = major; mt.subtype = sub; mt.formattype = ft;
        sg->SetMediaType(&mt); sg->SetBufferSamples(FALSE); sg->SetOneShot(FALSE); sg->SetCallback(cb, 1);
        g->AddFilter(gf, name);
        if (FAILED(CoCreateInstance(kCLSID_NullRenderer, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(nul)))) return false;
        g->AddFilter(nul, (std::wstring(name) + L" null").c_str());
        return true;
    };
    if (c.video && !makeGrabber(vgf, vsg, vnull, MEDIATYPE_Video, MEDIASUBTYPE_RGB32, FORMAT_VideoInfo, &vcb, L"VideoGrab"))
        return res(ST_FAIL, "SampleGrabber/NullRenderer not available (qedit)");
    if (c.audio && !makeGrabber(agf, asg, anull, MEDIATYPE_Audio, MEDIASUBTYPE_PCM, FORMAT_WaveFormatEx, &acb, L"AudioGrab"))
        return res(ST_FAIL, "SampleGrabber not available");
    bool vOk = !c.video || (connectAnyTo(g, vgf, vnull, agf) && connectFilters(g, vgf, vnull));
    bool aOk = !c.audio || (connectAnyTo(g, agf, anull, vgf) && connectFilters(g, agf, anull));
    std::string chain = filterNames(g);
    if (!vOk) return res(ST_FAIL, "no decoder path for the video stream. filters: %s", chain.c_str());
    std::string mtInfo;
    if (c.video) {
        AM_MEDIA_TYPE mt = {};
        if (SUCCEEDED(vsg->GetConnectedMediaType(&mt))) {
            if (mt.formattype == FORMAT_VideoInfo && mt.pbFormat) { auto* vih = (VIDEOINFOHEADER*)mt.pbFormat; vcb.w = vih->bmiHeader.biWidth; vcb.h = abs(vih->bmiHeader.biHeight); }
            else if (mt.formattype == FORMAT_VideoInfo2 && mt.pbFormat) { auto* vih = (VIDEOINFOHEADER2*)mt.pbFormat; vcb.w = vih->bmiHeader.biWidth; vcb.h = abs(vih->bmiHeader.biHeight); }
            else vcb.w = vcb.h = 0;
            mtInfo = fmt("type=%s ", mt.formattype == FORMAT_VideoInfo ? "VIH" : mt.formattype == FORMAT_VideoInfo2 ? "VIH2" : "other");
            freeMT(mt);
        }
    }
    CP<IMediaFilter> mf; g->QueryInterface(IID_IMediaFilter, PPV(mf));
    mf->SetSyncSource(NULL);   // decode as fast as possible
    CP<IMediaControl> mc; CP<IMediaEventEx> ev;
    g->QueryInterface(IID_IMediaControl, PPV(mc)); g->QueryInterface(IID_IMediaEventEx, PPV(ev));
    double t0 = nowMs();
    hr = mc->Run();
    GraphEvents ge;
    while (!ge.complete && !ge.error && nowMs() - t0 < 40000) { drainEvents(ev, ge); pump(5); }
    double el = nowMs() - t0;
    mc->Stop();
    int expect = (int)(c.seconds * 30);
    double fps = vcb.frames * 1000.0 / el;
    const char* j = c.video ? judgeColor(vcb.r, vcb.g, vcb.b) : "ok";
    if (c.video && vcb.r < 0) mtInfo += fmt("sampleLen=%ld ", vcb.lastLen);
    std::string msg = mtInfo + fmt("%dx%d frames=%ld/%d decode=%.0f fps%s audio=%s%s colour=%s(%s) %sfilters: %s", vcb.w, vcb.h, vcb.frames, expect, fps,
                          c.video ? "" : "(n/a)", c.audio ? fmt("%lldKB", acb.bytes / 1024).c_str() : "n/a",
                          c.audio && !aOk ? " (NO AUDIO DECODER)" : "", rgbStr(vcb.r, vcb.g, vcb.b).c_str(), j, ge.text.c_str(), chain.c_str());
    if (FAILED(hr)) return res(ST_FAIL, "Run %s; %s", hrs(hr).c_str(), msg.c_str());
    if (!ge.complete) return res(ST_FAIL, "%s; %s", ge.error ? "graph error" : "never reached the end (stall)", msg.c_str());
    if (c.video && (vcb.frames == 0 || strcmp(j, "ok"))) return res(ST_FAIL, "%s", msg.c_str());
    if (c.audio && (!aOk || acb.bytes == 0)) return res(ST_FAIL, "%s", msg.c_str());
    // Wine's WM ASF Reader delivers in real time even without a clock: ~30 fps there is pacing, not decode speed.
    bool paced = strstr(c.file, ".wm") && fps > 26 && fps < 34;
    bool slow = c.video && fps < 45 && !paced;
    bool few = c.video && vcb.frames < expect * 0.8;
    return res(slow || few ? ST_WARN : ST_PASS, "%s%s", slow ? "SLOW DECODE (<45 fps: realtime playback will stutter) " : few ? "frames missing " : paced ? "(real-time paced by the WM ASF Reader) " : "", msg.c_str());
}

// ---- VMR9 renderless allocator-presenter (what KiriKiri's krmovie does) ----
struct AllocPresenter : IVMRSurfaceAllocator9, IVMRImagePresenter9 {
    LONG ref = 1;
    IDirect3DDevice9* dev;
    HWND hwnd;
    IVMRSurfaceAllocatorNotify9* notify = NULL;
    std::vector<IDirect3DSurface9*> surfs;
    CRITICAL_SECTION cs;
    D3DFORMAT allocFmt = D3DFMT_UNKNOWN, surfFmt = D3DFMT_UNKNOWN;
    DWORD flags = 0, w = 0, h = 0;
    HRESULT allocHr = S_FALSE;
    volatile LONG presents = 0;
    int r = -1, g = -1, b = -1;
    HRESULT readHr = S_OK;
    IDirect3DSurface9 *rt = NULL, *sys = NULL;
    bool texture;
    virtual ~AllocPresenter() { DeleteCriticalSection(&cs); }
    AllocPresenter(IDirect3DDevice9* d, HWND hw, bool tex) : dev(d), hwnd(hw), texture(tex) { InitializeCriticalSection(&cs); }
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
        if (!n) { freeSurfaces(); if (rt) rt->Release(); if (sys) sys->Release(); if (notify) notify->Release(); delete this; }
        return n;
    }
    STDMETHODIMP InitializeDevice(DWORD_PTR, VMR9AllocationInfo* info, DWORD* count) override {
        EnterCriticalSection(&cs);
        if (texture) info->dwFlags |= VMR9AllocFlag_TextureSurface;
        flags = info->dwFlags; allocFmt = info->Format; w = info->dwWidth; h = info->dwHeight;
        freeSurfaces();
        surfs.assign(*count, NULL);
        allocHr = notify->AllocateSurfaceHelper(info, count, surfs.data());
        if (SUCCEEDED(allocHr) && !surfs.empty() && surfs[0]) { D3DSURFACE_DESC d; surfs[0]->GetDesc(&d); surfFmt = d.Format; }
        LeaveCriticalSection(&cs);
        return allocHr;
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
    // Draw `tex` (or copy `surf`) into `target`, like a game drawing the movie frame.
    HRESULT drawFrame(IDirect3DSurface9* target, IDirect3DSurface9* surf, IDirect3DTexture9* tex, float u0, float v0, float u1, float v1) {
        if (!tex) {
            D3DSURFACE_DESC d; surf->GetDesc(&d);
            RECT s = {(LONG)(u0 * d.Width), (LONG)(v0 * d.Height), (LONG)(u1 * d.Width), (LONG)(v1 * d.Height)};
            return dev->StretchRect(surf, &s, target, NULL, D3DTEXF_LINEAR);
        }
        D3DSURFACE_DESC td; target->GetDesc(&td);
        CP<IDirect3DSurface9> old; dev->GetRenderTarget(0, &old);
        HRESULT hr = dev->SetRenderTarget(0, target);
        if (FAILED(hr)) return hr;
        struct V { float x, y, z, rhw, u, v; };
        float w = (float)td.Width - .5f, h = (float)td.Height - .5f;
        V q[4] = {{-.5f, -.5f, 0, 1, u0, v0}, {w, -.5f, 0, 1, u1, v0}, {-.5f, h, 0, 1, u0, v1}, {w, h, 0, 1, u1, v1}};
        if (SUCCEEDED(hr = dev->BeginScene())) {
            dev->SetRenderState(D3DRS_LIGHTING, FALSE); dev->SetRenderState(D3DRS_CULLMODE, D3DCULL_NONE);
            dev->SetRenderState(D3DRS_ALPHABLENDENABLE, FALSE); dev->SetRenderState(D3DRS_ZENABLE, FALSE);
            dev->SetTexture(0, tex);
            dev->SetSamplerState(0, D3DSAMP_MINFILTER, D3DTEXF_LINEAR); dev->SetSamplerState(0, D3DSAMP_MAGFILTER, D3DTEXF_LINEAR);
            dev->SetTextureStageState(0, D3DTSS_COLOROP, D3DTOP_SELECTARG1); dev->SetTextureStageState(0, D3DTSS_COLORARG1, D3DTA_TEXTURE);
            dev->SetFVF(D3DFVF_XYZRHW | D3DFVF_TEX1);
            hr = dev->DrawPrimitiveUP(D3DPT_TRIANGLESTRIP, 2, q, sizeof(V));
            dev->SetTexture(0, NULL);
            dev->EndScene();
        }
        if (old) dev->SetRenderTarget(0, old);
        return hr;
    }
    STDMETHODIMP PresentImage(DWORD_PTR, VMR9PresentationInfo* info) override {
        LONG n = InterlockedIncrement(&presents);
        if (!info || !info->lpSurf) return S_OK;
        // Texture surfaces are sampled by the game as RGB textures (KiriKiri krmovie).
        CP<IDirect3DTexture9> tex;
        info->lpSurf->GetContainer(IID_IDirect3DTexture9, PPV(tex));
        if (n == 30 || (r < 0 && n > 30 && n < 60)) {
            if (!rt) dev->CreateRenderTarget(16, 16, D3DFMT_X8R8G8B8, D3DMULTISAMPLE_NONE, 0, FALSE, &rt, NULL);
            if (!sys) dev->CreateOffscreenPlainSurface(16, 16, D3DFMT_X8R8G8B8, D3DPOOL_SYSTEMMEM, &sys, NULL);
            readHr = rt && sys ? drawFrame(rt, info->lpSurf, tex, .47f, .47f, .53f, .53f) : E_OUTOFMEMORY;
            if (SUCCEEDED(readHr)) readHr = dev->GetRenderTargetData(rt, sys);
            D3DLOCKED_RECT lr;
            if (SUCCEEDED(readHr) && SUCCEEDED(readHr = sys->LockRect(&lr, NULL, D3DLOCK_READONLY))) {
                const BYTE* p = (const BYTE*)lr.pBits + 8 * lr.Pitch + 8 * 4;
                b = p[0]; g = p[1]; r = p[2];
                sys->UnlockRect();
            }
        }
        CP<IDirect3DSurface9> bb;
        if (SUCCEEDED(dev->GetBackBuffer(0, 0, D3DBACKBUFFER_TYPE_MONO, &bb))) drawFrame(bb, info->lpSurf, tex, 0, 0, 1, 1);
        dev->Present(NULL, NULL, NULL, NULL);
        return S_OK;
    }
};

static const char* fmtName(D3DFORMAT f) {
    static char buf[16];
    switch ((DWORD)f) {
        case D3DFMT_X8R8G8B8: return "X8R8G8B8"; case D3DFMT_A8R8G8B8: return "A8R8G8B8"; case D3DFMT_R5G6B5: return "R5G6B5";
        case D3DFMT_X1R5G5B5: return "X1R5G5B5"; case D3DFMT_UNKNOWN: return "none";
    }
    DWORD v = (DWORD)f;
    if (v > 0xffff) { memcpy(buf, &v, 4); buf[4] = 0; return buf; }
    snprintf(buf, sizeof buf, "%lu", v);
    return buf;
}
static bool isRgb(D3DFORMAT f) { return f == D3DFMT_X8R8G8B8 || f == D3DFMT_A8R8G8B8 || f == D3DFMT_R5G6B5 || f == D3DFMT_X1R5G5B5 || f == D3DFMT_A8B8G8R8 || f == D3DFMT_X8B8G8R8; }

enum Renderer { R_DEFAULT, R_VR, R_VMR7, R_VMR9, R_EVR, R_ASF_VMR7, R_VMR9_RL, R_VMR9_RL_MIX };
static const char* rendName(Renderer r) {
    switch (r) {
        case R_DEFAULT: return "default"; case R_VR: return "Video Renderer"; case R_VMR7: return "VMR7"; case R_VMR9: return "VMR9";
        case R_EVR: return "EVR"; case R_ASF_VMR7: return "WM ASF Reader+VMR7"; case R_VMR9_RL: return "VMR9 renderless";
        default: return "VMR9 renderless mixing";
    }
}

static bool currentImage(IGraphBuilder* g, int& r, int& gg, int& b, HRESULT& hr) {
    CP<IBasicVideo> bv;
    if (FAILED(hr = g->QueryInterface(IID_IBasicVideo, PPV(bv)))) return false;
    long size = 0;
    if (FAILED(hr = bv->GetCurrentImage(&size, NULL)) || size <= (long)sizeof(BITMAPINFOHEADER)) return false;
    std::vector<long> buf((size + 3) / 4);
    if (FAILED(hr = bv->GetCurrentImage(&size, buf.data()))) return false;
    auto* bih = (BITMAPINFOHEADER*)buf.data();
    return dibCenter(bih, dibBits(bih), r, gg, b);
}

static Result dsPlay(const Clip& c, Renderer rk, bool moveAfterRun = false) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    const int W = 640, H = 360;
    HWND hwnd = makeWindow(fmt("VNprobe DirectShow %s %s", rendName(rk), c.file).c_str(), W, H);
    CP<IGraphBuilder> g;
    HRESULT hr = CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, PPV(g));
    if (FAILED(hr)) { closeWindow(hwnd); return res(ST_FAIL, "FilterGraph %s", hrs(hr).c_str()); }
    CP<IBaseFilter> rend;
    CP<IMFVideoDisplayControl> dc;
    CP<IDirect3D9> d3d; CP<IDirect3DDevice9> dev;
    AllocPresenter* ap = NULL;
    const GUID* clsid = rk == R_VR ? &CLSID_VideoRenderer : (rk == R_VMR7 || rk == R_ASF_VMR7) ? &CLSID_VideoMixingRenderer :
                        (rk == R_VMR9 || rk == R_VMR9_RL || rk == R_VMR9_RL_MIX) ? &CLSID_VideoMixingRenderer9 : rk == R_EVR ? &kCLSID_EnhancedVideoRenderer : NULL;
    std::string setup;
    if (clsid && c.video) {
        hr = CoCreateInstance(*clsid, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(rend));
        if (FAILED(hr)) { closeWindow(hwnd); return res(ST_FAIL, "%s not available %s", rendName(rk), hrs(hr).c_str()); }
        if (rk == R_VMR9_RL || rk == R_VMR9_RL_MIX) {
            d3d.p = Direct3DCreate9(D3D_SDK_VERSION);
            D3DPRESENT_PARAMETERS pp = {}; pp.Windowed = TRUE; pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.BackBufferWidth = W; pp.BackBufferHeight = H;
            pp.BackBufferFormat = D3DFMT_X8R8G8B8; pp.hDeviceWindow = hwnd;
            hr = d3d->CreateDevice(0, D3DDEVTYPE_HAL, hwnd, D3DCREATE_HARDWARE_VERTEXPROCESSING | D3DCREATE_MULTITHREADED | D3DCREATE_FPU_PRESERVE, &pp, &dev);
            if (FAILED(hr)) { closeWindow(hwnd); return res(ST_FAIL, "D3D9 device %s", hrs(hr).c_str()); }
            CP<IVMRFilterConfig9> cfg; rend->QueryInterface(IID_IVMRFilterConfig9, PPV(cfg));
            HRESULT h1 = cfg->SetRenderingMode(VMR9Mode_Renderless);
            HRESULT h2 = rk == R_VMR9_RL_MIX ? cfg->SetNumberOfStreams(1) : S_OK;
            CP<IVMRSurfaceAllocatorNotify9> notify; rend->QueryInterface(IID_IVMRSurfaceAllocatorNotify9, PPV(notify));
            ap = new AllocPresenter(dev, hwnd, rk == R_VMR9_RL_MIX);
            HRESULT h3 = notify->AdviseSurfaceAllocator(0x1234, ap);
            HRESULT h4 = ap->AdviseNotify(notify);
            setup = fmt("mode=%s streams=%s advise=%s/%s ", hrs(h1).c_str(), hrs(h2).c_str(), hrs(h3).c_str(), hrs(h4).c_str());
        }
        g->AddFilter(rend, L"Renderer");
        if (rk == R_EVR) {
            CP<IMFGetService> gs;
            if (SUCCEEDED(rend->QueryInterface(IID_IMFGetService, PPV(gs))) &&
                SUCCEEDED(gs->GetService(MR_VIDEO_RENDER_SERVICE, __uuidof(IMFVideoDisplayControl), PPV(dc)))) {
                dc->SetVideoWindow(hwnd);
                RECT rc = {0, 0, W, H}; dc->SetVideoPosition(NULL, &rc);
            } else setup = "no IMFVideoDisplayControl ";
        }
    }
    if (rk == R_ASF_VMR7) {
        CP<IBaseFilter> asf;
        hr = CoCreateInstance(kCLSID_WMAsfReader, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, PPV(asf));
        if (SUCCEEDED(hr)) {
            CP<IFileSourceFilter> fs; asf->QueryInterface(IID_IFileSourceFilter, PPV(fs));
            g->AddFilter(asf, L"WM ASF Reader");
            hr = fs->Load(path.c_str(), NULL);
            if (SUCCEEDED(hr)) {
                auto outs = pinsOf(asf, PINDIR_OUTPUT, true);
                int ok = 0;
                for (IPin* p : outs) { if (SUCCEEDED(g->Render(p))) ok++; p->Release(); }
                hr = ok ? S_OK : VFW_E_CANNOT_RENDER;
            }
        }
    } else {
        hr = g->RenderFile(path.c_str(), NULL);
    }
    std::string chain = filterNames(g);
    auto fail = [&](const std::string& m) {
        if (g) { CP<IMediaControl> mc; if (SUCCEEDED(g->QueryInterface(IID_IMediaControl, PPV(mc)))) mc->Stop(); }
        rend.reset(); dc.reset(); g.reset();
        if (ap) ap->Release();
        dev.reset(); d3d.reset();
        closeWindow(hwnd);
        return res(ST_FAIL, "%s%s; filters: %s", setup.c_str(), m.c_str(), chain.c_str());
    };
    if (FAILED(hr)) return fail("render " + hrs(hr));
    std::string renderNote = hr != S_OK ? "render=" + hrs(hr) + " " : "";
    if (rend && !inputConnected(rend)) return fail(std::string("graph did not use ") + rendName(rk));
    CP<IVideoWindow> vw;
    if (c.video && !dc && !ap && SUCCEEDED(g->QueryInterface(IID_IVideoWindow, PPV(vw)))) {
        if (SUCCEEDED(vw->put_Owner((OAHWND)hwnd))) {
            vw->put_WindowStyle(WS_CHILD | WS_CLIPSIBLINGS | WS_CLIPCHILDREN);
            vw->SetWindowPosition(0, 0, W, H);
        }
    }
    CP<IMediaControl> mc; CP<IMediaEventEx> ev;
    g->QueryInterface(IID_IMediaControl, PPV(mc)); g->QueryInterface(IID_IMediaEventEx, PPV(ev));
    double t0 = nowMs();
    hr = mc->Run();
    // Majikoi resizes the movie window right after Run(), while the first frame is presented
    // (the window belongs to the graph's window thread): that deadlocked the graph.
    HRESULT moveHr = S_OK;
    if (moveAfterRun && vw) moveHr = vw->SetWindowPosition(13, 0, W - 26, H);
    if (FAILED(hr)) return fail("Run " + hrs(hr));
    GraphEvents ge;
    bool sampled = false;
    int ir = -1, ig = -1, ib = -1; HRESULT ihr = E_NOTIMPL; std::string imgInfo;
    std::string scr = "";
    double limit = c.seconds * 1000 + 10000;
    while (!ge.complete && !ge.error && nowMs() - t0 < limit) {
        drainEvents(ev, ge);
        if (c.video && !sampled && nowMs() - t0 > c.seconds * 500) {
            sampled = true;
            if (dc) {
                BITMAPINFOHEADER bih = {}; bih.biSize = sizeof bih; BYTE* dib = NULL; DWORD cb = 0; LONGLONG ts = 0;
                ihr = dc->GetCurrentImage(&bih, &dib, &cb, &ts);
                if (SUCCEEDED(ihr) && dib) {
                    dibCenter(&bih, dib, ir, ig, ib);
                    imgInfo = fmt("img %ldx%ld %ubpp comp=%lu size=%lu ", bih.biWidth, bih.biHeight, bih.biBitCount, bih.biCompression, cb);
                    CoTaskMemFree(dib);
                }
            } else if (!ap) currentImage(g, ir, ig, ib, ihr);
            scr = screenInfo(hwnd);
        }
        pump(5);
    }
    double el = nowMs() - t0;
    // Renderer statistics
    std::string stats; long dropped = 0, drawn = 0;
    {
        CP<IQualProp> qp;
        if (rend) rend->QueryInterface(IID_IQualProp, PPV(qp));
        else for (IBaseFilter* f : filtersOf(g)) { if (!qp) f->QueryInterface(IID_IQualProp, PPV(qp)); f->Release(); }
        if (qp) {
            int fd = 0, fdr = 0, afr = 0, jit = 0;
            qp->get_FramesDrawn(&fd); qp->get_FramesDroppedInRenderer(&fdr); qp->get_AvgFrameRate(&afr); qp->get_Jitter(&jit);
            drawn = fd; dropped = fdr;
            stats = fmt("drawn=%d dropped=%d avgfps=%.1f jitter=%dms ", fd, fdr, afr / 100.0, jit);
        }
    }
    mc->Stop();
    if (vw) { vw->put_Visible(OAFALSE); vw->put_Owner((OAHWND)NULL); }
    std::string apInfo;
    int ar = -1, ag = -1, ab = -1; bool apFmtBad = false; LONG presents = 0;
    if (ap) {
        presents = ap->presents; ar = ap->r; ag = ap->g; ab = ap->b;
        apFmtBad = ap->texture && ap->surfFmt != D3DFMT_UNKNOWN && !isRgb(ap->surfFmt);
        apInfo = fmt("alloc=%s %lux%lu flags=0x%lx fmt=%s surface=%s presents=%ld frame=%s(%s)%s ", hrs(ap->allocHr).c_str(), ap->w, ap->h,
                     ap->flags, fmtName(ap->allocFmt), fmtName(ap->surfFmt), presents, rgbStr(ar, ag, ab).c_str(), judgeColor(ar, ag, ab),
                     FAILED(ap->readHr) ? (" read=" + hrs(ap->readHr)).c_str() : "");
    }
    vw.reset(); dc.reset(); rend.reset(); ev.reset(); mc.reset(); g.reset();
    if (ap) ap->Release();
    dev.reset(); d3d.reset();
    closeWindow(hwnd);

    std::string img = c.video && !ap ? (SUCCEEDED(ihr) ? fmt("image=%s(%s) ", rgbStr(ir, ig, ib).c_str(), judgeColor(ir, ig, ib)) : fmt("image=n/a(%s) ", hrs(ihr).c_str())) : "";
    if (!colorOk(ir, ig, ib)) img += imgInfo;
    if (moveAfterRun) setup += "move-after-Run=" + hrs(moveHr) + " ";
    std::string msg = fmt("%s%s%s%splayed %.1fs of %.1fs %s%s%sfilters: %s", setup.c_str(), renderNote.c_str(), apInfo.c_str(), stats.c_str(),
                          el / 1000, c.seconds, img.c_str(), scr.c_str(), ge.text.empty() ? "" : (" events: " + ge.text).c_str(), chain.c_str());
    if (ge.error) return res(ST_FAIL, "graph error; %s", msg.c_str());
    if (!ge.complete) return res(ST_FAIL, "never finished (stuck/black); %s", msg.c_str());
    if (ap && (presents == 0 || apFmtBad || strcmp(judgeColor(ar, ag, ab), "ok")))
        return res(ST_FAIL, "%s%s", apFmtBad ? "texture surface is not RGB (game samples it as RGB -> garbage/black) " : presents == 0 ? "no frames presented " : "wrong frame colour ", msg.c_str());
    if (c.video && !ap && SUCCEEDED(ihr) && strcmp(judgeColor(ir, ig, ib), "ok")) return res(ST_FAIL, "wrong picture; %s", msg.c_str());
    bool slow = el > c.seconds * 1000 + 1500;
    bool drops = drawn + dropped > 0 && dropped * 5 > drawn + dropped;
    return res(slow || drops ? ST_WARN : ST_PASS, "%s%s", slow ? "slow (stutter/late end) " : drops ? "many dropped frames " : "", msg.c_str());
}

void registerDirectShowTests() {
    for (int i = 0; i < NCLIPS; i++) {
        const Clip& c = CLIPS[i];
        if (strstr(c.file, "adpcm.wav") || strstr(c.file, "tone_pcm")) continue;
        addTest(("ds.decode." + std::string(c.file)).c_str(), "any engine playing this format via DirectShow", 50000, [&c] { return dsDecode(c); });
    }
    struct { const char* file; Renderer r; const char* used; } plays[] = {
        {"wmv2_wma.wmv", R_DEFAULT, "RenderFile-based players"},
        {"mpeg1_mp2.mpg", R_DEFAULT, "older engines (MPEG-1 movies)"},
        {"mpeg2_mp2.mpg", R_DEFAULT, "MPEG-2 movies"},
        {"h264_aac.mp4", R_DEFAULT, "MP4 movies via DirectShow"},
        {"xvid_mp3.avi", R_DEFAULT, "AVI movies"},
        {"mjpeg_pcm.avi", R_DEFAULT, "AVI movies"},
        {"cinepak_pcm.avi", R_DEFAULT, "very old VNs"},
        {"msvideo1_adpcm.avi", R_DEFAULT, "very old VNs"},
        {"theora_vorbis.ogv", R_DEFAULT, "OGV movies"},
        {"tone.mp3", R_DEFAULT, "BGM via DirectShow"},
        {"tone.wma", R_DEFAULT, "BGM via DirectShow"},
        {"tone.ogg", R_DEFAULT, "BGM via DirectShow (needs Ogg filters on Windows)"},
        {"wmv2_wma.wmv", R_VR, "old Video Renderer"},
        {"mpeg1_mp2.mpg", R_VR, "old Video Renderer"},
        {"wmv2_wma.wmv", R_VMR7, "VMR7 players"},
        {"mpeg1_mp2.mpg", R_VMR7, "VMR7 players"},
        {"wmv2_wma.wmv", R_ASF_VMR7, "White Album 2 and other WMV players"},
        {"wmv2_wma.wmv", R_VMR9, "VMR9 windowed players"},
        {"mpeg1_mp2.mpg", R_VMR9, "VMR9 windowed players"},
        {"h264_aac.mp4", R_VMR9, "VMR9 windowed players"},
        {"wmv2_wma.wmv", R_VMR9_RL_MIX, "KiriKiri krmovie (Sabbat of the Witch etc.)"},
        {"mpeg1_mp2.mpg", R_VMR9_RL_MIX, "KiriKiri krmovie"},
        {"h264_aac.mp4", R_VMR9_RL_MIX, "KiriKiri krmovie"},
        {"wmv2_wma.wmv", R_VMR9_RL, "custom D3D9 movie players"},
        {"h264_aac.mp4", R_VMR9_RL, "custom D3D9 movie players"},
        {"wmv2_wma.wmv", R_EVR, "EVR players"},
        {"h264_aac.mp4", R_EVR, "EVR players"},
        {"h264_1080p.mp4", R_VMR9_RL_MIX, "1080p movies (performance)"},
        {"wmv2_1080p.wmv", R_VMR9, "1080p WMV movies (performance)"},
    };
    static const char* shortName[] = {"default", "vr", "vmr7", "vmr9", "evr", "asf_vmr7", "vmr9_renderless", "vmr9_renderless_mix"};
    for (auto& p : plays) {
        const Clip& c = clip(p.file);
        Renderer r = p.r;
        addTest(fmt("ds.play.%s.%s", shortName[r], p.file).c_str(), p.used, (DWORD)(c.seconds * 1000) + 25000, [&c, r] { return dsPlay(c, r); });
    }
    for (const char* f : {"mpeg1_mp2.mpg", "wmv2_wma.wmv"}) {
        const Clip& c = clip(f);
        addTest(fmt("ds.play.default_move_after_run.%s", f).c_str(), "games resizing the movie window after Run (Majikoi)",
                (DWORD)(c.seconds * 1000) + 25000, [&c] { return dsPlay(c, R_DEFAULT, true); });
    }
}
