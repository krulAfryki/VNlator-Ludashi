#include "w2.h"
/* A game switches the display mode and back: where its window and other windows end up, and who has the focus. */
static void state(const char *label, HWND a, HWND b)
{
    RECT r, s, w; WINDOWPLACEMENT p = {sizeof(p)}; POINT c; DEVMODEA m = {0};
    pump(300); m.dmSize = sizeof(m); EnumDisplaySettingsA(NULL, ENUM_CURRENT_SETTINGS, &m);
    GetWindowRect(a, &r); GetWindowRect(b, &s); SystemParametersInfoA(SPI_GETWORKAREA, 0, &w, 0); GetWindowPlacement(a, &p); GetCursorPos(&c);
    P("%s: mode=%lux%lu screen=%dx%d work=%ld,%ld", label, m.dmPelsWidth, m.dmPelsHeight, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN), w.right, w.bottom);
    P("%s: a=%ld,%ld,%ld,%ld b=%ld,%ld,%ld,%ld", label, r.left, r.top, r.right, r.bottom, s.left, s.top, s.right, s.bottom);
    P("%s: fg=%d focus=%d active=%d showcmd=%u normal=%ld,%ld,%ld,%ld zoomed=%d", label, GetForegroundWindow() == a ? 1 : GetForegroundWindow() == b ? 2 : GetForegroundWindow() ? 3 : 0, GetFocus() == a ? 1 : GetFocus() == b ? 2 : 0, GetActiveWindow() == a ? 1 : GetActiveWindow() == b ? 2 : 0, p.showCmd, p.rcNormalPosition.left, p.rcNormalPosition.top, p.rcNormalPosition.right, p.rcNormalPosition.bottom, IsZoomed(a));
    flushlog(label);
}
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_DISPLAYCHANGE || m == WM_ACTIVATEAPP || m == WM_ACTIVATE || m == WM_SIZE || m == WM_MOVE)
        logf_(" %d:%s(%ld,%d,%d)", (int)GetWindowLongPtrA(h, GWLP_USERDATA), mname(m), (long)(INT_PTR)wp, (short)LOWORD(lp), (short)HIWORD(lp));
    return DefWindowProcA(h, m, wp, lp);
}
static HWND make(int id, DWORD style, int x, int y, int w, int h)
{
    HWND r = CreateWindowA("w6m", "w6", style | WS_VISIBLE, x, y, w, h, 0, 0, 0, 0); SetWindowLongPtrA(r, GWLP_USERDATA, id); return r;
}
int main(void)
{
    WNDCLASSA wc = {0}; HWND a, b; DEVMODEA m = {0}; LONG r; int i;
    static const struct { int w, h; } modes[] = { {800, 600}, {640, 480} };
    wc.lpfnWndProc = proc; wc.lpszClassName = "w6m"; wc.hbrBackground = GetStockObject(BLACK_BRUSH); RegisterClassA(&wc);
    for (i = 0; i < 2; i++)
    {
        b = make(2, WS_OVERLAPPEDWINDOW, 700, 500, 250, 150); a = make(1, WS_OVERLAPPEDWINDOW, 300, 200, 500, 400);
        SetForegroundWindow(a); msglog[0] = 0; state("before", a, b);
        memset(&m, 0, sizeof(m)); m.dmSize = sizeof(m); m.dmPelsWidth = modes[i].w; m.dmPelsHeight = modes[i].h; m.dmFields = DM_PELSWIDTH | DM_PELSHEIGHT;
        r = ChangeDisplaySettingsA(&m, CDS_FULLSCREEN); P("change %dx%d=%ld", modes[i].w, modes[i].h, r);
        SetWindowLongA(a, GWL_STYLE, WS_POPUP | WS_VISIBLE); SetWindowPos(a, HWND_TOPMOST, 0, 0, modes[i].w, modes[i].h, SWP_FRAMECHANGED); state("fullscreen", a, b);
        ShowWindow(a, SW_MINIMIZE); state("minimized", a, b); ShowWindow(a, SW_RESTORE); SetForegroundWindow(a); state("restored", a, b);
        r = ChangeDisplaySettingsA(NULL, 0); P("back=%ld", r); state("mode back", a, b);
        SetWindowLongA(a, GWL_STYLE, WS_OVERLAPPEDWINDOW | WS_VISIBLE); SetWindowPos(a, HWND_NOTOPMOST, 300, 200, 500, 400, SWP_FRAMECHANGED); state("windowed", a, b);
        DestroyWindow(a); state("destroyed a", b, b); DestroyWindow(b);
    }
    return 0;
}
