#include "w2.h"
/* WM_PAINT, WM_ERASEBKGND and WM_NCPAINT order of a window with children; update regions. */
static HWND top, c1, c2;
static int id(HWND h) { return h == top ? 0 : h == c1 ? 1 : h == c2 ? 2 : 9; }
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_PAINT)
    {
        PAINTSTRUCT ps; BeginPaint(h, &ps);
        logf_(" %d:paint(%ld,%ld,%ld,%ld e%d)", id(h), ps.rcPaint.left, ps.rcPaint.top, ps.rcPaint.right, ps.rcPaint.bottom, ps.fErase); EndPaint(h, &ps); return 0;
    }
    if (m == WM_ERASEBKGND) { logf_(" %d:erase", id(h)); return 1; }
    if (m == WM_NCPAINT) logf_(" %d:ncpaint", id(h));
    if (m == WM_SYNCPAINT) logf_(" %d:syncpaint", id(h));
    return DefWindowProcA(h, m, wp, lp);
}
static void dump(const char *label)
{
    RECT a = {0}, b = {0}, c = {0}; int x = GetUpdateRect(top, &a, FALSE), y = GetUpdateRect(c1, &b, FALSE), z = GetUpdateRect(c2, &c, FALSE);
    P("%s: during:%s", label, msglog); msglog[0] = 0;
    P("%s: update top=%d(%ld,%ld,%ld,%ld) c1=%d(%ld,%ld,%ld,%ld) c2=%d(%ld,%ld,%ld,%ld)", label, x, a.left, a.top, a.right, a.bottom, y, b.left, b.top, b.right, b.bottom, z, c.left, c.top, c.right, c.bottom);
    pump(150); P("%s: pumped:%s", label, msglog); msglog[0] = 0;
}
int main(void)
{
    static const struct { const char *n; DWORD parent, child; } v[] = { {"plain", 0, 0}, {"clipchildren", WS_CLIPCHILDREN, 0}, {"clipsiblings", WS_CLIPCHILDREN, WS_CLIPSIBLINGS}, {"composited", 0, 0} };
    WNDCLASSA wc = {0}; int i; RECT r = {10, 10, 120, 90}, s = {0, 0, 20, 20};
    wc.lpfnWndProc = proc; wc.lpszClassName = "w6pt"; RegisterClassA(&wc);
    for (i = 0; i < 4; i++)
    {
        P("== %s", v[i].n);
        top = CreateWindowExA(i == 3 ? WS_EX_COMPOSITED : 0, "w6pt", "", WS_POPUP | v[i].parent, 40, 40, 300, 200, 0, 0, 0, 0);
        c1 = CreateWindowA("w6pt", "", WS_CHILD | WS_VISIBLE | v[i].child, 20, 20, 100, 80, top, 0, 0, 0);
        c2 = CreateWindowA("w6pt", "", WS_CHILD | WS_VISIBLE | v[i].child, 70, 50, 100, 80, top, 0, 0, 0);
        msglog[0] = 0; ShowWindow(top, SW_SHOW); dump("show");
        InvalidateRect(top, NULL, TRUE); dump("invalidate top erase");
        InvalidateRect(top, &r, FALSE); dump("invalidate part");
        InvalidateRect(c1, NULL, TRUE); InvalidateRect(top, &s, TRUE); dump("child then parent");
        InvalidateRect(top, NULL, FALSE); UpdateWindow(top); dump("updatewindow");
        InvalidateRect(top, NULL, TRUE); RedrawWindow(top, NULL, NULL, RDW_UPDATENOW); dump("redraw updatenow");
        RedrawWindow(top, &r, NULL, RDW_INVALIDATE | RDW_ALLCHILDREN | RDW_ERASENOW); dump("redraw erasenow allchildren");
        ValidateRect(top, NULL); InvalidateRect(top, NULL, FALSE); ValidateRect(top, &r); dump("validate part");
        ShowWindow(c2, SW_HIDE); dump("hide child"); ShowWindow(c2, SW_SHOW); dump("show child");
        MoveWindow(c1, 40, 30, 100, 80, TRUE); dump("move child");
        SetWindowPos(c1, 0, 0, 0, 150, 100, SWP_NOMOVE | SWP_NOZORDER); dump("grow child");
        DestroyWindow(top); msglog[0] = 0;
    }
    return 0;
}
