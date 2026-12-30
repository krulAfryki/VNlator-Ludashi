/* DirectDraw patterns of old 2D games. usage: gdiperf-ddraw.exe scenario bpp width height frames
 * Build: i686-w64-mingw32-gcc -O2 -I<dir with valgrind/*.h> gdiperf-ddraw.c -lddraw -lgdi32 -ldxguid -static
 * glyphs/glyphs_lock/strips write "pieces" (argv[6], default 100) small pieces per frame straight to the primary;
 * argv[7] = ms of sleep after each frame (default 0), argv[8] = ms of busy work before each frame. "cpu" is the process time of all threads.
 * Warms up, then measures "frames" frames between callgrind client requests; prints ms and a hash of the screen. */
#define COBJMACROS
#define INITGUID
#include <windows.h>
#include <ddraw.h>
#include <stdio.h>
#include <valgrind/callgrind.h>

static IDirectDraw7 *dd;
static IDirectDrawSurface7 *primary, *back, *sys, *vid, *spr, *bg;
static IDirectDrawPalette *pal;
static IDirectDrawClipper *clip;
static HWND wnd;
static int W = 640, H = 480, bpp = 32;
static RECT winrect;
static PALETTEENTRY entries[256];
static int pieces = 100, pause_ms, busy_ms;

/* stands for the game's own work of a frame */
static void busy(void)
{
    LARGE_INTEGER f, a, b;
    QueryPerformanceFrequency(&f); QueryPerformanceCounter(&a);
    do QueryPerformanceCounter(&b); while (b.QuadPart - a.QuadPart < f.QuadPart * busy_ms / 1000);
}
static int full;

static DWORD cpu_ms(void)
{
    FILETIME c, e, k, u;
    GetProcessTimes(GetCurrentProcess(), &c, &e, &k, &u);
    return (k.dwLowDateTime + u.dwLowDateTime) / 10000;
}

#define CHECK(x) do { HRESULT hr_ = (x); if (hr_ != DD_OK) { fprintf(stderr, "line %d: hr %08lx\n", __LINE__, hr_); ExitProcess(1); } } while (0)

static IDirectDrawSurface7 *make(int w, int h, DWORD caps)
{
    DDSURFACEDESC2 d = { sizeof(d) }; IDirectDrawSurface7 *s;
    d.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT; d.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN | caps;
    d.dwWidth = w; d.dwHeight = h;
    CHECK(IDirectDraw7_CreateSurface(dd, &d, &s, NULL));
    return s;
}

static void draw_rect(IDirectDrawSurface7 *s, RECT *r, int frame)
{
    DDSURFACEDESC2 d = { sizeof(d) }; int x, y, bytes, w, h; RECT all;
    CHECK(IDirectDrawSurface7_Lock(s, r, &d, DDLOCK_WAIT, NULL));
    if (!r) { SetRect(&all, 0, 0, d.dwWidth, d.dwHeight); r = &all; }
    w = r->right - r->left; h = r->bottom - r->top; bytes = d.ddpfPixelFormat.dwRGBBitCount / 8;
    for (y = 0; y < h; y++)
    {
        BYTE *p = (BYTE *)d.lpSurface + y * d.lPitch;
        for (x = 0; x < w * bytes; x += 4) *(DWORD *)(p + x) = 0x01010101u * ((x / 16 + y / 8 + frame * 7) & 0xff);
    }
    CHECK(IDirectDrawSurface7_Unlock(s, r == &all ? NULL : r));
}

static void sprites(IDirectDrawSurface7 *dst, int frame)
{
    int i;
    for (i = 0; i < 4; i++)
    {
        int x = (i * 130 + frame * 4) % (W - 128), y = (i * 90 + frame * 2) % (H - 128);
        CHECK(IDirectDrawSurface7_BltFast(dst, x, y, spr, NULL, DDBLTFAST_SRCCOLORKEY | DDBLTFAST_WAIT));
    }
}

static void present_window(IDirectDrawSurface7 *src, RECT *part)
{
    RECT dst = winrect, s;
    if (part)
    {
        dst.left = winrect.left + part->left; dst.top = winrect.top + part->top;
        dst.right = winrect.left + part->right; dst.bottom = winrect.top + part->bottom;
        s = *part;
    }
    else SetRect(&s, 0, 0, W, H);
    CHECK(IDirectDrawSurface7_Blt(primary, &dst, src, &s, DDBLT_WAIT, NULL));
}

