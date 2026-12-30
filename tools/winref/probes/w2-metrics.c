#include "w2.h"
/* Window size arithmetic and system settings that games use to place their windows. */
int main(void)
{
    static const DWORD st[] = { WS_OVERLAPPEDWINDOW, WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX, WS_CAPTION, WS_POPUP | WS_CAPTION, WS_POPUP | WS_BORDER, WS_POPUP | WS_DLGFRAME, WS_THICKFRAME | WS_POPUP, WS_POPUP, 0 };
    static const DWORD ex[] = { 0, WS_EX_DLGMODALFRAME, WS_EX_CLIENTEDGE, WS_EX_TOOLWINDOW, WS_EX_WINDOWEDGE };
    static const int sm[] = { SM_CYCAPTION, SM_CXBORDER, SM_CYBORDER, SM_CXDLGFRAME, SM_CXFRAME, SM_CXEDGE, SM_CYMENU, SM_CXVSCROLL, SM_CXICON, SM_CXSMICON, SM_CXCURSOR, SM_CXMIN, SM_CYMIN, SM_CXMINTRACK, SM_CYMINTRACK, SM_CXMAXTRACK, SM_CYMAXTRACK, SM_CXMAXIMIZED, SM_CYMAXIMIZED, SM_CXFULLSCREEN, SM_CYFULLSCREEN, SM_CXPADDEDBORDER, SM_CMONITORS, SM_CXVIRTUALSCREEN, SM_TABLETPC, SM_REMOTESESSION, SM_DBCSENABLED, SM_IMMENABLED, SM_MIDEASTENABLED, SM_NETWORK };
    NONCLIENTMETRICSA n = { sizeof(n) }; RECT wa; int i, j, v; BOOL b; LOGFONTA lf;
    for (i = 0; i < (int)(sizeof(st) / sizeof(st[0])); i++)
    {
        printf("adjust %08lx:", st[i]);
        for (j = 0; j < 5; j++) { RECT r = {0, 0, 800, 600}; AdjustWindowRectEx(&r, st[i], FALSE, ex[j]); printf(" %ld,%ld,%ld,%ld", r.left, r.top, r.right - 800, r.bottom - 600); }
        printf("\n");
        {
            HWND h = mkwin("w2mt", st[i], 0, 10, 10, 640, 480, NULL); RECT w, c; GetWindowRect(h, &w); GetClientRect(h, &c);
            P(" created: window=%ldx%ld client=%ldx%ld style=%08lx ex=%08lx", w.right - w.left, w.bottom - w.top, c.right, c.bottom, GetWindowLongA(h, GWL_STYLE), GetWindowLongA(h, GWL_EXSTYLE));
            DestroyWindow(h);
        }
    }
    for (i = 0; i < (int)(sizeof(sm) / sizeof(sm[0])); i++) printf("sm%d=%d ", sm[i], GetSystemMetrics(sm[i]));
    printf("\n");
    SystemParametersInfoA(SPI_GETWORKAREA, 0, &wa, 0); P("workarea=%ld,%ld,%ld,%ld", wa.left, wa.top, wa.right, wa.bottom);
    b = SystemParametersInfoA(SPI_GETNONCLIENTMETRICS, sizeof(n), &n, 0); P("ncm=%d caption=%d border=%d message font=%s h=%ld cs=%u", b, n.iCaptionHeight, n.iBorderWidth, n.lfMessageFont.lfFaceName, n.lfMessageFont.lfHeight, n.lfMessageFont.lfCharSet);
    n.cbSize = sizeof(n) - 4; P("ncm xp size=%d", SystemParametersInfoA(SPI_GETNONCLIENTMETRICS, n.cbSize, &n, 0));
    SystemParametersInfoA(SPI_GETICONTITLELOGFONT, sizeof(lf), &lf, 0); P("icontitle=%s %ld", lf.lfFaceName, lf.lfHeight);
#define SPI(x) do { v = -1; b = SystemParametersInfoA(x, 0, &v, 0); P(#x "=%d %d", b, v); } while (0)
    SPI(SPI_GETSCREENSAVEACTIVE); SPI(SPI_GETSCREENSAVETIMEOUT); SPI(SPI_GETLOWPOWERACTIVE); SPI(SPI_GETPOWEROFFACTIVE); SPI(SPI_GETKEYBOARDDELAY); SPI(SPI_GETKEYBOARDSPEED); SPI(SPI_GETDRAGFULLWINDOWS); SPI(SPI_GETFONTSMOOTHING); SPI(SPI_GETFONTSMOOTHINGTYPE); SPI(SPI_GETWHEELSCROLLLINES); SPI(SPI_GETMENUDROPALIGNMENT); SPI(SPI_GETSNAPTODEFBUTTON); SPI(SPI_GETFOREGROUNDLOCKTIMEOUT);
    { int m[3]; b = SystemParametersInfoA(SPI_GETMOUSE, 0, m, 0); P("mouse=%d %d %d %d", b, m[0], m[1], m[2]); }
    { STICKYKEYS s = { sizeof(s) }; FILTERKEYS f = { sizeof(f) }; b = SystemParametersInfoA(SPI_GETSTICKYKEYS, sizeof(s), &s, 0); P("sticky=%d flags=%lx", b, s.dwFlags); b = SystemParametersInfoA(SPI_GETFILTERKEYS, sizeof(f), &f, 0); P("filter=%d flags=%lx", b, f.dwFlags); P("set sticky=%d", SystemParametersInfoA(SPI_SETSTICKYKEYS, sizeof(s), &s, 0)); }
    P("set screensave=%d", SystemParametersInfoA(SPI_SETSCREENSAVEACTIVE, FALSE, NULL, 0)); P("execstate=%lx", (long)SetThreadExecutionState(ES_CONTINUOUS | ES_DISPLAY_REQUIRED)); P("again=%lx", (long)SetThreadExecutionState(ES_CONTINUOUS));
    { DEVMODEA d = {0}; int cnt = 0, has[4] = {0}; d.dmSize = sizeof(d); while (EnumDisplaySettingsA(NULL, cnt, &d)) { if (d.dmBitsPerPel == 32) { if (d.dmPelsWidth == 640 && d.dmPelsHeight == 480) has[0] = 1; if (d.dmPelsWidth == 800 && d.dmPelsHeight == 600) has[1] = 1; if (d.dmPelsWidth == 1024 && d.dmPelsHeight == 768) has[2] = 1; } if (d.dmBitsPerPel == 16) has[3] = 1; cnt++; } P("modes: 640=%d 800=%d 1024=%d 16bpp=%d", has[0], has[1], has[2], has[3]);
      memset(&d, 0, sizeof(d)); d.dmSize = sizeof(d); EnumDisplaySettingsA(NULL, ENUM_REGISTRY_SETTINGS, &d); P("registry mode=%lux%lux%lu freq>1=%d", d.dmPelsWidth, d.dmPelsHeight, d.dmBitsPerPel, d.dmDisplayFrequency > 1); }
    { DISPLAY_DEVICEA dd = { sizeof(dd) }; if (EnumDisplayDevicesA(NULL, 0, &dd, 0)) P("display0 name=%s flags=%lx", dd.DeviceName, dd.StateFlags & (DISPLAY_DEVICE_ATTACHED_TO_DESKTOP | DISPLAY_DEVICE_PRIMARY_DEVICE)); }
    { HDC dc = GetDC(NULL); P("dc dpi=%d bpp=%d planes=%d horzres=%d vrefresh>1=%d rastercaps=%x shadeblend=%x numcolors=%d sizepal=%d", GetDeviceCaps(dc, LOGPIXELSX), GetDeviceCaps(dc, BITSPIXEL), GetDeviceCaps(dc, PLANES), GetDeviceCaps(dc, HORZRES), GetDeviceCaps(dc, VREFRESH) > 1, GetDeviceCaps(dc, RASTERCAPS), GetDeviceCaps(dc, SHADEBLENDCAPS), GetDeviceCaps(dc, NUMCOLORS), GetDeviceCaps(dc, SIZEPALETTE)); ReleaseDC(NULL, dc); }
    return 0;
}
