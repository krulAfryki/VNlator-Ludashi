#define COBJMACROS
#include "w2.h"
#include <ddraw.h>
/* DirectDraw exclusive mode (RealLive, older KiriKiri, many 2000s games): messages, window changes, errors. */
static HWND h;
static void state(const char *label)
{
    RECT r; DEVMODEA dm = {0};
    dm.dmSize = sizeof(dm);
    pump(300);
    GetWindowRect(h, &r); EnumDisplaySettingsA(NULL, ENUM_CURRENT_SETTINGS, &dm);
    flushlog(label);
    P(" mode=%lux%lux%lu rect=%ld,%ld,%ld,%ld style=%08lx ex=%08lx fg=%d", dm.dmPelsWidth, dm.dmPelsHeight, dm.dmBitsPerPel,
      r.left, r.top, r.right, r.bottom, GetWindowLongA(h, GWL_STYLE), GetWindowLongA(h, GWL_EXSTYLE), GetForegroundWindow() == h);
}

int main(void)
{
    IDirectDraw7 *dd; IDirectDrawSurface7 *s = NULL; DDSURFACEDESC2 d = {0}; HRESULT hr;
    hr = DirectDrawCreateEx(NULL, (void **)&dd, &IID_IDirectDraw7, NULL);
    P("create=%08lx", hr);
    if (FAILED(hr)) return 0;
    h = mkwin("w2dd", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 30, 30, 640, 480, NULL);
    setname(0, h, "A"); SetForegroundWindow(h); pump(300);
    logging = 1;
    P("setdisplaymode before coop=%08lx", IDirectDraw7_SetDisplayMode(dd, 640, 480, 16, 0, 0));
    P("coop fullscreen=%08lx", IDirectDraw7_SetCooperativeLevel(dd, h, DDSCL_EXCLUSIVE | DDSCL_FULLSCREEN)); state("coop");
    P("setmode 800x600x16=%08lx", IDirectDraw7_SetDisplayMode(dd, 800, 600, 16, 0, 0)); state("mode");
    d.dwSize = sizeof(d); d.dwFlags = DDSD_CAPS | DDSD_BACKBUFFERCOUNT; d.dwBackBufferCount = 1;
    d.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE | DDSCAPS_FLIP | DDSCAPS_COMPLEX;
    hr = IDirectDraw7_CreateSurface(dd, &d, &s, NULL);
    P("primary flip=%08lx", hr); state("surface");
    if (s)
    {
        P("flip=%08lx", IDirectDrawSurface7_Flip(s, NULL, DDFLIP_WAIT));
        ShowWindow(h, SW_MINIMIZE); state("minimize");
        P("testcoop=%08lx islost=%08lx flip=%08lx", IDirectDraw7_TestCooperativeLevel(dd), IDirectDrawSurface7_IsLost(s), IDirectDrawSurface7_Flip(s, NULL, 0));
        ShowWindow(h, SW_RESTORE); SetForegroundWindow(h); state("restore");
        P("testcoop=%08lx islost=%08lx restore=%08lx", IDirectDraw7_TestCooperativeLevel(dd), IDirectDrawSurface7_IsLost(s), IDirectDrawSurface7_Restore(s));
        IDirectDrawSurface7_Release(s);
    }
    P("restoremode=%08lx", IDirectDraw7_RestoreDisplayMode(dd)); state("restoremode");
    P("coop normal=%08lx", IDirectDraw7_SetCooperativeLevel(dd, h, DDSCL_NORMAL)); state("normal");
    IDirectDraw7_Release(dd); state("released");
    return 0;
}
