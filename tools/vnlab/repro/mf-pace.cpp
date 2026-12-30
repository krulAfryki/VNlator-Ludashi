// Timing of a movie played by the Media Foundation session with the EVR: start delay, each frame against
// the presentation clock, end delay, seek and replay. Times are ms from QueryPerformanceCounter.
//   mf-pace.exe <movie> [mode]     no mode: play to the end. Otherwise, 2 s after the start:
//     seek        Start() at 1 s, and after the end Start() at 0 again
//     pause       Pause, 1 s later resume
//     seek-pause  Start() at 1 s and Pause at once, 1 s later resume
//     seek-stop   Start() at 1 s and Stop at once, then Start() at 0
//     seek-seek   Start() at 6 s, 3 s and 1 s at once
//     paused-seek Pause, Start() at 1 s while paused
//     loop        three plays, Start() at 0 after each end
// The last line says whether MESessionEnded came within 30 s and how many frames were drawn after the
// last call.
//   i686-w64-mingw32-g++ -O1 -static -o mf-pace.exe mf-pace.cpp -lmf -lmfplat -lmfuuid -lstrmiids -luuid -lole32 -lgdi32
#include <windows.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mferror.h>
#include <evr.h>
#include <strmif.h>
#include <control.h>
#include <amvideo.h>
#include <cstdio>
#include <cstring>

static double now() { LARGE_INTEGER f, c; QueryPerformanceFrequency(&f); QueryPerformanceCounter(&c); return c.QuadPart * 1000.0 / f.QuadPart; }
#define CHECK(x) do { HRESULT hr_ = (x); if (FAILED(hr_)) { printf("FAIL %s %#lx\n", #x, hr_); ExitProcess(1); } } while (0)
static const GUID kQualProp = {0x1bd0ecb0, 0xf8e2, 0x11ce, {0xaa, 0xc6, 0x00, 0x20, 0xaf, 0x0b, 0x99, 0xa3}};

static IMFMediaSession *session;
static IMFPresentationClock *pclock;
static IQualProp *qual;
static double t0;
static int drawn_last;

// Pump messages and session events for up to ms; returns when event `want` arrives (its time) or -1.
static double pump(DWORD ms, MediaEventType want, bool log_frames)
{
    double end = now() + ms;
    while (now() < end)
    {
        MSG msg;
        while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
        int d = 0;
        if (qual && SUCCEEDED(qual->get_FramesDrawn(&d)) && d != drawn_last)
        {
            MFTIME c = -1;
            if (pclock) pclock->GetTime(&c);
            if (log_frames) printf("frame %d wall %.0f clock %.0f\n", d, now() - t0, c / 10000.0);
            drawn_last = d;
        }
        static double tick;
        if (log_frames && pclock && now() - tick >= 500)
        {
            MFTIME c = -1;
            pclock->GetTime(&c);
            printf("tick wall %.0f clock %.0f\n", now() - t0, c / 10000.0);
            tick = now();
        }
        IMFMediaEvent *e = NULL;
        if (SUCCEEDED(session->GetEvent(MF_EVENT_FLAG_NO_WAIT, &e)))
        {
            MediaEventType t; HRESULT st; MFTIME c = -1;
            e->GetType(&t); e->GetStatus(&st);
            if (pclock) pclock->GetTime(&c);
            if (t != MESessionNotifyPresentationTime && t != MESessionCapabilitiesChanged)
                printf("event %lu wall %.0f clock %.0f status %#lx\n", t, now() - t0, c / 10000.0, st);
            if (t == MESessionTopologyStatus)
            {
                UINT32 s = 0; e->GetUINT32(MF_EVENT_TOPOLOGY_STATUS, &s);
                e->Release();
                if (s == MF_TOPOSTATUS_READY && want == MESessionTopologyStatus) return now();
                continue;
            }
            e->Release();
            if (t == want) return now();
            continue;
        }
        Sleep(1);
    }
    return -1;
}

