/* gdi32 VN font scale: GetObject must report the requested height of fonts that were scaled and leave
 * every other font alone. Prints heights; with WINE_VN_FONT_SCALE set inside the process before the
 * first font call. i686-w64-mingw32-gcc -O2 rv-fontscale.c -o rv-fontscale.exe -lgdi32 */
#include <windows.h>
#include <stdio.h>

static int failures;
static void check(const char *what, long got, long want)
{
    printf("%s: %s %ld, want %ld\n", got == want ? "ok" : "FAIL", what, got, want);
    if (got != want) failures++;
}

int main(void)
{
    LOGFONTW lf = {0};
    LOGFONTA lfa;
    HFONT font, stock;
    TEXTMETRICW tm;
    HDC hdc;
    int h;

    SetEnvironmentVariableW(L"WINE_VN_FONT_SCALE", L"150");
    hdc = CreateCompatibleDC(0);
    /* A stock font is never created through CreateFontIndirect: 8 pt system dialog font. */
    stock = GetStockObject(DEFAULT_GUI_FONT);
    GetObjectW(stock, sizeof(lf), &lf);
    SelectObject(hdc, stock);
    GetTextMetricsW(hdc, &tm);
    h = lf.lfHeight < 0 ? -lf.lfHeight : lf.lfHeight;
    check("stock font height matches its text metrics",
          h == tm.tmHeight - tm.tmInternalLeading || h == tm.tmHeight, 1);

    memset(&lf, 0, sizeof(lf));
    lstrcpyW(lf.lfFaceName, L"Tahoma");
    for (h = -7; h >= -40; h -= 11)
    {
        lf.lfHeight = h;
        font = CreateFontIndirectW(&lf);
        memset(&lfa, 0, sizeof(lfa));
        GetObjectA(font, sizeof(lfa), &lfa);
        check("requested height", lfa.lfHeight, h);
        SelectObject(hdc, font);
        GetTextMetricsW(hdc, &tm);
        check("glyphs are scaled", tm.tmHeight - tm.tmInternalLeading > -h, 1);
        SelectObject(hdc, stock);
        DeleteObject(font);
    }
    DeleteDC(hdc);
    return failures;
}
