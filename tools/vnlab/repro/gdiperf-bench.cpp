/* GDI+ hot-path benchmark: a hash of the produced pixels per scenario, and instruction counts under callgrind.
 *   i686-w64-mingw32-g++ -O2 -I<dir with valgrind/*.h> gdiperf-bench.cpp -lgdiplus -lgdi32 -static
 *   gdiperf-bench.exe [name-filter [repeats]]
 * Count with a WINEARCH=win32 prefix: valgrind --tool=callgrind --trace-children=yes --instr-atstart=no
 *   --smc-check=all <i386-unix/wine> gdiperf-bench.exe */
#include <windows.h>
#include <gdiplus.h>
#include <stdio.h>
#include <valgrind/callgrind.h>
using namespace Gdiplus;
using namespace Gdiplus::DllExports;

static const char *only;
static int reps = 1;
static unsigned long long fnv(const void *p, size_t n)
{
    const unsigned char *b = (const unsigned char *)p; unsigned long long h = 14695981039346656037ULL;
    while (n--) h = (h ^ *b++) * 1099511628211ULL;
    return h;
}
#define BEGIN(n) if (!only || strstr(n, only)) { const char *name = n; DWORD t0 = GetTickCount(); CALLGRIND_START_INSTRUMENTATION; CALLGRIND_ZERO_STATS; for (int rep = 0; rep < reps; rep++) {
#define END(hash) } CALLGRIND_DUMP_STATS_AT(name); CALLGRIND_STOP_INSTRUMENTATION; printf("%-24s %6lu ms  %016llx\n", name, GetTickCount() - t0, (unsigned long long)(hash)); fflush(stdout); }

static unsigned *make_pixels(int w, int h, int alpha_mode)
{
    unsigned *p = (unsigned *)malloc(w * h * 4); unsigned seed = 1234;
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
    {
        seed = seed * 1103515245 + 12345;
        unsigned a = alpha_mode == 0 ? 255 : alpha_mode == 1 ? (x < w / 4 ? 0 : x > w * 3 / 4 ? 255 : (seed >> 8) & 0xff) : (seed >> 8) & 0xff;
        p[y * w + x] = (a << 24) | ((x * 7 + y) & 0xff) << 16 | ((y * 3) & 0xff) << 8 | ((seed >> 16) & 0xff);
    }
    return p;
}

static unsigned long long hash_bitmap(GpBitmap *bm, int w, int h)
{
    BitmapData d; Rect r(0, 0, w, h); unsigned long long hsh = 0;
    if (GdipBitmapLockBits(bm, &r, ImageLockModeRead, PixelFormat32bppARGB, &d)) return 0;
    for (int y = 0; y < h; y++) hsh = hsh * 31 + fnv((char *)d.Scan0 + y * d.Stride, w * 4);
    GdipBitmapUnlockBits(bm, &d);
    return hsh;
}

