/* Tables and small pictures every engine relies on: Shift-JIS conversion, kana/width mapping, sorting, dates,
 * StretchBlt/AlphaBlend/GradientFill/region results. The output of Windows and Wine is compared line by line. */
#include <stdio.h>
#include <string.h>
#include <windows.h>

static unsigned int hash(const void *p, size_t n)
{
    const unsigned char *b = p; unsigned int h = 2166136261u;
    while (n--) h = (h ^ *b++) * 16777619u;
    return h;
}

static void hexw(const WCHAR *s, int n) { for (int i = 0; i < n; i++) printf(" %04x", s[i]); }

static void sjis(UINT cp)
{
    CPINFO ci = {0};
    GetCPInfo(cp, &ci);
    printf("CP %u max=%u def=%02x lead=%02x-%02x %02x-%02x\n", cp, ci.MaxCharSize, ci.DefaultChar[0], ci.LeadByte[0], ci.LeadByte[1], ci.LeadByte[2], ci.LeadByte[3]);
    for (int lead = 0; lead < 256; lead++)
    {
        WCHAR row[256][4]; int len[256];
        memset(row, 0, sizeof(row));
        for (int t = 0; t < 256; t++)
        {
            char s[2] = { (char)lead, (char)t };
            len[t] = MultiByteToWideChar(cp, 0, s, 2, row[t], 4);
        }
        printf("M%u %02x %08x %08x\n", cp, lead, hash(row, sizeof(row)), hash(len, sizeof(len)));
    }
    for (int hi = 0; hi < 256; hi++)
    {
        char out[256][4]; BOOL def[256];
        memset(out, 0, sizeof(out));
        for (int lo = 0; lo < 256; lo++)
        {
            WCHAR c = hi << 8 | lo;
            def[lo] = FALSE;
            WideCharToMultiByte(cp, 0, &c, 1, out[lo], 4, NULL, &def[lo]);
        }
        printf("W%u %02x %08x %08x\n", cp, hi, hash(out, sizeof(out)), hash(def, sizeof(def)));
    }
}

static void invalid(void)
{
    static const char *t[] = { "\x81", "a\x81", "\x81\x20" "b", "\x82\x00z", "\xa0\xfd\xfe\xff\x80", "\xeb\x40", "\xf0\x40\xf9\xfc", "\x87\x90\x81\xe0", "\xed\x40\xfa\x5c", "\x81\x7f" "c" };
    static const int n[] = { 1, 2, 3, 3, 5, 2, 4, 4, 4, 3 };
    for (int i = 0; i < 10; i++)
        for (int f = 0; f < 2; f++)
        {
            WCHAR w[16]; int r;
            SetLastError(0);
            r = MultiByteToWideChar(932, f ? MB_ERR_INVALID_CHARS : 0, t[i], n[i], w, 16);
            printf("INV %d f=%d r=%d e=%lu", i, f, r, r ? 0 : GetLastError()); hexw(w, r); printf("\n");
        }
}

static void maps(void)
{
    static const struct { const char *n; DWORD f; } m[] = {
        {"half", LCMAP_HALFWIDTH}, {"full", LCMAP_FULLWIDTH}, {"hira", LCMAP_HIRAGANA}, {"kata", LCMAP_KATAKANA},
        {"upper", LCMAP_UPPERCASE}, {"lower", LCMAP_LOWERCASE}, {"halfkata", LCMAP_HALFWIDTH | LCMAP_KATAKANA},
        {"fullhira", LCMAP_FULLWIDTH | LCMAP_HIRAGANA}, {"trad", LCMAP_TRADITIONAL_CHINESE}, {"simp", LCMAP_SIMPLIFIED_CHINESE} };
    for (int k = 0; k < 10; k++)
        for (int c = 1; c < 0xffff; c++)
        {
            WCHAR s = c, d[8]; int r;
            if (c >= 0xd800 && c < 0xf900) continue;
            r = LCMapStringW(0x0411, m[k].f, &s, 1, d, 8);
            if (r != 1 || d[0] != s) { printf("MAP %s %04x", m[k].n, c); hexw(d, r); printf("\n"); }
        }
    static const WCHAR *w[] = { L"\xff76\xff9e\xff77\xff9f\xff8a\xff9f\xff73\xff9e", L"\x30ac\x30d1\x30f4\x30fb\x3001", L"ABC\xff21\x3042\xff71", L"\x309b\x309c\x30fc\xff0d\xff5e\x301c" };
    for (int i = 0; i < 4; i++) for (int k = 0; k < 8; k++)
    {
        WCHAR d[32]; int r = LCMapStringW(0x0411, m[k].f, w[i], -1, d, 32);
        printf("STR %d %s r=%d", i, m[k].n, r); hexw(d, r); printf("\n");
    }
}

