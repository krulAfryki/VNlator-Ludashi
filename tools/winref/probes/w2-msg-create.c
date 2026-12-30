#include "w2.h"
/* Message order of window creation, first show and destruction: engines set up their surfaces from these. */
static void one(const char *label, DWORD style, DWORD ex)
{
    HWND h; RECT r, c;
    logging = 1;
    setname(0, NULL, "A");
    wins[0] = NULL;
    h = mkwin("w2c", style, ex, 50, 60, 320, 240, NULL);
    flushlog(label);
    P(" after create vis=%d active=%d focus=%d", IsWindowVisible(h), GetActiveWindow() == h, GetFocus() == h);
    ShowWindow(h, SW_SHOWNORMAL); flushlog(" show");
    UpdateWindow(h); flushlog(" update");
    pump(200); flushlog(" pump");
    GetWindowRect(h, &r); GetClientRect(h, &c);
    P(" rect=%ld,%ld,%ld,%ld client=%ldx%ld style=%lx ex=%lx", r.left, r.top, r.right, r.bottom, c.right, c.bottom,
      GetWindowLongA(h, GWL_STYLE), GetWindowLongA(h, GWL_EXSTYLE));
    DestroyWindow(h); flushlog(" destroy");
}

static LRESULT CALLBACK hook(int code, WPARAM wp, LPARAM lp)
{
    if (code == HCBT_CREATEWND && !wins[0]) setname(0, (HWND)wp, "A");   /* later ones: the input method window */
    return CallNextHookEx(NULL, code, wp, lp);
}

int main(void)
{
    SetWindowsHookExA(WH_CBT, hook, NULL, GetCurrentThreadId());
    one("overlapped", WS_OVERLAPPEDWINDOW, 0);
    one("overlapped-visible", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0);
    one("popup", WS_POPUP, 0);
    one("popup-visible-topmost", WS_POPUP | WS_VISIBLE, WS_EX_TOPMOST);
    one("maximized", WS_OVERLAPPEDWINDOW | WS_VISIBLE | WS_MAXIMIZE, 0);
    one("minimized", WS_OVERLAPPEDWINDOW | WS_VISIBLE | WS_MINIMIZE, 0);
    one("disabled", WS_OVERLAPPEDWINDOW | WS_VISIBLE | WS_DISABLED, 0);
    return 0;
}
