#include "w2.h"
/* The GDI way into full screen (KiriKiri, NScripter and many others): change the mode, make the window a popup. */
static HWND h;
static void state(const char *label)
{
    RECT r, c; DEVMODEA dm = {0}; MONITORINFO mi = {sizeof(mi)};
    dm.dmSize = sizeof(dm);
    pump(300);
    GetWindowRect(h, &r); GetClientRect(h, &c); EnumDisplaySettingsA(NULL, ENUM_CURRENT_SETTINGS, &dm);
    GetMonitorInfoA(MonitorFromWindow(h, MONITOR_DEFAULTTOPRIMARY), &mi);
    flushlog(label);
    P(" mode=%lux%lux%lu screen=%dx%d monitor=%ldx%ld work=%ldx%ld rect=%ld,%ld,%ld,%ld client=%ldx%ld fg=%d zoomed=%d",
      dm.dmPelsWidth, dm.dmPelsHeight, dm.dmBitsPerPel, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN),
      mi.rcMonitor.right, mi.rcMonitor.bottom, mi.rcWork.right, mi.rcWork.bottom, r.left, r.top, r.right, r.bottom,
      c.right, c.bottom, GetForegroundWindow() == h, IsZoomed(h));
}
static LONG mode(int w, int ht, int bpp, DWORD flags)
{
    DEVMODEA dm = {0};
    dm.dmSize = sizeof(dm); dm.dmPelsWidth = w; dm.dmPelsHeight = ht; dm.dmBitsPerPel = bpp;
    dm.dmFields = DM_PELSWIDTH | DM_PELSHEIGHT | (bpp ? DM_BITSPERPEL : 0);
    return ChangeDisplaySettingsA(&dm, flags);
}

int main(void)
{
    RECT r = {0, 0, 640, 480};
    AdjustWindowRect(&r, WS_OVERLAPPEDWINDOW, FALSE);
    h = mkwin("w2f", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 30, 30, r.right - r.left, r.bottom - r.top, NULL);
    setname(0, h, "A"); SetForegroundWindow(h); state("windowed");
    logging = 1;
    P("CDS test 800x600x32=%ld", mode(800, 600, 32, CDS_TEST));
    P("CDS test 640x480x16=%ld", mode(640, 480, 16, CDS_TEST));
    P("CDS test 1234x567=%ld", mode(1234, 567, 32, CDS_TEST));
    P("CDS fullscreen 800x600=%ld", mode(800, 600, 32, CDS_FULLSCREEN)); state("mode");
    SetWindowLongA(h, GWL_STYLE, WS_POPUP | WS_VISIBLE); flushlog("style");
    SetWindowPos(h, HWND_TOPMOST, 0, 0, 800, 600, SWP_FRAMECHANGED | SWP_SHOWWINDOW); state("setpos full");
    P("CDS 640x480=%ld", mode(640, 480, 32, CDS_FULLSCREEN)); state("mode 640 while full");
    ShowWindow(h, SW_MINIMIZE); state("minimize while full");
    ShowWindow(h, SW_RESTORE); state("restore while full");
    P("CDS restore=%ld", ChangeDisplaySettingsA(NULL, 0)); state("mode back");
    SetWindowLongA(h, GWL_STYLE, WS_OVERLAPPEDWINDOW | WS_VISIBLE);
    SetWindowPos(h, HWND_NOTOPMOST, 30, 30, r.right - r.left, r.bottom - r.top, SWP_FRAMECHANGED); state("windowed again");
    P("topmost=%d", (GetWindowLongA(h, GWL_EXSTYLE) & WS_EX_TOPMOST) != 0);
    /* popup of screen size without a mode change (borderless) */
    SetWindowLongA(h, GWL_STYLE, WS_POPUP | WS_VISIBLE);
    ShowWindow(h, SW_MAXIMIZE); state("popup maximize");
    return 0;
}
