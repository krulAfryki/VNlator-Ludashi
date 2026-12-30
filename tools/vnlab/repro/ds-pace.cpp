// Latency of a movie in DirectShow with the default video renderer, as engines use it: RenderFile, Run to
// the first frame, a seek to the next frame, and the gap of a loop (EC_COMPLETE, SetPositions(0)).
// Times are ms from QueryPerformanceCounter. A new frame is a change of IBasicVideo::GetCurrentImage (Wine
// has no IQualProp on its renderers), polled every 1 ms, so the clip has to move.
//   ds-pace.exe <movie> [vmr9]     "vmr9": add a VMR9 (windowed) before RenderFile
//   i686-w64-mingw32-g++ -O1 -static -o ds-pace.exe ds-pace.cpp -lole32 -loleaut32 -lstrmiids -luuid
#include <windows.h>
#include <dshow.h>
#include <cstdio>
#include <cstring>

static double now() { LARGE_INTEGER f, c; QueryPerformanceFrequency(&f); QueryPerformanceCounter(&c); return c.QuadPart * 1000.0 / f.QuadPart; }
#define CHECK(x) do { HRESULT hr_ = (x); if (FAILED(hr_)) { printf("FAIL %s %#lx\n", #x, hr_); ExitProcess(1); } } while (0)
static const GUID kVMR9 = {0x51b4abf3, 0x748f, 0x4e3b, {0xa2, 0x76, 0xc8, 0x28, 0x33, 0x0e, 0x92, 0x6a}};

// {1bd0ecb0-f8e2-11ce-aac6-0020af0b99a3}, declared here because not every SDK has it
struct QualProp : IUnknown
{
    virtual HRESULT STDMETHODCALLTYPE get_FramesDroppedInRenderer(int *) = 0;
    virtual HRESULT STDMETHODCALLTYPE get_FramesDrawn(int *) = 0;
};
static const GUID kQualProp = {0x1bd0ecb0, 0xf8e2, 0x11ce, {0xaa, 0xc6, 0x00, 0x20, 0xaf, 0x0b, 0x99, 0xa3}};
static QualProp *qual;     // Windows: its renderers count the frames they draw; GetCurrentImage fails while running
static IBasicVideo *video;
static IMediaEvent *events;
static int drawn;

static void messages() { MSG m; while (PeekMessageA(&m, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&m); }
static int frames()
{
    static unsigned char image[4 << 20];
    static unsigned int hash, count;
    long size = sizeof(image);
    int n;
    if (qual && SUCCEEDED(qual->get_FramesDrawn(&n))) return n;
    if (SUCCEEDED(video->GetCurrentImage(&size, (long *)image)))
    {
        unsigned int h = 2166136261u;
        for (long i = 40; i < size; i += 61) h = (h ^ image[i]) * 16777619u;
        if (h != hash) { hash = h; ++count; }
    }
    return count;
}

// Time until the frame count changes, or -1.
static double wait_frame(double from, DWORD limit)
{
    int before = frames();
    while (now() - from < limit) { messages(); if (frames() != before) return now() - from; Sleep(1); }
    return -1;
}

static double wait_complete(DWORD limit, int *count, double *last_frame)
{
    double start = now(); int before = frames();
    *count = 0; *last_frame = start;
    while (now() - start < limit)
    {
        long code; LONG_PTR a, b;
        messages();
        if (frames() != before) { before = frames(); ++*count; *last_frame = now(); }
        while (events->GetEvent(&code, &a, &b, 0) == S_OK)
        {
            events->FreeEventParams(code, a, b);
            if (code == EC_COMPLETE) return now();
        }
        Sleep(1);
    }
    return -1;
}

int main(int argc, char **argv)
{
    WCHAR name[MAX_PATH];
    IGraphBuilder *graph; IMediaControl *control; IMediaSeeking *seeking; IBaseFilter *filter;
    LONGLONG zero = 0, middle, duration = 0;
    double t, last, end, gap;
    int n;

    setvbuf(stdout, NULL, _IONBF, 0);
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, name, MAX_PATH);
    CoInitialize(NULL);
    t = now();
    CHECK(CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&graph));
    if (argc > 2 && !strcmp(argv[2], "vmr9"))
    {
        CHECK(CoCreateInstance(kVMR9, NULL, CLSCTX_INPROC_SERVER, IID_IBaseFilter, (void **)&filter));
        CHECK(graph->AddFilter(filter, L"VMR9"));
    }
    CHECK(graph->RenderFile(name, NULL));
    printf("renderfile %.0f\n", now() - t);
    CHECK(graph->QueryInterface(IID_IMediaControl, (void **)&control));
    CHECK(graph->QueryInterface(IID_IMediaSeeking, (void **)&seeking));
    CHECK(graph->QueryInterface(IID_IMediaEvent, (void **)&events));
    CHECK(graph->QueryInterface(IID_IBasicVideo, (void **)&video));
    seeking->GetDuration(&duration);
    IEnumFilters *all; IBaseFilter *one;
    CHECK(graph->EnumFilters(&all));
    while (!qual && all->Next(1, &one, NULL) == S_OK) one->QueryInterface(kQualProp, (void **)&qual);
    printf("counts frames by %s\n", qual ? "IQualProp" : "GetCurrentImage");

    t = now();
    CHECK(control->Run());
    printf("run-returns %.0f\n", now() - t);
    printf("run-to-frame %.0f\n", wait_frame(t, 10000));
    end = wait_complete(30000, &n, &last);
    printf("first-play %.0f frames %d\n", end < 0 ? -1 : end - t, n);
    for (int i = 0; i < 4; ++i)
    {
        gap = now() - last;
        t = now();
        CHECK(seeking->SetPositions(&zero, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning));
        double call = now() - t, first = wait_frame(t, 10000);
        printf("loop%d: last-frame-to-complete %.0f seek-returns %.0f complete-to-frame %.0f\n", i + 1, gap, call, first);
        end = wait_complete(30000, &n, &last);
        printf("loop%d: play %.0f frames %d\n", i + 1, end < 0 ? -1 : end - t, n);
        if (end < 0) break;
    }
    // Seeks while running, into the middle.
    CHECK(seeking->SetPositions(&zero, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning));
    for (int i = 0; i < 4; ++i)
    {
        DWORD start = GetTickCount();
        while (GetTickCount() - start < 1000) { messages(); Sleep(5); }
        middle = duration * (i & 1 ? 1 : 2) / 4;
        t = now();
        CHECK(seeking->SetPositions(&middle, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning));
        double call = now() - t;
        printf("seek%d: returns %.0f to-frame %.0f\n", i + 1, call, wait_frame(t, 10000));
    }
    t = now();
    control->Stop();
    printf("stop %.0f\n", now() - t);
    TerminateProcess(GetCurrentProcess(), 0);
}
