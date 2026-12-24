/* Which font does the system give for a face name, character set and family, and at which sizes is text smoothed?
 * Output: one line per question, compared between Windows and our Wine. */
#include <windows.h>
#include <stdio.h>
static const char *u8(const WCHAR *w)
{
    static char b[4][256]; static int i; char *p = b[i++ & 3];
    WideCharToMultiByte(CP_UTF8, 0, w, -1, p, 256, 0, 0);
    return p;
}
static int levels(HDC dc)
{
    BITMAPINFO bi = {{sizeof(BITMAPINFOHEADER), 256, -64, 1, 32, 0}}; void *bits; char seen[256] = {0}; int i, n = 0;
    HBITMAP b = CreateDIBSection(dc, &bi, 0, &bits, 0, 0); HGDIOBJ old = SelectObject(dc, b);
    PatBlt(dc, 0, 0, 256, 64, WHITENESS); TextOutW(dc, 2, 2, L"\x3042\x6f22" L"Ab", 4); GdiFlush();
    for (i = 0; i < 256 * 64; i++) { int v = ((DWORD *)bits)[i] & 255; if (!seen[v]) { seen[v] = 1; n++; } }
    SelectObject(dc, old); DeleteObject(b); return n;
}
static int outline_levels(HDC dc, UINT ch, UINT fmt)
{
    static BYTE buf[65536]; MAT2 m = {{0,1},{0,0},{0,0},{0,1}}; GLYPHMETRICS g; char seen[256] = {0}; int i, n = 0;
    int size = GetGlyphOutlineW(dc, ch, fmt, &g, sizeof(buf), buf, &m);
    if (size <= 0) return size;
    for (i = 0; i < size; i++) if (!seen[buf[i]]) { seen[buf[i]] = 1; n++; }
    return n;
}
int main(void)
{
    static const WCHAR *faces[] = {L"", L"NoSuchFont", L"Arial", L"Times New Roman", L"Courier New", L"Tahoma", L"Verdana", L"Segoe UI",
        L"Georgia", L"Lucida Console", L"Consolas", L"Microsoft Sans Serif", L"MS Sans Serif", L"System", L"Terminal", L"FixedSys", L"Symbol",
        L"MS Shell Dlg", L"MS Shell Dlg 2", L"MS Gothic", L"\xff2d\xff33 \xff30\x30b4\x30b7\x30c3\x30af", L"MS Mincho", L"Meiryo", L"Meiryo UI",
        L"\x30e1\x30a4\x30ea\x30aa", L"Yu Gothic", L"\x6e38\x30b4\x30b7\x30c3\x30af", L"Yu Mincho", L"HG\x884c\x66f8\x4f53", L"SimSun", L"Gulim"};
    static const struct { const char *name; BYTE cs; } sets[] = {{"sjis", SHIFTJIS_CHARSET}, {"default", DEFAULT_CHARSET}, {"ansi", ANSI_CHARSET},
        {"gb", GB2312_CHARSET}, {"big5", CHINESEBIG5_CHARSET}, {"hangul", HANGEUL_CHARSET}};
    static const BYTE pf[] = {0, FIXED_PITCH | FF_MODERN, FIXED_PITCH, VARIABLE_PITCH | FF_SWISS, VARIABLE_PITCH | FF_ROMAN, FF_ROMAN, FF_DONTCARE | VARIABLE_PITCH};
    HDC dc = CreateCompatibleDC(0); unsigned i, j, k; int h; WCHAR got[64]; TEXTMETRICW t; HFONT f;
    printf("acp=%u\n", GetACP());
    for (j = 0; j < sizeof(sets) / sizeof(*sets); j++) for (i = 0; i < sizeof(faces) / sizeof(*faces); i++)
        for (k = 0; k < sizeof(pf); k++)
        {
            f = CreateFontW(-16, 0, 0, 0, 400, 0, 0, 0, sets[j].cs, 0, 0, 0, pf[k], faces[i]); SelectObject(dc, f);
            GetTextFaceW(dc, 64, got); GetTextMetricsW(dc, &t);
            printf("F %s [%s] pf=%02x -> %s H=%ld Ave=%ld Max=%ld pf=%02x cs=%d def=%04x brk=%04x\n", sets[j].name, u8(faces[i]), pf[k], u8(got), t.tmHeight,
                   t.tmAveCharWidth, t.tmMaxCharWidth, t.tmPitchAndFamily, t.tmCharSet, t.tmDefaultChar, t.tmBreakChar);
            SelectObject(dc, GetStockObject(SYSTEM_FONT)); DeleteObject(f);
        }
    for (i = 19; i < 24; i++) for (h = 8; h <= 48; h += h < 32 ? 1 : 4) for (k = 0; k < 4; k++)
    {
        static const BYTE q[] = {DEFAULT_QUALITY, NONANTIALIASED_QUALITY, ANTIALIASED_QUALITY, CLEARTYPE_QUALITY};
        if (k && h != 16 && h != 24 && h != 28) continue;
        f = CreateFontW(-h, 0, 0, 0, 400, 0, 0, 0, SHIFTJIS_CHARSET, 0, 0, q[k], 0, faces[i]); SelectObject(dc, f);
        printf("S [%s] %d q=%d textout=%d gray2=%d gray4=%d gray8=%d\n", u8(faces[i]), h, q[k], levels(dc),
               outline_levels(dc, 0x6f22, GGO_GRAY2_BITMAP), outline_levels(dc, 0x6f22, GGO_GRAY4_BITMAP), outline_levels(dc, 0x6f22, GGO_GRAY8_BITMAP));
        SelectObject(dc, GetStockObject(SYSTEM_FONT)); DeleteObject(f);
    }
    return 0;
}
