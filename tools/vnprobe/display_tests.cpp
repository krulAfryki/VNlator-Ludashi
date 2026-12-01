// Display mode changes and exclusive fullscreen: run last because they change the screen.
// Many VNs start fullscreen at 800x600 / 1024x768 / 1280x720, older ones at 640x480 16-bit.
#include "common.h"
#include <d3d9.h>
#include <ddraw.h>
#include <set>

static Result modes() {
    std::set<std::pair<DWORD, DWORD>> sizes; std::set<DWORD> depths;
    DEVMODEA dm = {}; dm.dmSize = sizeof dm;
    for (DWORD i = 0; EnumDisplaySettingsA(NULL, i, &dm); i++) { sizes.insert({dm.dmPelsWidth, dm.dmPelsHeight}); depths.insert(dm.dmBitsPerPel); }
    std::string list;
    for (auto& s : sizes) list += fmt("%lux%lu ", s.first, s.second);
    std::string d; for (DWORD b : depths) d += fmt("%lu ", b);
    std::string missing;
    for (auto want : {std::make_pair(640ul, 480ul), {800ul, 600ul}, {1024ul, 768ul}, {1280ul, 720ul}})
        if (!sizes.count({want.first, want.second})) missing += fmt("%lux%lu ", want.first, want.second);
    return res(missing.empty() ? ST_PASS : ST_WARN, "%d sizes, depths %s| %s%s", (int)sizes.size(), d.c_str(), list.c_str(),
               missing.empty() ? "" : ("| missing: " + missing).c_str());
}

static Result changeMode(DWORD w, DWORD h, DWORD bpp) {
    int ow = GetSystemMetrics(SM_CXSCREEN), oh = GetSystemMetrics(SM_CYSCREEN);
    DEVMODEA dm = {}; dm.dmSize = sizeof dm; dm.dmPelsWidth = w; dm.dmPelsHeight = h; dm.dmFields = DM_PELSWIDTH | DM_PELSHEIGHT;
    if (bpp) { dm.dmBitsPerPel = bpp; dm.dmFields |= DM_BITSPERPEL; }
    LONG r = ChangeDisplaySettingsA(&dm, CDS_FULLSCREEN);
    pump(400);
    int nw = GetSystemMetrics(SM_CXSCREEN), nh = GetSystemMetrics(SM_CYSCREEN);
    HDC dc = GetDC(NULL); int nb = GetDeviceCaps(dc, BITSPIXEL); ReleaseDC(NULL, dc);
    LONG back = ChangeDisplaySettingsA(NULL, 0);
    pump(400);
    int rw = GetSystemMetrics(SM_CXSCREEN), rh = GetSystemMetrics(SM_CYSCREEN);
    bool ok = r == DISP_CHANGE_SUCCESSFUL && (DWORD)nw == w && (DWORD)nh == h;
    bool restored = rw == ow && rh == oh;
    return res(ok && restored ? ST_PASS : ST_FAIL, "change=%ld -> %dx%d %dbpp; restore=%ld -> %dx%d (was %dx%d)", r, nw, nh, nb, back, rw, rh, ow, oh);
}

static Result d3d9Fullscreen() {
    int ow = GetSystemMetrics(SM_CXSCREEN), oh = GetSystemMetrics(SM_CYSCREEN);
    HWND h = CreateWindowA("VNprobeWnd", "VNprobe fullscreen", WS_POPUP | WS_VISIBLE, 0, 0, 800, 600, NULL, NULL, GetModuleHandleW(NULL), NULL);
    pump(50);
    CP<IDirect3D9> d3d(Direct3DCreate9(D3D_SDK_VERSION));
    D3DPRESENT_PARAMETERS pp = {};
    pp.Windowed = FALSE; pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.BackBufferWidth = 800; pp.BackBufferHeight = 600;
    pp.BackBufferFormat = D3DFMT_X8R8G8B8; pp.BackBufferCount = 1; pp.hDeviceWindow = h; pp.FullScreen_RefreshRateInHz = 0;
    pp.PresentationInterval = D3DPRESENT_INTERVAL_ONE;
    CP<IDirect3DDevice9> dev;
    HRESULT hr = d3d->CreateDevice(0, D3DDEVTYPE_HAL, h, D3DCREATE_HARDWARE_VERTEXPROCESSING, &pp, &dev);
    int n = 0; double t0 = nowMs(); HRESULT pr = S_OK;
    int sw = GetSystemMetrics(SM_CXSCREEN), sh = GetSystemMetrics(SM_CYSCREEN);
    if (SUCCEEDED(hr)) {
        while (nowMs() - t0 < 1000) {
            dev->Clear(0, NULL, D3DCLEAR_TARGET, D3DCOLOR_XRGB(EXP_R, EXP_G, EXP_B), 1, 0);
            if (FAILED(pr = dev->Present(NULL, NULL, NULL, NULL))) break;
            n++;
            MSG m; while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&m);
        }
    }
    double fps = n * 1000.0 / (nowMs() - t0);
    // Alt-tab style: Reset back to windowed.
    HRESULT rw = E_FAIL;
    if (dev) { pp.Windowed = TRUE; pp.FullScreen_RefreshRateInHz = 0; rw = dev->Reset(&pp); }
    dev.reset(); d3d.reset();
    DestroyWindow(h); pump(400);
    int rw2 = GetSystemMetrics(SM_CXSCREEN), rh2 = GetSystemMetrics(SM_CYSCREEN);
    Status st = FAILED(hr) || FAILED(pr) ? ST_FAIL : (rw2 != ow || rh2 != oh) ? ST_FAIL : FAILED(rw) ? ST_WARN : ST_PASS;
    return res(st, "create=%s screen in fullscreen=%dx%d present=%s %.0f fps; reset to windowed=%s; after=%dx%d (was %dx%d)",
               hrs(hr).c_str(), sw, sh, hrs(pr).c_str(), fps, hrs(rw).c_str(), rw2, rh2, ow, oh);
}

