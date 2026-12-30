#include "w2.h"
/* Text metrics engines lay text out with: Japanese faces at odd sizes, dx arrays, rotated and vertical fonts. */
static HFONT font(const WCHAR *face, int h, int esc, DWORD cs, int quality)
{
    return CreateFontW(h, 0, esc, esc, 400, 0, 0, 0, cs, 0, 0, quality, 0, face);
}
static int ink(HDC dc, const RECT *r, RECT *box)
{
    int x, y, n = 0; SetRect(box, 999, 999, -1, -1);
    for (y = r->top; y < r->bottom; y++) for (x = r->left; x < r->right; x++) if (GetPixel(dc, x, y) == 0)
    { n++; if (x < box->left) box->left = x; if (y < box->top) box->top = y; if (x > box->right) box->right = x; if (y > box->bottom) box->bottom = y; }
    return n;
}
int main(void)
{
    static const struct { const char *n; const WCHAR *face; DWORD cs; } faces[] = { {"gothic", L"MS Gothic", SHIFTJIS_CHARSET}, {"pgothic", L"MS PGothic", SHIFTJIS_CHARSET}, {"uigothic", L"MS UI Gothic", SHIFTJIS_CHARSET}, {"mincho", L"MS Mincho", SHIFTJIS_CHARSET}, {"arial", L"Arial", ANSI_CHARSET}, {"courier", L"Courier New", ANSI_CHARSET} };
    static const int sizes[] = { -7, -11, -13, -17, -23, -31, 12, 24, 0 };
    static const WCHAR text[] = L"Aiw \u3042\u6f22\u3002\uff71";
    HDC dc = CreateCompatibleDC(NULL); BITMAPINFO bi = {{sizeof(BITMAPINFOHEADER), 256, -256, 1, 32, BI_RGB}}; void *bits; HBITMAP bm = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, &bits, NULL, 0);
    int i, s, n; SIZE sz; TEXTMETRICW tm; HFONT f; WCHAR name[64]; RECT all = {0, 0, 256, 256}, box;
    SelectObject(dc, bm);
    for (i = 0; i < 6; i++) for (s = 0; s < 9; s++)
    {
        f = font(faces[i].face, sizes[s], 0, faces[i].cs, NONANTIALIASED_QUALITY); SelectObject(dc, f);
        GetTextMetricsW(dc, &tm); GetTextFaceW(dc, 64, name); GetTextExtentPoint32W(dc, text, 8, &sz);
        printf("%s %d: h=%ld a=%ld il=%ld el=%ld avg=%ld max=%ld pf=%x sameface=%d ext=%ld,%ld", faces[i].n, sizes[s], tm.tmHeight, tm.tmAscent, tm.tmInternalLeading, tm.tmExternalLeading, tm.tmAveCharWidth, tm.tmMaxCharWidth, tm.tmPitchAndFamily, !lstrcmpiW(name, faces[i].face), sz.cx, sz.cy);
        { ABC abc[2] = {{0}}; BOOL r = GetCharABCWidthsW(dc, 'A', 'A', abc); BOOL r2 = GetCharABCWidthsW(dc, 0x3042, 0x3042, abc + 1); int w[4] = {0};
          GetCharWidth32W(dc, 'i', 'i', w); GetCharWidth32W(dc, 'W', 'W', w + 1);
          P(" abcA=%d:%d,%u,%d abcKana=%d:%d,%u,%d wi=%d wW=%d", r, abc[0].abcA, abc[0].abcB, abc[0].abcC, r2, abc[1].abcA, abc[1].abcB, abc[1].abcC, w[0], w[1]); }
        DeleteObject(SelectObject(dc, GetStockObject(SYSTEM_FONT)));
    }
    /* dx arrays, alignment, rotation, vertical face: bounding boxes of the drawn pixels */
    f = font(L"MS Gothic", -24, 0, SHIFTJIS_CHARSET, NONANTIALIASED_QUALITY); SelectObject(dc, f);
    { static const int dx[] = { 40, 10, 30 }; FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); ExtTextOutW(dc, 10, 10, 0, NULL, L"\u6f22AB", 3, dx); n = ink(dc, &all, &box); P("dx: box=%ld,%ld,%ld,%ld", box.left, box.top, box.right, box.bottom);
      FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); SetTextAlign(dc, TA_RIGHT | TA_BASELINE); ExtTextOutW(dc, 200, 100, 0, NULL, L"\u6f22AB", 3, dx); ink(dc, &all, &box); P("right baseline: box=%ld,%ld,%ld,%ld", box.left, box.top, box.right, box.bottom); SetTextAlign(dc, TA_LEFT | TA_TOP | TA_UPDATECP);
      MoveToEx(dc, 5, 5, NULL); TextOutW(dc, 0, 0, L"AB\u6f22", 3); { POINT p; GetCurrentPositionEx(dc, &p); P("updatecp: %ld,%ld", p.x, p.y); } SetTextAlign(dc, TA_LEFT | TA_TOP);
      { RECT r = {20, 20, 50, 30}; FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); ExtTextOutW(dc, 10, 10, ETO_CLIPPED, &r, L"\u6f22\u6f22\u6f22", 3, NULL); ink(dc, &all, &box); P("clipped: box=%ld,%ld,%ld,%ld", box.left, box.top, box.right, box.bottom); } }
    DeleteObject(SelectObject(dc, font(L"MS Gothic", -24, 900, SHIFTJIS_CHARSET, NONANTIALIASED_QUALITY)));
    FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); TextOutW(dc, 100, 200, L"\u4e00\u4e00", 2); ink(dc, &all, &box); P("rotated 90: box=%ld,%ld,%ld,%ld", box.left, box.top, box.right, box.bottom);
    GetTextExtentPoint32W(dc, L"\u4e00\u4e00", 2, &sz); P("rotated extent %ld,%ld", sz.cx, sz.cy);
    DeleteObject(SelectObject(dc, font(L"@MS Gothic", -24, 0, SHIFTJIS_CHARSET, NONANTIALIASED_QUALITY)));
    GetTextFaceW(dc, 64, name); GetTextMetricsW(dc, &tm); P("vertical: at=%d h=%ld", name[0] == '@', tm.tmHeight);
    { static const WCHAR ch[] = { 0x4e00, 'A', 0x3001, 0x3063, 0x30fc, 0x300c, 0xff71 }; for (i = 0; i < 7; i++) { FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); TextOutW(dc, 50, 50, ch + i, 1); ink(dc, &all, &box); GetTextExtentPoint32W(dc, ch + i, 1, &sz); P("vertical %04x: ext=%ld box=%ld,%ld,%ld,%ld", ch[i], sz.cx, box.left, box.top, box.right, box.bottom); } }
    { GLYPHMETRICS gm; MAT2 m = {{0, 1}, {0, 0}, {0, 0}, {0, 1}}; static const UINT fmt[] = { GGO_METRICS, GGO_BITMAP, GGO_GRAY4_BITMAP, GGO_GRAY8_BITMAP };
      DeleteObject(SelectObject(dc, font(L"MS Gothic", -23, 0, SHIFTJIS_CHARSET, DEFAULT_QUALITY)));
      for (i = 0; i < 4; i++) { memset(&gm, 0, sizeof(gm)); n = GetGlyphOutlineW(dc, 0x6f22, fmt[i], &gm, 0, NULL, &m); P("glyph fmt %u: size=%d box=%u,%u origin=%ld,%ld inc=%d", fmt[i], n, gm.gmBlackBoxX, gm.gmBlackBoxY, gm.gmptGlyphOrigin.x, gm.gmptGlyphOrigin.y, gm.gmCellIncX); }
      memset(&gm, 0, sizeof(gm)); n = GetGlyphOutlineW(dc, ' ', GGO_GRAY8_BITMAP, &gm, 0, NULL, &m); P("glyph space: size=%d box=%u,%u inc=%d", n, gm.gmBlackBoxX, gm.gmBlackBoxY, gm.gmCellIncX);
      n = GetGlyphOutlineA(dc, 0x8abf, GGO_METRICS, &gm, 0, NULL, &m); P("glyphA sjis: ret=%d inc=%d", n != GDI_ERROR, gm.gmCellIncX); }
    return 0;
}
