#define COBJMACROS
#include "w2.h"
#include <d3d9.h>
/* Does Windows invalidate a Direct3D window again after a game changed it from framed to full screen and painted
 * once? An engine (Yox ADV+++, MUSICA! trial) validates WM_PAINT while it starts and returns from it without
 * validating once its main loop runs, and renders only when the queue is empty: a late WM_PAINT stops it for ever.
 * Window calls in the order of that engine (from a Wine trace). "late" = WM_PAINT seen in the main loop: 0 and
 * idle of about 300 is good; a large "late" and idle 0 is the hang. */

static IDirect3D9 *d3d;
static IDirect3DDevice9 *dev;
static int in_loop, validate_in_loop, paints, late, erases;
static DWORD t0;

static void line(HWND h, const char *what)
{
    RECT u = {0, 0, 0, 0};
    BOOL any = GetUpdateRect(h, &u, FALSE);
    P("  %4lu %s%s update=%d %ld,%ld,%ld,%ld", GetTickCount() - t0, in_loop ? "loop " : "init ", what, any,
      u.left, u.top, u.right, u.bottom);
}

static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    switch (m) {
    case WM_PAINT:
        if (in_loop) late++;
        if (++paints <= 8) line(h, "WM_PAINT");
        if (in_loop && !validate_in_loop) return 0;
        break;
    case WM_ERASEBKGND:
        if (++erases <= 8) line(h, "WM_ERASEBKGND");
        break;
    case WM_WINDOWPOSCHANGED: {
        WINDOWPOS *p = (WINDOWPOS *)lp;
        char s[96];
        sprintf(s, "WM_WINDOWPOSCHANGED f=%x %d,%d %dx%d", p->flags, p->x, p->y, p->cx, p->cy);
        line(h, s);
        break;
    }
    case WM_SIZE: { char s[64]; sprintf(s, "WM_SIZE %d %dx%d", (int)wp, LOWORD(lp), HIWORD(lp)); line(h, s); break; }
    case WM_ACTIVATE: { char s[32]; sprintf(s, "WM_ACTIVATE %d", LOWORD(wp)); line(h, s); break; }
    }
    return DefWindowProcA(h, m, wp, lp);
}

/* returns the name of the device type that worked */
static const char *create_device(HWND h, int exclusive, int w, int hgt)
{
    static const struct { D3DDEVTYPE t; const char *n; } types[] =
        { { D3DDEVTYPE_HAL, "HAL" }, { D3DDEVTYPE_REF, "REF" }, { D3DDEVTYPE_NULLREF, "NULLREF" } };
    D3DPRESENT_PARAMETERS pp;
    D3DDISPLAYMODE mode;
    int i;
    if (!d3d) return "none";
    IDirect3D9_GetAdapterDisplayMode(d3d, 0, &mode);
    for (i = 0; i < 3; i++) {
        memset(&pp, 0, sizeof(pp));
        pp.Windowed = !exclusive; pp.BackBufferWidth = w; pp.BackBufferHeight = hgt;
        pp.BackBufferFormat = exclusive ? mode.Format : D3DFMT_UNKNOWN;
        pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.hDeviceWindow = h;
        if (SUCCEEDED(IDirect3D9_CreateDevice(d3d, 0, types[i].t, h, D3DCREATE_SOFTWARE_VERTEXPROCESSING, &pp, &dev)))
            return types[i].n;
    }
    dev = NULL;
    return "none";
}

static void frame(void)
{
    if (!dev) return;
    IDirect3DDevice9_Clear(dev, 0, NULL, D3DCLEAR_TARGET, 0xff2060a0, 1.0f, 0);
    IDirect3DDevice9_Present(dev, NULL, NULL, NULL, NULL);
}

static void drain(void)
{
    MSG msg;
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
}

enum { SAVED_FULLSCREEN, SWITCH_LATER, EXCLUSIVE, NO_DEVICE };

static void run(int scenario, int validate, const char *name)
{
    int W = GetSystemMetrics(SM_CXSCREEN), H = GetSystemMetrics(SM_CYSCREEN), idle = 0;
    DWORD style = WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX | WS_CLIPSIBLINGS, end;
    const char *type = "none";
    WNDCLASSA wc = {0};
    RECT r = {0, 0, W, H - 20};
    HWND h;
    MSG msg;

    in_loop = paints = late = erases = 0; validate_in_loop = validate; t0 = GetTickCount();
    P("== %s, %s in the main loop", name, validate ? "validates" : "does not validate");
    wc.lpfnWndProc = proc; wc.hInstance = GetModuleHandleA(NULL); wc.lpszClassName = "w2paint";
    wc.hCursor = LoadCursorA(NULL, (LPCSTR)IDC_ARROW); wc.hbrBackground = (HBRUSH)GetStockObject(BLACK_BRUSH);
    RegisterClassA(&wc);
    AdjustWindowRectEx(&r, style, FALSE, 0);
    h = CreateWindowExA(0, "w2paint", "w2paint", style, 0, 0, r.right - r.left, r.bottom - r.top, NULL, NULL, wc.hInstance, NULL);
    ShowWindow(h, SW_SHOWDEFAULT);
    SetForegroundWindow(h);
    UpdateWindow(h);
    SetWindowPos(h, HWND_NOTOPMOST, 0, 0, r.right - r.left, r.bottom - r.top, SWP_SHOWWINDOW);
    drain();
    if (scenario == SAVED_FULLSCREEN || scenario == SWITCH_LATER) type = create_device(h, 0, W, H);
    if (scenario == SWITCH_LATER) { frame(); Sleep(500); drain(); frame(); Sleep(500); drain(); line(h, "settled windowed"); }
    if (scenario == EXCLUSIVE) type = create_device(h, 1, W, H);
    else {
        SetWindowLongA(h, GWL_STYLE, WS_POPUP);
        SetWindowPos(h, HWND_TOP, 0, 0, W, H, SWP_SHOWWINDOW);
    }
    line(h, "after the switch");
    UpdateWindow(h);
    line(h, "after UpdateWindow");
    frame();
    Sleep(500); /* loading: nothing is pumped */
    line(h, "after loading");
    in_loop = 1; /* nothing is drained first: an invalidation that came late must reach the loop */
    end = GetTickCount() + 3000;
    while ((int)(end - GetTickCount()) > 0) {
        if (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
        else { frame(); idle++; Sleep(10); }
    }
    P("-> device=%s screen=%dx%d paints=%d late=%d erase=%d idle=%d", type, W, H, paints, late, erases, idle);
    in_loop = 0;
    if (dev) { IDirect3DDevice9_Release(dev); dev = NULL; }
    DestroyWindow(h);
    drain(); Sleep(500); drain();
}

int main(void)
{
    static const char *names[] = { "saved full screen start", "switch to borderless later", "exclusive full screen", "borderless, no device" };
    int s, v;
    d3d = Direct3DCreate9(D3D_SDK_VERSION);
    for (s = 0; s < 4; s++)
        for (v = 1; v >= 0; v--)
            run(s, v, names[s]);
    return 0;
}
