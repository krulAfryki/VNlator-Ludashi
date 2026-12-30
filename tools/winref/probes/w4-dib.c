#include "w2.h"
/* DIB sections of every depth, partial SetDIBitsToDevice / StretchDIBits, regions: what GDI engines draw with. */
static struct { BITMAPINFOHEADER h; DWORD c[256]; } bi;
static void head(int w, int h, int bpp)
{
    int i; memset(&bi, 0, sizeof(bi)); bi.h.biSize = sizeof(bi.h); bi.h.biWidth = w; bi.h.biHeight = h; bi.h.biPlanes = 1; bi.h.biBitCount = bpp;
    for (i = 0; i < 256; i++) bi.c[i] = i * 0x010203;
}
static void row(const char *l, HDC dc, int y)
{
    int x; printf("%s y%d:", l, y); for (x = 0; x < 8; x++) printf(" %06lx", GetPixel(dc, x, y)); P("");
}
int main(void)
{
    static const int depths[] = { 1, 4, 8, 16, 24, 32 }; HDC dc = CreateCompatibleDC(NULL), src; void *bits, *sbits; HBITMAP bm, sbm; int i, j, r; DIBSECTION ds; BYTE data[8 * 8 * 4]; RECT all = {0, 0, 8, 8};
    head(8, -8, 32); bm = CreateDIBSection(dc, (BITMAPINFO *)&bi, DIB_RGB_COLORS, &bits, NULL, 0); SelectObject(dc, bm);
    for (i = 0; i < 6; i++)
    {
        head(7, 5, depths[i]); src = CreateCompatibleDC(NULL); sbm = CreateDIBSection(dc, (BITMAPINFO *)&bi, DIB_RGB_COLORS, &sbits, NULL, 0); SelectObject(src, sbm);
        memset(&ds, 0, sizeof(ds)); r = GetObjectW(sbm, sizeof(ds), &ds); P("depth %d: obj=%d stride=%ld height=%ld clrused=%lu masks=%lx,%lx,%lx", depths[i], r, ds.dsBm.bmWidthBytes, ds.dsBmih.biHeight, ds.dsBmih.biClrUsed, ds.dsBitfields[0], ds.dsBitfields[1], ds.dsBitfields[2]);
        SetPixel(src, 1, 1, 0x3366cc); P(" setpixel reads %06lx", GetPixel(src, 1, 1));
        DeleteDC(src); DeleteObject(sbm);
    }
    for (j = 0; j < (int)sizeof(data); j++) data[j] = j * 7;
    for (i = 0; i < 6; i++)
    {
        head(8, 8, depths[i]); FillRect(dc, &all, GetStockObject(WHITE_BRUSH));
        r = SetDIBitsToDevice(dc, 1, 1, 4, 4, 2, 2, 0, 8, data, (BITMAPINFO *)&bi, DIB_RGB_COLORS); printf("setdib %d ret=%d", depths[i], r); P(""); row(" ", dc, 1); row(" ", dc, 4);
        FillRect(dc, &all, GetStockObject(WHITE_BRUSH));
        r = SetDIBitsToDevice(dc, 0, 0, 8, 8, 0, 0, 2, 3, data, (BITMAPINFO *)&bi, DIB_RGB_COLORS); P("setdib scans 2+3 ret=%d", r); row(" ", dc, 2); row(" ", dc, 5); row(" ", dc, 7);
        FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); SetStretchBltMode(dc, COLORONCOLOR);
        r = StretchDIBits(dc, 0, 0, 8, 8, 1, 1, 3, 3, data, (BITMAPINFO *)&bi, DIB_RGB_COLORS, SRCCOPY); P("stretch ret=%d", r); row(" ", dc, 0); row(" ", dc, 7);
        FillRect(dc, &all, GetStockObject(WHITE_BRUSH));
        r = StretchDIBits(dc, 7, 7, -8, -8, 0, 0, 8, 8, data, (BITMAPINFO *)&bi, DIB_RGB_COLORS, SRCCOPY); P("mirror ret=%d", r); row(" ", dc, 0); row(" ", dc, 7);
    }
    { HRGN a = CreateRectRgn(0, 0, 10, 10), b = CreateRectRgn(5, 5, 20, 20), c = CreateRectRgn(0, 0, 0, 0), e = CreateEllipticRgn(0, 0, 9, 7), rr = CreateRoundRectRgn(0, 0, 20, 12, 7, 7); POINT pt[4] = {{0, 0}, {10, 0}, {0, 10}, {10, 10}}; HRGN p = CreatePolygonRgn(pt, 4, ALTERNATE); RECT box; BYTE buf[1024]; HRGN list[3]; static const char *nm[] = { "ellipse", "round", "bowtie" };
      for (i = 1; i <= 5; i++) { r = CombineRgn(c, a, b, i); GetRgnBox(c, &box); P("combine %d: type=%d box=%ld,%ld,%ld,%ld", i, r, box.left, box.top, box.right, box.bottom); }
      list[0] = e; list[1] = rr; list[2] = p;
      for (i = 0; i < 3; i++) { RGNDATA *d = (RGNDATA *)buf; RECT *rc = (RECT *)d->Buffer; r = GetRegionData(list[i], sizeof(buf), d); printf("%s: n=%lu:", nm[i], r ? d->rdh.nCount : 0); for (j = 0; r && j < (int)d->rdh.nCount && j < 12; j++) printf(" %ld,%ld,%ld,%ld", rc[j].left, rc[j].top, rc[j].right, rc[j].bottom); P(""); }
      FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); SelectClipRgn(dc, e); r = IntersectClipRect(dc, 2, 1, 8, 6); GetClipBox(dc, &box); P("clip: type=%d box=%ld,%ld,%ld,%ld", r, box.left, box.top, box.right, box.bottom);
      FillRect(dc, &all, GetStockObject(BLACK_BRUSH)); SelectClipRgn(dc, NULL); for (i = 0; i < 8; i++) row("clipfill", dc, i);
      P("ptinregion=%d rectin=%d offset=%d equal=%d", PtInRegion(e, 0, 0), RectInRegion(a, &all), OffsetRgn(a, 3, 3), EqualRgn(a, b)); }
    { struct { WORD v, n; PALETTEENTRY e[4]; } lp = { 0x300, 4, {{0, 0, 0, 0}, {255, 0, 0, 0}, {0, 255, 0, 0}, {0, 0, 255, 0}} }; HPALETTE pal = CreatePalette((LOGPALETTE *)&lp); PALETTEENTRY pe[4];
      P("palette: nearest=%u", GetNearestPaletteIndex(pal, RGB(200, 30, 10))); SelectPalette(dc, pal, FALSE); P("realize=%u", RealizePalette(dc)); SetPixel(dc, 0, 0, PALETTEINDEX(2)); P("index pixel=%06lx", GetPixel(dc, 0, 0)); SetPixel(dc, 0, 0, PALETTERGB(10, 20, 250)); P("palettergb pixel=%06lx", GetPixel(dc, 0, 0));
      pe[0] = lp.e[3]; P("animate=%d set=%u", AnimatePalette(pal, 1, 1, pe), SetPaletteEntries(pal, 2, 1, pe)); GetPaletteEntries(pal, 0, 4, pe); P("entries %02x%02x%02x %02x%02x%02x", pe[1].peRed, pe[1].peGreen, pe[1].peBlue, pe[2].peRed, pe[2].peGreen, pe[2].peBlue); }
    return 0;
}
