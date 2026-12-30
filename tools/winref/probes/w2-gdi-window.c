#include "w2.h"
/* Painting, update regions and reading a window back: GDI engines. */
static HWND w;
static int paints, erases, fe;
static RECT pr;
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_PAINT) { PAINTSTRUCT ps; HDC dc = BeginPaint(h, &ps); HBRUSH b = CreateSolidBrush(RGB(10, 200, 30)); FillRect(dc, &ps.rcPaint, b); DeleteObject(b); paints++; fe = ps.fErase; pr = ps.rcPaint; EndPaint(h, &ps); return 0; }
    if (m == WM_ERASEBKGND) { erases++; return 0; }
    return DefWindowProcA(h, m, wp, lp);
}
static void st(const char *label)
{
    RECT u = {0}; BOOL r = GetUpdateRect(w, &u, FALSE);
    pump(150);
    P("%s: update=%d %ld,%ld,%ld,%ld -> paints=%d erases=%d fErase=%d rc=%ld,%ld,%ld,%ld", label, r, u.left, u.top, u.right, u.bottom, paints, erases, fe, pr.left, pr.top, pr.right, pr.bottom);
    paints = erases = fe = 0; SetRectEmpty(&pr);
}
static void px(const char *label, int x, int y) { HDC dc = GetDC(w); P("%s pixel %d,%d=%06lx", label, x, y, GetPixel(dc, x, y)); ReleaseDC(w, dc); }

int main(void)
{
    WNDCLASSA wc = {0}; RECT r = {10, 10, 30, 30}, r2 = {100, 100, 120, 120}; HDC dc, sdc; HWND o; HRGN g; POINT pt;
    wc.lpfnWndProc = proc; wc.lpszClassName = "w2gw"; wc.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1); RegisterClassA(&wc);
    w = CreateWindowExA(WS_EX_TOPMOST, "w2gw", "p", WS_POPUP, 20, 20, 200, 150, 0, 0, 0, 0);
    st("hidden"); ShowWindow(w, SW_SHOW); SetForegroundWindow(w); st("shown");
    px("painted", 50, 50);
    InvalidateRect(w, &r, TRUE); InvalidateRect(w, &r2, FALSE); st("two rects");
    InvalidateRect(w, NULL, FALSE); st("no erase");
    InvalidateRect(w, &r, TRUE); ValidateRect(w, NULL); st("validated");
    P("redraw now=%d", RedrawWindow(w, NULL, NULL, RDW_INVALIDATE | RDW_UPDATENOW)); st("after redraw");
    P("update nothing=%d", UpdateWindow(w)); st("after update");
    SetWindowPos(w, 0, 0, 0, 220, 170, SWP_NOMOVE | SWP_NOZORDER); st("grow");
    SetWindowPos(w, 0, 0, 0, 200, 150, SWP_NOMOVE | SWP_NOZORDER); st("shrink");
    SetWindowPos(w, 0, 40, 40, 0, 0, SWP_NOSIZE | SWP_NOZORDER); st("move");
    dc = GetDC(w); { RECT all = {0, 0, 200, 150}; FillRect(dc, &all, GetStockObject(WHITE_BRUSH)); } SetPixel(dc, 5, 5, RGB(255, 0, 0)); ReleaseDC(w, dc);
    px("direct draw", 5, 5); px("outside", 500, 500);
    sdc = GetDC(NULL); P("screen at window=%06lx", GetPixel(sdc, 45, 45)); ReleaseDC(NULL, sdc);
    dc = GetDC(w); { RECT clip; ScrollDC(dc, 10, 0, NULL, NULL, NULL, &clip); P("scrolled pixel=%06lx update=%ld,%ld,%ld,%ld", GetPixel(dc, 15, 5), clip.left, clip.top, clip.right, clip.bottom); } ReleaseDC(w, dc);
    o = CreateWindowExA(WS_EX_TOPMOST, "w2gw", "o", WS_POPUP | WS_VISIBLE, 60, 60, 50, 50, 0, 0, 0, 0); pump(200); paints = erases = 0;
    DestroyWindow(o); st("uncovered");
    o = CreateWindowExA(WS_EX_TOPMOST | WS_EX_LAYERED, "w2gw", "l", WS_POPUP | WS_VISIBLE, 40, 40, 50, 50, 0, 0, 0, 0); pump(100);
    dc = GetDC(NULL); P("layered without attributes: screen=%06lx", GetPixel(dc, 50, 50)); ReleaseDC(NULL, dc);
    P("setlayered=%d", SetLayeredWindowAttributes(o, 0, 0, LWA_ALPHA)); pump(200); dc = GetDC(NULL); P("alpha 0 screen=%06lx", GetPixel(dc, 50, 50)); ReleaseDC(NULL, dc);
    pt.x = 50; pt.y = 50; P("point on alpha0 is below=%d", WindowFromPoint(pt) == w);
    DestroyWindow(o); st("after layered");
    g = CreateEllipticRgn(0, 0, 200, 150); P("setrgn=%d", SetWindowRgn(w, g, TRUE)); st("region");
    pt.x = 41; pt.y = 41; P("point in corner=%d", WindowFromPoint(pt) == w); pt.x = 140; pt.y = 115; P("point in center=%d", WindowFromPoint(pt) == w);
    SetWindowRgn(w, NULL, TRUE); st("no region");
    LockWindowUpdate(w); dc = GetDC(w); { RECT all = {0, 0, 200, 150}; P("locked fill=%d", FillRect(dc, &all, GetStockObject(BLACK_BRUSH))); } ReleaseDC(w, dc); LockWindowUpdate(NULL); st("unlocked");
    SendMessageA(w, WM_SETREDRAW, FALSE, 0); P("vis while noredraw=%d", IsWindowVisible(w)); InvalidateRect(w, NULL, TRUE); st("noredraw"); SendMessageA(w, WM_SETREDRAW, TRUE, 0); P("vis=%d", IsWindowVisible(w)); st("redraw on");
    return 0;
}
