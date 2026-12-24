// Movie playback as engines do it, from a file or from memory (archives): a source filter with an
// IAsyncReader output pin, like the ones engines write for packed movies.
//   media-src.exe <movie> <file|null|none|SUBTYPE> [default|vmr9wl|vmr7wl|evr] [loops]
// With STRESS=n in the environment: n random Run/Pause/Stop/seek/window calls, then play to the end.
// SUBTYPE: mpeg1 | avi | asf | wave. The movie must be red on top and blue at the bottom.
//   i686-w64-mingw32-g++ -O1 -static -o media-src.exe media-src.cpp -lstrmiids -lmfuuid -lole32 -loleaut32 -luuid -lgdi32
#include <windows.h>
#define NO_DSHOW_STRSAFE
#include <initguid.h>
#include <dshow.h>
#include <d3d9.h>
#include <vmr9.h>
#include <evr.h>
#include <mfidl.h>
#include <cstdio>

DEFINE_GUID(CLSID_EVR_, 0xfa10746c, 0x9b63, 0x4b6c, 0xbc, 0x49, 0xfc, 0x30, 0x0e, 0xa5, 0xf2, 0x56);

static BYTE *file_data;
static LONG file_size;

struct source;
struct reader : IAsyncReader
{
    source *src; IMediaSample *queue[64]; DWORD_PTR user[64]; int head, tail; bool flushing;
    CRITICAL_SECTION cs; HANDLE event;
    HRESULT WINAPI QueryInterface(REFIID, void **) override;
    ULONG WINAPI AddRef() override { return 2; }
    ULONG WINAPI Release() override { return 1; }
    HRESULT WINAPI RequestAllocator(IMemAllocator *preferred, ALLOCATOR_PROPERTIES *props, IMemAllocator **out) override
    {
        ALLOCATOR_PROPERTIES actual;
        if (preferred) { preferred->AddRef(); *out = preferred; }
        else CoCreateInstance(CLSID_MemoryAllocator, NULL, CLSCTX_INPROC_SERVER, IID_IMemAllocator, (void **)out);
        return (*out)->SetProperties(props, &actual);
    }
    HRESULT WINAPI Request(IMediaSample *sample, DWORD_PTR cookie) override
    {
        EnterCriticalSection(&cs);
        if (flushing) { LeaveCriticalSection(&cs); return VFW_E_WRONG_STATE; }
        queue[tail] = sample; user[tail] = cookie; tail = (tail + 1) % 64;
        SetEvent(event);
        LeaveCriticalSection(&cs);
        return S_OK;
    }
    HRESULT WINAPI WaitForNext(DWORD timeout, IMediaSample **sample, DWORD_PTR *cookie) override
    {
        *sample = NULL;
        for (;;)
        {
            EnterCriticalSection(&cs);
            if (head != tail)
            {
                *sample = queue[head]; *cookie = user[head]; head = (head + 1) % 64;
                LeaveCriticalSection(&cs);
                return flushing ? VFW_E_WRONG_STATE : SyncReadAligned(*sample);
            }
            bool f = flushing;
            LeaveCriticalSection(&cs);
            if (f) return VFW_E_WRONG_STATE;
            if (WaitForSingleObject(event, timeout) == WAIT_TIMEOUT) return VFW_E_TIMEOUT;
        }
    }
    HRESULT WINAPI SyncReadAligned(IMediaSample *sample) override
    {
        REFERENCE_TIME start, stop; BYTE *data; LONG len; HRESULT hr = S_OK;
        sample->GetTime(&start, &stop); sample->GetPointer(&data);
        LONGLONG pos = start / 10000000; len = (LONG)((stop - start) / 10000000);
        if (pos + len > file_size) { len = pos > file_size ? 0 : file_size - (LONG)pos; hr = S_FALSE; }
        memcpy(data, file_data + pos, len);
        sample->SetActualDataLength(len);
        return hr;
    }
    HRESULT WINAPI SyncRead(LONGLONG pos, LONG len, BYTE *buffer) override
    {
        HRESULT hr = S_OK;
        if (pos + len > file_size) { len = pos > file_size ? 0 : file_size - (LONG)pos; hr = S_FALSE; }
        memcpy(buffer, file_data + pos, len);
        return hr;
    }
    HRESULT WINAPI Length(LONGLONG *total, LONGLONG *available) override { *total = *available = file_size; return S_OK; }
    HRESULT WINAPI BeginFlush() override { EnterCriticalSection(&cs); flushing = true; SetEvent(event); LeaveCriticalSection(&cs); return S_OK; }
    HRESULT WINAPI EndFlush() override { EnterCriticalSection(&cs); flushing = false; LeaveCriticalSection(&cs); return S_OK; }
};