int main(int argc, char **argv)
{
    WCHAR name[MAX_PATH];
    IMFSourceResolver *resolver; IUnknown *unk; IMFMediaSource *source; IMFPresentationDescriptor *pd; IMFTopology *topo;
    IMFVideoDisplayControl *display = NULL; IMFClock *clock; MF_OBJECT_TYPE type; DWORD n;
    const char *mode = argc > 2 ? argv[2] : "";
    bool seek = !strcmp(mode, "seek");

    setvbuf(stdout, NULL, _IOFBF, 1 << 16);
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, name, MAX_PATH);
    CoInitialize(NULL); CHECK(MFStartup(MF_VERSION, MFSTARTUP_FULL));
    WNDCLASSA wc = {0}; wc.lpfnWndProc = DefWindowProcA; wc.lpszClassName = "pace"; RegisterClassA(&wc);
    HWND window = CreateWindowA("pace", "pace", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 0, 660, 400, NULL, NULL, NULL, NULL);

    t0 = now();
    CHECK(MFCreateMediaSession(NULL, &session));
    CHECK(MFCreateSourceResolver(&resolver));
    CHECK(resolver->CreateObjectFromURL(name, MF_RESOLUTION_MEDIASOURCE, NULL, &type, &unk));
    CHECK(unk->QueryInterface(IID_IMFMediaSource, (void **)&source));
    printf("resolved wall %.0f\n", now() - t0);
    CHECK(source->CreatePresentationDescriptor(&pd));
    CHECK(MFCreateTopology(&topo));
    pd->GetStreamDescriptorCount(&n);
    for (DWORD i = 0; i < n; ++i)
    {
        BOOL selected; IMFStreamDescriptor *sd; IMFMediaTypeHandler *handler; GUID major; IMFActivate *activate;
        IMFTopologyNode *src, *sink;
        pd->GetStreamDescriptorByIndex(i, &selected, &sd);
        if (!selected) continue;
        sd->GetMediaTypeHandler(&handler); handler->GetMajorType(&major);
        if (major == MFMediaType_Video) CHECK(MFCreateVideoRendererActivate(window, &activate));
        else CHECK(MFCreateAudioRendererActivate(&activate));
        MFCreateTopologyNode(MF_TOPOLOGY_SOURCESTREAM_NODE, &src);
        src->SetUnknown(MF_TOPONODE_SOURCE, source); src->SetUnknown(MF_TOPONODE_PRESENTATION_DESCRIPTOR, pd);
        src->SetUnknown(MF_TOPONODE_STREAM_DESCRIPTOR, sd); topo->AddNode(src);
        MFCreateTopologyNode(MF_TOPOLOGY_OUTPUT_NODE, &sink);
        sink->SetObject(activate); sink->SetUINT32(MF_TOPONODE_STREAMID, 0);
        topo->AddNode(sink); src->ConnectOutput(0, sink, 0);
    }
    CHECK(session->SetTopology(0, topo));
    pump(10000, MESessionTopologyStatus, false);
    printf("ready wall %.0f\n", now() - t0);
    CHECK(session->GetClock(&clock)); CHECK(clock->QueryInterface(IID_IMFPresentationClock, (void **)&pclock));
    if (SUCCEEDED(MFGetService(session, MR_VIDEO_RENDER_SERVICE, __uuidof(IMFVideoDisplayControl), (void **)&display)))
    {
        RECT r = {0, 0, 640, 360};
        display->SetVideoPosition(NULL, &r);
        display->QueryInterface(kQualProp, (void **)&qual);
    }
    PROPVARIANT v; PropVariantInit(&v);
    t0 = now();
    CHECK(session->Start(&GUID_NULL, &v));
    printf("start-called wall %.0f\n", now() - t0);
    auto go = [&](int seconds) {
        PROPVARIANT p; PropVariantInit(&p);
        if (seconds >= 0) { p.vt = VT_I8; p.hVal.QuadPart = seconds * 10000000LL; }
        printf("seek-call wall %.0f at %d\n", now() - t0, seconds);
        CHECK(session->Start(&GUID_NULL, &p));
    };
    if (mode[0] && strcmp(mode, "loop"))
    {
        pump(2000, 0, true);
        if (seek) go(1);
        else if (!strcmp(mode, "pause")) { CHECK(session->Pause()); pump(1000, 0, true); go(-1); }
        else if (!strcmp(mode, "seek-pause")) { go(1); CHECK(session->Pause()); pump(1000, 0, true); go(-1); }
        else if (!strcmp(mode, "seek-stop")) { go(1); CHECK(session->Stop()); go(0); }
        else if (!strcmp(mode, "seek-seek")) { go(6); go(3); go(1); }
        else if (!strcmp(mode, "paused-seek")) { CHECK(session->Pause()); pump(500, 0, true); go(1); }
        if (seek) pump(1500, 0, true);
    }
    int before = drawn_last;
    double ended = pump(30000, MESessionEnded, true);
    int dropped = 0;
    if (qual) qual->get_FramesDroppedInRenderer(&dropped);
    printf("ended wall %.0f dropped %d\n", ended < 0 ? -1 : ended - t0, dropped);
    printf("result %s ended %s frames_after %d\n", mode, ended < 0 ? "NO" : "yes", drawn_last - before);
    if (seek)
    {
        go(0);
        pump(1500, 0, true);
    }
    for (int i = 2; !strcmp(mode, "loop") && i <= 3; ++i)
    {
        /* drain MEEndOfPresentation and friends of the previous round first */
        pump(200, 0, true);
        before = drawn_last;
        go(0);
        ended = pump(30000, MESessionEnded, true);
        printf("result loop%d ended %s frames_after %d\n", i, ended < 0 ? "NO" : "yes", drawn_last - before);
    }
    fflush(stdout);
    TerminateProcess(GetCurrentProcess(), 0);
}
