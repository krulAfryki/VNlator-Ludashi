#define COBJMACROS
#include "w2.h"
#include <d3d9.h>
/* Direct3D 9 full screen and back: the messages and window styles a game sees from the runtime. */
static HWND h;
static IDirect3DDevice9 *dev;
static void state(const char *label)
{
    RECT r, c;
    pump(300);
    GetWindowRect(h, &r); GetClientRect(h, &c);
    flushlog(label);
    P(" screen=%dx%d rect=%ld,%ld,%ld,%ld client=%ldx%ld style=%08lx ex=%08lx fg=%d tcl=%08lx", GetSystemMetrics(SM_CXSCREEN),
      GetSystemMetrics(SM_CYSCREEN), r.left, r.top, r.right, r.bottom, c.right, c.bottom, GetWindowLongA(h, GWL_STYLE),
      GetWindowLongA(h, GWL_EXSTYLE), GetForegroundWindow() == h, dev ? IDirect3DDevice9_TestCooperativeLevel(dev) : 0);
}

int main(void)
{
    IDirect3D9 *d3d = Direct3DCreate9(D3D_SDK_VERSION);
    D3DPRESENT_PARAMETERS pp = {0};
    HRESULT hr;
    if (!d3d) { P("no d3d9"); return 0; }
    h = mkwin("w2d9", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 30, 30, 640, 480, NULL);
    setname(0, h, "A"); SetForegroundWindow(h); pump(300);
    logging = 1;
    pp.Windowed = FALSE; pp.BackBufferWidth = 800; pp.BackBufferHeight = 600; pp.BackBufferFormat = D3DFMT_X8R8G8B8;
    pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.hDeviceWindow = h;
    hr = IDirect3D9_CreateDevice(d3d, 0, D3DDEVTYPE_HAL, h, D3DCREATE_SOFTWARE_VERTEXPROCESSING, &pp, &dev);
    P("create fullscreen=%08lx", hr); state("fullscreen");
    if (FAILED(hr)) return 0;
    P("present=%08lx", IDirect3DDevice9_Present(dev, NULL, NULL, NULL, NULL));
    ShowWindow(h, SW_MINIMIZE); state("minimize");
    P("present=%08lx", IDirect3DDevice9_Present(dev, NULL, NULL, NULL, NULL));
    ShowWindow(h, SW_RESTORE); SetForegroundWindow(h); state("restore");
    P("present=%08lx", IDirect3DDevice9_Present(dev, NULL, NULL, NULL, NULL));
    pp.Windowed = TRUE; pp.BackBufferWidth = 640; pp.BackBufferHeight = 480; pp.BackBufferFormat = D3DFMT_UNKNOWN;
    P("reset windowed=%08lx", IDirect3DDevice9_Reset(dev, &pp)); state("windowed");
    pp.Windowed = FALSE; pp.BackBufferWidth = 800; pp.BackBufferHeight = 600; pp.BackBufferFormat = D3DFMT_X8R8G8B8;
    P("reset fullscreen=%08lx", IDirect3DDevice9_Reset(dev, &pp)); state("fullscreen2");
    IDirect3DDevice9_Release(dev); dev = NULL; state("released");
    return 0;
}
