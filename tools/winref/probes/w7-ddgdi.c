/* Does GDI drawing on a window survive when it directly follows a DirectDraw update of the primary (text over
 * a picture, common in old games)? Every case: update the primary (Blt, BltFast, Unlock or Flip), draw a green
 * box and text with GDI at once, wait, read the screen.
 *   "kept" = the GDI drawing is still there, "shown" = the DirectDraw update is visible next to it.
 * usage: w7-ddgdi.exe [trials per case, default 20] [dc-kind filter: kept|fresh|paint|screen]
 *   i686-w64-mingw32-gcc -O2 w7-ddgdi.c -lddraw -lgdi32 -ldxguid -static */
#define COBJMACROS
#define INITGUID
#include <windows.h>
#include <ddraw.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

enum { BLT, BLTFAST, UNLOCK, FLIP, METHODS };
enum { KEPT, FRESH, PAINT, SCREEN, KINDS };
static const char *const method_names[] = { "Blt    ", "BltFast", "Unlock ", "Flip   " };
static const char *const kind_names[] = { "kept", "fresh", "paint", "screen" };

static HWND wnd;
static HDC kept_dc;
static IDirectDraw7 *dd;
static IDirectDrawSurface7 *primary, *back, *sys;
static IDirectDrawClipper *clip;
static int bpp;

static LRESULT WINAPI proc(HWND w, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_PAINT) { ValidateRect(w, NULL); return 0; }
    if (m == WM_ERASEBKGND) return 1;
    return DefWindowProcA(w, m, wp, lp);
}

