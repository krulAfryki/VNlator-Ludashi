#include "w2.h"
/* Capture, cursor clip, cursor position and visibility. */
static HWND a, b, c;
static void pt(const char *label)
{
    POINT p; RECT r;
    GetCursorPos(&p); GetClipCursor(&r);
    P("%s: pos=%ld,%ld clip=%ld,%ld,%ld,%ld", label, p.x, p.y, r.left, r.top, r.right, r.bottom);
}

int main(void)
{
    RECT clip = {100, 100, 200, 200}, r = {300, 300, 300, 300}; POINT p, q; int i; CURSORINFO ci = {sizeof(ci)};
    a = mkwin("w2cap", WS_POPUP | WS_VISIBLE, 0, 0, 0, 400, 300, NULL); setname(0, a, "A");
    b = mkwin("w2cap2", WS_POPUP | WS_VISIBLE, 0, 400, 0, 200, 200, NULL); setname(1, b, "B");
    c = mkwin("w2capc", WS_CHILD | WS_VISIBLE, 0, 10, 10, 50, 50, a); setname(2, c, "C");
    SetForegroundWindow(a); pump(200);
    logging = 1;
    P("SetCapture(A) prev=%s", wname(SetCapture(a))); flushlog("");
    P("SetCapture(C) prev=%s cap=%s", wname(SetCapture(c)), wname(GetCapture())); flushlog("");
    P("SetCapture(C) again prev=%s", wname(SetCapture(c))); flushlog("");
    P("ReleaseCapture=%d cap=%s", ReleaseCapture(), wname(GetCapture())); pump(50); flushlog("");
    P("ReleaseCapture none=%d", ReleaseCapture()); flushlog("");
    SetCapture(a); SetActiveWindow(b); pump(100); P("cap after activating B=%s", wname(GetCapture())); flushlog("");
    ReleaseCapture(); SetCapture(c); ShowWindow(c, SW_HIDE); P("cap after hiding C=%s", wname(GetCapture())); ShowWindow(c, SW_SHOW);
    DestroyWindow(c); setname(2, NULL, "C"); P("cap after destroying C=%s", wname(GetCapture())); flushlog("");
    logging = 0; SetForegroundWindow(a); pump(100);
    P("set 150,150=%d", SetCursorPos(150, 150)); pt("after");
    P("set -50,99999=%d", SetCursorPos(-50, 99999)); pt("after");
    P("set 99999,-1=%d", SetCursorPos(99999, -1)); pt("after");
    P("clip=%d", ClipCursor(&clip)); pt("clipped");
    SetCursorPos(10, 10); pt("set 10,10");
    SetCursorPos(500, 500); pt("set 500,500");
    SetCursorPos(200, 200); pt("set on edge");
    ShowWindow(a, SW_HIDE); ShowWindow(a, SW_SHOW); pump(100); pt("after hide/show of window");
    SetForegroundWindow(b); pump(100); pt("after switching window");
    ClipCursor(&r); pt("empty clip");
    ClipCursor(NULL); pt("unclipped");
    for (i = 0; i < 3; i++) P("ShowCursor(FALSE)=%d", ShowCursor(FALSE));
    GetCursorInfo(&ci); P("cursorinfo flags=%lu", ci.flags);
    for (i = 0; i < 4; i++) P("ShowCursor(TRUE)=%d", ShowCursor(TRUE));
    SetCursorPos(20, 30); p.x = 20; p.y = 30;
    P("WindowFromPoint=%s", wname(WindowFromPoint(p)));
    q = p; ScreenToClient(a, &q); P("child from point=%s", wname(ChildWindowFromPoint(a, q)));
    p.x = 399; p.y = 299; P("edge in=%s", wname(WindowFromPoint(p)));
    p.x = 400; P("edge out=%s", wname(WindowFromPoint(p)));
    P("GetSystemMetrics mouse=%d buttons=%d swap=%d dblclk=%dx%d time=%u drag=%dx%d", GetSystemMetrics(SM_MOUSEPRESENT), GetSystemMetrics(SM_CMOUSEBUTTONS),
      GetSystemMetrics(SM_SWAPBUTTON), GetSystemMetrics(SM_CXDOUBLECLK), GetSystemMetrics(SM_CYDOUBLECLK), GetDoubleClickTime(), GetSystemMetrics(SM_CXDRAG), GetSystemMetrics(SM_CYDRAG));
    return 0;
}
