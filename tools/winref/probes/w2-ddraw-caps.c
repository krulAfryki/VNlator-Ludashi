#define COBJMACROS
#include "w2.h"
#include <ddraw.h>
/* DirectDraw 1-7 in a window: surfaces, formats, pitches and the usual error codes. No adapter values. */
static void surf(IDirectDraw7 *dd, const char *label, DWORD caps, DWORD w, DWORD h, int bpp)
{
    DDSURFACEDESC2 d = {0}, l = {0}; IDirectDrawSurface7 *s = NULL; HRESULT hr; HDC dc;
    d.dwSize = sizeof(d); d.dwFlags = DDSD_CAPS | (w || h ? DDSD_WIDTH | DDSD_HEIGHT : 0); d.ddsCaps.dwCaps = caps; d.dwWidth = w; d.dwHeight = h;
    if (bpp) { d.dwFlags |= DDSD_PIXELFORMAT; d.ddpfPixelFormat.dwSize = sizeof(d.ddpfPixelFormat); d.ddpfPixelFormat.dwRGBBitCount = bpp; d.ddpfPixelFormat.dwFlags = DDPF_RGB | (bpp == 8 ? DDPF_PALETTEINDEXED8 : 0);
        if (bpp == 16) { d.ddpfPixelFormat.dwRBitMask = 0xf800; d.ddpfPixelFormat.dwGBitMask = 0x7e0; d.ddpfPixelFormat.dwBBitMask = 0x1f; }
        if (bpp == 24 || bpp == 32) { d.ddpfPixelFormat.dwRBitMask = 0xff0000; d.ddpfPixelFormat.dwGBitMask = 0xff00; d.ddpfPixelFormat.dwBBitMask = 0xff; } }
    hr = IDirectDraw7_CreateSurface(dd, &d, &s, NULL);
    if (FAILED(hr)) { P("%s: %08lx", label, hr); return; }
    l.dwSize = sizeof(l); IDirectDrawSurface7_GetSurfaceDesc(s, &l);
    P("%s: ok flags=%lx caps=%lx bpp=%lu pitch=%ld", label, l.dwFlags, l.ddsCaps.dwCaps & ~(DDSCAPS_LOCALVIDMEM | DDSCAPS_NONLOCALVIDMEM), l.ddpfPixelFormat.dwRGBBitCount, w ? (long)l.lPitch : 0);
    memset(&l, 0, sizeof(l)); l.dwSize = sizeof(l);
    hr = IDirectDrawSurface7_Lock(s, NULL, &l, DDLOCK_WAIT, NULL); P(" lock=%08lx pitch=%ld", hr, w ? (long)l.lPitch : 0);
    if (SUCCEEDED(hr)) { P(" lock again=%08lx", IDirectDrawSurface7_Lock(s, NULL, &l, DDLOCK_WAIT, NULL)); P(" getdc while locked=%08lx", IDirectDrawSurface7_GetDC(s, &dc)); IDirectDrawSurface7_Unlock(s, NULL); }
    P(" unlock unlocked=%08lx", IDirectDrawSurface7_Unlock(s, NULL));
    hr = IDirectDrawSurface7_GetDC(s, &dc); P(" getdc=%08lx", hr); if (SUCCEEDED(hr)) { P(" getdc again=%08lx bits=%d", IDirectDrawSurface7_GetDC(s, &dc), GetDeviceCaps(dc, BITSPIXEL)); P(" lock during dc=%08lx", IDirectDrawSurface7_Lock(s, NULL, &l, 0, NULL)); IDirectDrawSurface7_ReleaseDC(s, dc); }
    { RECT bad = {-1, 0, 10, 10}, src = {0, 0, 4, 4}; DDBLTFX fx = { sizeof(fx) };
      P(" fill=%08lx", IDirectDrawSurface7_Blt(s, NULL, NULL, NULL, DDBLT_COLORFILL | DDBLT_WAIT, &fx)); P(" badrect=%08lx", IDirectDrawSurface7_Blt(s, &bad, NULL, NULL, DDBLT_COLORFILL, &fx));
      P(" self=%08lx", IDirectDrawSurface7_Blt(s, NULL, s, &src, DDBLT_WAIT, NULL)); P(" bltfast=%08lx", IDirectDrawSurface7_BltFast(s, 0, 0, s, &src, DDBLTFAST_WAIT)); P(" flip=%08lx", IDirectDrawSurface7_Flip(s, NULL, 0)); }
    IDirectDrawSurface7_Release(s);
}
static int modes[3][4];
static HRESULT WINAPI mode(DDSURFACEDESC2 *d, void *c)
{
    int b = d->ddpfPixelFormat.dwRGBBitCount, i = b == 8 ? 0 : b == 16 ? 1 : b == 32 ? 2 : -1;
    if (i < 0) return DDENUMRET_OK;
    if (d->dwWidth == 640 && d->dwHeight == 480) modes[i][0] = 1;
    if (d->dwWidth == 800 && d->dwHeight == 600) modes[i][1] = 1;
    if (d->dwWidth == 1024 && d->dwHeight == 768) modes[i][2] = 1;
    if (d->dwWidth == 1280 && d->dwHeight == 720) modes[i][3] = 1;
    return DDENUMRET_OK;
}