int main(int argc, char **argv)
{
    only = argc > 1 && argv[1][0] ? argv[1] : NULL; if (argc > 2) reps = atoi(argv[2]);
    ULONG_PTR token; GdiplusStartupInput in; GdiplusStartup(&token, &in, NULL);
    const int W = 320, H = 240;
    unsigned *sprite = make_pixels(W, H, 1), *bg = make_pixels(W, H, 0), *noisy = make_pixels(W, H, 2);
    GpBitmap *src, *srcbg, *srcnoisy, *srcpre, *dst, *src24;
    GdipCreateBitmapFromScan0(W, H, W * 4, PixelFormat32bppARGB, (BYTE *)sprite, &src);
    GdipCreateBitmapFromScan0(W, H, W * 4, PixelFormat32bppARGB, (BYTE *)noisy, &srcnoisy);
    GdipCreateBitmapFromScan0(W, H, W * 4, PixelFormat32bppRGB, (BYTE *)bg, &srcbg);
    GdipCreateBitmapFromScan0(W, H, W * 4, PixelFormat32bppPARGB, (BYTE *)sprite, &srcpre);
    GdipCreateBitmapFromScan0(W, H, 0, PixelFormat32bppARGB, NULL, &dst);
    GdipCreateBitmapFromScan0(W, H, 0, PixelFormat24bppRGB, NULL, &src24);
    GpGraphics *g; GdipGetImageGraphicsContext(dst, &g);

    BITMAPINFO bi = {0}; bi.bmiHeader.biSize = sizeof(bi.bmiHeader); bi.bmiHeader.biWidth = 480; bi.bmiHeader.biHeight = -360;
    bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    void *dibbits; HDC hdc = CreateCompatibleDC(0); HBITMAP dib = CreateDIBSection(hdc, &bi, DIB_RGB_COLORS, &dibbits, NULL, 0);
    SelectObject(hdc, dib);
    GpGraphics *sg; GdipCreateFromHDC(hdc, &sg);

#define RESET(gr) do { GdipGraphicsClear(gr, 0xff204060); } while (0)
#define DIBHASH (GdiFlush(), fnv(dibbits, 480 * 360 * 4))

    GpImageAttributes *fade, *matrix;
    ColorMatrix cm = {{{1,0,0,0,0},{0,1,0,0,0},{0,0,1,0,0},{0,0,0,0.5f,0},{0,0,0,0,1}}};
    ColorMatrix cm2 = {{{0.3f,0.3f,0.3f,0,0},{0.59f,0.59f,0.59f,0,0},{0.11f,0.11f,0.11f,0,0},{0,0,0,1,0},{0.1f,0,-0.1f,0,1}}};
    GdipCreateImageAttributes(&fade); GdipSetImageAttributesColorMatrix(fade, ColorAdjustTypeBitmap, TRUE, &cm, NULL, ColorMatrixFlagsDefault);
    GdipCreateImageAttributes(&matrix); GdipSetImageAttributesColorMatrix(matrix, ColorAdjustTypeBitmap, TRUE, &cm2, NULL, ColorMatrixFlagsDefault);

    RESET(g); BEGIN("bmp.over.unscaled") GdipDrawImageRectI(g, (GpImage *)src, 0, 0, W, H); END(hash_bitmap(dst, W, H))
    RESET(g); BEGIN("bmp.over.pargb") GdipDrawImageRectI(g, (GpImage *)srcpre, 0, 0, W, H); END(hash_bitmap(dst, W, H))
    RESET(g); BEGIN("bmp.copy.opaque") GdipDrawImageRectI(g, (GpImage *)srcbg, 0, 0, W, H); END(hash_bitmap(dst, W, H))
    GdipGraphicsClear(g, 0x60804020); BEGIN("bmp.over.transdst") GdipDrawImageRectI(g, (GpImage *)srcnoisy, 0, 0, W, H); END(hash_bitmap(dst, W, H))
    RESET(g); BEGIN("bmp.fade") GdipDrawImageRectRectI(g, (GpImage *)src, 0, 0, W, H, 0, 0, W, H, UnitPixel, fade, NULL, NULL); END(hash_bitmap(dst, W, H))
    RESET(g); BEGIN("bmp.matrix") GdipDrawImageRectRectI(g, (GpImage *)src, 0, 0, W, H, 0, 0, W, H, UnitPixel, matrix, NULL, NULL); END(hash_bitmap(dst, W, H))
    RESET(g); BEGIN("bmp.scale.bilinear") GdipDrawImageRectI(g, (GpImage *)src, 3, 5, 300, 230); END(hash_bitmap(dst, W, H))
    RESET(g); GdipSetInterpolationMode(g, InterpolationModeNearestNeighbor); BEGIN("bmp.scale.nearest") GdipDrawImageRectI(g, (GpImage *)src, 3, 5, 300, 230); END(hash_bitmap(dst, W, H))
    GdipSetInterpolationMode(g, InterpolationModeDefault);
    RESET(g); { Point pts[3] = {Point(40, 0), Point(319, 40), Point(0, 200)}; BEGIN("bmp.rotate") GdipDrawImagePointsI(g, (GpImage *)src, (GpPoint *)pts, 3); END(hash_bitmap(dst, W, H)) }

    RESET(sg); BEGIN("dc.over.unscaled") GdipDrawImageRectI(sg, (GpImage *)src, 10, 10, W, H); END(DIBHASH)
    RESET(sg); BEGIN("dc.scale.bilinear") GdipDrawImageRectI(sg, (GpImage *)src, 0, 0, 480, 360); END(DIBHASH)
    RESET(sg); BEGIN("dc.scale.opaque") GdipDrawImageRectI(sg, (GpImage *)srcbg, 0, 0, 480, 360); END(DIBHASH)
    RESET(sg); BEGIN("dc.fade") GdipDrawImageRectRectI(sg, (GpImage *)src, 0, 0, W, H, 0, 0, W, H, UnitPixel, fade, NULL, NULL); END(DIBHASH)

    GpSolidFill *half, *solid; GdipCreateSolidFill(0x80ff8000, &half); GdipCreateSolidFill(0xff336699, &solid);
    RESET(g); BEGIN("bmp.fillrect.alpha") GdipFillRectangleI(g, (GpBrush *)half, 0, 0, W, H); END(hash_bitmap(dst, W, H))
    RESET(sg); BEGIN("dc.fillrect.alpha") GdipFillRectangleI(sg, (GpBrush *)half, 0, 0, 480, 360); END(DIBHASH)
    RESET(g); GdipSetSmoothingMode(g, SmoothingModeAntiAlias);
    BEGIN("bmp.fillellipse.aa") GdipFillEllipseI(g, (GpBrush *)half, 0, 0, W, H); END(hash_bitmap(dst, W, H))
    { GpLineGradient *lg; Point a(0, 0), b(W, H); GdipCreateLineBrushI((GpPoint *)&a, (GpPoint *)&b, 0xff000000, 0x80ffffff, WrapModeTile, &lg);
      RESET(g); BEGIN("bmp.fill.gradient") GdipFillRectangleI(g, (GpBrush *)lg, 0, 0, W, H); END(hash_bitmap(dst, W, H)) }
    { GpBitmap *cv; BEGIN("clone.24bpp") GdipCloneBitmapAreaI(0, 0, W, H, PixelFormat24bppRGB, src, &cv); END(hash_bitmap(cv, W, H))
      GpBitmap *back; BEGIN("clone.24to32") GdipCloneBitmapAreaI(0, 0, W, H, PixelFormat32bppARGB, cv, &back); END(hash_bitmap(back, W, H))
      BEGIN("clone.32topargb") GdipCloneBitmapAreaI(0, 0, W, H, PixelFormat32bppPARGB, src, &back); END(hash_bitmap(back, W, H)) }
    { BitmapData d; Rect r(0, 0, W, H); BEGIN("lock.pargb") GdipBitmapLockBits(srcpre, &r, ImageLockModeRead, PixelFormat32bppARGB, &d); END(fnv(d.Scan0, W * 4)) GdipBitmapUnlockBits(srcpre, &d); }
    {
        GpFontFamily *fam; GpFont *font; GdipCreateFontFamilyFromName(L"Tahoma", NULL, &fam); GdipCreateFont(fam, 20, 0, UnitPixel, &font);
        RectF rc(4, 4, W - 8, H - 8); const WCHAR *txt = L"The quick brown fox jumps over the lazy dog. The quick brown fox jumps over the lazy dog.";
        GdipSetTextRenderingHint(g, TextRenderingHintAntiAlias);
        RESET(g); BEGIN("bmp.drawstring") GdipDrawString(g, txt, -1, font, &rc, NULL, (GpBrush *)solid); END(hash_bitmap(dst, W, H))
        RESET(sg); BEGIN("dc.drawstring") GdipDrawString(sg, txt, -1, font, &rc, NULL, (GpBrush *)solid); END(DIBHASH)
    }
    return 0;
}
