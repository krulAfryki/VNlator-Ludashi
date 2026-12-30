#include "w2.h"
/* Display mode changes without a graphics API (GDI engines, launchers). */
static void cur(const char *l) { DEVMODEA d = {.dmSize = sizeof(d)}; EnumDisplaySettingsA(NULL, ENUM_CURRENT_SETTINGS, &d); P("%s: current %lux%lux%lu metrics %dx%d", l, d.dmPelsWidth, d.dmPelsHeight, d.dmBitsPerPel, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN)); }
static LONG ch(const char *l, int w, int h, int bpp, DWORD flags)
{
    DEVMODEA d = {.dmSize = sizeof(d)}; LONG r;
    d.dmPelsWidth = w; d.dmPelsHeight = h; d.dmBitsPerPel = bpp;
    d.dmFields = (w ? DM_PELSWIDTH | DM_PELSHEIGHT : 0) | (bpp ? DM_BITSPERPEL : 0);
    r = ChangeDisplaySettingsA(&d, flags); pump(300); P("%s: ret=%ld", l, r); return r;
}
int main(void)
{
    DEVMODEA d = {.dmSize = sizeof(d)}; HWND w;
    w = mkwin("w3disp", WS_POPUP | WS_VISIBLE, 0, 0, 0, 100, 100, NULL); setname(0, w, "A"); pump(200);
    cur("start"); logging = 1;
    ch("test 800x600", 800, 600, 32, CDS_TEST); ch("test 123x45", 123, 45, 32, CDS_TEST); ch("test bpp 7", 800, 600, 7, CDS_TEST);
    ch("fullscreen 640x480", 640, 480, 0, CDS_FULLSCREEN); flushlog("msgs"); cur("after");
    { RECT r; GetClientRect(GetDesktopWindow(), &r); P("desktop %ldx%ld", r.right, r.bottom); SystemParametersInfoA(SPI_GETWORKAREA, 0, &r, 0); P("workarea small=%d", r.right <= 640); }
    ch("same again", 640, 480, 0, CDS_FULLSCREEN); flushlog("msgs");
    ch("16 bit", 800, 600, 16, CDS_FULLSCREEN); flushlog("msgs"); cur("after");
    { HDC dc = GetDC(NULL); P("dc bpp=%d horzres=%d", GetDeviceCaps(dc, BITSPIXEL), GetDeviceCaps(dc, HORZRES)); ReleaseDC(NULL, dc); }
    ch("bad mode", 123, 45, 0, CDS_FULLSCREEN); cur("after bad");
    P("restore ret=%ld", ChangeDisplaySettingsA(NULL, 0)); pump(300); flushlog("msgs"); cur("restored");
    P("enum bad device=%d", EnumDisplaySettingsA("nothing", 0, &d));
    { DISPLAY_DEVICEA dd = {sizeof(dd)}; BOOL r = EnumDisplayDevicesA(NULL, 0, &dd, 0); P("device0 ret=%d name=%s primary=%d attached=%d", r, dd.DeviceName, !!(dd.StateFlags & DISPLAY_DEVICE_PRIMARY_DEVICE), !!(dd.StateFlags & DISPLAY_DEVICE_ATTACHED_TO_DESKTOP)); }
    return 0;
}
