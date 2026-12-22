// Plays a movie with DirectShow (default) or MFPlay ("mf") in a 320x240 window at the top left and
// prints the graph position against wall clock every 10 s. Build:
// i686-w64-mingw32-g++ -O2 -static -municode au-avplay.cpp -o au-avplay.exe -lstrmiids -lole32 -loleaut32 -lmfplay -lmfplat -lmf -lmfuuid
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <initguid.h>
#include <dshow.h>
#include <mfplay.h>
#include <cstdio>
#define CK(x) do { HRESULT h_ = (x); if (FAILED(h_)) { printf("FAIL %s %08lx\n", #x, h_); return 1; } } while (0)
static void pump(DWORD ms) { DWORD t = GetTickCount(); MSG m; do { while (PeekMessageW(&m, 0, 0, 0, 1)) DispatchMessageW(&m); Sleep(2); } while (GetTickCount() - t < ms); }
int wmain(int argc, wchar_t **argv) {
    setvbuf(stdout, 0, _IONBF, 0);
    CoInitialize(0);
    HWND w = CreateWindowW(L"static", L"av", WS_POPUP | WS_VISIBLE, 0, 0, 320, 240, 0, 0, 0, 0);
    LARGE_INTEGER f, t0, t; QueryPerformanceFrequency(&f);
    if (argc > 2) {
        IMFPMediaPlayer *p; CK(MFPCreateMediaPlayer(argv[1], TRUE, 0, 0, w, &p));
        QueryPerformanceCounter(&t0);
        for (int i = 0; i < 1900; i++) {
            pump(100); PROPVARIANT v; PropVariantInit(&v); p->GetPosition(MFP_POSITIONTYPE_100NS, &v); QueryPerformanceCounter(&t);
            MFP_MEDIAPLAYER_STATE st; p->GetState(&st);
            if (i % 100 == 99) printf("pos %.3f wall %.3f\n", v.hVal.QuadPart / 1e7, (t.QuadPart - t0.QuadPart) / (double)f.QuadPart);
            if (st == MFP_MEDIAPLAYER_STATE_STOPPED && i > 50) break;
        }
        return 0;
    }
    IGraphBuilder *g; CK(CoCreateInstance(CLSID_FilterGraph, 0, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&g));
    CK(g->RenderFile(argv[1], 0));
    IVideoWindow *vw; if (SUCCEEDED(g->QueryInterface(IID_IVideoWindow, (void **)&vw))) { vw->put_Owner((OAHWND)w); vw->put_WindowStyle(WS_CHILD); vw->SetWindowPosition(0, 0, 320, 240); }
    IMediaControl *mc; CK(g->QueryInterface(IID_IMediaControl, (void **)&mc));
    IMediaEvent *me; CK(g->QueryInterface(IID_IMediaEvent, (void **)&me));
    IMediaSeeking *ms; CK(g->QueryInterface(IID_IMediaSeeking, (void **)&ms));
    CK(mc->Run()); QueryPerformanceCounter(&t0);
    for (int i = 0; i < 2100; i++) {
        pump(100); long ev; LONG_PTR a, b; bool done = false;
        while (SUCCEEDED(me->GetEvent(&ev, &a, &b, 0))) { if (ev == EC_COMPLETE) done = true; me->FreeEventParams(ev, a, b); }
        LONGLONG pos = 0; ms->GetCurrentPosition(&pos); QueryPerformanceCounter(&t);
        if (i % 100 == 99 || done) printf("pos %.3f wall %.3f%s\n", pos / 1e7, (t.QuadPart - t0.QuadPart) / (double)f.QuadPart, done ? " EC_COMPLETE" : "");
        if (done) break;
    }
    mc->Stop();
    return 0;
}
