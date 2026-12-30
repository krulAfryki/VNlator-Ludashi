#include "w2.h"
/* MessageBox relabelled with a CBT hook (translation patches and launchers do this): which button ids exist. */
static HHOOK hook;
static const char *ids;
static HWND box;
static LRESULT CALLBACK cbt(int code, WPARAM wp, LPARAM lp)
{
    if (code == HCBT_ACTIVATE && !box)
    {
        int i; box = (HWND)wp;
        for (i = 1; i <= 11; i++)
        {
            char cls[16] = ""; HWND b = GetDlgItem(box, i);
            if (!b) continue;
            GetClassNameA(b, cls, sizeof(cls));
            P("  item %d class=%s defid=%lx", i, cls, SendMessageA(box, DM_GETDEFID, 0, 0));
        }
        P("  set 1=%d set 2=%d", SetDlgItemTextA(box, IDOK, "one"), SetDlgItemTextA(box, IDCANCEL, "two"));
    }
    return CallNextHookEx(hook, code, wp, lp);
}
static int tick;
static void CALLBACK timer(HWND h, UINT m, UINT_PTR id, DWORD t)
{
    HWND f = GetFocus();
    if (!box || !IsWindow(box)) return;
    switch (++tick)
    {
    case 1:
        if (ids[0] == 'r') PostMessageA(f, WM_KEYDOWN, VK_RETURN, 1);
        if (ids[0] == 's') { PostMessageA(f, WM_KEYDOWN, VK_SPACE, 1); PostMessageA(f, WM_KEYUP, VK_SPACE, 0xc0000001); }
        if (ids[0] == 'e') PostMessageA(f, WM_KEYDOWN, VK_ESCAPE, 1);
        if (ids[0] == 'c') PostMessageA(box, WM_SYSCOMMAND, SC_CLOSE, 0);
        break;
    case 4: P("  still open"); EndDialog(box, -2); break;
    }
}
static void run(const char *label, UINT type, const char *how)
{
    UINT_PTR t; int r;
    ids = how; box = 0; tick = 0;
    t = SetTimer(NULL, 0, 150, timer);
    P("%s", label);
    r = MessageBoxA(NULL, "text", "cap", type);
    KillTimer(NULL, t);
    P("%s: ret=%d", label, r);
}
int main(void)
{
    hook = SetWindowsHookExA(WH_CBT, cbt, NULL, GetCurrentThreadId());
    run("ok enter", MB_OK, "r");
    run("ok space", MB_OK, "s");
    run("ok esc", MB_OK, "e");
    run("ok sc_close", MB_OK, "c");
    run("okcancel enter", MB_OKCANCEL, "r");
    run("yesno sc_close", MB_YESNO, "c");
    run("yesno enter", MB_YESNO, "r");
    run("ok defbutton2 enter", MB_OK | MB_DEFBUTTON2, "r");
    return 0;
}