struct source : IBaseFilter, IPin
{
    reader rd; AM_MEDIA_TYPE mt; IFilterGraph *graph; IPin *peer; FILTER_STATE state;
    HRESULT WINAPI QueryInterface(REFIID iid, void **out) override
    {
        if (iid == IID_IUnknown || iid == IID_IBaseFilter || iid == IID_IMediaFilter || iid == IID_IPersist) *out = (IBaseFilter *)this;
        else if (iid == IID_IPin) *out = (IPin *)this;
        else if (iid == IID_IAsyncReader) *out = &rd;
        else { *out = NULL; return E_NOINTERFACE; }
        return S_OK;
    }
    ULONG WINAPI AddRef() override { return 2; }
    ULONG WINAPI Release() override { return 1; }
    HRESULT WINAPI GetClassID(CLSID *c) override { *c = CLSID_NULL; return S_OK; }
    HRESULT WINAPI Stop() override { state = State_Stopped; return S_OK; }
    HRESULT WINAPI Pause() override { state = State_Paused; return S_OK; }
    HRESULT WINAPI Run(REFERENCE_TIME) override { state = State_Running; return S_OK; }
    HRESULT WINAPI GetState(DWORD, FILTER_STATE *s) override { *s = state; return S_OK; }
    HRESULT WINAPI SetSyncSource(IReferenceClock *) override { return S_OK; }
    HRESULT WINAPI GetSyncSource(IReferenceClock **c) override { *c = NULL; return S_OK; }
    HRESULT WINAPI EnumPins(IEnumPins **out) override;
    HRESULT WINAPI FindPin(LPCWSTR, IPin **p) override { *p = this; return S_OK; }
    HRESULT WINAPI QueryFilterInfo(FILTER_INFO *info) override
    {
        wcscpy(info->achName, L"memory source"); info->pGraph = graph; if (graph) graph->AddRef(); return S_OK;
    }
    HRESULT WINAPI JoinFilterGraph(IFilterGraph *g, LPCWSTR) override { graph = g; return S_OK; }
    HRESULT WINAPI QueryVendorInfo(LPWSTR *) override { return E_NOTIMPL; }
    HRESULT WINAPI Connect(IPin *other, const AM_MEDIA_TYPE *req) override
    {
        if (peer) return VFW_E_ALREADY_CONNECTED;
        if (req && req->majortype != GUID_NULL && req->majortype != mt.majortype) return VFW_E_TYPE_NOT_ACCEPTED;
        if (req && req->subtype != GUID_NULL && req->subtype != mt.subtype) return VFW_E_TYPE_NOT_ACCEPTED;
        HRESULT hr = other->ReceiveConnection((IPin *)this, &mt);
        if (hr == S_OK) { peer = other; other->AddRef(); }
        return hr;
    }
    HRESULT WINAPI ReceiveConnection(IPin *, const AM_MEDIA_TYPE *) override { return E_UNEXPECTED; }
    HRESULT WINAPI Disconnect() override { if (!peer) return S_FALSE; peer->Release(); peer = NULL; return S_OK; }
    HRESULT WINAPI ConnectedTo(IPin **p) override { *p = peer; if (!peer) return VFW_E_NOT_CONNECTED; peer->AddRef(); return S_OK; }
    HRESULT WINAPI ConnectionMediaType(AM_MEDIA_TYPE *out) override
    {
        if (!peer) { memset(out, 0, sizeof(*out)); return VFW_E_NOT_CONNECTED; }
        *out = mt; return S_OK;
    }
    HRESULT WINAPI QueryPinInfo(PIN_INFO *info) override
    {
        info->pFilter = (IBaseFilter *)this; info->dir = PINDIR_OUTPUT; wcscpy(info->achName, L"Output"); return S_OK;
    }
    HRESULT WINAPI QueryDirection(PIN_DIRECTION *d) override { *d = PINDIR_OUTPUT; return S_OK; }
    HRESULT WINAPI QueryId(LPWSTR *id) override { *id = (LPWSTR)CoTaskMemAlloc(16); wcscpy(*id, L"Output"); return S_OK; }
    HRESULT WINAPI QueryAccept(const AM_MEDIA_TYPE *m) override { return m->majortype == mt.majortype ? S_OK : S_FALSE; }
    HRESULT WINAPI EnumMediaTypes(IEnumMediaTypes **out) override;
    HRESULT WINAPI QueryInternalConnections(IPin **, ULONG *) override { return E_NOTIMPL; }
    HRESULT WINAPI EndOfStream() override { return E_UNEXPECTED; }
    HRESULT WINAPI BeginFlush() override { return E_UNEXPECTED; }
    HRESULT WINAPI EndFlush() override { return E_UNEXPECTED; }
    HRESULT WINAPI NewSegment(REFERENCE_TIME, REFERENCE_TIME, double) override { return S_OK; }
};

