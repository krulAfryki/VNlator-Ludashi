/* DrawText(DT_WORDBREAK) with Japanese text: Windows breaks between CJK characters (with kinsoku), Wine 11.9 only
 * walked back to white space when the first character that did not fit could not start a line.
 * i686-w64-mingw32-gcc -municode -o ui-drawtext-cjk.exe ui-drawtext-cjk.c -lgdi32 -luser32 */
#include <windows.h>
#include <stdio.h>

static int fails;

/* width of the first 'fit' characters; checks that the text needs 'lines' lines and no line is wider */
static void check(HDC hdc, const WCHAR *text, int fit, int lines, const char *what)
{
    TEXTMETRICW tm;
    SIZE size;
    RECT rect;
    int height, width;

    GetTextMetricsW(hdc, &tm);
    GetTextExtentPoint32W(hdc, text, fit, &size);
    width = size.cx + 1;
    SetRect(&rect, 0, 0, width, 1000);
    height = DrawTextW(hdc, text, -1, &rect, DT_CALCRECT | DT_WORDBREAK | DT_NOPREFIX);
    if (rect.right > width || height != lines * tm.tmHeight)
    {
        printf("FAIL %s: width %ld (limit %d), lines %d (want %d)\n", what, rect.right, width,
               (int)(height / tm.tmHeight), lines);
        fails++;
    }
    else printf("ok %s\n", what);
}

int wmain(void)
{
    HDC hdc = CreateCompatibleDC(NULL);
    HFONT font = CreateFontW(-16, 0, 0, 0, 400, 0, 0, 0, SHIFTJIS_CHARSET, 0, 0, 0, 0, L"MS Gothic");
    SelectObject(hdc, font);

    /* あああああああ。 : 。 must not start a line */
    check(hdc, L"\x3042\x3042\x3042\x3042\x3042\x3042\x3042\x3002", 7, 2, "period after the last fitting char");
    /* ああああああ」 */
    check(hdc, L"\x3042\x3042\x3042\x3042\x3042\x3042\x3042\x300d\x3042\x3042", 7, 2, "closing bracket");
    /* small kana ああああああっ */
    check(hdc, L"\x3042\x3042\x3042\x3042\x3042\x3042\x3042\x3063\x3066", 7, 2, "small kana");
    /* ああああああ「あ : 「 must not end a line */
    check(hdc, L"\x3042\x3042\x3042\x3042\x3042\x3042\x300c\x3042\x3042", 7, 2, "opening bracket at the end");
    /* "1 " + Japanese: must not wrap after the ASCII space only */
    check(hdc, L"1 \x3042\x3042\x3042\x3042\x3042\x3042\x3042\x3042\x3002", 10, 2, "space early in the line");
    /* Latin text is unchanged: break at the space, never inside a word or after a slash */
    check(hdc, L"aaaa bbbb/cccc", 10, 2, "latin words");
    printf("%d failure(s)\n", fails);
    return fails;
}
