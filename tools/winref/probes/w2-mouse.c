#include "w2.h"
/* Mouse input as a game loop sees it: coalesced moves, button state, double clicks, leave tracking. */
static HWND a;
static void mi(DWORD flags, int x, int y)
{
    INPUT in = {0};
    in.type = INPUT_MOUSE; in.mi.dwFlags = flags;
    if (flags & MOUSEEVENTF_MOVE)
    {
        in.mi.dwFlags |= MOUSEEVENTF_ABSOLUTE;
        in.mi.dx = (x * 65535 + GetSystemMetrics(SM_CXSCREEN) - 2) / (GetSystemMetrics(SM_CXSCREEN) - 1);
        in.mi.dy = (y * 65535 + GetSystemMetrics(SM_CYSCREEN) - 2) / (GetSystemMetrics(SM_CYSCREEN) - 1);
    }
    SendInput(1, &in, sizeof(in));
}
static void drain(const char *label)
{
    MSG msg; char s[2048] = ""; int moves = 0;
    Sleep(100);
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE))
    {
        DispatchMessageA(&msg);
        if (msg.message >= WM_MOUSEFIRST && msg.message <= WM_MOUSELAST || msg.message == WM_MOUSELEAVE || msg.message == WM_MOUSEHOVER)
            if (strlen(s) < 1900) sprintf(s + strlen(s), " %s(%x,%d,%d)", mname(msg.message), (int)msg.wParam, (short)LOWORD(msg.lParam), (short)HIWORD(msg.lParam));
    }
    P("%s:%s", label, s);
}

int main(void)
{
    WNDCLASSA wc = {0}; int i; POINT p; MSG msg; TRACKMOUSEEVENT t = {sizeof(t)};
    wc.style = CS_DBLCLKS; wc.lpfnWndProc = DefWindowProcA; wc.lpszClassName = "w2m"; RegisterClassA(&wc);
    a = CreateWindowExA(WS_EX_TOPMOST, "w2m", "m", WS_POPUP | WS_VISIBLE, 0, 0, 400, 300, 0, 0, 0, 0);
    SetCursorPos(5, 5); SetForegroundWindow(a); pump(300);
    for (i = 0; i < 20; i++) mi(MOUSEEVENTF_MOVE, 20 + i * 5, 50);
    drain("20 moves then peek");
    GetCursorPos(&p); P("pos=%ld,%ld", p.x, p.y);
    mi(MOUSEEVENTF_MOVE, 50, 60); mi(MOUSEEVENTF_LEFTDOWN, 0, 0); mi(MOUSEEVENTF_MOVE, 70, 60); mi(MOUSEEVENTF_MOVE, 90, 60); mi(MOUSEEVENTF_LEFTUP, 0, 0);
    P("async before peek lbutton=%04x state=%04x", (unsigned short)GetAsyncKeyState(VK_LBUTTON), (unsigned short)GetKeyState(VK_LBUTTON));
    drain("move down move move up");
    P("async second call=%04x", (unsigned short)GetAsyncKeyState(VK_LBUTTON));
    Sleep(700);
    mi(MOUSEEVENTF_LEFTDOWN, 0, 0); mi(MOUSEEVENTF_LEFTUP, 0, 0); mi(MOUSEEVENTF_LEFTDOWN, 0, 0); mi(MOUSEEVENTF_LEFTUP, 0, 0);
    mi(MOUSEEVENTF_LEFTDOWN, 0, 0); mi(MOUSEEVENTF_LEFTUP, 0, 0);
    drain("three clicks");
    mi(MOUSEEVENTF_RIGHTDOWN, 0, 0); P("rbutton async=%04x", (unsigned short)GetAsyncKeyState(VK_RBUTTON)); mi(MOUSEEVENTF_RIGHTUP, 0, 0);
    drain("right click");
    {
        INPUT in = {0}; in.type = INPUT_MOUSE; in.mi.dwFlags = MOUSEEVENTF_WHEEL; in.mi.mouseData = (DWORD)-120; SendInput(1, &in, sizeof(in));
    }
    drain("wheel down");
    t.hwndTrack = a; t.dwFlags = TME_LEAVE | TME_HOVER; t.dwHoverTime = 100;
    P("track=%d", TrackMouseEvent(&t));
    pump(10); Sleep(300); drain("hover");
    mi(MOUSEEVENTF_MOVE, 500, 400); drain("leave");
    SetCursorPos(100, 100); drain("SetCursorPos inside");
    SetCursorPos(100, 100); drain("SetCursorPos same place");
    PeekMessageA(&msg, NULL, 0, 0, PM_NOREMOVE);
    P("queue status after setcursor=%lx", GetQueueStatus(QS_INPUT) & 0xffff);
    ShowWindow(a, SW_HIDE); pump(50); ShowWindow(a, SW_SHOW); drain("reshow under cursor");
    return 0;
}
