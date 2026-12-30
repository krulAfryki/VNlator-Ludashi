#include "w2.h"
#include "w6-font.h"
/* GDI metrics and pixels of a fixed font (w6-font.py): text layout of engines, free of installed fonts. */
static void box(HDC dc, const char *label)
{
    int x, y, l = 999, t = 999, r = -1, b = -1, n = 0;
    for (y = 0; y < 128; y++) for (x = 0; x < 256; x++) if (GetPixel(dc, x, y) != 0xffffff)
    { n++; if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y; }
    P("%s ink=%d box=%d,%d,%d,%d", label, n, l, t, r, b);
}
int main(void)
{
    static const WCHAR text[] = { 'A', 'W', 'i', ' ', 0x3042, 0x4e00, 'Z' };
    static const int sizes[] = { -8, -11, -16, -23, -40, 8, 16, 23, 40 };
    static const UINT fmts[] = { GGO_METRICS, GGO_BITMAP, GGO_GRAY2_BITMAP, GGO_GRAY4_BITMAP, GGO_GRAY8_BITMAP, GGO_NATIVE, GGO_BEZIER };
    DWORD count = 0; HDC dc = CreateCompatibleDC(NULL); BITMAPINFO bi = {{sizeof(BITMAPINFOHEADER), 256, -128, 1, 32, BI_RGB}}; void *bits;
    HANDLE h = AddFontMemResourceEx((void *)w6font, sizeof(w6font), NULL, &count); int i, j; MAT2 m = {{0, 1}, {0, 0}, {0, 0}, {0, 1}};
    SelectObject(dc, CreateDIBSection(dc, &bi, 0, &bits, NULL, 0)); P("added=%d fonts=%lu", h != NULL, count);
    for (i = 0; i < 9; i++)
    {
        HFONT f = CreateFontW(sizes[i], 0, 0, 0, 400, 0, 0, 0, DEFAULT_CHARSET, 0, 0, NONANTIALIASED_QUALITY, 0, L"W6Probe"); TEXTMETRICW tm; SIZE sz; int dx[8] = {0}, fit = 0, w[2] = {0}; ABC abc = {0}; WORD gi[7];
        SelectObject(dc, f); GetTextMetricsW(dc, &tm);
        P("%d tm h=%ld a=%ld d=%ld il=%ld el=%ld avg=%ld max=%ld over=%ld pf=%x cs=%u first=%x default=%x break=%x", sizes[i], tm.tmHeight, tm.tmAscent, tm.tmDescent, tm.tmInternalLeading, tm.tmExternalLeading, tm.tmAveCharWidth, tm.tmMaxCharWidth, tm.tmOverhang, tm.tmPitchAndFamily, tm.tmCharSet, tm.tmFirstChar, tm.tmDefaultChar, tm.tmBreakChar);
        GetTextExtentExPointW(dc, text, 7, 100, &fit, dx, &sz); P("%d extent=%ld,%ld fit=%d dx=%d,%d,%d,%d,%d,%d,%d", sizes[i], sz.cx, sz.cy, fit, dx[0], dx[1], dx[2], dx[3], dx[4], dx[5], dx[6]);
        GetCharWidth32W(dc, 'A', 'A', w); GetCharWidth32W(dc, 0x3042, 0x3042, w + 1); GetCharABCWidthsW(dc, 'W', 'W', &abc); P("%d width A=%d kana=%d abcW=%d,%u,%d", sizes[i], w[0], w[1], abc.abcA, abc.abcB, abc.abcC);
        GetGlyphIndicesW(dc, text, 7, gi, GGI_MARK_NONEXISTING_GLYPHS); P("%d glyphs=%u,%u,%u,%u,%u,%u,%u", sizes[i], gi[0], gi[1], gi[2], gi[3], gi[4], gi[5], gi[6]);
        for (j = 0; j < 7; j++)
        {
            GLYPHMETRICS g; BYTE buf[8192]; DWORD r; unsigned sum = 0, k;
            memset(&g, 0, sizeof(g)); memset(buf, 0, sizeof(buf)); r = GetGlyphOutlineW(dc, 0x3042, fmts[j], &g, sizeof(buf), buf, &m);
            for (k = 0; k < sizeof(buf); k++) sum += buf[k];
            P("%d outline fmt=%u size=%ld box=%u,%u origin=%ld,%ld inc=%d,%d sum=%u", sizes[i], fmts[j], fmts[j] == GGO_METRICS ? (long)(r != GDI_ERROR) : (long)r, g.gmBlackBoxX, g.gmBlackBoxY, g.gmptGlyphOrigin.x, g.gmptGlyphOrigin.y, g.gmCellIncX, g.gmCellIncY, sum);
        }
        PatBlt(dc, 0, 0, 256, 128, WHITENESS); SetBkMode(dc, TRANSPARENT); TextOutW(dc, 10, 20, text, 7); { char l[32]; sprintf(l, "%d textout", sizes[i]); box(dc, l); }
        PatBlt(dc, 0, 0, 256, 128, WHITENESS); SetBkMode(dc, OPAQUE); SetBkColor(dc, 0x808080); TextOutW(dc, 10, 20, text + 3, 1); { char l[32]; sprintf(l, "%d opaque space", sizes[i]); box(dc, l); }
        DeleteObject(SelectObject(dc, GetStockObject(SYSTEM_FONT)));
    }
    { static const struct { const char *n; int w, weight, italic, under; } v[] = { {"width 20", 20, 400, 0, 0}, {"bold", 0, 700, 0, 0}, {"italic", 0, 400, 1, 0}, {"underline", 0, 400, 0, 1} };
      for (i = 0; i < 4; i++) { TEXTMETRICW tm; SIZE sz; char l[32]; HFONT f = CreateFontW(-23, v[i].w, 0, 0, v[i].weight, v[i].italic, v[i].under, 0, DEFAULT_CHARSET, 0, 0, NONANTIALIASED_QUALITY, 0, L"W6Probe");
        SelectObject(dc, f); GetTextMetricsW(dc, &tm); GetTextExtentPoint32W(dc, text, 7, &sz); P("%s: extent=%ld,%ld avg=%ld max=%ld over=%ld", v[i].n, sz.cx, sz.cy, tm.tmAveCharWidth, tm.tmMaxCharWidth, tm.tmOverhang);
        PatBlt(dc, 0, 0, 256, 128, WHITENESS); SetBkMode(dc, TRANSPARENT); TextOutW(dc, 10, 20, text, 3); sprintf(l, "%s", v[i].n); box(dc, l); DeleteObject(SelectObject(dc, GetStockObject(SYSTEM_FONT))); } }
    return 0;
}