static void text(IDirectDrawSurface7 *s, int frame)
{
    HDC dc; char buf[64];
    CHECK(IDirectDrawSurface7_GetDC(s, &dc));
    sprintf(buf, "Frame %d: the quick brown fox jumps over the lazy dog", frame);
    SetBkMode(dc, TRANSPARENT); SetTextColor(dc, RGB(255, 255, 255));
    TextOutA(dc, 20, H - 80, buf, strlen(buf));
    CHECK(IDirectDrawSurface7_ReleaseDC(s, dc));
}

static void frame(const char *name, int n)
{
    RECT r, small_;
    SetRect(&small_, 40 + (n % 16) * 4, H - 120, 40 + (n % 16) * 4 + 160, H - 40);
    if (!strcmp(name, "sys_full"))         /* (a) compose in system memory, whole frame to the window */
    { draw_rect(sys, &small_, n); present_window(sys, NULL); }
    else if (!strcmp(name, "sys_rect"))    /* (a) only the changed part to the window */
    { draw_rect(sys, &small_, n); present_window(sys, &small_); }
    else if (!strcmp(name, "lock_primary"))/* (b) write straight into the primary */
    { r = small_; OffsetRect(&r, winrect.left, winrect.top); draw_rect(primary, &r, n); }
    else if (!strcmp(name, "lock_back"))   /* (b) partial lock of the back buffer, then flip */
    { draw_rect(back, &small_, n); CHECK(IDirectDrawSurface7_Flip(primary, NULL, DDFLIP_WAIT)); }
    else if (!strcmp(name, "flip"))        /* (c) background + sprites in video memory, flip */
    { CHECK(IDirectDrawSurface7_BltFast(back, 0, 0, bg, NULL, DDBLTFAST_WAIT)); sprites(back, n); CHECK(IDirectDrawSurface7_Flip(primary, NULL, DDFLIP_WAIT)); }
    else if (!strcmp(name, "flip_sys"))    /* (c) compose in system memory, copy to back, flip */
    { draw_rect(sys, &small_, n); CHECK(IDirectDrawSurface7_BltFast(back, 0, 0, sys, NULL, DDBLTFAST_WAIT)); CHECK(IDirectDrawSurface7_Flip(primary, NULL, DDFLIP_WAIT)); }
    else if (!strcmp(name, "fs_sys"))      /* full screen without flipping: sysmem frame to the primary */
    { draw_rect(sys, &small_, n); CHECK(IDirectDrawSurface7_BltFast(primary, 0, 0, sys, NULL, DDBLTFAST_WAIT)); }
    else if (!strcmp(name, "fs_sys_rect")) /* full screen: only the changed rect to the primary */
    { draw_rect(sys, &small_, n); CHECK(IDirectDrawSurface7_BltFast(primary, small_.left, small_.top, sys, &small_, DDBLTFAST_WAIT)); }
    else if (!strcmp(name, "fs_lock"))     /* full screen: write straight into the primary */
    { draw_rect(primary, &small_, n); }
    else if (!strcmp(name, "glyphs") || !strcmp(name, "glyphs_lock"))  /* text drawn letter by letter */
    {
        int i;
        for (i = 0; i < pieces; i++)
        {
            int x = 20 + (i % 30) * 18, y = 20 + (i / 30) % 7 * 26;
            SetRect(&r, x, y, x + 16, y + 24);
            if (name[6]) { if (!full) OffsetRect(&r, winrect.left, winrect.top); draw_rect(primary, &r, n + i); }
            else { RECT d = r; if (!full) OffsetRect(&d, winrect.left, winrect.top);
                CHECK(IDirectDrawSurface7_Blt(primary, &d, (n & 1) ? bg : sys, &r, DDBLT_WAIT, NULL)); }
        }
    }
    else if (!strcmp(name, "strips"))      /* wipe from one picture to another in strips */
    {
        int i;
        for (i = 0; i < pieces; i++)
        {
            RECT d;
            SetRect(&r, 0, i * H / pieces, W, (i + 1) * H / pieces);
            d = r; if (!full) OffsetRect(&d, winrect.left, winrect.top);
            CHECK(IDirectDrawSurface7_Blt(primary, &d, (n & 1) ? bg : sys, &r, DDBLT_WAIT, NULL));
        }
    }
    else if (!strcmp(name, "ckey_win"))    /* (d) video memory offscreen + keyed sprites, to the window */
    { CHECK(IDirectDrawSurface7_BltFast(vid, 0, 0, bg, NULL, DDBLTFAST_WAIT)); sprites(vid, n); present_window(vid, NULL); }
    else if (!strcmp(name, "ckey_sys"))    /* (d) the same with everything in system memory */
    { CHECK(IDirectDrawSurface7_BltFast(sys, 0, 0, bg, NULL, DDBLTFAST_WAIT)); sprites(sys, n); present_window(sys, NULL); }
    else if (!strcmp(name, "gdi_text"))    /* (e) GetDC + TextOut on the offscreen, to the window */
    { CHECK(IDirectDrawSurface7_BltFast(vid, 0, 0, bg, NULL, DDBLTFAST_WAIT)); text(vid, n); present_window(vid, NULL); }
    else if (!strcmp(name, "gdi_text_sys"))
    { text(sys, n); present_window(sys, NULL); }
    else if (!strcmp(name, "pal_fade"))    /* (f) 8 bit: palette change only */
    {
        int i; for (i = 10; i < 246; i++) entries[i].peRed = (i + n * 3) & 0xff;
        CHECK(IDirectDrawPalette_SetEntries(pal, 0, 10, 236, entries + 10));
    }
    else { fprintf(stderr, "unknown scenario\n"); ExitProcess(1); }
}