static void pump(void) { MSG m; while (PeekMessageA(&m, 0, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageA(&m); } }

/* red or blue in the current format */
static DWORD value(int red)
{
    if (bpp == 8) return red ? 2 : 1;
    if (bpp == 16) return red ? 0xf800 : 0x001f;
    return red ? 0xff0000 : 0x0000ff;
}

static HRESULT update(int method, int red)
{
    RECT r = {40, 40, 360, 220};
    DDBLTFX fx = { sizeof(fx) };
    HRESULT hr;

    fx.dwFillColor = value(red);
    if (method == BLT || method == BLTFAST)
    {
        if (FAILED(hr = IDirectDrawSurface7_Blt(sys, &r, NULL, NULL, DDBLT_COLORFILL | DDBLT_WAIT, &fx))) return hr;
        if (method == BLTFAST) return IDirectDrawSurface7_BltFast(primary, r.left, r.top, sys, &r, DDBLTFAST_WAIT);
        return IDirectDrawSurface7_Blt(primary, &r, sys, &r, DDBLT_WAIT, NULL);
    }
    else
    {
        IDirectDrawSurface7 *s = method == FLIP ? back : primary;
        DDSURFACEDESC2 d = { sizeof(d) };
        int x, y;

        if (FAILED(hr = IDirectDrawSurface7_Lock(s, &r, &d, DDLOCK_WAIT, NULL))) return hr;
        for (y = 0; y < r.bottom - r.top; y++)
        {
            BYTE *p = (BYTE *)d.lpSurface + y * d.lPitch;
            for (x = 0; x < r.right - r.left; x++)
            {
                if (bpp == 8) p[x] = value(red);
                else if (bpp == 16) ((WORD *)p)[x] = value(red);
                else ((DWORD *)p)[x] = value(red);
            }
        }
        if (FAILED(hr = IDirectDrawSurface7_Unlock(s, &r))) return hr;
        if (method == FLIP) return IDirectDrawSurface7_Flip(primary, NULL, DDFLIP_WAIT);
        return DD_OK;
    }
}

static void gdi_draw(HDC dc)
{
    RECT r = {100, 100, 260, 130};
    HBRUSH b = CreateSolidBrush(RGB(0, 255, 0));
    FillRect(dc, &r, b);
    DeleteObject(b);
    SetBkMode(dc, TRANSPARENT);
    SetTextColor(dc, RGB(255, 255, 255));
    TextOutA(dc, 104, 110, "text over the picture", 21);
}

static COLORREF screen_pixel(int x, int y)
{
    HDC dc = GetDC(NULL);
    COLORREF c = GetPixel(dc, x, y);
    ReleaseDC(NULL, dc);
    return c;
}

static void run_case(int full, int method, int kind, int trials)
{
    int t, kept = 0, shown = 0;
    HRESULT hr = DD_OK;

    for (t = 0; t < trials; t++)
    {
        RECT inv = {100, 100, 260, 130};
        COLORREF c;
        PAINTSTRUCT ps;
        HDC dc;
        int red = t & 1;

        Sleep(30); pump();
        if (FAILED(hr = update(method, red))) break;
        switch (kind)
        {
            case KEPT: gdi_draw(kept_dc); break;
            case FRESH: dc = GetDC(wnd); gdi_draw(dc); ReleaseDC(wnd, dc); break;
            case PAINT: InvalidateRect(wnd, &inv, FALSE); dc = BeginPaint(wnd, &ps); gdi_draw(dc); EndPaint(wnd, &ps); break;
            default: dc = GetDC(NULL); gdi_draw(dc); ReleaseDC(NULL, dc); break;
        }
        GdiFlush();
        Sleep(80); pump();
        c = screen_pixel(101, 101);
        if (GetGValue(c) > 200 && GetRValue(c) < 60 && GetBValue(c) < 60) kept++;
        c = screen_pixel(50, 50);
        if (red ? GetRValue(c) > 200 && GetBValue(c) < 60 : GetBValue(c) > 200 && GetRValue(c) < 60) shown++;
    }
    printf("%-8s %2d  %s %-6s ", full ? "full" : "windowed", bpp, method_names[method], kind_names[kind]);
    if (FAILED(hr)) printf("hr=%08lx\n", hr);
    else printf("kept %2d/%d shown %2d/%d\n", kept, trials, shown, trials);
    fflush(stdout);
}

static HRESULT setup(int full)
{
    DDSURFACEDESC2 d = { sizeof(d) };
    HRESULT hr;

    if (FAILED(hr = DirectDrawCreateEx(NULL, (void **)&dd, &IID_IDirectDraw7, NULL))) return hr;
    if (FAILED(hr = IDirectDraw7_SetCooperativeLevel(dd, wnd, full ? DDSCL_EXCLUSIVE | DDSCL_FULLSCREEN : DDSCL_NORMAL))) return hr;
    if (full && FAILED(hr = IDirectDraw7_SetDisplayMode(dd, 640, 480, bpp, 0, 0))) return hr;
    pump();
    d.dwFlags = DDSD_CAPS; d.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE;
    if (full) { d.dwFlags |= DDSD_BACKBUFFERCOUNT; d.dwBackBufferCount = 1; d.ddsCaps.dwCaps |= DDSCAPS_FLIP | DDSCAPS_COMPLEX; }
    if (FAILED(hr = IDirectDraw7_CreateSurface(dd, &d, &primary, NULL))) return hr;
    if (full)
    {
        DDSCAPS2 caps = { DDSCAPS_BACKBUFFER };
        if (FAILED(hr = IDirectDrawSurface7_GetAttachedSurface(primary, &caps, &back))) return hr;
    }
    else
    {
        IDirectDraw7_CreateClipper(dd, 0, &clip, NULL); IDirectDrawClipper_SetHWnd(clip, 0, wnd);
        IDirectDrawSurface7_SetClipper(primary, clip);
    }
    memset(&d, 0, sizeof(d)); d.dwSize = sizeof(d);
    d.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT; d.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY;
    d.dwWidth = 640; d.dwHeight = 480;
    if (FAILED(hr = IDirectDraw7_CreateSurface(dd, &d, &sys, NULL))) return hr;
    if (bpp == 8)
    {
        static IDirectDrawPalette *pal;
        PALETTEENTRY e[256];
        memset(e, 0, sizeof(e));
        e[1].peBlue = 255; e[2].peRed = 255; e[252].peGreen = 255;
        e[255].peRed = e[255].peGreen = e[255].peBlue = 255;
        IDirectDraw7_CreatePalette(dd, DDPCAPS_8BIT | DDPCAPS_ALLOW256, e, &pal, NULL);
        IDirectDrawSurface7_SetPalette(primary, pal);
    }
    return DD_OK;
}

static void teardown(void)
{
    if (sys) IDirectDrawSurface7_Release(sys);
    if (primary) IDirectDrawSurface7_Release(primary);
    if (clip) IDirectDrawClipper_Release(clip);
    if (dd) { IDirectDraw7_RestoreDisplayMode(dd); IDirectDraw7_Release(dd); }
    sys = primary = back = NULL; clip = NULL; dd = NULL;
}

int main(int argc, char **argv)
{
    static const int depths[] = { 0, 8, 16, 32 }; /* 0: windowed, in the desktop's depth */
    int trials = argc > 1 ? atoi(argv[1]) : 20, i, method, kind;
    WNDCLASSA wc = {0};

    /* A kind other than "kept" alone: no DC is held and the window has no DC of its own. */
    int hold = argc <= 2 || !strcmp(argv[2], "kept");

    wc.style = hold ? CS_OWNDC : 0; wc.lpfnWndProc = proc; wc.lpszClassName = "ddgdi"; wc.hInstance = GetModuleHandleA(NULL);
    RegisterClassA(&wc);
    for (i = 0; i < 4; i++)
    {
        int full = depths[i] != 0;
        HDC screen = GetDC(NULL);
        HRESULT hr;

        bpp = full ? depths[i] : GetDeviceCaps(screen, BITSPIXEL);
        ReleaseDC(NULL, screen);
        wnd = CreateWindowExA(WS_EX_TOPMOST, "ddgdi", "ddgdi", WS_POPUP | WS_VISIBLE, 0, 0, 640, 480,
                NULL, NULL, wc.hInstance, NULL);
        SetForegroundWindow(wnd); pump();
        kept_dc = hold ? GetDC(wnd) : NULL;
        if (FAILED(hr = setup(full)))
            printf("%s %d: setup hr=%08lx\n", full ? "full" : "windowed", bpp, hr);
        else
        {
            Sleep(500); pump();
            for (method = 0; method < METHODS; method++)
            {
                if (!full && (method == BLTFAST || method == FLIP)) continue;
                for (kind = 0; kind < KINDS; kind++)
                {
                    if (argc > 2 && strcmp(argv[2], kind_names[kind])) continue;
                    run_case(full, method, kind, trials);
                }
            }
        }
        teardown();
        DestroyWindow(wnd); pump();
    }
    return 0;
}