HRESULT WINAPI reader::QueryInterface(REFIID iid, void **out) { return src->QueryInterface(iid, out); }

struct enum_pins : IEnumPins
{
    source *src; int i; LONG ref;
    HRESULT WINAPI QueryInterface(REFIID, void **out) override { *out = this; AddRef(); return S_OK; }
    ULONG WINAPI AddRef() override { return ++ref; }
    ULONG WINAPI Release() override { return --ref; }
    HRESULT WINAPI Next(ULONG n, IPin **pins, ULONG *got) override
    {
        ULONG c = 0;
        if (n && !i) { pins[0] = (IPin *)src; c = 1; i = 1; }
        if (got) *got = c;
        return c == n ? S_OK : S_FALSE;
    }
    HRESULT WINAPI Skip(ULONG n) override { i += n; return S_OK; }
    HRESULT WINAPI Reset() override { i = 0; return S_OK; }
    HRESULT WINAPI Clone(IEnumPins **) override { return E_NOTIMPL; }
};

struct enum_types : IEnumMediaTypes
{
    source *src; int i; LONG ref;
    HRESULT WINAPI QueryInterface(REFIID, void **out) override { *out = this; AddRef(); return S_OK; }
    ULONG WINAPI AddRef() override { return ++ref; }
    ULONG WINAPI Release() override { return --ref; }
    HRESULT WINAPI Next(ULONG n, AM_MEDIA_TYPE **types, ULONG *got) override
    {
        ULONG c = 0;
        if (n && !i)
        {
            types[0] = (AM_MEDIA_TYPE *)CoTaskMemAlloc(sizeof(AM_MEDIA_TYPE));
            *types[0] = src->mt; c = 1; i = 1;
        }
        if (got) *got = c;
        return c == n ? S_OK : S_FALSE;
    }
    HRESULT WINAPI Skip(ULONG n) override { i += n; return S_OK; }
    HRESULT WINAPI Reset() override { i = 0; return S_OK; }
    HRESULT WINAPI Clone(IEnumMediaTypes **) override { return E_NOTIMPL; }
};

HRESULT WINAPI source::EnumPins(IEnumPins **out) { enum_pins *e = new enum_pins; e->src = this; e->i = 0; e->ref = 1; *out = e; return S_OK; }
HRESULT WINAPI source::EnumMediaTypes(IEnumMediaTypes **out) { enum_types *e = new enum_types; e->src = this; e->i = 0; e->ref = 1; *out = e; return S_OK; }

static source src;

static void list_filters(IGraphBuilder *g)
{
    IEnumFilters *e; IBaseFilter *f; FILTER_INFO info;
    g->EnumFilters(&e);
    while (e->Next(1, &f, NULL) == S_OK) { f->QueryFilterInfo(&info); printf(" [%ls]", info.achName); f->Release(); if (info.pGraph) info.pGraph->Release(); }
    e->Release();
}