int main(void)
{
    IDirectDraw7 *dd; IDirectDraw *d1; IDirectDraw2 *d2; HRESULT hr; DDCAPS hw = { sizeof(hw) }, hel = { sizeof(hel) }; DDSURFACEDESC2 d = {0}; DWORD n, total = 0, freev = 0; DDSCAPS2 sc = {0}; HWND w; int i;
    IDirectDrawClipper *clip; IDirectDrawPalette *pal; PALETTEENTRY pe[256] = {{0}};
    hr = DirectDrawCreate(NULL, &d1, NULL); P("create1=%08lx", hr); if (FAILED(hr)) return 0;
    P("qi 2=%08lx", IDirectDraw_QueryInterface(d1, &IID_IDirectDraw2, (void **)&d2));
    hr = IDirectDraw_QueryInterface(d1, &IID_IDirectDraw7, (void **)&dd); P("qi 7=%08lx", hr);
    { DDSURFACEDESC s1 = { sizeof(s1) }; IDirectDrawSurface *s; s1.dwFlags = DDSD_CAPS; s1.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE; P("surface before coop=%08lx", IDirectDraw_CreateSurface(d1, &s1, &s, NULL)); }
    w = mkwin("w2dc", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 20, 20, 320, 240, NULL); pump(200);
    P("coop none=%08lx", IDirectDraw7_SetCooperativeLevel(dd, w, 0)); P("excl only=%08lx", IDirectDraw7_SetCooperativeLevel(dd, w, DDSCL_EXCLUSIVE)); P("full only=%08lx", IDirectDraw7_SetCooperativeLevel(dd, w, DDSCL_FULLSCREEN)); P("nullwnd normal=%08lx", IDirectDraw7_SetCooperativeLevel(dd, NULL, DDSCL_NORMAL));
    P("coop=%08lx", IDirectDraw7_SetCooperativeLevel(dd, w, DDSCL_NORMAL));
    hr = IDirectDraw7_GetCaps(dd, &hw, &hel); P("getcaps=%08lx blt=%d colorfill=%d stretch=%d ckey=%d", hr, !!(hw.dwCaps & DDCAPS_BLT), !!(hw.dwCaps & DDCAPS_BLTCOLORFILL), !!(hw.dwCaps & DDCAPS_BLTSTRETCH), !!(hw.dwCaps & DDCAPS_COLORKEY));
    d.dwSize = sizeof(d); hr = IDirectDraw7_GetDisplayMode(dd, &d); P("mode=%08lx %lux%lu bpp=%lu flags=%lx pfflags=%lx", hr, d.dwWidth, d.dwHeight, d.ddpfPixelFormat.dwRGBBitCount, d.dwFlags, d.ddpfPixelFormat.dwFlags);
    P("enummodes=%08lx", IDirectDraw7_EnumDisplayModes(dd, 0, NULL, NULL, mode));
    for (i = 0; i < 3; i++) P("modes %d bpp: 640=%d 800=%d 1024=%d 720p=%d", i == 0 ? 8 : i == 1 ? 16 : 32, modes[i][0], modes[i][1], modes[i][2], modes[i][3]);
    n = 0; hr = IDirectDraw7_GetFourCCCodes(dd, &n, NULL); P("fourcc=%08lx some=%d", hr, n > 0);
    sc.dwCaps = DDSCAPS_VIDEOMEMORY; hr = IDirectDraw7_GetAvailableVidMem(dd, &sc, &total, &freev); P("vidmem=%08lx total>=64m=%d free<=total=%d", hr, total >= 0x4000000, freev <= total);
    P("vblank=%08lx", IDirectDraw7_WaitForVerticalBlank(dd, DDWAITVB_BLOCKBEGIN, NULL)); P("scanline supported=%d", IDirectDraw7_GetScanLine(dd, &n) != DDERR_UNSUPPORTED); P("testcoop=%08lx", IDirectDraw7_TestCooperativeLevel(dd)); P("flipgdi=%08lx", IDirectDraw7_FlipToGDISurface(dd));
    surf(dd, "primary", DDSCAPS_PRIMARYSURFACE, 0, 0, 0);
    surf(dd, "offscreen default", DDSCAPS_OFFSCREENPLAIN, 33, 17, 0);
    surf(dd, "offscreen sysmem 8", DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY, 33, 17, 8);
    surf(dd, "offscreen sysmem 16", DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY, 33, 17, 16);
    surf(dd, "offscreen sysmem 24", DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY, 33, 17, 24);
    surf(dd, "offscreen video 32", DDSCAPS_OFFSCREENPLAIN | DDSCAPS_VIDEOMEMORY, 640, 480, 32);
    surf(dd, "texture npot", DDSCAPS_TEXTURE | DDSCAPS_SYSTEMMEMORY, 33, 17, 32);
    surf(dd, "no offscreen flag", 0, 16, 16, 0);
    surf(dd, "zero size", DDSCAPS_OFFSCREENPLAIN, 0, 0, 0);
    surf(dd, "zero width", DDSCAPS_OFFSCREENPLAIN, 0, 16, 0);
    surf(dd, "wide", DDSCAPS_OFFSCREENPLAIN, 5000, 8, 0);
    surf(dd, "back without complex", DDSCAPS_BACKBUFFER, 16, 16, 0);
    hr = IDirectDraw7_CreateClipper(dd, 0, &clip, NULL); P("clipper=%08lx", hr); P("sethwnd=%08lx", IDirectDrawClipper_SetHWnd(clip, 0, w));
    { DWORD sz = 0; hr = IDirectDrawClipper_GetClipList(clip, NULL, NULL, &sz); P("cliplist=%08lx size=%lu", hr, sz); IDirectDrawClipper_Release(clip); }
    hr = IDirectDraw7_CreatePalette(dd, DDPCAPS_8BIT | DDPCAPS_ALLOW256, pe, &pal, NULL); P("palette=%08lx", hr); if (!hr) { DWORD c; IDirectDrawPalette_GetCaps(pal, &c); P("palcaps=%lx get=%08lx", c, IDirectDrawPalette_GetEntries(pal, 0, 0, 256, pe)); IDirectDrawPalette_Release(pal); }
    return 0;
}
