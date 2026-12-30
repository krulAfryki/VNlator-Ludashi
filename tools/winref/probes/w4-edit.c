#include "w2.h"
/* ANSI edit control with Japanese text (name entry, serial dialogs): are positions bytes or characters? */
static void dump(const char *label, HWND e)
{
    WCHAR w[128]; int i, n = GetWindowTextW(e, w, 128);
    printf("%s:", label); for (i = 0; i < n; i++) printf(w[i] < 127 && w[i] > 31 ? "%c" : "<%04x>", w[i]); P("");
}
static void one(const char *label, DWORD charset, const char *face)
{
    HWND p = CreateWindowExW(0, L"#32770", L"", WS_POPUP, 0, 0, 300, 200, 0, 0, 0, 0), e;
    DWORD a = 9, b = 9; int i; HFONT f = 0; char buf[128]; HDC dc; TEXTMETRICA tm; static const char sj[] = "\x82\xa0\x82\xa2\x82\xa4";
    e = CreateWindowExA(0, "EDIT", "", WS_CHILD | WS_VISIBLE | ES_MULTILINE | ES_AUTOVSCROLL, 0, 0, 290, 150, p, 0, 0, 0);
    if (face) { f = CreateFontA(-16, 0, 0, 0, 400, 0, 0, 0, charset, 0, 0, 0, 0, face); SendMessageA(e, WM_SETFONT, (WPARAM)f, 0); }
    dc = GetDC(e); if (f) SelectObject(dc, f); GetTextMetricsA(dc, &tm); ReleaseDC(e, dc);
    P("== %s: unicode=%d charset=%d", label, IsWindowUnicode(e), tm.tmCharSet);
    SetWindowTextW(e, L"\u3042\u3044\u3046\r\nab\u6f22\u5b57\nz");
    P("lines=%ld textlenA=%ld lineindex1=%ld linelen0=%ld", SendMessageA(e, EM_GETLINECOUNT, 0, 0), SendMessageA(e, WM_GETTEXTLENGTH, 0, 0), SendMessageA(e, EM_LINEINDEX, 1, 0), SendMessageA(e, EM_LINELENGTH, 0, 0));
    P("linefromchar 6=%ld 7=%ld", SendMessageA(e, EM_LINEFROMCHAR, 6, 0), SendMessageA(e, EM_LINEFROMCHAR, 7, 0));
    memset(buf, '.', sizeof(buf)); *(WORD *)buf = 64; i = SendMessageA(e, EM_GETLINE, 0, (LPARAM)buf); P("getline=%d %02x %02x %02x %02x", i, (BYTE)buf[0], (BYTE)buf[1], (BYTE)buf[2], (BYTE)buf[3]);
    SendMessageA(e, EM_SETSEL, 2, 4); SendMessageA(e, EM_GETSEL, (WPARAM)&a, (LPARAM)&b); P("setsel 2,4 -> %lu,%lu", a, b);
    SendMessageA(e, EM_REPLACESEL, 0, (LPARAM)"Q"); dump("replace", e);
    SendMessageA(e, EM_SETSEL, 1, 3); SendMessageA(e, EM_GETSEL, (WPARAM)&a, (LPARAM)&b); P("setsel 1,3 -> %lu,%lu", a, b); SendMessageA(e, EM_REPLACESEL, 0, (LPARAM)"R"); dump("replace inside", e);
    SetWindowTextW(e, L""); SendMessageA(e, EM_LIMITTEXT, 4, 0); P("limit=%ld", SendMessageA(e, EM_GETLIMITTEXT, 0, 0));
    for (i = 0; i < 6; i++) PostMessageA(e, WM_CHAR, (BYTE)sj[i], 1);
    pump(100); dump("typed limit 4", e);
    SetWindowTextW(e, L""); SendMessageA(e, EM_LIMITTEXT, 0, 0); SendMessageA(e, EM_REPLACESEL, 0, (LPARAM)sj); dump("replacesel sjis", e);
    DestroyWindow(p); if (f) DeleteObject(f);
}
int main(void)
{
    P("acp=%u lead82=%d layout=%04x", GetACP(), IsDBCSLeadByte(0x82), LOWORD(GetKeyboardLayout(0)));
    one("default font", 0, NULL);
    one("MS Gothic shiftjis", SHIFTJIS_CHARSET, "MS Gothic");
    one("Arial ansi", ANSI_CHARSET, "Arial");
    return 0;
}
