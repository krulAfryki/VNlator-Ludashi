#include "w2.h"
#include <commdlg.h>
#include <cderr.h>
/* File dialogs with the program's own template (patchers and old save screens): Explorer style child template with
 * and without the stc32 placeholder, and a complete old style template. */
static WORD tmpl[2048];
static WORD *put_str(WORD *p, const WCHAR *s) { while ((*p++ = *s++)) ; return p; }
static WORD *align4(WORD *p) { return (WORD *)(((UINT_PTR)p + 3) & ~3); }
static WORD *item(WORD *p, WORD cls, DWORD style, int x, int y, int cx, int cy, WORD id, const WCHAR *text)
{
    DLGITEMTEMPLATE *it;
    p = align4(p); it = (DLGITEMTEMPLATE *)p; it->style = style | WS_CHILD | WS_VISIBLE; it->dwExtendedStyle = 0;
    it->x = x; it->y = y; it->cx = cx; it->cy = cy; it->id = id;
    p = (WORD *)(it + 1); *p++ = 0xffff; *p++ = cls; p = put_str(p, text); *p++ = 0; ((DLGTEMPLATE *)tmpl)->cdit++; return p;
}
static WORD *head(DWORD style, int cx, int cy)
{
    DLGTEMPLATE *d = (DLGTEMPLATE *)tmpl; WORD *p = (WORD *)(d + 1);
    memset(tmpl, 0, sizeof(tmpl)); d->style = style; d->cx = cx; d->cy = cy; *p++ = 0; *p++ = 0; *p++ = 0; return p;
}
static int old, saw_init;
static void rect_of(HWND d, int id, const char *name)
{
    HWND c = GetDlgItem(d, id); RECT r = {0}, w; POINT o = {0, 0};
    if (c) { GetWindowRect(c, &r); ClientToScreen(d, &o); OffsetRect(&r, -o.x, -o.y); }
    GetClientRect(d, &w); P(" %s: there=%d visible=%d inside=%d below-half=%d", name, c != 0, c && IsWindowVisible(c), c && r.left >= 0 && r.right <= w.right && r.bottom <= w.bottom, c && r.top > w.bottom / 2);
}
static UINT_PTR CALLBACK hook(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_INITDIALOG) { saw_init = 1; P(" init"); CheckDlgButton(h, 1001, BST_CHECKED); if (old) PostMessageA(h, WM_APP, 0, 0); return TRUE; }
    if (m == WM_NOTIFY && ((NMHDR *)lp)->code == CDN_INITDONE) PostMessageA(h, WM_APP, 0, 0);
    if (m == WM_APP)
    {
        HWND d = old ? h : GetParent(h); RECT a, b;
        GetClientRect(d, &a); GetClientRect(h, &b);
        rect_of(h, 1001, "check"); P(" checked=%d", IsDlgButtonChecked(h, 1001));
        rect_of(d, IDOK, "ok"); if (!old) P(" child covers dialog width=%d height=%d", b.right >= a.right - 20, b.bottom >= a.bottom - 20);
        SetDlgItemTextA(d, !old && GetDlgItem(d, 0x47c) ? 0x47c : 0x480, "w5tmpl.sav");
        PostMessageA(d, WM_COMMAND, IDOK, 0); return TRUE;
    }
    return FALSE;
}
static DWORD WINAPI watchdog(void *p) { Sleep(30000); P("timeout: dialog did not close"); ExitProcess(3); return 0; }
static UINT alloc = GMEM_FIXED;
static void run(const char *label, DWORD flags)
{
    BOOL (WINAPI *open_)(LPOPENFILENAMEA); DWORD (WINAPI *error)(void); HMODULE m = LoadLibraryA("comdlg32.dll");
    OPENFILENAMEA o = {0}; char file[MAX_PATH] = ""; BOOL r; HGLOBAL g = GlobalAlloc(alloc, sizeof(tmpl));
    memcpy(GlobalLock(g), tmpl, sizeof(tmpl)); GlobalUnlock(g);
    open_ = (void *)GetProcAddress(m, "GetSaveFileNameA"); error = (void *)GetProcAddress(m, "CommDlgExtendedError");
    o.lStructSize = sizeof(o); o.lpstrFile = file; o.nMaxFile = MAX_PATH; o.lpstrFilter = "save\0*.sav\0";
    o.Flags = flags | OFN_ENABLEHOOK | OFN_ENABLETEMPLATEHANDLE | OFN_NOCHANGEDIR; o.lpfnHook = hook; o.hInstance = (HINSTANCE)g;
    old = !(flags & OFN_EXPLORER); saw_init = 0;
    P("== %s", label); r = open_(&o); P(" ret=%d err=%04lx init=%d tail=%s", r, error(), saw_init, r ? file + o.nFileOffset : "-");
    GlobalFree(g);
}
int main(void)
{
    WORD *p; int i;
    static const struct { WORD cls; DWORD style; int x, y, cx, cy; WORD id; } std[] = {
        {0x82, 0, 6, 6, 76, 9, 0x442}, {0x81, ES_AUTOHSCROLL | WS_BORDER | WS_TABSTOP, 6, 16, 90, 12, 0x480},
        {0x83, LBS_SORT | LBS_NOTIFY | LBS_OWNERDRAWFIXED | LBS_HASSTRINGS | WS_BORDER | WS_VSCROLL, 6, 32, 90, 68, 0x460},
        {0x82, 0, 110, 6, 92, 9, 0x443}, {0x82, 0, 110, 18, 92, 9, 0x440},
        {0x83, LBS_SORT | LBS_NOTIFY | LBS_OWNERDRAWFIXED | LBS_HASSTRINGS | WS_BORDER | WS_VSCROLL, 110, 32, 92, 68, 0x461},
        {0x82, 0, 6, 104, 90, 9, 0x441}, {0x85, CBS_DROPDOWNLIST | CBS_OWNERDRAWFIXED | CBS_HASSTRINGS | WS_TABSTOP, 6, 114, 90, 36, 0x470},
        {0x82, 0, 110, 104, 92, 9, 0x443}, {0x85, CBS_DROPDOWNLIST | CBS_OWNERDRAWFIXED | CBS_HASSTRINGS | WS_VSCROLL | WS_TABSTOP, 110, 114, 92, 68, 0x471},
        {0x80, BS_DEFPUSHBUTTON | WS_TABSTOP, 208, 6, 50, 14, IDOK}, {0x80, WS_TABSTOP, 208, 24, 50, 14, IDCANCEL},
        {0x80, BS_AUTOCHECKBOX | WS_TABSTOP, 6, 140, 90, 12, 1001} };
    CreateThread(NULL, 0, watchdog, NULL, 0, NULL); remove("w5tmpl.sav");
    p = head(WS_CHILD | WS_CLIPSIBLINGS | DS_3DLOOK | DS_CONTROL, 200, 20); item(p, 0x80, BS_AUTOCHECKBOX, 4, 4, 100, 12, 1001, L"option");
    run("explorer, no placeholder", OFN_EXPLORER);
    p = head(WS_CHILD | WS_CLIPSIBLINGS | DS_3DLOOK | DS_CONTROL, 280, 200); p = item(p, 0x82, 0, 0, 0, 280, 165, 0x45f, L""); item(p, 0x80, BS_AUTOCHECKBOX, 4, 175, 100, 12, 1001, L"option");
    run("explorer, stc32", OFN_EXPLORER);
    p = head(WS_POPUP | WS_CAPTION | WS_SYSMENU | DS_MODALFRAME, 264, 160);
    for (i = 0; i < 13; i++) p = item(p, std[i].cls, std[i].style, std[i].x, std[i].y, std[i].cx, std[i].cy, std[i].id, L"x");
    run("old style", 0);
    /* last: the documented "handle to a memory object" as a moveable block, which a pointer read would miss */
    p = head(WS_CHILD | WS_CLIPSIBLINGS | DS_3DLOOK | DS_CONTROL, 200, 20); item(p, 0x80, BS_AUTOCHECKBOX, 4, 4, 100, 12, 1001, L"option");
    alloc = GMEM_MOVEABLE; run("explorer, moveable handle", OFN_EXPLORER);
    return 0;
}
