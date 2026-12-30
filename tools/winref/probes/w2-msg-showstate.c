#include "w2.h"
/* ShowWindow states and SC_ commands: games pause on minimise and rebuild their picture on restore. */
static HWND h;
static void state(const char *label)
{
    RECT r, c; WINDOWPLACEMENT wp = {sizeof(wp)};
    pump(150);
    GetWindowRect(h, &r); GetClientRect(h, &c); GetWindowPlacement(h, &wp);
    flushlog(label);
    P(" vis=%d iconic=%d zoomed=%d active=%d focus=%d fg=%d rect=%ld,%ld %ldx%ld client=%ldx%ld place=%u/%u normal=%ld,%ld,%ld,%ld",
      IsWindowVisible(h), IsIconic(h), IsZoomed(h), GetActiveWindow() == h, GetFocus() == h, GetForegroundWindow() == h,
      r.left, r.top, r.right - r.left, r.bottom - r.top, c.right, c.bottom, wp.showCmd, wp.flags,
      wp.rcNormalPosition.left, wp.rcNormalPosition.top, wp.rcNormalPosition.right, wp.rcNormalPosition.bottom);
}
#define SHOW(x) do { BOOL was = ShowWindow(h, x); P("ret %s=%d", #x, was); state(#x); } while (0)

int main(void)
{
    h = mkwin("w2s", WS_OVERLAPPEDWINDOW, 0, 50, 60, 320, 240, NULL);
    setname(0, h, "A");
    logging = 1;
    SHOW(SW_SHOW); SHOW(SW_SHOW); SHOW(SW_MINIMIZE); SHOW(SW_RESTORE); SHOW(SW_MAXIMIZE); SHOW(SW_MINIMIZE);
    SHOW(SW_RESTORE); SHOW(SW_RESTORE); SHOW(SW_HIDE); SHOW(SW_SHOWNA); SHOW(SW_HIDE); SHOW(SW_SHOWNOACTIVATE);
    SHOW(SW_SHOWMINNOACTIVE); SHOW(SW_SHOWNORMAL); SHOW(SW_SHOWMINIMIZED); SHOW(SW_SHOWDEFAULT);
    SendMessageA(h, WM_SYSCOMMAND, SC_MINIMIZE, 0); state("SC_MINIMIZE");
    SendMessageA(h, WM_SYSCOMMAND, SC_RESTORE, 0); state("SC_RESTORE");
    SendMessageA(h, WM_SYSCOMMAND, SC_MAXIMIZE, 0); state("SC_MAXIMIZE");
    SendMessageA(h, WM_SYSCOMMAND, SC_RESTORE, 0); state("SC_RESTORE2");
    CloseWindow(h); state("CloseWindow");
    OpenIcon(h); state("OpenIcon");
    return 0;
}
