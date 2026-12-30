/* Proof for ddraw/0004 (joined presents): after any pause the screen must show what the primary holds.
 * Random Blt/BltFast/Lock/GetDC/palette updates straight on the primary in bursts, then a pause without any
 * DirectDraw call or message pumping, then screen == primary is checked. Also: release with a present
 * pending, and whether GDI drawing on the window survives when it follows a burst.
 *   gdiperf-join.exe bpp(8|16|32) [fullscreen]
 *   i686-w64-mingw32-gcc -O2 gdiperf-join.c -lddraw -lgdi32 -ldxguid -lwinmm -static */
#define COBJMACROS
#define INITGUID
#include <windows.h>
#include <ddraw.h>
#include <stdio.h>
#define W 640
#define H 480
#define CHECK(x) do { HRESULT hr_ = (x); if (hr_ != DD_OK) { printf("line %d: hr %08lx\n", __LINE__, hr_); ExitProcess(1); } } while (0)
static unsigned seed = 7;
static unsigned rnd(unsigned n) { seed = seed * 1103515245 + 12345; return (seed >> 8) % n; }
static IDirectDraw7 *dd;
static IDirectDrawSurface7 *primary, *sys;
static IDirectDrawPalette *pal;
static IDirectDrawClipper *clip;
static HWND wnd;
static int bpp, full;
static POINT org;
static DWORD *screen_bits, *want_bits;
static HDC screen_dc, shot_dc;

static void capture(HDC from, int x, int y)
{
    BitBlt(shot_dc, 0, 0, W, H, from, x, y, SRCCOPY);
    GdiFlush();
}

static void setup(void)
{
    DDSURFACEDESC2 d = { sizeof(d) };
    PALETTEENTRY e[256];
    int i;

    CHECK(DirectDrawCreateEx(NULL, (void **)&dd, &IID_IDirectDraw7, NULL));
    CHECK(IDirectDraw7_SetCooperativeLevel(dd, wnd, full ? DDSCL_EXCLUSIVE | DDSCL_FULLSCREEN : DDSCL_NORMAL));
    if (full) CHECK(IDirectDraw7_SetDisplayMode(dd, W, H, bpp, 0, 0));
    d.dwFlags = DDSD_CAPS; d.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE;
    CHECK(IDirectDraw7_CreateSurface(dd, &d, &primary, NULL));
    if (!full)
    {
        CHECK(IDirectDraw7_CreateClipper(dd, 0, &clip, NULL));
        CHECK(IDirectDrawClipper_SetHWnd(clip, 0, wnd));
        CHECK(IDirectDrawSurface7_SetClipper(primary, clip));
    }
    memset(&d, 0, sizeof(d)); d.dwSize = sizeof(d);
    d.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT; d.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY;
    d.dwWidth = W; d.dwHeight = H;
    CHECK(IDirectDraw7_CreateSurface(dd, &d, &sys, NULL));
    if (bpp == 8)
    {
        for (i = 0; i < 256; i++) { e[i].peRed = i; e[i].peGreen = i * 3; e[i].peBlue = 255 - i; e[i].peFlags = 0; }
        CHECK(IDirectDraw7_CreatePalette(dd, DDPCAPS_8BIT | DDPCAPS_ALLOW256, e, &pal, NULL));
        CHECK(IDirectDrawSurface7_SetPalette(primary, pal));
        CHECK(IDirectDrawSurface7_SetPalette(sys, pal));
    }
}

static void teardown(void)
{
    IDirectDrawSurface7_Release(sys);
    IDirectDrawSurface7_Release(primary);
    if (clip) { IDirectDrawClipper_Release(clip); clip = NULL; }
    if (pal) { IDirectDrawPalette_Release(pal); pal = NULL; }
    IDirectDraw7_Release(dd);
}

static void fill(IDirectDrawSurface7 *s, RECT *r)
{
    DDSURFACEDESC2 d = { sizeof(d) };
    unsigned x, y, v = rnd(0x1000000), step = 1 + rnd(0x3000);

    CHECK(IDirectDrawSurface7_Lock(s, r, &d, DDLOCK_WAIT, NULL));
    for (y = 0; y < r->bottom - r->top; y++)
    {
        BYTE *p = (BYTE *)d.lpSurface + y * d.lPitch;
        for (x = 0; x < (r->right - r->left) * (bpp / 8); x++) p[x] = (v + (x / 4 + y / 4) * step) >> (x % 3 * 4);
    }
    CHECK(IDirectDrawSurface7_Unlock(s, r));
}

static void update(void)
{
    int w = 1 + rnd(80), h = 1 + rnd(40);
    RECT src, dst;
    PALETTEENTRY e[16];
    int i, kind = rnd(bpp == 8 ? 6 : 5);

    SetRect(&src, rnd(W - w), rnd(H - h), 0, 0); src.right = src.left + w; src.bottom = src.top + h;
    dst = src; OffsetRect(&dst, org.x, org.y);
    switch (kind)
    {
        case 0: fill(sys, &src); CHECK(IDirectDrawSurface7_Blt(primary, &dst, sys, &src, DDBLT_WAIT, NULL)); break;
        case 1:
            fill(sys, &src);
            if (full) CHECK(IDirectDrawSurface7_BltFast(primary, src.left, src.top, sys, &src, DDBLTFAST_WAIT));
            else CHECK(IDirectDrawSurface7_Blt(primary, &dst, sys, &src, DDBLT_WAIT, NULL));
            break;
        case 2: fill(primary, &dst); break;
        case 3:
        {
            HDC dc; HBRUSH b = CreateSolidBrush(rnd(0x1000000));
            CHECK(IDirectDrawSurface7_GetDC(primary, &dc));
            FillRect(dc, &dst, b);
            CHECK(IDirectDrawSurface7_ReleaseDC(primary, dc));
            DeleteObject(b);
            break;
        }
        case 4:
        {
            DDBLTFX fx = { sizeof(fx) };
            fx.dwFillColor = rnd(0x1000000);
            CHECK(IDirectDrawSurface7_Blt(primary, &dst, NULL, NULL, DDBLT_COLORFILL | DDBLT_WAIT, &fx));
            break;
        }
        default:
            for (i = 0; i < 16; i++) { e[i].peRed = rnd(256); e[i].peGreen = rnd(256); e[i].peBlue = rnd(256); e[i].peFlags = 0; }
            CHECK(IDirectDrawPalette_SetEntries(pal, 0, rnd(240), 16, e));
    }
}

