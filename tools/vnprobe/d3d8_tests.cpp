// Direct3D 8 (older VNs). Separate file: d3d8.h and d3d9.h types clash.
#include "common.h"
#include <d3d8.h>

static Result d3d8() {
    typedef IDirect3D8* (WINAPI *PCreate)(UINT);
    HMODULE m = LoadLibraryA("d3d8.dll");
    PCreate create = m ? (PCreate)GetProcAddress(m, "Direct3DCreate8") : NULL;
    if (!create) return res(ST_FAIL, "d3d8.dll / Direct3DCreate8 missing");
    CP<IDirect3D8> d3d(create(D3D_SDK_VERSION));
    if (!d3d) return res(ST_FAIL, "Direct3DCreate8 returned NULL");
    D3DDISPLAYMODE mode; d3d->GetAdapterDisplayMode(0, &mode);
    HWND h = makeWindow("VNprobe D3D8", 320, 240);
    D3DPRESENT_PARAMETERS pp = {};
    pp.Windowed = TRUE; pp.SwapEffect = D3DSWAPEFFECT_COPY; pp.BackBufferFormat = mode.Format; pp.BackBufferWidth = 320; pp.BackBufferHeight = 240;
    pp.hDeviceWindow = h; pp.Flags = D3DPRESENTFLAG_LOCKABLE_BACKBUFFER;
    CP<IDirect3DDevice8> dev;
    HRESULT hr = d3d->CreateDevice(0, D3DDEVTYPE_HAL, h, D3DCREATE_SOFTWARE_VERTEXPROCESSING, &pp, &dev);
    if (FAILED(hr)) { closeWindow(h); return res(ST_FAIL, "CreateDevice %s", hrs(hr).c_str()); }
    dev->Clear(0, NULL, D3DCLEAR_TARGET, D3DCOLOR_XRGB(EXP_R, EXP_G, EXP_B), 1, 0);
    int r = -1, g = -1, b = -1;
    CP<IDirect3DSurface8> bb;
    if (SUCCEEDED(dev->GetBackBuffer(0, D3DBACKBUFFER_TYPE_MONO, &bb))) {
        D3DSURFACE_DESC d; bb->GetDesc(&d);
        D3DLOCKED_RECT lr;
        if (SUCCEEDED(bb->LockRect(&lr, NULL, D3DLOCK_READONLY))) {
            const BYTE* p = (const BYTE*)lr.pBits + 120 * lr.Pitch;
            if (d.Format == D3DFMT_X8R8G8B8 || d.Format == D3DFMT_A8R8G8B8) { p += 160 * 4; b = p[0]; g = p[1]; r = p[2]; }
            else if (d.Format == D3DFMT_R5G6B5) { WORD v = ((const WORD*)p)[160]; r = (v >> 11) * 255 / 31; g = ((v >> 5) & 63) * 255 / 63; b = (v & 31) * 255 / 31; }
            bb->UnlockRect();
        }
    }
    hr = dev->Present(NULL, NULL, NULL, NULL);
    pump(150);
    std::string scr = screenInfo(h);
    bb.reset(); dev.reset();
    closeWindow(h);
    const char* j = judgeColor(r, g, b);
    return res(strcmp(j, "ok") || FAILED(hr) ? ST_FAIL : ST_PASS, "display format %d, backbuffer read=%s(%s) present=%s %s",
               mode.Format, rgbStr(r, g, b).c_str(), j, hrs(hr).c_str(), scr.c_str());
}

void registerD3D8Tests() {
    addTest("d3d8.window", "older VNs (2002-2007 engines)", 15000, d3d8);
}