static void types(void)
{
    static const DWORD k[] = { CT_CTYPE1, CT_CTYPE2, CT_CTYPE3 };
    for (int t = 0; t < 3; t++) for (int hi = 0; hi < 256; hi++)
    {
        WCHAR c[256]; WORD o[256];
        for (int i = 0; i < 256; i++) c[i] = hi << 8 | i;
        GetStringTypeW(k[t], c, 256, o);
        if (hi < 4 || (hi >= 0x20 && hi < 0x34) || hi == 0x4e || hi == 0xff)
            for (int i = 0; i < 256; i += 32) printf("TYPE%d %02x%02x %08x\n", t + 1, hi, i, hash(o + i, 64));
    }
}

static void sorting(void)
{
    static const WCHAR *w[] = { L"", L"a", L"A", L"b", L"\xff41", L"1", L"10", L"2", L"\xff11", L"-", L"_", L"a-b", L"ab", L"\x3042", L"\x3041", L"\x30a2", L"\xff71", L"\x3044",
        L"\x304b", L"\x304c", L"\x30ab", L"\x30ac", L"\xff76\xff9e", L"\x4e00", L"\x4e9c", L"\x65e5\x672c", L"\x65e5", L"\x30fc", L"\x3042\x30fc", L"\x30a2\x30a2", L"cg01.bmp", L"CG01.BMP", L"cg_01.bmp", L"cg 01" };
    static const struct { LCID l; DWORD f; } m[] = { {0x411,0}, {0x411,NORM_IGNORECASE}, {0x411,NORM_IGNORECASE|NORM_IGNOREKANATYPE|NORM_IGNOREWIDTH}, {0x411,SORT_STRINGSORT}, {0x409,0}, {0x409,NORM_IGNORECASE}, {0x7f,NORM_IGNORECASE} };
    int n = sizeof(w) / sizeof(*w);
    for (int k = 0; k < 7; k++) for (int i = 0; i < n; i++)
    {
        printf("CMP %lx/%lx %02d ", m[k].l, m[k].f, i);
        for (int j = 0; j < n; j++) putchar("?<=>"[CompareStringW(m[k].l, m[k].f, w[i], -1, w[j], -1)]);
        printf("\n");
    }
}

static void dates(void)
{
    static const LCID l[] = { 0x411, 0x409, 0x804, 0x412 };
    SYSTEMTIME st = { 2004, 2, 0, 9, 15, 4, 5, 60 };
    for (int i = 0; i < 4; i++)
    {
        WCHAR b[128]; int r;
        r = GetDateFormatW(l[i], DATE_SHORTDATE, &st, NULL, b, 128); printf("DATE %lx short", l[i]); hexw(b, r); printf("\n");
        r = GetDateFormatW(l[i], DATE_LONGDATE, &st, NULL, b, 128); printf("DATE %lx long", l[i]); hexw(b, r); printf("\n");
        r = GetDateFormatW(l[i], 0, &st, L"yyyy/MM/dd ddd dddd MMM MMMM gg", b, 128); printf("DATE %lx pic", l[i]); hexw(b, r); printf("\n");
        r = GetTimeFormatW(l[i], 0, &st, NULL, b, 128); printf("TIME %lx", l[i]); hexw(b, r); printf("\n");
        r = GetTimeFormatW(l[i], 0, &st, L"tt hh:mm:ss H", b, 128); printf("TIME %lx pic", l[i]); hexw(b, r); printf("\n");
        for (int t = 1; t < 0x60; t++)
            if ((r = GetLocaleInfoW(l[i], t, b, 128)) && t != 0x4) { printf("LOC %lx %02x", l[i], t); hexw(b, r); printf("\n"); }
    }
}

