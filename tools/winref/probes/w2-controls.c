#include "w2.h"
#include <commctrl.h>
/* Common controls used by launchers and engine config windows, with Japanese text. */
static HWND parent;
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_COMMAND) logf_(" cmd(%d,%d)", LOWORD(wp), HIWORD(wp));
    if (m == WM_HSCROLL) logf_(" hscroll(%d,%d)", LOWORD(wp), HIWORD(wp));
    if (m == WM_NOTIFY) logf_(" notify(%d)", ((NMHDR *)lp)->code);
    return DefWindowProcA(h, m, wp, lp);
}
static HWND ctl(const char *cls, DWORD style, int id) { return CreateWindowA(cls, "", WS_CHILD | WS_VISIBLE | style, 0, 0, 200, 100, parent, (HMENU)(INT_PTR)id, 0, 0); }
#define S(h, m, w, l) ((long)SendMessageA(h, m, (WPARAM)(w), (LPARAM)(l)))

int main(void)
{
    static const char *items[] = { "b", "A", "a", "\x82\xa0", "\x83""A", "\x88\x9f", "_x", "10", "9", "Zz", "\xb1", "-a" };
    WNDCLASSA wc = {0}; HWND l, c, e, t, p, b; char s[128], out[512]; int i, n;
    INITCOMMONCONTROLSEX ic = { sizeof(ic), ICC_BAR_CLASSES | ICC_PROGRESS_CLASS | ICC_WIN95_CLASSES };
    HMODULE cc = LoadLibraryA("comctl32.dll");
    BOOL (WINAPI *init)(const INITCOMMONCONTROLSEX *) = (void *)GetProcAddress(cc, "InitCommonControlsEx");
    P("init=%d", init(&ic));
    wc.lpfnWndProc = proc; wc.lpszClassName = "w2ct"; RegisterClassA(&wc);
    parent = CreateWindowA("w2ct", "c", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 20, 20, 400, 300, 0, 0, 0, 0);
    l = ctl("LISTBOX", LBS_SORT | LBS_NOTIFY, 1);
    for (i = 0; i < 12; i++) S(l, LB_ADDSTRING, 0, items[i]);
    out[0] = 0; for (i = 0; i < S(l, LB_GETCOUNT, 0, 0); i++) { S(l, LB_GETTEXT, i, s); strcat(out, s); strcat(out, ","); }
    printf("sorted:"); for (i = 0; out[i]; i++) printf("%02x ", (BYTE)out[i]); P("");
    P("find 'a'=%ld exact 'a'=%ld select 'z'=%ld find missing=%ld", S(l, LB_FINDSTRING, -1, "a"), S(l, LB_FINDSTRINGEXACT, -1, "a"), S(l, LB_SELECTSTRING, -1, "z"), S(l, LB_FINDSTRING, -1, "qq"));
    P("cursel=%ld textlen(kana)=%ld setcursel bad=%ld gettext bad=%ld", S(l, LB_GETCURSEL, 0, 0), S(l, LB_GETTEXTLEN, S(l, LB_FINDSTRING, -1, "\x82\xa0"), 0), S(l, LB_SETCURSEL, 99, 0), S(l, LB_GETTEXT, 99, s));
    P("itemheight=%ld", S(l, LB_GETITEMHEIGHT, 0, 0));
    msglog[0] = 0; S(l, LB_SETCURSEL, 2, 0); flushlog("LB_SETCURSEL notify");
    S(l, WM_KEYDOWN, VK_DOWN, 0); flushlog("lb key down");
    c = ctl("COMBOBOX", CBS_DROPDOWNLIST, 2);
    S(c, CB_ADDSTRING, 0, "640x480"); S(c, CB_ADDSTRING, 0, "800x600"); S(c, CB_ADDSTRING, 0, "1280x720");
    P("cb select 800=%ld text=%d exact case=%ld", S(c, CB_SELECTSTRING, -1, "800"), GetWindowTextA(c, s, sizeof(s)), S(c, CB_FINDSTRINGEXACT, -1, "640X480"));
    P("cb settext on droplist=%ld cursel=%ld", S(c, WM_SETTEXT, 0, "1280x720"), S(c, CB_GETCURSEL, 0, 0));
    msglog[0] = 0; S(c, CB_SETCURSEL, 0, 0); flushlog("CB_SETCURSEL notify"); S(c, WM_KEYDOWN, VK_DOWN, 0); flushlog("cb key down");
    e = ctl("EDIT", ES_MULTILINE | ES_AUTOVSCROLL, 3);
    msglog[0] = 0; SetWindowTextA(e, "\x82\xa0\x82\xa2\x82\xa4\r\nline2\nline3"); flushlog("edit SetWindowText notify");
    P("lines=%ld len=%d lineidx1=%ld linelen0=%ld", S(e, EM_GETLINECOUNT, 0, 0), GetWindowTextLengthA(e), S(e, EM_LINEINDEX, 1, 0), S(e, EM_LINELENGTH, 0, 0));
    memset(s, 'x', sizeof(s)); *(WORD *)s = 20; n = S(e, EM_GETLINE, 0, s); P("getline=%d %02x %02x %02x", n, (BYTE)s[0], (BYTE)s[5], (BYTE)s[6]);
    S(e, EM_SETSEL, 0, 2); S(e, EM_REPLACESEL, 0, "Q"); P("after replace len=%d", GetWindowTextLengthA(e));
    S(e, EM_SETSEL, 0, -1); { DWORD a = 0, z = 0; S(e, EM_GETSEL, &a, &z); P("selall=%lu,%lu limit=%ld", a, z, S(e, EM_GETLIMITTEXT, 0, 0)); }
    b = ctl("BUTTON", BS_AUTOCHECKBOX, 4); msglog[0] = 0; S(b, BM_CLICK, 0, 0); flushlog("BM_CLICK"); P("check=%ld state=%lx", S(b, BM_GETCHECK, 0, 0), S(b, BM_GETSTATE, 0, 0) & ~BST_FOCUS);
    t = ctl("msctls_trackbar32", TBS_AUTOTICKS, 5);
    P("tb default range=%ld..%ld page=%ld line=%ld", S(t, TBM_GETRANGEMIN, 0, 0), S(t, TBM_GETRANGEMAX, 0, 0), S(t, TBM_GETPAGESIZE, 0, 0), S(t, TBM_GETLINESIZE, 0, 0));
    S(t, TBM_SETRANGE, TRUE, MAKELONG(0, 10)); S(t, TBM_SETPOS, TRUE, 50); P("tb pos clamp=%ld page=%ld", S(t, TBM_GETPOS, 0, 0), S(t, TBM_GETPAGESIZE, 0, 0));
    msglog[0] = 0; S(t, WM_KEYDOWN, VK_LEFT, 0); S(t, WM_KEYUP, VK_LEFT, 0); S(t, WM_KEYDOWN, VK_PRIOR, 0); S(t, WM_KEYUP, VK_PRIOR, 0); flushlog("tb keys"); P("tb pos=%ld", S(t, TBM_GETPOS, 0, 0));
    p = ctl("msctls_progress32", 0, 6);
    P("pg setpos=%ld setpos2=%ld delta=%ld pos=%ld", S(p, PBM_SETPOS, 30, 0), S(p, PBM_SETPOS, 500, 0), S(p, PBM_DELTAPOS, 5, 0), S(p, PBM_GETPOS, 0, 0));
    S(p, PBM_SETRANGE32, 0, 1000); S(p, PBM_SETSTEP, 300, 0); S(p, PBM_SETPOS, 900, 0); S(p, PBM_STEPIT, 0, 0); P("pg step wrap=%ld", S(p, PBM_GETPOS, 0, 0));
    {
        SCROLLINFO si = { sizeof(si), SIF_ALL, 0, 100, 10, 95, 0 }; HWND sc = ctl("SCROLLBAR", SBS_HORZ, 7); int pos = SetScrollInfo(sc, SB_CTL, &si, TRUE); P("scroll clamp pos=%d", pos);
    }
    return 0;
}
