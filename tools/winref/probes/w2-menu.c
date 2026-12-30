#include "w2.h"
/* Menu bars (almost every Japanese VN window has one): sizes, item state, accelerators. */
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_COMMAND || m == WM_SYSCOMMAND || m == WM_INITMENU || m == WM_INITMENUPOPUP)
        logf_(" %s(%x)", mname(m), m == WM_COMMAND ? (int)wp : m == WM_SYSCOMMAND ? (int)wp & 0xfff0 : (int)lp);
    return DefWindowProcA(h, m, wp, lp);
}
static void client(HWND h, const char *l) { RECT c; POINT p = {0, 0}; RECT w; GetClientRect(h, &c); ClientToScreen(h, &p); GetWindowRect(h, &w); P("%s: client=%ldx%ld origin=+%ld,+%ld", l, c.right, c.bottom, p.x - w.left, p.y - w.top); }

int main(void)
{
    WNDCLASSA wc = {0}; HWND h; HMENU bar = CreateMenu(), pop = CreatePopupMenu(), sys; RECT r; char s[64]; int i, n;
    ACCEL acc[] = { { FVIRTKEY | FCONTROL, 'S', 101 }, { FVIRTKEY, VK_F5, 102 }, { FVIRTKEY | FALT, VK_RETURN, 103 } };
    HACCEL ha; MSG msg = {0}; MENUITEMINFOA mi = {sizeof(mi)};
    wc.lpfnWndProc = proc; wc.lpszClassName = "w2mn"; RegisterClassA(&wc);
    AppendMenuA(pop, MF_STRING, 101, "\x95\xdb\x91\xb6(&S)\tCtrl+S");
    AppendMenuA(pop, MF_STRING | MF_CHECKED, 102, "Load");
    AppendMenuA(pop, MF_SEPARATOR, 0, NULL);
    AppendMenuA(pop, MF_STRING | MF_GRAYED, 103, "Full");
    AppendMenuA(pop, MF_STRING, 104, "E&xit");
    AppendMenuA(bar, MF_POPUP, (UINT_PTR)pop, "\x83t\x83@\x83""C\x83\x8b(&F)");
    AppendMenuA(bar, MF_STRING, 200, "Help");
    P("count bar=%d pop=%d id0=%d id(pop)=%d", GetMenuItemCount(bar), GetMenuItemCount(pop), GetMenuItemID(pop, 0), GetMenuItemID(bar, 0));
    for (i = 0; i < 5; i++) { n = GetMenuStringA(pop, i, s, sizeof(s), MF_BYPOSITION); P("item %d state=%x len=%d", i, GetMenuState(pop, i, MF_BYPOSITION), n); }
    P("state(bar,0)=%x state(bar,101)=%x state(bar,999)=%x", GetMenuState(bar, 0, MF_BYPOSITION), GetMenuState(bar, 101, MF_BYCOMMAND), GetMenuState(bar, 999, MF_BYCOMMAND));
    n = GetMenuStringA(bar, 101, s, 4, MF_BYCOMMAND); P("short string=%d %02x %02x %02x %02x", n, (BYTE)s[0], (BYTE)s[1], (BYTE)s[2], (BYTE)s[3]);
    P("string null buffer=%d", GetMenuStringA(bar, 101, NULL, 0, MF_BYCOMMAND));
    P("check ret=%lx again=%lx missing=%lx", CheckMenuItem(bar, 101, MF_CHECKED), CheckMenuItem(bar, 101, MF_UNCHECKED), CheckMenuItem(bar, 999, MF_CHECKED));
    P("enable ret=%x again=%x missing=%x", EnableMenuItem(bar, 101, MF_GRAYED), EnableMenuItem(bar, 101, MF_ENABLED), EnableMenuItem(bar, 999, MF_GRAYED));
    P("radio=%d", CheckMenuRadioItem(pop, 101, 104, 102, MF_BYCOMMAND));
    mi.fMask = MIIM_STATE | MIIM_FTYPE; GetMenuItemInfoA(pop, 102, FALSE, &mi); P("radio item type=%x state=%x", mi.fType, mi.fState);
    h = CreateWindowA("w2mn", "m", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 20, 20, 400, 300, 0, 0, 0, 0);
    pump(200); client(h, "no menu");
    SetMenu(h, bar); client(h, "menu");
    SetWindowPos(h, 0, 0, 0, 100, 300, SWP_NOMOVE | SWP_NOZORDER); client(h, "narrow menu (wraps)");
    SetMenu(h, NULL); client(h, "menu removed");
    SetMenu(h, bar);
    SetRect(&r, 0, 0, 800, 600); AdjustWindowRect(&r, WS_OVERLAPPEDWINDOW, TRUE); P("adjust 800x600 menu=%ldx%ld at %ld,%ld", r.right - r.left, r.bottom - r.top, r.left, r.top);
    SetWindowPos(h, 0, 0, 0, r.right - r.left, r.bottom - r.top, SWP_NOMOVE | SWP_NOZORDER); client(h, "sized by adjust");
    P("metrics menu=%d caption=%d frame=%d,%d padded=%d fixedframe=%d edge=%d", GetSystemMetrics(SM_CYMENU), GetSystemMetrics(SM_CYCAPTION), GetSystemMetrics(SM_CXSIZEFRAME), GetSystemMetrics(SM_CYSIZEFRAME), GetSystemMetrics(92), GetSystemMetrics(SM_CXFIXEDFRAME), GetSystemMetrics(SM_CXEDGE));
    P("GetMenu=%d sub=%d drawbar=%d", GetMenu(h) == bar, GetSubMenu(bar, 0) == pop, DrawMenuBar(h));
    ha = CreateAcceleratorTableA(acc, 3);
    SetForegroundWindow(h); SetFocus(h); pump(100);
    msg.hwnd = h; msg.message = WM_KEYDOWN; msg.wParam = VK_F5;
    n = TranslateAcceleratorA(h, ha, &msg); P("accel F5=%d |%s", n, msglog); msglog[0] = 0;
    EnableMenuItem(bar, 102, MF_GRAYED); n = TranslateAcceleratorA(h, ha, &msg); P("accel grayed=%d |%s", n, msglog); msglog[0] = 0; EnableMenuItem(bar, 102, MF_ENABLED);
    EnableWindow(h, FALSE); n = TranslateAcceleratorA(h, ha, &msg); P("accel disabled window=%d |%s", n, msglog); msglog[0] = 0; EnableWindow(h, TRUE);
    ShowWindow(h, SW_MINIMIZE); n = TranslateAcceleratorA(h, ha, &msg); P("accel minimized=%d |%s", n, msglog); msglog[0] = 0; ShowWindow(h, SW_RESTORE);
    msg.message = WM_SYSKEYDOWN; msg.wParam = VK_RETURN; msg.lParam = 0x201c0001; n = TranslateAcceleratorA(h, ha, &msg); P("accel alt-enter (alt not held)=%d |%s", n, msglog); msglog[0] = 0;
    sys = GetSystemMenu(h, FALSE); P("sysmenu count=%d close state=%x", GetMenuItemCount(sys), GetMenuState(sys, SC_CLOSE, MF_BYCOMMAND) & 0xff);
    P("remove close=%d state=%x", RemoveMenu(sys, SC_CLOSE, MF_BYCOMMAND), GetMenuState(sys, SC_CLOSE, MF_BYCOMMAND));
    P("destroy=%d ismenu=%d", DestroyMenu(pop), IsMenu(pop));
    return 0;
}