struct pic { HDC dc; HBITMAP bm; DWORD *px; int w, h; };
static struct pic mk(int w, int h, int bpp)
{
    struct pic p = { CreateCompatibleDC(0) };
    BITMAPINFO bi = {{ sizeof(BITMAPINFOHEADER), w, -h, 1, (WORD)bpp }};
    p.w = w; p.h = h;
    p.bm = CreateDIBSection(p.dc, &bi, 0, (void **)&p.px, NULL, 0);
    SelectObject(p.dc, p.bm);
    return p;
}
static void fill(struct pic *p)
{
    unsigned int s = 12345;
    for (int i = 0; i < p->w * p->h; i++)
    {
        s = s * 1103515245 + 12345;
        p->px[i] = (i % p->w) * 7 << 16 | (i / p->w) * 5 << 8 | ((s >> 16) & 255) | (DWORD)((i * 3) & 255) << 24;
    }
}
static void show(const char *name, struct pic *p)
{
    GdiFlush();
    for (int y = 0; y < p->h; y++)
    {
        printf("PIC %s %02d", name, y);
        for (int x = 0; x < p->w && x < 24; x++) printf(" %08lx", p->px[y * p->w + x]);
        printf("\n");
    }
}

static void pictures(void)
{
    static const int mode[] = { BLACKONWHITE, WHITEONBLACK, COLORONCOLOR, HALFTONE };
    static const int sz[][2] = { {20, 15}, {8, 6}, {16, 12}, {5, 12}, {24, 18} };
    struct pic a = mk(16, 12, 32);
    char n[64];
    fill(&a);
    for (int m = 0; m < 4; m++) for (int k = 0; k < 5; k++) for (int mirror = 0; mirror < 2; mirror++)
    {
        struct pic d = mk(24, 18, 32);
        SetStretchBltMode(d.dc, mode[m]); SetBrushOrgEx(d.dc, 0, 0, NULL);
        if (mirror) StretchBlt(d.dc, sz[k][0] - 1, 0, -sz[k][0], sz[k][1], a.dc, 0, 0, 16, 12, SRCCOPY);
        else StretchBlt(d.dc, 0, 0, sz[k][0], sz[k][1], a.dc, 0, 0, 16, 12, SRCCOPY);
        sprintf(n, "stretch-m%d-%dx%d-%d", mode[m], sz[k][0], sz[k][1], mirror); show(n, &d);
    }
    for (int alpha = 0; alpha < 3; alpha++) for (int af = 0; af < 2; af++) for (int s = 0; s < 2; s++)
    {
        struct pic d = mk(24, 18, 32); BLENDFUNCTION bf = { AC_SRC_OVER, 0, (BYTE)(alpha * 100 + 55), (BYTE)af }; BOOL r;
        struct pic pre = mk(16, 12, 32);
        for (int i = 0; i < 16 * 12; i++)
        {
            DWORD c = a.px[i], q = af ? c >> 24 : 255;
            pre.px[i] = c & 0xff000000 | ((c >> 16 & 255) * q / 255) << 16 | ((c >> 8 & 255) * q / 255) << 8 | (c & 255) * q / 255;
        }
        for (int i = 0; i < 24 * 18; i++) d.px[i] = 0x40c08020 + i;
        r = GdiAlphaBlend(d.dc, 0, 0, s ? 24 : 16, s ? 18 : 12, pre.dc, 0, 0, 16, 12, bf);
        sprintf(n, "alpha-%d-%d-%d-r%d", alpha, af, s, r); show(n, &d);
    }
    for (int s = 0; s < 2; s++)
    {
        struct pic d = mk(24, 18, 32);
        a.px[5] = a.px[37] = 0xff00ff;
        GdiTransparentBlt(d.dc, 0, 0, s ? 24 : 16, s ? 18 : 12, a.dc, 0, 0, 16, 12, 0xff00ff);
        sprintf(n, "transp-%d", s); show(n, &d);
    }
    for (int v = 0; v < 2; v++)
    {
        struct pic d = mk(24, 8, 32);
        TRIVERTEX t[2] = { {0, 0, 0x1000, 0x8000, 0xff00, 0}, {24, 8, 0xff00, 0x0000, 0x2000, 0} }; GRADIENT_RECT g = {0, 1};
        GdiGradientFill(d.dc, t, 2, &g, 1, v ? GRADIENT_FILL_RECT_V : GRADIENT_FILL_RECT_H);
        sprintf(n, "grad-%d", v); show(n, &d);
    }
    { /* 24 bpp and 8 bpp sources through StretchDIBits, 16 bpp target */
        BITMAPINFO bi = {{ sizeof(BITMAPINFOHEADER), 5, 4, 1, 24 }}; BYTE raw[64]; struct { BITMAPINFOHEADER h; RGBQUAD c[256]; } b8 = {{ sizeof(BITMAPINFOHEADER), 5, 4, 1, 8 }};
        struct pic d = mk(24, 18, 32), e = mk(24, 18, 32);
        for (int i = 0; i < 64; i++) raw[i] = i * 4;
        for (int i = 0; i < 256; i++) { b8.c[i].rgbRed = i; b8.c[i].rgbGreen = 255 - i; b8.c[i].rgbBlue = i ^ 0x55; }
        SetStretchBltMode(d.dc, COLORONCOLOR); SetStretchBltMode(e.dc, COLORONCOLOR);
        printf("SDI %d", StretchDIBits(d.dc, 1, 1, 15, 12, 0, 0, 5, 4, raw, &bi, 0, SRCCOPY));
        printf(" %d", StretchDIBits(e.dc, 1, 1, 7, 9, 1, 1, 3, 2, raw, (BITMAPINFO *)&b8, 0, SRCCOPY));
        printf(" %d\n", SetDIBitsToDevice(e.dc, 10, 10, 5, 3, 0, 1, 0, 4, raw, &bi, 0));
        show("sdi24", &d); show("sdi8", &e);
    }
    { /* pens, ellipse, round rect, polygon, region */
        struct pic d = mk(24, 18, 32); HRGN r = CreateEllipticRgn(2, 1, 20, 15), q = CreateRoundRectRgn(1, 1, 22, 16, 7, 5); POINT p[] = { {3, 2}, {20, 5}, {11, 16} };
        SelectObject(d.dc, CreatePen(PS_SOLID, 3, 0x2040ff)); SelectObject(d.dc, CreateSolidBrush(0x80ff00));
        RoundRect(d.dc, 1, 1, 22, 16, 7, 5); show("roundrect", &d);
        SelectObject(d.dc, GetStockObject(WHITE_PEN)); Ellipse(d.dc, 2, 1, 20, 15); show("ellipse", &d);
        Polygon(d.dc, p, 3); show("polygon", &d);
        FillRgn(d.dc, r, GetStockObject(GRAY_BRUSH)); show("ellrgn", &d); FillRgn(d.dc, q, GetStockObject(LTGRAY_BRUSH)); show("rrrgn", &d);
        MoveToEx(d.dc, 0, 0, NULL); LineTo(d.dc, 23, 9); Arc(d.dc, 1, 1, 22, 16, 20, 1, 3, 12); show("lines", &d);
    }
}

int main(void)
{
    printf("acp=%u\n", GetACP());
    sjis(932); sjis(936); sjis(950); sjis(949); sjis(1252);
    invalid(); maps(); types(); sorting(); dates(); pictures();
    return 0;
}
