#include "w2.h"
#include <commdlg.h>
#include <cderr.h>
/* ANSI calls with Japanese text, for a process whose code page is 932 (manifest: Windows 11 / Server 2025; older
 * Windows stays at 1252 and prints acp=1252). Every step says what it stored, as code points, so a half converted
 * in another code page shows. "\x82\xa0\x82\xa2\x82\xa4" is hiragana a i u. */
#define AIU "\x82\xa0\x82\xa2\x82\xa4"
static void hex(const char *l, const char *s, int n) { int i; printf("%s:", l); for (i = 0; i < n; i++) printf(" %02x", (BYTE)s[i]); P(""); }
static void wide(const char *l, HWND h)
{
    WCHAR w[64]; int i, n = GetWindowTextW(h, w, 64); printf("%s:", l); for (i = 0; i < n; i++) printf(" %04x", w[i]); P("");
}
static void edit(HWND p)
{
    HWND e = CreateWindowExA(0, "EDIT", "", WS_CHILD | WS_VISIBLE | ES_AUTOHSCROLL, 0, 0, 280, 30, p, 0, 0, 0);
    DWORD a, b; char buf[64]; int i; static const int keys[] = { VK_END, VK_LEFT, VK_LEFT, VK_HOME, VK_RIGHT };
    SetFocus(e); SetWindowTextA(e, AIU "ab"); wide("set A, read W", e);
    P("len A=%ld W=%d", SendMessageA(e, WM_GETTEXTLENGTH, 0, 0), GetWindowTextLengthW(e));
    for (i = 0; i <= 4; i++) { SendMessageA(e, EM_SETSEL, i, i); SendMessageA(e, EM_GETSEL, (WPARAM)&a, (LPARAM)&b); P("caret %d -> %lu", i, a); }
    SendMessageA(e, EM_SETSEL, 0, 3); SendMessageA(e, EM_GETSEL, (WPARAM)&a, (LPARAM)&b); P("select 0,3 -> %lu,%lu", a, b);
    SendMessageA(e, EM_REPLACESEL, 0, (LPARAM)"Q"); wide("replaced", e);
    SetWindowTextA(e, AIU "ab"); SendMessageA(e, EM_SETSEL, 1, 1); SendMessageA(e, EM_REPLACESEL, 0, (LPARAM)"Q"); wide("insert inside a character", e);
    SetWindowTextA(e, AIU "ab");
    for (i = 0; i < 5; i++) { SendMessageA(e, WM_KEYDOWN, keys[i], 0); SendMessageA(e, EM_GETSEL, (WPARAM)&a, (LPARAM)&b); P("key %02x -> %lu", keys[i], a); }
    SendMessageA(e, EM_SETSEL, 4, 4); SendMessageA(e, WM_CHAR, 8, 0); wide("backspace at 4", e);
    SetWindowTextA(e, AIU "ab"); SendMessageA(e, EM_SETSEL, 0, 0); SendMessageA(e, WM_KEYDOWN, VK_DELETE, 0); wide("delete at 0", e);
    SetWindowTextA(e, AIU "ab");
    { LRESULT pos = SendMessageA(e, EM_POSFROMCHAR, 2, 0), pos4 = SendMessageA(e, EM_POSFROMCHAR, 4, 0); P("x of 2=%d x of 4=%d", (short)LOWORD(pos), (short)LOWORD(pos4));
      P("charfrompos end=%d", LOWORD(SendMessageA(e, EM_CHARFROMPOS, 0, MAKELPARAM(270, 5)))); }
    memset(buf, 'x', sizeof(buf)); i = GetWindowTextA(e, buf, 4); hex("gettext size 4", buf, 5);
    memset(buf, 'x', sizeof(buf)); *(WORD *)buf = 3; i = SendMessageA(e, EM_GETLINE, 0, (LPARAM)buf); P("getline 3 = %d", i); hex("getline", buf, 4);
    SetWindowTextA(e, ""); SendMessageA(e, EM_LIMITTEXT, 3, 0);
    for (i = 0; i < 6; i += 2) { PostMessageA(e, WM_CHAR, (BYTE)AIU[i], 1); PostMessageA(e, WM_CHAR, (BYTE)AIU[i + 1], 1); }
    pump(100); wide("typed with limit 3", e);
    SetWindowTextA(e, ""); SendMessageA(e, EM_LIMITTEXT, 3, 0); SendMessageA(e, EM_REPLACESEL, 0, (LPARAM)AIU); wide("replacesel with limit 3", e);
    DestroyWindow(e);
}
static void lists(HWND p)
{
    HWND l = CreateWindowExA(0, "LISTBOX", "", WS_CHILD | LBS_NOTIFY, 0, 0, 200, 100, p, 0, 0, 0), c = CreateWindowExA(0, "COMBOBOX", "", WS_CHILD | CBS_DROPDOWN, 0, 0, 200, 100, p, 0, 0, 0);
    char buf[64]; int n;
    SendMessageA(l, LB_ADDSTRING, 0, (LPARAM)AIU); P("lb textlen=%ld", SendMessageA(l, LB_GETTEXTLEN, 0, 0)); n = SendMessageA(l, LB_GETTEXT, 0, (LPARAM)buf); P("lb gettext=%d", n);
    P("lb prefix half=%ld prefix one=%ld", SendMessageA(l, LB_FINDSTRING, -1, (LPARAM)"\x82"), SendMessageA(l, LB_FINDSTRING, -1, (LPARAM)"\x82\xa0"));
    SendMessageA(c, CB_ADDSTRING, 0, (LPARAM)AIU); SendMessageA(c, CB_SETCURSEL, 0, 0); P("cb textlen=%ld windowlen=%d", SendMessageA(c, CB_GETLBTEXTLEN, 0, 0), GetWindowTextLengthA(c));
    SendMessageA(c, CB_LIMITTEXT, 3, 0); SetWindowTextA(c, "");
    { HWND e = GetWindow(c, GW_CHILD); for (n = 0; n < 6; n++) PostMessageA(e, WM_CHAR, (BYTE)AIU[n], 1); pump(100); wide("combo typed with limit 3", e); }
}
static void strings(HWND p)
{
    static const char s[] = "a\x82\xa0\x95\x5c" "b"; const char *q; char buf[64]; HWND st;
    printf("charnext:"); for (q = s; *q; q = CharNextA(q)) printf(" %d", (int)(q - s)); P("");
    printf("charnextex 932:"); for (q = s; *q; q = CharNextExA(932, q, 0)) printf(" %d", (int)(q - s)); P("");
    P("charprev end=%d prev of 3=%d", (int)(CharPrevA(s, s + 6) - s), (int)(CharPrevA(s, s + 3) - s));
    P("lead 82=%d 95=%d ex=%d", IsDBCSLeadByte(0x82), IsDBCSLeadByte(0x95), IsDBCSLeadByteEx(932, 0x82));
    memset(buf, 'x', 8); lstrcpynA(buf, AIU, 4); hex("lstrcpyn 4", buf, 5);
    P("lstrlen=%d upper=%d", lstrlenA(s), (CharUpperBuffA(memcpy(buf, s, 7), 6), memcmp(buf + 1, s + 1, 4) == 0));
    st = CreateWindowExA(0, "STATIC", AIU, WS_CHILD, 0, 0, 100, 20, p, (HMENU)5, 0, 0); wide("static created A", st);
    SetDlgItemTextA(p, 5, AIU "b"); wide("setdlgitemtext", st); memset(buf, 'x', 8); P("getdlgitemtext 4=%u", GetDlgItemTextA(p, 5, buf, 4)); hex("got", buf, 5);
    { int n = wsprintfA(buf, "%.3s|%c%c", AIU, 0x82, 0xa0); hex("wsprintf", buf, n); }
}
static void dialogfile(void)
{
    BOOL (WINAPI *save)(LPOPENFILENAMEA) = (void *)GetProcAddress(LoadLibraryA("comdlg32.dll"), "GetSaveFileNameA");
    OPENFILENAMEA o = {0}; char file[MAX_PATH] = AIU ".sav"; BOOL r;
    extern UINT_PTR CALLBACK ofnhook(HWND, UINT, WPARAM, LPARAM);
    o.lStructSize = sizeof(o); o.lpstrFile = file; o.nMaxFile = MAX_PATH; o.Flags = OFN_EXPLORER | OFN_ENABLEHOOK | OFN_NOCHANGEDIR; o.lpfnHook = ofnhook;
    r = save(&o); P("savedialog ret=%d offset=%d ext=%d", r, o.nFileOffset, o.nFileExtension); if (r) hex("name", file + o.nFileOffset, (int)strlen(file + o.nFileOffset));
}
UINT_PTR CALLBACK ofnhook(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_NOTIFY && ((NMHDR *)lp)->code == CDN_INITDONE) PostMessageA(h, WM_APP, 0, 0);
    if (m == WM_APP) PostMessageA(GetParent(h), WM_COMMAND, IDOK, 0);
    return 0;
}
static void gdi(void)
{
    HDC dc = CreateCompatibleDC(NULL); HFONT f = CreateFontA(-16, 0, 0, 0, 400, 0, 0, 0, SHIFTJIS_CHARSET, 0, 0, NONANTIALIASED_QUALITY, 0, "MS Gothic");
    SIZE sz; int dx[16] = {0}, w[2] = {0}, fit = -1, i; static const char s[] = "a" AIU "b"; TEXTMETRICA tm; GLYPHMETRICS gm; MAT2 mat = {{0, 1}, {0, 0}, {0, 0}, {0, 1}};
    BITMAPINFO bi = {{sizeof(BITMAPINFOHEADER), 200, -32, 1, 32, BI_RGB}}; void *bits; static const int step[] = { 20, 30, 40, 50, 60, 70, 10, 10 }; int x, right = -1, y;
    SelectObject(dc, CreateDIBSection(dc, &bi, 0, &bits, NULL, 0)); SelectObject(dc, f);
    GetTextMetricsA(dc, &tm); P("charset=%u codepage=%u", tm.tmCharSet, GetACP());
    GetTextExtentPoint32A(dc, s, 8, &sz); P("extent 8 bytes=%ld", sz.cx);
    GetTextExtentPoint32A(dc, s, 2, &sz); P("extent with half a character=%ld", sz.cx);
    GetTextExtentExPointA(dc, s, 8, 40, &fit, dx, &sz); printf("expoint fit=%d dx:", fit); for (i = 0; i < 8; i++) printf(" %d", dx[i]); P("");
    printf("charwidth32 82a0=%d", GetCharWidth32A(dc, 0x82a0, 0x82a0, w) ? w[0] : -1); P(" abcfloat ok=%d", GetCharWidthA(dc, 'a', 'a', w + 1));
    P("glyph 82a0=%d inc=%d", GetGlyphOutlineA(dc, 0x82a0, GGO_METRICS, &gm, 0, NULL, &mat) != GDI_ERROR, gm.gmCellIncX);
    PatBlt(dc, 0, 0, 200, 32, WHITENESS); SetBkMode(dc, TRANSPARENT); ExtTextOutA(dc, 0, 0, 0, NULL, s, 8, step);
    for (x = 0; x < 200; x++) for (y = 0; y < 32; y++) if (!(GetPixel(dc, x, y) & 0xffffff)) right = x;
    P("extTextOut with dx per byte: rightmost ink=%d", right);
}
int main(void)
{
    HWND p = CreateWindowExA(0, "#32770", "", WS_POPUP | WS_VISIBLE, 0, 0, 300, 200, 0, 0, 0, 0);
    P("acp=%u oem=%u", GetACP(), GetOEMCP()); edit(p); lists(p); strings(p); gdi(); dialogfile();
    return 0;
}