/* 1 = red on top and blue below, 0 = something else */
static int judge(const BYTE *dib)
{
    const BITMAPINFOHEADER *h = (const BITMAPINFOHEADER *)dib;
    if (h->biBitCount != 32 && h->biBitCount != 24) { printf(" bpp %u", h->biBitCount); return 0; }
    int bpp = h->biBitCount / 8, w = h->biWidth, height = abs((int)h->biHeight), pitch = (w * bpp + 3) & ~3;
    const BYTE *bits = dib + h->biSize;
    const BYTE *top = bits + (h->biHeight > 0 ? height - 1 - height / 4 : height / 4) * pitch + w / 2 * bpp;
    const BYTE *bottom = bits + (h->biHeight > 0 ? height / 4 : height - 1 - height / 4) * pitch + w / 2 * bpp;
    printf(" %dx%d top %02x%02x%02x bottom %02x%02x%02x", w, height, top[2], top[1], top[0], bottom[2], bottom[1], bottom[0]);
    return top[2] > 180 && top[0] < 70 && bottom[0] > 180 && bottom[2] < 70;
}

static int failures;

/* Windowless VMR7: the video has to follow SetVideoPosition and the aspect ratio mode. */
static void check_position(HWND window, IVMRWindowlessControl *wl)
{
    RECT dst = {100, 50, 260, 170}, wide = {0, 0, 400, 100};
    HDC dc;

    auto pixel = [&](int x, int y, COLORREF expect, const char *what)
    {
        COLORREF c = GetPixel(dc, x, y);
        int ok = abs(GetRValue(c) - GetRValue(expect)) < 60 && abs(GetGValue(c) - GetGValue(expect)) < 60
                && abs(GetBValue(c) - GetBValue(expect)) < 60;
        printf("  %s (%d,%d) %06lx %s\n", what, x, y, c, ok ? "ok" : "FAIL");
        failures += !ok;
    };
    auto repaint = [&](const RECT *r)
    {
        HRESULT hr = wl->SetVideoPosition(NULL, (RECT *)r);
        dc = GetDC(window);
        FillRect(dc, &wide, (HBRUSH)GetStockObject(WHITE_BRUSH));
        RECT all = {0, 0, 400, 300};
        FillRect(dc, &all, (HBRUSH)GetStockObject(WHITE_BRUSH));
        HRESULT hr2 = wl->RepaintVideo(window, dc);
        GdiFlush();
        printf("  position %#lx repaint %#lx\n", hr, hr2);
        failures += hr != S_OK || hr2 != S_OK;
    };

    repaint(&dst);
    pixel(180, 80, RGB(255, 0, 0), "top");
    pixel(180, 140, RGB(0, 0, 255), "bottom");
    pixel(20, 20, RGB(255, 255, 255), "outside");
    pixel(300, 100, RGB(255, 255, 255), "outside");
    ReleaseDC(window, dc);

    HRESULT hr = wl->SetAspectRatioMode(VMR_ARMODE_LETTER_BOX);
    wl->SetBorderColor(RGB(0, 255, 0));
    printf("  letterbox %#lx\n", hr);
    failures += hr != S_OK;
    repaint(&wide);
    pixel(200, 25, RGB(255, 0, 0), "letterbox video");
    pixel(30, 50, RGB(0, 255, 0), "letterbox bar");
    pixel(370, 50, RGB(0, 255, 0), "letterbox bar");
    pixel(30, 150, RGB(255, 255, 255), "below");
    ReleaseDC(window, dc);
}

static void wait_end(IGraphBuilder *g, const char *what)
{
    IMediaEvent *ev; long code = 0; LONG_PTR a, b; DWORD start = GetTickCount();
    g->QueryInterface(IID_IMediaEvent, (void **)&ev);
    while (GetTickCount() - start < 12000)
    {
        if (ev->GetEvent(&code, &a, &b, 200) != S_OK) continue;
        ev->FreeEventParams(code, a, b);
        if (code == EC_COMPLETE || code == EC_ERRORABORT) break;
    }
    DWORD ms = GetTickCount() - start;
    printf("%s: event %ld after %lu ms%s\n", what, code, ms, code == EC_COMPLETE ? "" : "  FAIL");
    if (code != EC_COMPLETE) failures++;
    ev->Release();
}

