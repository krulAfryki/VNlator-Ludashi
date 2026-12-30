#include "w2.h"
/* SetWindowPos on popups, owned windows and children: flags in the messages and resulting z-order. */
static HWND a, o, c1, c2, t;
static void zorder(void)
{
    char s[64] = ""; HWND w;
    for (w = GetTopWindow(NULL); w; w = GetWindow(w, GW_HWNDNEXT)) if (strcmp(wname(w), "other")) { strcat(s, wname(w)); strcat(s, " "); }
    strcat(s, "| children ");
    for (w = GetTopWindow(a); w; w = GetWindow(w, GW_HWNDNEXT)) strcat(s, wname(w));
    P(" z: %s", s);
}
static void sp(const char *label, HWND w, HWND after, int x, int y, int cx, int cy, UINT f)
{
    BOOL r; RECT rc;
    SetLastError(0);
    r = SetWindowPos(w, after, x, y, cx, cy, f);
    pump(50);
    flushlog(label);
    GetWindowRect(w, &rc); if (GetAncestor(w, GA_PARENT) != GetDesktopWindow()) MapWindowPoints(NULL, GetParent(w), (POINT *)&rc, 2);
    P(" ret=%d rect=%ld,%ld,%ld,%ld vis=%d top=%d", r, rc.left, rc.top, rc.right, rc.bottom, IsWindowVisible(w), (GetWindowLongA(w, GWL_EXSTYLE) & WS_EX_TOPMOST) != 0);
    zorder();
}

int main(void)
{
    a = mkwin("w2p", WS_OVERLAPPEDWINDOW | WS_VISIBLE | WS_CLIPCHILDREN, 0, 20, 20, 400, 300, NULL); setname(0, a, "A");
    o = mkwin("w2po", WS_POPUP | WS_VISIBLE, 0, 60, 60, 100, 80, a); setname(1, o, "O");
    c1 = mkwin("w2k1", WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS, 0, 0, 0, 100, 100, a); setname(2, c1, "c");
    c2 = mkwin("w2k2", WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS, 0, 50, 50, 100, 100, a); setname(3, c2, "d");
    t = mkwin("w2pt", WS_POPUP, 0, 80, 80, 100, 80, NULL); setname(4, t, "T");
    SetForegroundWindow(a); pump(200);
    logging = 1;
    zorder();
    sp("child move", c1, 0, 10, 20, 0, 0, SWP_NOSIZE | SWP_NOZORDER);
    sp("child same", c1, 0, 10, 20, 100, 100, SWP_NOZORDER);
    sp("child top", c1, HWND_TOP, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE);
    sp("child bottom", c1, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE);
    sp("child huge", c2, 0, -100, -100, 2000, 2000, SWP_NOZORDER);
    sp("child negative size", c2, 0, 0, 0, -5, -5, SWP_NOZORDER);
    sp("popup size only", t, 0, 0, 0, 200, 150, SWP_NOMOVE | SWP_NOZORDER);
    sp("popup show noactivate", t, HWND_TOP, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_SHOWWINDOW | SWP_NOACTIVATE);
    sp("popup topmost", t, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
    sp("owner topmost", a, HWND_TOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE);
    sp("owner notopmost", a, HWND_NOTOPMOST, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE);
    sp("owner bottom", a, HWND_BOTTOM, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
    sp("popup huge offscreen", t, 0, -5000, -5000, 9000, 9000, SWP_NOZORDER | SWP_NOACTIVATE);
    sp("overlapped tiny", a, 0, 0, 0, 1, 1, SWP_NOMOVE | SWP_NOZORDER);
    sp("overlapped huge", a, 0, 0, 0, 5000, 5000, SWP_NOMOVE | SWP_NOZORDER);
    sp("hide", t, 0, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_HIDEWINDOW);
    sp("framechanged", o, 0, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_FRAMECHANGED | SWP_NOACTIVATE);
    logging = 1; MoveWindow(c1, 5, 5, 90, 90, TRUE); pump(50); flushlog("MoveWindow child");
    return 0;
}
