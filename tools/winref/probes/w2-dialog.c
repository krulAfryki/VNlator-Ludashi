#include "w2.h"
/* A modal dialog built in memory (launcher and config windows): default button, Esc, Tab, dialog units. */
static HWND dlg;
static int step;
static WORD *str(WORD *p, const char *s) { return p + MultiByteToWideChar(932, 0, s, -1, (WCHAR *)p, 64); }
static WORD *item(WORD *p, DWORD style, int x, int y, int w, int h, int id, WORD cls, const char *text)
{
    DLGITEMTEMPLATE *t;
    p = (WORD *)(((UINT_PTR)p + 3) & ~3);
    t = (DLGITEMTEMPLATE *)p;
    t->style = style | WS_CHILD | WS_VISIBLE; t->dwExtendedStyle = 0; t->x = x; t->y = y; t->cx = w; t->cy = h; t->id = id;
    p = (WORD *)(t + 1); *p++ = 0xffff; *p++ = cls; p = str(p, text); *p++ = 0;
    return p;
}
static void key(HWND d, int vk)
{
    MSG msg = {0};
    msg.hwnd = GetFocus(); msg.message = WM_KEYDOWN; msg.wParam = vk; msg.lParam = 1;
    PostMessageA(msg.hwnd, WM_KEYDOWN, vk, 1);
}
static INT_PTR CALLBACK proc(HWND d, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_INITDIALOG)
    {
        RECT u = {4, 8, 186, 90}, c, r; char face[64] = ""; HDC dc; TEXTMETRICA tm; HFONT f;
        dlg = d;
        MapDialogRect(d, &u); GetClientRect(d, &c);
        P("map 4,8,186,90 -> %ld,%ld,%ld,%ld client=%ldx%ld base=%08lx", u.left, u.top, u.right, u.bottom, c.right, c.bottom, GetDialogBaseUnits());
        f = (HFONT)SendMessageA(d, WM_GETFONT, 0, 0); dc = GetDC(d); SelectObject(dc, f); GetTextFaceA(dc, sizeof(face), face); GetTextMetricsA(dc, &tm);
        P("font=%s h=%ld avg=%ld weight=%ld", face, tm.tmHeight, tm.tmAveCharWidth, tm.tmWeight); ReleaseDC(d, dc);
        GetWindowRect(GetDlgItem(d, 100), &r); MapWindowPoints(NULL, d, (POINT *)&r, 2);
        P("edit rect=%ld,%ld,%ld,%ld focusarg=%d defid=%lx", r.left, r.top, r.right, r.bottom, GetDlgCtrlID((HWND)wp), SendMessageA(d, DM_GETDEFID, 0, 0));
        SetTimer(d, 1, 50, NULL);
        return TRUE;
    }
    if (m == WM_COMMAND)
    {
        if (LOWORD(wp) != 100) { P(" command id=%d code=%d focus=%d", LOWORD(wp), HIWORD(wp), GetDlgCtrlID(GetFocus())); }
        if (LOWORD(wp) == IDCANCEL && step > 6) EndDialog(d, 42);
        return TRUE;
    }
    if (m == WM_CLOSE) { P(" WM_CLOSE seen by proc"); return FALSE; }
    if (m == WM_TIMER)
    {
        BOOL ok; char t[32];
        switch (step++)
        {
        case 0: P("start focus=%d", GetDlgCtrlID(GetFocus())); key(d, VK_TAB); break;
        case 1: P("tab -> focus=%d defid=%lx", GetDlgCtrlID(GetFocus()), SendMessageA(d, DM_GETDEFID, 0, 0)); key(d, VK_TAB); break;
        case 2: P("tab -> focus=%d defid=%lx", GetDlgCtrlID(GetFocus()), SendMessageA(d, DM_GETDEFID, 0, 0)); key(d, VK_RETURN); break;
        case 3: SetFocus(GetDlgItem(d, 100)); SetDlgItemTextA(d, 100, "  -15abc"); P("enter in edit"); key(d, VK_RETURN); break;
        case 4: { int v = GetDlgItemInt(d, 100, &ok, TRUE); P("GetDlgItemInt '  -15abc'=%d ok=%d", v, ok); }
                SetDlgItemTextA(d, 100, " 42 "); { int v = GetDlgItemInt(d, 100, &ok, FALSE); P("' 42 '=%d ok=%d", v, ok); }
                SetDlgItemTextA(d, 100, "4294967296"); { int v = GetDlgItemInt(d, 100, &ok, FALSE); P("2^32=%d ok=%d", v, ok); }
                SetDlgItemInt(d, 100, (UINT)-7, TRUE); GetDlgItemTextA(d, 100, t, sizeof(t)); P("SetDlgItemInt=%s", t);
                CheckDlgButton(d, 103, BST_CHECKED); P("checked=%u", IsDlgButtonChecked(d, 103));
                CheckRadioButton(d, 104, 105, 105); P("radio=%u %u", IsDlgButtonChecked(d, 104), IsDlgButtonChecked(d, 105));
                SendDlgItemMessageA(d, 103, BM_CLICK, 0, 0); P("after click checked=%u", IsDlgButtonChecked(d, 103)); break;
        case 5: P("esc"); key(d, VK_ESCAPE); break;
        case 6: P("close"); PostMessageA(d, WM_CLOSE, 0, 0); break;
        case 8: P("giving up"); EndDialog(d, 1); break;
        }
        return TRUE;
    }
    return FALSE;
}

static void run(const char *face, int pt, DWORD style)
{
    static DWORD buf[512];
    DLGTEMPLATE *t = (DLGTEMPLATE *)buf; WORD *p; INT_PTR r;
    memset(buf, 0, sizeof(buf));
    t->style = style | DS_SETFONT; t->cdit = 6; t->x = 10; t->y = 10; t->cx = 190; t->cy = 100;
    p = (WORD *)(t + 1); *p++ = 0; *p++ = 0; p = str(p, "cfg"); *p++ = pt; p = str(p, face);
    p = item(p, ES_AUTOHSCROLL | WS_TABSTOP | WS_BORDER, 7, 7, 100, 14, 100, 0x81, "");
    p = item(p, BS_DEFPUSHBUTTON | WS_TABSTOP, 7, 30, 50, 14, IDOK, 0x80, "OK");
    p = item(p, BS_PUSHBUTTON | WS_TABSTOP, 60, 30, 50, 14, IDCANCEL, 0x80, "Cancel");
    p = item(p, BS_AUTOCHECKBOX | WS_TABSTOP, 7, 50, 80, 10, 103, 0x80, "check");
    p = item(p, BS_AUTORADIOBUTTON | WS_GROUP | WS_TABSTOP, 7, 64, 40, 10, 104, 0x80, "r1");
    p = item(p, BS_AUTORADIOBUTTON, 50, 64, 40, 10, 105, 0x80, "r2");
    step = 0;
    P("== %s %d", face, pt);
    r = DialogBoxIndirectParamA(GetModuleHandleA(NULL), t, NULL, proc, 0);
    P("result=%d", (int)r);
}

int main(void)
{
    run("MS Shell Dlg", 8, WS_POPUP | WS_CAPTION | WS_SYSMENU | DS_MODALFRAME);
    run("\x82l\x82r \x82o\x83S\x83V\x83b\x83N", 9, WS_POPUP | WS_CAPTION | DS_CENTER);
    run("MS UI Gothic", 9, WS_POPUP | WS_CAPTION);
    return 0;
}
