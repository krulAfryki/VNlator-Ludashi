#include "w2.h"
/* Which message comes first: the heart of every "PeekMessage else render" game loop. */
static HWND h;
static LRESULT CALLBACK proc(HWND w, UINT m, WPARAM wp, LPARAM lp)
{
    if (m >= WM_APP && m < WM_APP + 10) logf_(" sent/disp%d", m - WM_APP);
    if (m == WM_PAINT) ValidateRect(w, NULL);
    return DefWindowProcA(w, m, wp, lp);
}
static DWORD WINAPI sender(void *a) { SendMessageA(h, WM_APP + 1, 0, 0); return 0; }
static void all(const char *label, UINT f)
{
    MSG msg; char s[512] = ""; int n = 0;
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE | f) && n++ < 12)
    {
        const char *nm = msg.message >= WM_APP && msg.message < WM_APP + 10 ? NULL : mname(msg.message);
        if (nm) sprintf(s + strlen(s), " %s", nm); else sprintf(s + strlen(s), " app%d", msg.message - WM_APP);
        if (msg.message == WM_PAINT) ValidateRect(h, NULL);
        if (msg.message >= WM_APP) DispatchMessageA(&msg);
    }
    P("%s:%s |%s", label, s, msglog); msglog[0] = 0;
}
static void fill(void)
{
    INPUT in = {0}; HANDLE t;
    SetTimer(h, 1, 10, NULL);
    InvalidateRect(h, NULL, TRUE);
    in.type = INPUT_KEYBOARD; in.ki.wVk = 'Q'; SendInput(1, &in, sizeof(in));
    PostMessageA(h, WM_APP + 2, 0, 0);
    PostThreadMessageA(GetCurrentThreadId(), WM_APP + 3, 0, 0);
    t = CreateThread(NULL, 0, sender, NULL, 0, NULL);
    Sleep(100);
    in.ki.dwFlags = KEYEVENTF_KEYUP; SendInput(1, &in, sizeof(in)); Sleep(50);
    CloseHandle(t);
}

int main(void)
{
    WNDCLASSA wc = {0}; MSG msg; DWORD r; int got;
    wc.lpfnWndProc = proc; wc.lpszClassName = "w2q"; RegisterClassA(&wc);
    h = CreateWindowA("w2q", "q", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 20, 20, 300, 200, 0, 0, 0, 0);
    SetForegroundWindow(h); SetFocus(h); pump(300);
    fill(); all("all", 0); KillTimer(h, 1); all("rest", 0);
    fill(); got = PeekMessageA(&msg, h, WM_APP + 100, WM_APP + 101, PM_REMOVE); P("filter nothing=%d |%s", got, msglog); msglog[0] = 0; KillTimer(h, 1); all("after filter", 0);
    fill(); got = PeekMessageA(&msg, h, WM_KEYFIRST, WM_KEYLAST, PM_REMOVE); P("key filter=%d %s", got, got ? mname(msg.message) : ""); msglog[0] = 0; KillTimer(h, 1); all("rest", 0);
    fill(); P("qs=%08lx", GetQueueStatus(QS_ALLINPUT) & 0x04ff04ff); P("qs again=%08lx", GetQueueStatus(QS_ALLINPUT) & 0x04ff04ff); KillTimer(h, 1); all("rest", 0);
    fill(); all("only posted", PM_QS_POSTMESSAGE); all("only paint", PM_QS_PAINT); all("only input", PM_QS_INPUT); KillTimer(h, 1); all("rest", 0);
    PostMessageA(h, WM_APP + 4, 0, 0); PostQuitMessage(3); PostMessageA(h, WM_APP + 5, 0, 0); all("quit between posts", 0);
    PostQuitMessage(3); got = PeekMessageA(&msg, h, 0, 0, PM_REMOVE); P("hwnd filter sees quit=%d %s", got, got ? mname(msg.message) : ""); all("rest", 0);
    PostQuitMessage(4); got = PeekMessageA(&msg, NULL, WM_APP, WM_APP + 9, PM_REMOVE); P("range filter sees quit=%d %s", got, got ? mname(msg.message) : ""); all("rest", 0);
    PostMessageA(h, WM_APP + 6, 0, 0);
    r = MsgWaitForMultipleObjects(0, NULL, FALSE, 100, QS_ALLINPUT); P("wait new=%lu", r);
    PeekMessageA(&msg, NULL, 0, 0, PM_NOREMOVE);
    r = MsgWaitForMultipleObjects(0, NULL, FALSE, 100, QS_ALLINPUT); P("wait after noremove=%lu", r);
    r = MsgWaitForMultipleObjectsEx(0, NULL, 100, QS_ALLINPUT, MWMO_INPUTAVAILABLE); P("wait inputavailable=%lu", r);
    GetQueueStatus(QS_ALLINPUT); all("rest", 0);
    SetLastError(0); got = PostMessageA((HWND)0x7777, WM_APP, 0, 0); P("post to bad window=%d err=%lu", got, GetLastError());
    { int n = 0; while (PostMessageA(h, WM_APP + 9, 0, 0) && n < 20000) n++; P("queue limit=%d err=%lu", n, n < 20000 ? GetLastError() : 0); }
    return 0;
}