static Result ddrawExclusive(DWORD bpp) {
    typedef HRESULT (WINAPI *PCreate)(GUID*, LPVOID*, REFIID, IUnknown*);
    HMODULE m = LoadLibraryA("ddraw.dll");
    PCreate create = m ? (PCreate)GetProcAddress(m, "DirectDrawCreateEx") : NULL;
    if (!create) return res(ST_FAIL, "no DirectDrawCreateEx");
    int ow = GetSystemMetrics(SM_CXSCREEN), oh = GetSystemMetrics(SM_CYSCREEN);
    HWND h = CreateWindowA("VNprobeWnd", "VNprobe ddraw", WS_POPUP | WS_VISIBLE, 0, 0, 640, 480, NULL, NULL, GetModuleHandleW(NULL), NULL);
    pump(50);
    CP<IDirectDraw7> dd;
    HRESULT hr = create(NULL, PPV(dd), IID_IDirectDraw7, NULL);
    HRESULT coop = E_FAIL, mode = E_FAIL, prim = E_FAIL, flip = E_FAIL, pal = S_OK;
    if (SUCCEEDED(hr)) coop = dd->SetCooperativeLevel(h, DDSCL_EXCLUSIVE | DDSCL_FULLSCREEN);
    if (SUCCEEDED(coop)) mode = dd->SetDisplayMode(640, 480, bpp, 0, 0);
    if (SUCCEEDED(mode)) {
        DDSURFACEDESC2 sd = {}; sd.dwSize = sizeof sd; sd.dwFlags = DDSD_CAPS | DDSD_BACKBUFFERCOUNT;
        sd.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE | DDSCAPS_FLIP | DDSCAPS_COMPLEX; sd.dwBackBufferCount = 1;
        CP<IDirectDrawSurface7> ps;
        prim = dd->CreateSurface(&sd, &ps, NULL);
        if (SUCCEEDED(prim) && bpp == 8) {
            PALETTEENTRY e[256]; for (int i = 0; i < 256; i++) e[i] = {(BYTE)i, (BYTE)(255 - i), (BYTE)(i / 2), 0};
            CP<IDirectDrawPalette> p;
            pal = dd->CreatePalette(DDPCAPS_8BIT | DDPCAPS_ALLOW256, e, &p, NULL);
            if (SUCCEEDED(pal)) pal = ps->SetPalette(p);
        }
        if (SUCCEEDED(prim)) for (int i = 0; i < 10; i++) if (FAILED(flip = ps->Flip(NULL, DDFLIP_WAIT))) break;
        ps.reset();
        dd->RestoreDisplayMode();
    }
    if (dd) dd->SetCooperativeLevel(h, DDSCL_NORMAL);
    dd.reset();
    DestroyWindow(h); pump(400);
    int rw = GetSystemMetrics(SM_CXSCREEN), rh = GetSystemMetrics(SM_CYSCREEN);
    Status st = FAILED(hr) || FAILED(coop) || FAILED(mode) || FAILED(prim) || FAILED(flip) || FAILED(pal) ? ST_FAIL : (rw != ow || rh != oh) ? ST_FAIL : ST_PASS;
    return res(st, "640x480x%lu: coop=%s mode=%s flip chain=%s flips=%s%s after=%dx%d (was %dx%d)", bpp, hrs(coop).c_str(), hrs(mode).c_str(),
               hrs(prim).c_str(), hrs(flip).c_str(), bpp == 8 ? (" palette=" + hrs(pal)).c_str() : "", rw, rh, ow, oh);
}

void registerDisplayModeTests() {
    addTest("display.modes", "fullscreen VNs", 10000, modes);
    addTest("display.change.800x600", "fullscreen VNs at 800x600", 15000, [] { return changeMode(800, 600, 0); });
    addTest("display.change.1280x720", "fullscreen VNs at 1280x720", 15000, [] { return changeMode(1280, 720, 0); });
    addTest("display.change.640x480x16", "old 16-bit VNs", 15000, [] { return changeMode(640, 480, 16); });
    addTest("display.d3d9_fullscreen", "D3D9 fullscreen VNs", 20000, d3d9Fullscreen);
    addTest("display.ddraw_exclusive_16", "old DirectDraw VNs", 20000, [] { return ddrawExclusive(16); });
    addTest("display.ddraw_exclusive_8", "old 256-colour VNs", 20000, [] { return ddrawExclusive(8); });
}