int main(int argc, char **argv)
{
    if (argc < 3) return 2;
    const char *mode = argv[2], *renderer = argc > 3 ? argv[3] : "default";
    int loops = argc > 4 ? atoi(argv[4]) : 2;
    WCHAR name[MAX_PATH]; IGraphBuilder *g; IMediaControl *mc; IMediaSeeking *seek; IBasicVideo *bv;
    IBaseFilter *vmr = NULL; IVMRWindowlessControl9 *wl9 = NULL; IVMRWindowlessControl *wl7 = NULL;
    HRESULT hr; OAFilterState st;
    HWND movie_window = NULL;

    setvbuf(stdout, NULL, _IONBF, 0);
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, name, MAX_PATH);
    CoInitialize(NULL);
    CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&g);

    IMFVideoDisplayControl *evr_display = NULL;
    if (!strcmp(renderer, "evr"))
    {
        HWND window = CreateWindowA("static", "movie", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 0, 400, 300, 0, 0, 0, 0);
        RECT r = {0, 0, 320, 240};
        IMFGetService *service;
        CoCreateInstance(CLSID_EVR_, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, (void **)&vmr);
        g->AddFilter(vmr, L"EVR");
        vmr->QueryInterface(IID_IMFGetService, (void **)&service);
        service->GetService(MR_VIDEO_RENDER_SERVICE, IID_IMFVideoDisplayControl, (void **)&evr_display);
        evr_display->SetVideoWindow(window);
        evr_display->SetVideoPosition(NULL, &r);
    }
    else if (strcmp(renderer, "default"))
    {
        HWND window = movie_window = CreateWindowA("static", "movie", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 0, 400, 300, 0, 0, 0, 0);
        RECT r = {0, 0, 320, 240};
        bool nine = !strcmp(renderer, "vmr9wl");
        CoCreateInstance(nine ? CLSID_VideoMixingRenderer9 : CLSID_VideoMixingRenderer, NULL, CLSCTX_INPROC_SERVER,
                IID_IBaseFilter, (void **)&vmr);
        g->AddFilter(vmr, L"VMR");
        if (nine)
        {
            IVMRFilterConfig9 *config; vmr->QueryInterface(IID_IVMRFilterConfig9, (void **)&config);
            config->SetRenderingMode(VMR9Mode_Windowless);
            vmr->QueryInterface(IID_IVMRWindowlessControl9, (void **)&wl9);
            wl9->SetVideoClippingWindow(window); wl9->SetVideoPosition(NULL, &r);
        }
        else
        {
            IVMRFilterConfig *config; vmr->QueryInterface(IID_IVMRFilterConfig, (void **)&config);
            config->SetRenderingMode(VMRMode_Windowless);
            vmr->QueryInterface(IID_IVMRWindowlessControl, (void **)&wl7);
            wl7->SetVideoClippingWindow(window); wl7->SetVideoPosition(NULL, &r);
        }
    }

    if (!strcmp(mode, "file"))
        hr = g->RenderFile(name, NULL);
    else
    {
        HANDLE f = CreateFileW(name, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
        DWORD got;
        file_size = GetFileSize(f, NULL);
        file_data = (BYTE *)malloc(file_size);
        ReadFile(f, file_data, file_size, &got, NULL);
        src.rd.src = &src;
        InitializeCriticalSection(&src.rd.cs);
        src.rd.event = CreateEventA(NULL, FALSE, FALSE, NULL);
        src.mt.majortype = MEDIATYPE_Stream;
        src.mt.subtype = !strcmp(mode, "mpeg1") ? MEDIASUBTYPE_MPEG1System : !strcmp(mode, "avi") ? MEDIASUBTYPE_Avi
                : !strcmp(mode, "asf") ? MEDIASUBTYPE_Asf : !strcmp(mode, "wave") ? MEDIASUBTYPE_WAVE
                : !strcmp(mode, "none") ? MEDIASUBTYPE_None : GUID_NULL;
        src.mt.bFixedSizeSamples = TRUE;
        src.mt.lSampleSize = 1;
        g->AddFilter(&src, L"memory source");
        hr = g->Render(&src);
    }
    printf("%s %s %s: render %#lx:", argv[1], mode, renderer, hr); list_filters(g); printf("\n");
    if (FAILED(hr) || hr == VFW_S_PARTIAL_RENDER || hr == VFW_S_AUDIO_NOT_RENDERED || hr == VFW_S_VIDEO_NOT_RENDERED)
    {
        printf("FAIL render\n");
        TerminateProcess(GetCurrentProcess(), 1);
    }

    g->QueryInterface(IID_IMediaControl, (void **)&mc);
    g->QueryInterface(IID_IMediaSeeking, (void **)&seek);
    if (getenv("STRESS"))
    {
        LONGLONG length = 0;
        IVideoWindow *vw = NULL;
        g->QueryInterface(IID_IVideoWindow, (void **)&vw);
        seek->GetDuration(&length);
        srand(GetTickCount() ^ GetCurrentProcessId());
        for (int i = 0; i < atoi(getenv("STRESS")); ++i)
        {
            int op = rand() % 8, delay = rand() % 4 ? rand() % 60 : rand() % 400;
            LONGLONG pos = length * (rand() % 100) / 100;
            printf("%d:%d ", op, delay);
            switch (op)
            {
                case 0: case 1: mc->Run(); break;
                case 2: mc->Pause(); break;
                case 3: mc->Stop(); break;
                case 4: seek->SetPositions(&pos, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning); break;
                case 5: mc->GetState(100, &st); break;
                case 6: if (vw) vw->SetWindowPosition(rand() % 200, rand() % 200, 100 + rand() % 800, 100 + rand() % 600); break;
                case 7: if (vw) vw->put_Visible(rand() % 2 ? OATRUE : OAFALSE); break;
            }
            MSG msg;
            while (PeekMessageA(&msg, 0, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
            Sleep(delay);
        }
        printf("\n");
        LONGLONG pos = 0;
        mc->Stop();
        seek->SetPositions(&pos, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning);
        mc->Run();
        wait_end(g, "after stress");
        mc->Stop();
        if (vw) vw->Release();
        printf("releasing\n");
        printf("%s\n", failures ? "FAIL" : "PASS");
        TerminateProcess(GetCurrentProcess(), failures != 0);
    }
    LONGLONG duration = 0; seek->GetDuration(&duration);
    printf("duration %lld ms\n", duration / 10000);

    mc->Pause();
    hr = mc->GetState(5000, &st);
    Sleep(300);
    printf("paused %#lx:", hr);
    {
        BYTE *dib = NULL; LONG size = 0;
        if (evr_display)
        {
            /* twice: the second capture of a paused video has to work too */
            for (int i = 0; i < 2; ++i)
            {
                static BITMAPINFOHEADER header;
                BYTE *bits = NULL; DWORD bytes = 0; LONGLONG stamp;
                header.biSize = sizeof(header);
                hr = evr_display->GetCurrentImage(&header, &bits, &bytes, &stamp);
                printf(" capture %d hr %#lx", i + 1, hr);
                if (FAILED(hr)) break;
                dib = (BYTE *)CoTaskMemAlloc(sizeof(header) + bytes);
                memcpy(dib, &header, sizeof(header));
                memcpy(dib + sizeof(header), bits, bytes);
                CoTaskMemFree(bits);
            }
        }
        else if (wl9) hr = wl9->GetCurrentImage(&dib);
        else if (wl7) hr = wl7->GetCurrentImage(&dib);
        else
        {
            g->QueryInterface(IID_IBasicVideo, (void **)&bv);
            hr = bv->GetCurrentImage(&size, NULL);
            if (SUCCEEDED(hr)) { dib = (BYTE *)CoTaskMemAlloc(size); hr = bv->GetCurrentImage(&size, (long *)dib); }
        }
        printf(" image hr %#lx", hr);
        if (FAILED(hr) || !judge(dib)) { printf("  FAIL"); failures++; }
        printf("\n");
    }

    if (wl7 && getenv("CHECK"))
        check_position(movie_window, wl7);

    mc->Run();
    wait_end(g, "play");
    for (int i = 0; i < loops; ++i)
    {
        LONGLONG pos = 0;
        char what[32];
        hr = seek->SetPositions(&pos, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning);
        if (FAILED(hr)) { printf("seek %#lx  FAIL\n", hr); failures++; }
        sprintf(what, "loop %d", i + 1);
        wait_end(g, what);
    }
    mc->Stop();
    LONGLONG pos = duration / 2;
    seek->SetPositions(&pos, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning);
    mc->Run();
    wait_end(g, "half");
    mc->Stop();
    printf("%s\n", failures ? "FAIL" : "PASS");
    TerminateProcess(GetCurrentProcess(), failures != 0);
}
