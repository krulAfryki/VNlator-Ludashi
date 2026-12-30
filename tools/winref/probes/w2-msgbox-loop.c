#include "w2.h"
/* MessageBox inside a running game: what keeps running behind it and what it returns. */
static HWND a;
static int ticks, apps, thread_msgs, idle, step;
static UINT action; static int disabled_seen;
static LRESULT CALLBACK gameproc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_APP) apps++;
    if (m == WM_ENTERIDLE) idle = (int)wp;
    if (m == WM_TIMER && wp == 1)
    {
        HWND box = GetLastActivePopup(h);
        ticks++;
        if (box == h || ticks < 5) return 0;
        disabled_seen = !IsWindowEnabled(h);
        P(" box class ok=%d owner=%d active=%d style=%08lx", box != h, GetWindow(box, GW_OWNER) == h, GetActiveWindow() == box, GetWindowLongA(box, GWL_STYLE) & ~WS_VISIBLE);
        for (HWND k = GetWindow(box, GW_CHILD); k; k = GetWindow(k, GW_HWNDNEXT))
        {
            char cls[32]; GetClassNameA(k, cls, sizeof(cls));
            if (!strcmp(cls, "Button")) P("  button id=%d def=%ld focus=%d", GetDlgCtrlID(k), GetWindowLongA(k, GWL_STYLE) & 0xf, GetFocus() == k);
        }
        P("  close greyed=%d", !!(GetMenuState(GetSystemMenu(box, FALSE), SC_CLOSE, MF_BYCOMMAND) & MF_GRAYED));
        if (step > 4) EndDialog(box, -2);
        if (action == WM_CLOSE || action == WM_KEYDOWN)
        {
            /* A box without Cancel may ignore both: press a button the second time round. */
            if (step++) PostMessageA(box, WM_COMMAND, GetDlgItem(box, IDNO) ? IDNO : GetDlgItem(box, IDIGNORE) ? IDIGNORE : GetDlgItem(box, IDOK) ? IDOK : IDCANCEL, 0);
            else if (action == WM_CLOSE) PostMessageA(box, WM_CLOSE, 0, 0);
            else PostMessageA(GetFocus(), WM_KEYDOWN, VK_ESCAPE, 1);
        }
        /* Windows ignores IDOK when the only button has the id IDCANCEL */
        else { step++; PostMessageA(box, WM_COMMAND, GetDlgItem(box, action) ? action : IDCANCEL, 0); }
        ticks = 0;
        return 0;
    }
    return DefWindowProcA(h, m, wp, lp);
}
static void run(const char *label, UINT type, UINT act)
{
    MSG msg; int r;
    action = act; step = 0; ticks = apps = thread_msgs = 0; idle = -1;
    PostMessageA(a, WM_APP, 0, 0);
    PostThreadMessageA(GetCurrentThreadId(), WM_APP + 1, 0, 0);
    r = MessageBoxA(a, "text", "cap", type);
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) { if (!msg.hwnd && msg.message == WM_APP + 1) thread_msgs++; DispatchMessageA(&msg); }
    P("%s type=%x ret=%d posted=%d threadmsg_survives=%d disabled=%d enabled_after=%d active_after=%d idle=%d",
      label, type, r, apps, thread_msgs, disabled_seen, IsWindowEnabled(a), GetActiveWindow() == a, idle);
}

int main(void)
{
    WNDCLASSA wc = {0}; MSG msg; int r;
    wc.lpfnWndProc = gameproc; wc.lpszClassName = "w2mb"; RegisterClassA(&wc);
    a = CreateWindowA("w2mb", "g", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 30, 30, 400, 300, 0, 0, 0, 0);
    SetForegroundWindow(a); pump(200);
    SetTimer(a, 1, 20, NULL);
    run("ok", MB_OK, IDOK);
    run("ok-esc", MB_OK, WM_KEYDOWN);
    run("ok-close", MB_OK, WM_CLOSE);
    run("okcancel-close", MB_OKCANCEL, WM_CLOSE);
    run("okcancel-esc", MB_OKCANCEL, WM_KEYDOWN);
    run("yesno-close", MB_YESNO | MB_ICONQUESTION, WM_CLOSE);
    run("yesno-esc", MB_YESNO, WM_KEYDOWN);
    run("abortretryignore-esc", MB_ABORTRETRYIGNORE, WM_KEYDOWN);
    run("abortretryignore-close", MB_ABORTRETRYIGNORE, WM_CLOSE);
    run("yesnocancel-close", MB_YESNOCANCEL, WM_CLOSE);
    run("yesno-default2", MB_YESNO | MB_DEFBUTTON2, IDNO);
    run("retrycancel", MB_RETRYCANCEL, IDRETRY);
    run("abortretryignore", MB_ABORTRETRYIGNORE, IDIGNORE);
    KillTimer(a, 1);
    /* a WM_QUIT already in the queue */
    step = 0;
    PostQuitMessage(7);
    r = MessageBoxA(a, "text", "cap", MB_OK);
    P("with pending quit: ret=%d", r);
    r = 0;
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) if (msg.message == WM_QUIT) r = (int)msg.wParam;
    P("quit still queued=%d", r);
    SetLastError(0);
    r = MessageBoxA((HWND)0x1234, "text", "cap", MB_OK);
    P("bad owner ret=%d err=%lu", r, GetLastError());
    return 0;
}
