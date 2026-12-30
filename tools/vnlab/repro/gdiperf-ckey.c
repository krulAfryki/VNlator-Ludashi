/* Random colour keyed system memory blits at 8, 16 and 32 bit (sizes, offsets, keys, mirroring, stretching,
 * destination keys): prints a running hash of the destination; run with two wined3d.dll builds and diff.
 * With argument "time": many large plain keyed blits, prints milliseconds.
 *   i686-w64-mingw32-gcc -O2 gdiperf-ckey.c -lddraw -lgdi32 -ldxguid -static
 * Also build it with x86_64-w64-mingw32-gcc: 64-bit pointers catch row steps that only wrap right in 32 bit. */
#define COBJMACROS
#define INITGUID
#include <windows.h>
#include <ddraw.h>
#include <stdio.h>
static unsigned seed = 1;
static unsigned rnd(unsigned n) { seed = seed * 1103515245 + 12345; return (seed >> 8) % n; }
#define CHECK(x) do { HRESULT hr_ = (x); if (hr_ != DD_OK) { printf("line %d: hr %08lx\n", __LINE__, hr_); ExitProcess(1); } } while (0)
static IDirectDraw7 *dd;
static IDirectDrawSurface7 *make(int w, int h, int bpp)
{
    DDSURFACEDESC2 d = { sizeof(d) }; IDirectDrawSurface7 *s;
    d.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT | DDSD_PIXELFORMAT; d.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY;
    d.dwWidth = w; d.dwHeight = h; d.ddpfPixelFormat.dwSize = sizeof(d.ddpfPixelFormat); d.ddpfPixelFormat.dwRGBBitCount = bpp;
    d.ddpfPixelFormat.dwFlags = DDPF_RGB | (bpp == 8 ? DDPF_PALETTEINDEXED8 : 0);
    if (bpp == 16) { d.ddpfPixelFormat.dwRBitMask = 0xf800; d.ddpfPixelFormat.dwGBitMask = 0x7e0; d.ddpfPixelFormat.dwBBitMask = 0x1f; }
    if (bpp == 32) { d.ddpfPixelFormat.dwRBitMask = 0xff0000; d.ddpfPixelFormat.dwGBitMask = 0xff00; d.ddpfPixelFormat.dwBBitMask = 0xff; }
    CHECK(IDirectDraw7_CreateSurface(dd, &d, &s, NULL));
    return s;
}
/* few distinct values, so that the key matches often */
static void fill(IDirectDrawSurface7 *s, int bpp, const DWORD *values)
{
    DDSURFACEDESC2 d = { sizeof(d) }; unsigned x, y;
    CHECK(IDirectDrawSurface7_Lock(s, NULL, &d, DDLOCK_WAIT, NULL));
    for (y = 0; y < d.dwHeight; y++) for (x = 0; x < d.dwWidth; x++)
    {
        BYTE *p = (BYTE *)d.lpSurface + y * d.lPitch + x * bpp / 8; DWORD v = values[rnd(4)];
        if (rnd(5) == 0) v = rnd(0x1000000) | (rnd(256) << 24);
        memcpy(p, &v, bpp / 8);
    }
    IDirectDrawSurface7_Unlock(s, NULL);
}
static unsigned long long h = 14695981039346656037ULL;
static void hash(IDirectDrawSurface7 *s, int bpp)
{
    DDSURFACEDESC2 d = { sizeof(d) }; unsigned x, y;
    CHECK(IDirectDrawSurface7_Lock(s, NULL, &d, DDLOCK_WAIT | DDLOCK_READONLY, NULL));
    for (y = 0; y < d.dwHeight; y++) for (x = 0; x < d.dwWidth * bpp / 8; x++) h = (h ^ ((BYTE *)d.lpSurface)[y * d.lPitch + x]) * 1099511628211ULL;
    IDirectDrawSurface7_Unlock(s, NULL);
}
int main(int argc, char **argv)
{
    static const int depths[] = { 8, 16, 32 }; int b, it;
    CHECK(DirectDrawCreateEx(NULL, (void **)&dd, &IID_IDirectDraw7, NULL));
    CHECK(IDirectDraw7_SetCooperativeLevel(dd, NULL, DDSCL_NORMAL));
    for (b = 0; b < 3; b++)
    {
        int bpp = depths[b];
        DWORD values[4] = { 0, 0xffffffffu, rnd(0x1000000), bpp == 32 ? 0x00ff00ffu : 0xf81fu };
        if (argc > 1)
        {
            IDirectDrawSurface7 *src = make(640, 480, bpp), *dst = make(640, 480, bpp); DDCOLORKEY ck = {0, 0}; DWORD t;
            fill(src, bpp, values); fill(dst, bpp, values);
            CHECK(IDirectDrawSurface7_SetColorKey(src, DDCKEY_SRCBLT, &ck));
            t = GetTickCount();
            for (it = 0; it < 1000; it++) CHECK(IDirectDrawSurface7_BltFast(dst, 0, 0, src, NULL, DDBLTFAST_SRCCOLORKEY | DDBLTFAST_WAIT));
            printf("%2d bpp: 1000 keyed 640x480 blits %lu ms\n", bpp, GetTickCount() - t);
            continue;
        }
        for (it = 0; it < 1500; it++)
        {
            int sw = 1 + rnd(70), sh = 1 + rnd(12), dw = 1 + rnd(90), dh = 1 + rnd(16);
            IDirectDrawSurface7 *src = make(sw, sh, bpp), *dst = make(dw, dh, bpp);
            DDCOLORKEY ck; DDBLTFX fx = { sizeof(fx) }; RECT sr, dr; DWORD flags = DDBLT_WAIT; HRESULT hr; int kind = rnd(10);
            fill(src, bpp, values); fill(dst, bpp, values);
            ck.dwColorSpaceLowValue = values[rnd(4)];
            if (bpp != 32 && rnd(4)) ck.dwColorSpaceLowValue &= bpp == 8 ? 0xff : 0xffff;
            ck.dwColorSpaceHighValue = ck.dwColorSpaceLowValue + (rnd(8) == 0 ? rnd(100) : 0);
            IDirectDrawSurface7_SetColorKey(src, DDCKEY_SRCBLT, &ck);
            flags |= DDBLT_KEYSRC;
            sr.left = rnd(sw); sr.top = rnd(sh); sr.right = sr.left + 1 + rnd(sw - sr.left); sr.bottom = sr.top + 1 + rnd(sh - sr.top);
            dr.left = rnd(dw); dr.top = rnd(dh); dr.right = dr.left + 1 + rnd(dw - dr.left); dr.bottom = dr.top + 1 + rnd(dh - dr.top);
            if (kind <= 6) /* same size: the common case, mirrored in kind 6 */
            {
                int w = min(sr.right - sr.left, dr.right - dr.left), ht = min(sr.bottom - sr.top, dr.bottom - dr.top);
                sr.right = sr.left + w; dr.right = dr.left + w; sr.bottom = sr.top + ht; dr.bottom = dr.top + ht;
            }
            if (kind == 6) { flags |= DDBLT_DDFX; fx.dwDDFX = (rnd(2) ? DDBLTFX_MIRRORLEFTRIGHT : 0) | (rnd(2) ? DDBLTFX_MIRRORUPDOWN : 0); }
            if (kind == 7) { flags |= DDBLT_KEYDESTOVERRIDE; fx.ddckDestColorkey.dwColorSpaceLowValue = fx.ddckDestColorkey.dwColorSpaceHighValue = values[rnd(4)]; }
            if (kind == 8 && sw == dw && sh == dh) /* a surface onto itself, overlapping */
                hr = IDirectDrawSurface7_Blt(dst, &dr, dst, &sr, DDBLT_WAIT, NULL);
            else
                hr = IDirectDrawSurface7_Blt(dst, &dr, src, &sr, flags, &fx);
            h = (h ^ (unsigned)hr) * 1099511628211ULL;
            hash(dst, bpp);
            IDirectDrawSurface7_Release(src); IDirectDrawSurface7_Release(dst);
        }
        printf("%2d bpp %016llx\n", bpp, h); fflush(stdout);
    }
    return 0;
}