/* What the primary holds, as the screen would show it. */
static void expected(void)
{
    HDC dc;
    CHECK(IDirectDrawSurface7_GetDC(primary, &dc));
    capture(dc, org.x, org.y);
    memcpy(want_bits, screen_bits, W * H * 4);
    /* no ReleaseDC yet: it would be an update and present by itself */
    CHECK(IDirectDrawSurface7_ReleaseDC(primary, dc));
}

static int differing(void)
{
    int i, n = 0;
    for (i = 0; i < W * H; i++)
    {
        unsigned a = screen_bits[i] & 0xffffff, b = want_bits[i] & 0xffffff;
        if (abs((int)(a >> 16) - (int)(b >> 16)) > 8 || abs((int)(a >> 8 & 255) - (int)(b >> 8 & 255)) > 8
                || abs((int)(a & 255) - (int)(b & 255)) > 8) n++;
    }
    return n;
}

static void pump(void) { MSG m; while (PeekMessageA(&m, 0, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageA(&m); } }

int main(int argc, char **argv)
{
    static const int pauses[] = { 0, 1, 5, 15, 17, 40 };
    WNDCLASSA wc = {0};
    BITMAPINFO bi = {0};
    HBITMAP bm;
    int round, i, bad = 0, worst = 0, checks = 0;
    RECT whole;

    bpp = atoi(argv[1]); full = argc > 2;
    wc.lpfnWndProc = DefWindowProcA; wc.lpszClassName = "join"; wc.hInstance = GetModuleHandleA(0); RegisterClassA(&wc);
    wnd = CreateWindowA("join", "join", WS_POPUP | WS_VISIBLE, full ? 0 : 50, full ? 0 : 50, W, H, 0, 0, wc.hInstance, 0);
    if (!full) ClientToScreen(wnd, &org);
    screen_dc = GetDC(0); shot_dc = CreateCompatibleDC(screen_dc);
    bi.bmiHeader.biSize = sizeof(bi.bmiHeader); bi.bmiHeader.biWidth = W; bi.bmiHeader.biHeight = -H;
    bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    bm = CreateDIBSection(shot_dc, &bi, 0, (void **)&screen_bits, 0, 0); SelectObject(shot_dc, bm);
    want_bits = malloc(W * H * 4);
    setup(); pump();
    SetRect(&whole, org.x, org.y, org.x + W, org.y + H);
    fill(primary, &whole);

    for (round = 0; round < 120; round++)
    {
        int count = 1 + rnd(rnd(4) ? 6 : 60);
        for (i = 0; i < count; i++)
        {
            update();
            if (!rnd(12)) Sleep(pauses[rnd(6)]);
        }
        if (round % 10 == 9)
        {
            /* A pause as a game waiting for input does it: nothing but sleeping. */
            Sleep(200);
            capture(screen_dc, org.x, org.y);
            {
                DWORD *got = malloc(W * H * 4);
                int n;
                memcpy(got, screen_bits, W * H * 4);
                expected();
                memcpy(screen_bits, got, W * H * 4);
                free(got);
                n = differing();
                checks++;
                if (n) { bad++; if (n > worst) worst = n; }
            }
            pump();
        }
    }
    printf("%d bpp %s: %d pauses checked, %d with a stale screen (worst %d pixels)\n", bpp, full ? "full screen" : "windowed", checks, bad, worst);

    /* GDI drawing on the window after DirectDraw updates (text over a picture, common in old games): does it
     * survive? Drawn 0, 5 or 100 ms after one update, or after a burst of five. */
    for (round = 0; round < 6; round++)
    {
        static const int delays[] = { 0, 5, 100 };
        int kept = 0, t, burst = round / 3, delay = delays[round % 3];
        for (t = 0; t < 20; t++)
        {
            RECT r = {100, 100, 200, 120};
            HBRUSH b = CreateSolidBrush(RGB(0, 255, 0));
            DWORD start;
            HDC dc;
            Sleep(50);
            for (i = 0; i < (burst ? 5 : 1); i++) update();
            for (start = timeGetTime(); timeGetTime() - start < delay;) Sleep(0);
            dc = GetDC(wnd); FillRect(dc, &r, b); GdiFlush(); ReleaseDC(wnd, dc); DeleteObject(b);
            Sleep(60); pump();
            capture(screen_dc, org.x, org.y);
            if ((screen_bits[110 * W + 150] & 0xffffff) == 0x00ff00) kept++;
        }
        printf("GDI drawn %3d ms after %s: kept %2d of 20\n", delay, burst ? "a burst  " : "one update", kept);
    }

    /* Release everything while a present is still waiting. */
    teardown();
    for (round = 0; round < 40; round++)
    {
        setup();
        for (i = 0; i < 4; i++) update();
        teardown();
        if (rnd(2)) Sleep(rnd(30));
    }
    Sleep(100);
    printf("release with a present pending: 40 rounds ok\n");
    fflush(stdout);
    ExitProcess(bad != 0);
}
