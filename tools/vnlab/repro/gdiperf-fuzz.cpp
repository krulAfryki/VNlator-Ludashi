/* Random GDI+ drawing; prints a running hash of all produced pixels. Run with two gdiplus.dll builds and diff.
 *   i686-w64-mingw32-g++ -O2 gdiperf-fuzz.cpp -lgdiplus -lgdi32 -static;  gdiperf-fuzz.exe [iterations] */
#include <windows.h>
#include <gdiplus.h>
#include <stdio.h>
using namespace Gdiplus;
using namespace Gdiplus::DllExports;
static unsigned seed = 1;
static int rnd(int n) { seed = seed * 1103515245 + 12345; return (int)((seed >> 8) % n); }
static unsigned long long h = 14695981039346656037ULL;
static void mix(const void *p, size_t n) { const unsigned char *b = (const unsigned char *)p; while (n--) h = (h ^ *b++) * 1099511628211ULL; }
static unsigned argb(void) { int k = rnd(4); unsigned a = k == 0 ? 0 : k == 1 ? 255 : rnd(256); return (a << 24) | rnd(1 << 24); }
static REAL frnd(int lo, int hi) { int k = rnd(3); REAL v = lo + rnd(hi - lo); if (k == 1) v += 0.5f; else if (k == 2) v += rnd(1000) / 997.0f; return v; }
int main(int argc, char **argv)
{
    int iters = argc > 1 ? atoi(argv[1]) : 3000;
    ULONG_PTR token; GdiplusStartupInput in; GdiplusStartup(&token, &in, NULL);
    PixelFormat fmts[] = { PixelFormat32bppARGB, PixelFormat32bppRGB, PixelFormat32bppPARGB, PixelFormat24bppRGB };
    BITMAPINFO bi = {0}; bi.bmiHeader.biSize = sizeof(bi.bmiHeader); bi.bmiHeader.biWidth = 64; bi.bmiHeader.biHeight = -64; bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    void *dib; HDC hdc = CreateCompatibleDC(0); SelectObject(hdc, CreateDIBSection(hdc, &bi, 0, &dib, NULL, 0));
    for (int it = 0; it < iters; it++)
    {
        unsigned px[40 * 40]; for (int i = 0; i < 1600; i++) px[i] = argb();
        int sw = 1 + rnd(40), sh = 1 + rnd(40);
        GpBitmap *src, *dst; GdipCreateBitmapFromScan0(sw, sh, 160, fmts[rnd(4) == 0 ? 2 : rnd(2)], (BYTE *)px, &src);
        int df = rnd(4); GdipCreateBitmapFromScan0(64, 64, 0, fmts[df], NULL, &dst);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) if (rnd(3) == 0) GdipBitmapSetPixel(dst, x, y, argb()); else GdipBitmapSetPixel(dst, x, y, 0xff000000 | rnd(1 << 24));
        GpGraphics *g; int to_dc = rnd(4) == 0;
        if (to_dc) { memset(dib, rnd(256), 64 * 64 * 4); GdipCreateFromHDC(hdc, &g); } else GdipGetImageGraphicsContext(dst, &g);
        if (rnd(5) == 0) GdipSetCompositingMode(g, CompositingModeSourceCopy);
        int im = rnd(4); if (im) GdipSetInterpolationMode(g, im == 1 ? InterpolationModeNearestNeighbor : im == 2 ? InterpolationModeBilinear : InterpolationModeHighQualityBicubic);
        if (rnd(4) == 0) GdipSetPixelOffsetMode(g, PixelOffsetModeHalf);
        if (rnd(4) == 0) GdipSetClipRectI(g, rnd(30), rnd(30), 1 + rnd(40), 1 + rnd(40), CombineModeReplace);
        GpImageAttributes *ia = NULL;
        if (rnd(2))
        {
            GdipCreateImageAttributes(&ia);
            if (rnd(3) == 0) GdipSetImageAttributesWrapMode(ia, (WrapMode)rnd(5), argb(), FALSE);
            if (rnd(2))
            {
                ColorMatrix m = {{{1,0,0,0,0},{0,1,0,0,0},{0,0,1,0,0},{0,0,0,1,0},{0,0,0,0,1}}};
                for (int i = 0; i < 4; i++) { if (rnd(2)) m.m[i][i] = (rnd(600) - 150) / 256.0f; if (rnd(3) == 0) m.m[4][i] = (rnd(512) - 256) / 256.0f; }
                if (rnd(4) == 0) m.m[rnd(5)][rnd(4)] = (rnd(600) - 200) / 256.0f;
                GdipSetImageAttributesColorMatrix(ia, ColorAdjustTypeBitmap, TRUE, &m, NULL, (ColorMatrixFlags)(rnd(6) == 0 ? 1 : 0));
            }
        }
        int op = rnd(6);
        if (op <= 2)
        {
            PointF p[3];
            if (op == 0) { p[0] = PointF(rnd(60) - 20, rnd(60) - 20); p[1] = PointF(p[0].X + sw, p[0].Y); p[2] = PointF(p[0].X, p[0].Y + sh); }
            else if (op == 1) { p[0] = PointF(frnd(-30, 50), frnd(-30, 50)); p[1] = PointF(p[0].X + frnd(1, 90), p[0].Y); p[2] = PointF(p[0].X, p[0].Y + frnd(1, 90)); }
            else for (int i = 0; i < 3; i++) p[i] = PointF(frnd(-20, 80), frnd(-20, 80));
            REAL sx = 0, sy = 0, cw = sw, ch = sh; if (rnd(3) == 0) { sx = frnd(-5, sw); sy = frnd(-5, sh); cw = frnd(1, 40); ch = frnd(1, 40); }
            int st = GdipDrawImagePointsRect(g, (GpImage *)src, (GpPointF *)p, 3, sx, sy, cw, ch, UnitPixel, ia, NULL, NULL); mix(&st, sizeof(st));
        }
        else if (op == 3) { GpSolidFill *b; GdipCreateSolidFill(argb(), &b); GdipFillRectangle(g, (GpBrush *)b, frnd(-10, 40), frnd(-10, 40), frnd(1, 80), frnd(1, 80)); GdipDeleteBrush((GpBrush *)b); }
        else if (op == 4) { GpSolidFill *b; GdipCreateSolidFill(argb(), &b); GdipSetSmoothingMode(g, SmoothingModeAntiAlias); GdipFillEllipse(g, (GpBrush *)b, frnd(-10, 40), frnd(-10, 40), frnd(1, 80), frnd(1, 80)); GdipDeleteBrush((GpBrush *)b); }
        else { GpLineGradient *lg; PointF a(frnd(0, 30), frnd(0, 30)), b(a.X + 1 + frnd(0, 40), a.Y + frnd(0, 40)); GdipCreateLineBrush((GpPointF *)&a, (GpPointF *)&b, argb(), argb(), (WrapMode)rnd(4), &lg); GdipFillRectangleI(g, (GpBrush *)lg, rnd(20), rnd(20), 40, 40); GdipDeleteBrush((GpBrush *)lg); }
        GdipDeleteGraphics(g);
        if (to_dc) { GdiFlush(); mix(dib, 64 * 64 * 4); }
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) { ARGB c = 0; GdipBitmapGetPixel(dst, x, y, &c); mix(&c, 4); }
        if (ia) GdipDisposeImageAttributes(ia);
        GdipDisposeImage((GpImage *)src); GdipDisposeImage((GpImage *)dst);
        if (it % 500 == 499) { printf("%d %016llx\n", it + 1, h); fflush(stdout); }
    }
    return 0;
}
