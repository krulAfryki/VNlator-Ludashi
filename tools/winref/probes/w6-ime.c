#include "w2.h"
#include <imm.h>
/* What engines do with the IME without one being open: switch it off, ask its state, send it messages. */
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m >= WM_IME_SETCONTEXT && m <= WM_IME_KEYUP) logf_(" %x(%lx,%lx)", m, (long)wp, (long)lp);
    if (m == WM_IME_STARTCOMPOSITION || m == WM_IME_ENDCOMPOSITION || m == WM_IME_COMPOSITION || m == WM_CHAR) logf_(" %x(%lx)", m, (long)wp);
    return DefWindowProcW(h, m, wp, lp);
}
static void show(const char *l, HWND h)
{
    HIMC c = ImmGetContext(h); DWORD conv = 0xdead, sent = 0xdead; WCHAR s[16]; LONG n = -100;
    if (c) { ImmGetConversionStatus(c, &conv, &sent); n = ImmGetCompositionStringW(c, GCS_COMPSTR, s, sizeof(s)); }
    P("%s: context=%d open=%d conv=%lx sentence=%lx composition=%ld", l, c != 0, c ? ImmGetOpenStatus(c) : -1, conv, sent, n);
    if (c) ImmReleaseContext(h, c);
}
int main(void)
{
    static const UINT msgs[] = { WM_IME_SETCONTEXT, WM_IME_NOTIFY, WM_IME_CONTROL, WM_IME_COMPOSITIONFULL, WM_IME_SELECT, WM_IME_CHAR, WM_IME_REQUEST, WM_IME_STARTCOMPOSITION, WM_IME_COMPOSITION, WM_IME_ENDCOMPOSITION };
    WNDCLASSW wc = {0}; HWND h, def, e; HIMC old, c; int i; RECT r; COMPOSITIONFORM cf = {CFS_POINT, {10, 10}}; CANDIDATEFORM ca = {0, CFS_CANDIDATEPOS, {5, 5}}; LOGFONTW lf = {0};
    wc.lpfnWndProc = proc; wc.lpszClassName = L"w6ime"; RegisterClassW(&wc);
    h = CreateWindowW(L"w6ime", L"", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 30, 30, 200, 100, 0, 0, 0, 0);
    SetForegroundWindow(h); SetFocus(h); pump(300); flushlog("activation"); P("layout=%08lx isime=%d imm=%d", (DWORD)(DWORD_PTR)GetKeyboardLayout(0), ImmIsIME(GetKeyboardLayout(0)), GetSystemMetrics(SM_IMMENABLED));
    def = ImmGetDefaultIMEWnd(h); P("default ime window=%d", def != 0);
    show("window", h);
    c = ImmGetContext(h);
    if (c)
    {
        P("set open=%d now=%d", ImmSetOpenStatus(c, TRUE), ImmGetOpenStatus(c)); msglog[0] = 0; pump(50);
        P("set closed=%d now=%d", ImmSetOpenStatus(c, FALSE), ImmGetOpenStatus(c));
        P("composition window=%d candidate=%d font=%d", ImmSetCompositionWindow(c, &cf), ImmSetCandidateWindow(c, &ca), ImmSetCompositionFontW(c, &lf));
        P("notify cancel=%d complete=%d", ImmNotifyIME(c, NI_COMPOSITIONSTR, CPS_CANCEL, 0), ImmNotifyIME(c, NI_COMPOSITIONSTR, CPS_COMPLETE, 0));
        ImmReleaseContext(h, c); flushlog("imm calls");
    }
    for (i = 0; i < 10; i++) { LRESULT x = SendMessageW(h, msgs[i], 0, 0); P("send %x=%ld", msgs[i], (long)x); }
    pump(100); flushlog("sent");
    if (def) { P("control openstatus=%ld conversion=%ld", (long)SendMessageW(def, WM_IME_CONTROL, 5 /* IMC_GETOPENSTATUS */, 0), (long)SendMessageW(def, WM_IME_CONTROL, 1 /* IMC_GETCONVERSIONMODE */, 0)); }
    SendMessageW(h, WM_IME_CHAR, 0x3042, 1); pump(100); flushlog("ime char");
    old = ImmAssociateContext(h, NULL); P("disassociate returned=%d", old != 0); show("disassociated", h);
    P("associate back returned=%d", ImmAssociateContext(h, old) != 0); show("back", h);
    P("associateex ignore=%d default=%d", ImmAssociateContextEx(h, NULL, IACE_IGNORENOCONTEXT), ImmAssociateContextEx(h, NULL, IACE_DEFAULT)); show("after ex", h);
    e = CreateWindowW(L"EDIT", L"", WS_CHILD | WS_VISIBLE, 0, 0, 100, 20, h, 0, 0, 0); SetFocus(e); pump(100); show("edit", e);
    c = ImmCreateContext(); P("create=%d destroy=%d", c != 0, c ? ImmDestroyContext(c) : -1);
    P("disable=%d", ImmDisableIME(0)); show("after disable", h); GetClientRect(h, &r); P("default window after disable=%d", ImmGetDefaultIMEWnd(h) != 0);
    return 0;
}