static void pump(void) { MSG m; while (PeekMessageA(&m, 0, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageA(&m); } }

int main(int argc, char **argv)
{
    const char *name = argv[1]; int frames, i; DDSURFACEDESC2 d = { sizeof(d) }; DDCOLORKEY ck = {0, 0};
    DWORD t0, t1, c0, c1; WNDCLASSA wc = {0}; HDC screen; POINT pt = {0, 0};
    bpp = atoi(argv[2]); W = atoi(argv[3]); H = atoi(argv[4]); frames = atoi(argv[5]);
    if (argc > 6) pieces = atoi(argv[6]);
    if (argc > 7) pause_ms = atoi(argv[7]);
    if (argc > 8) busy_ms = atoi(argv[8]);
    full = !strcmp(name, "flip") || !strcmp(name, "flip_sys") || !strcmp(name, "lock_back") || !strcmp(name, "pal_fade") || !strncmp(name, "fs_", 3) || bpp != 32;
    wc.lpfnWndProc = DefWindowProcA; wc.lpszClassName = "dd"; wc.hInstance = GetModuleHandleA(0); RegisterClassA(&wc);
    SetRect(&winrect, 0, 0, W, H);
    wnd = CreateWindowA("dd", "dd", WS_POPUP | WS_VISIBLE, full ? 0 : 50, full ? 0 : 50, W, H, 0, 0, wc.hInstance, 0);
    CHECK(DirectDrawCreateEx(NULL, (void **)&dd, &IID_IDirectDraw7, NULL));
    CHECK(IDirectDraw7_SetCooperativeLevel(dd, wnd, full ? DDSCL_EXCLUSIVE | DDSCL_FULLSCREEN : DDSCL_NORMAL));
    if (full) CHECK(IDirectDraw7_SetDisplayMode(dd, W, H, bpp, 0, 0));
    pump();
    d.dwFlags = DDSD_CAPS; d.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE;
    if (full) { d.dwFlags |= DDSD_BACKBUFFERCOUNT; d.dwBackBufferCount = 1; d.ddsCaps.dwCaps |= DDSCAPS_FLIP | DDSCAPS_COMPLEX; }
    CHECK(IDirectDraw7_CreateSurface(dd, &d, &primary, NULL));
    if (full)
    {
        DDSCAPS2 caps = { DDSCAPS_BACKBUFFER };
        CHECK(IDirectDrawSurface7_GetAttachedSurface(primary, &caps, &back));
    }
    else
    {
        CHECK(IDirectDraw7_CreateClipper(dd, 0, &clip, NULL)); CHECK(IDirectDrawClipper_SetHWnd(clip, 0, wnd));
        CHECK(IDirectDrawSurface7_SetClipper(primary, clip));
        ClientToScreen(wnd, &pt); OffsetRect(&winrect, pt.x, pt.y);
    }
    if (bpp == 8)
    {
        for (i = 0; i < 256; i++) { entries[i].peRed = i; entries[i].peGreen = i * 3; entries[i].peBlue = 255 - i; }
        CHECK(IDirectDraw7_CreatePalette(dd, DDPCAPS_8BIT | DDPCAPS_ALLOW256, entries, &pal, NULL));
        CHECK(IDirectDrawSurface7_SetPalette(primary, pal));
    }
    sys = make(W, H, DDSCAPS_SYSTEMMEMORY); vid = make(W, H, DDSCAPS_VIDEOMEMORY); bg = make(W, H, DDSCAPS_VIDEOMEMORY);
    spr = make(128, 128, DDSCAPS_VIDEOMEMORY);
    if (!strcmp(name, "ckey_sys")) { IDirectDrawSurface7_Release(bg); IDirectDrawSurface7_Release(spr); bg = make(W, H, DDSCAPS_SYSTEMMEMORY); spr = make(128, 128, DDSCAPS_SYSTEMMEMORY); }
    if (bpp == 8) { IDirectDrawSurface7_SetPalette(sys, pal); IDirectDrawSurface7_SetPalette(vid, pal); IDirectDrawSurface7_SetPalette(bg, pal); }
    draw_rect(sys, NULL, 3); draw_rect(bg, NULL, 5); draw_rect(vid, NULL, 9); draw_rect(spr, NULL, 11);
    { RECT key = {0, 0, 40, 128}; DDBLTFX fx = { sizeof(fx) }; CHECK(IDirectDrawSurface7_Blt(spr, &key, NULL, NULL, DDBLT_COLORFILL | DDBLT_WAIT, &fx)); }
    CHECK(IDirectDrawSurface7_SetColorKey(spr, DDCKEY_SRCBLT, &ck));
    if (full) { draw_rect(back, NULL, 3); CHECK(IDirectDrawSurface7_Flip(primary, NULL, DDFLIP_WAIT)); draw_rect(back, NULL, 3); }
    else present_window(sys, NULL);

    for (i = 0; i < 6; i++) { frame(name, i); pump(); }
    Sleep(300);
    c0 = cpu_ms(); t0 = GetTickCount();
    CALLGRIND_START_INSTRUMENTATION; CALLGRIND_ZERO_STATS;
    for (i = 0; i < frames; i++) { if (busy_ms) busy(); frame(name, 6 + i); pump(); if (pause_ms) Sleep(pause_ms); }
    { DDSURFACEDESC2 l = { sizeof(l) }; RECT one = {0, 0, 1, 1}; CHECK(IDirectDrawSurface7_Lock(full ? back : vid, &one, &l, DDLOCK_WAIT, NULL)); IDirectDrawSurface7_Unlock(full ? back : vid, &one); }
    CALLGRIND_DUMP_STATS_AT("m"); CALLGRIND_STOP_INSTRUMENTATION;
    t1 = GetTickCount(); c1 = cpu_ms();

    /* what is on the screen now */
    Sleep(500); pump();
    {
        BITMAPINFO bi = {0}; DWORD *bits; HDC mdc; HBITMAP bm; unsigned long long h = 14695981039346656037ULL;
        screen = GetDC(0); mdc = CreateCompatibleDC(screen);
        bi.bmiHeader.biSize = sizeof(bi.bmiHeader); bi.bmiHeader.biWidth = W; bi.bmiHeader.biHeight = -H; bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
        bm = CreateDIBSection(mdc, &bi, 0, (void **)&bits, 0, 0); SelectObject(mdc, bm);
        BitBlt(mdc, 0, 0, W, H, screen, winrect.left, winrect.top, SRCCOPY); GdiFlush();
        for (i = 0; i < W * H; i++) h = (h ^ (bits[i] & 0xffffff)) * 1099511628211ULL;
        printf("%s %d %dx%d frames=%d ms=%lu cpu=%lu screen=%016llx centre=%06lx\n", name, bpp, W, H, frames, t1 - t0, c1 - c0, h, bits[(H - 100) * W + 120] & 0xffffff);
    }
    fflush(stdout);
    IDirectDraw7_RestoreDisplayMode(dd);
    ExitProcess(0);
}
