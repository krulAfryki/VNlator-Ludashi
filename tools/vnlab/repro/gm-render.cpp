// Shows one paused movie frame through a chosen renderer, for a screenshot (windowless: at 200,100
// after a RepaintVideo; windowed: at 0,0).
//   i686-w64-mingw32-g++ -O1 -static gm-render.cpp -o gm-render.exe -lole32 -loleaut32 -lstrmiids -lmfuuid -luuid -lgdi32
//   gm-render.exe vmr9|vmr9wl|evr|def file
#include <initguid.h>
#include <windows.h>
#include <dshow.h>
#include <d3d9.h>
#include <vmr9.h>
#include <evr.h>
#include <cstdio>
DEFINE_GUID(C_VMR9, 0x51b4abf3,0x748f,0x4e3b,0xa2,0x76,0xc8,0x28,0x33,0x0e,0x92,0x6a);
DEFINE_GUID(C_EVR, 0xfa10746c,0x9b63,0x4b6c,0xbc,0x49,0xfc,0x30,0x0e,0xa5,0xf2,0x56);
DEFINE_GUID(S_RENDER, 0x1092a86c,0xab1a,0x459a,0xa3,0x36,0x83,0x1f,0xbc,0x4d,0x11,0xff);
static void pump(DWORD ms) { DWORD end = GetTickCount() + ms; MSG m; while (GetTickCount() < end) { while (PeekMessageW(&m, 0, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageW(&m); } Sleep(10); } }
int main(int argc, char **argv)
{
    const char *mode = argv[1]; WCHAR file[MAX_PATH]; MultiByteToWideChar(CP_ACP, 0, argv[2], -1, file, MAX_PATH); CoInitialize(NULL);
    IGraphBuilder *g; CoCreateInstance(CLSID_FilterGraph, NULL, 1, IID_IGraphBuilder, (void **)&g);
    WNDCLASSW wc = {}; wc.lpfnWndProc = DefWindowProcW; wc.lpszClassName = L"r"; wc.hbrBackground = (HBRUSH)GetStockObject(BLACK_BRUSH); RegisterClassW(&wc);
    HWND hwnd = CreateWindowW(L"r", L"r", WS_POPUP | WS_VISIBLE, 0, 0, 1600, 900, 0, 0, 0, 0); pump(300);
    IBaseFilter *f = NULL; IVMRWindowlessControl9 *wl = NULL; IMFVideoDisplayControl *dc = NULL; HRESULT hr = S_OK;
    if (strcmp(mode, "def")) {
        hr = CoCreateInstance(!strcmp(mode, "evr") ? C_EVR : C_VMR9, NULL, 1, IID_IBaseFilter, (void **)&f);
        g->AddFilter(f, L"renderer");
        if (!strcmp(mode, "vmr9wl")) { IVMRFilterConfig9 *cfg; f->QueryInterface(IID_IVMRFilterConfig9, (void **)&cfg); cfg->SetRenderingMode(VMR9Mode_Windowless);
            f->QueryInterface(IID_IVMRWindowlessControl9, (void **)&wl); wl->SetVideoClippingWindow(hwnd); }
        if (!strcmp(mode, "evr")) { IMFGetService *gs; f->QueryInterface(IID_IMFGetService, (void **)&gs); gs->GetService(S_RENDER, IID_IMFVideoDisplayControl, (void **)&dc); dc->SetVideoWindow(hwnd); }
    }
    hr = g->RenderFile(file, NULL); printf("render=%#lx ", hr);
    long w = 0, h = 0; IVideoWindow *vw = NULL; IBasicVideo *bv; g->QueryInterface(IID_IBasicVideo, (void **)&bv);
    if (wl) wl->GetNativeVideoSize(&w, &h, NULL, NULL); else if (dc) { SIZE s = {}, a; dc->GetNativeVideoSize(&s, &a); w = s.cx; h = s.cy; } else bv->GetVideoSize(&w, &h);
    RECT r = {200, 100, 200 + w, 100 + h};
    if (wl) wl->SetVideoPosition(NULL, &r); else if (dc) dc->SetVideoPosition(NULL, &r);
    else { g->QueryInterface(IID_IVideoWindow, (void **)&vw); vw->put_WindowStyle(WS_POPUP | WS_VISIBLE); vw->SetWindowPosition(0, 0, w, h); vw->put_AutoShow(OATRUE); }
    IMediaControl *mc; g->QueryInterface(IID_IMediaControl, (void **)&mc); mc->Run(); pump(1200); mc->Pause(); pump(300);
    if (vw) vw->SetWindowForeground(OATRUE); if (wl) { HDC dcx = GetDC(hwnd); wl->RepaintVideo(hwnd, dcx); ReleaseDC(hwnd, dcx); } if (dc) dc->RepaintVideo();
    IEnumFilters *e; g->EnumFilters(&e); IBaseFilter *x; while (e->Next(1, &x, NULL) == S_OK) { IEnumPins *ep; IPin *p; x->EnumPins(&ep); FILTER_INFO fi; x->QueryFilterInfo(&fi);
        while (ep->Next(1, &p, NULL) == S_OK) { AM_MEDIA_TYPE mt; PIN_DIRECTION d; p->QueryDirection(&d); if (d == PINDIR_INPUT && p->ConnectionMediaType(&mt) == S_OK && mt.majortype == MEDIATYPE_Video) printf("[%ls in %.4s/%08lx] ", fi.achName, (char *)&mt.subtype.Data1, mt.subtype.Data1); } }
    printf("size=%ldx%ld READY\n", w, h); fflush(stdout); pump(6000); TerminateProcess(GetCurrentProcess(), 0);
}
