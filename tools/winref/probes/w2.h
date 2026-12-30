/* Shared by the w2-* probes: line output and a window procedure that records messages in order. */
#include <stdio.h>
#include <string.h>
#include <windows.h>

#define P(...) do { printf(__VA_ARGS__); printf("\n"); fflush(stdout); } while (0)

static const char *mname(UINT m)
{
    static char buf[4][16]; static int i;
#define M(x) case x: return #x + 3;
    switch (m) {
    M(WM_CREATE) M(WM_DESTROY) M(WM_MOVE) M(WM_SIZE) M(WM_ACTIVATE) M(WM_SETFOCUS) M(WM_KILLFOCUS) M(WM_ENABLE) M(WM_PAINT)
    M(WM_CLOSE) M(WM_QUIT) M(WM_ERASEBKGND) M(WM_SHOWWINDOW) M(WM_ACTIVATEAPP) M(WM_CANCELMODE) M(WM_CHILDACTIVATE)
    M(WM_GETMINMAXINFO) M(WM_WINDOWPOSCHANGING) M(WM_WINDOWPOSCHANGED) M(WM_DISPLAYCHANGE) M(WM_STYLECHANGING)
    M(WM_STYLECHANGED) M(WM_NCCREATE) M(WM_NCDESTROY) M(WM_NCCALCSIZE) M(WM_NCPAINT) M(WM_NCACTIVATE) M(WM_KEYDOWN) M(WM_KEYUP)
    M(WM_CHAR) M(WM_SYSKEYDOWN) M(WM_SYSKEYUP) M(WM_SYSCHAR) M(WM_INITDIALOG) M(WM_COMMAND) M(WM_SYSCOMMAND) M(WM_TIMER)
    M(WM_MOUSEMOVE) M(WM_LBUTTONDOWN) M(WM_LBUTTONUP) M(WM_LBUTTONDBLCLK) M(WM_RBUTTONDOWN) M(WM_RBUTTONUP) M(WM_CAPTURECHANGED)
    M(WM_MOUSEACTIVATE) M(WM_PARENTNOTIFY) M(WM_QUERYOPEN) M(WM_ENTERIDLE) M(WM_ENTERSIZEMOVE) M(WM_EXITSIZEMOVE)
    M(WM_INITMENU) M(WM_INITMENUPOPUP) M(WM_MENUSELECT) M(WM_MOUSELEAVE) M(WM_MOUSEHOVER) M(WM_SIZING) M(WM_MOVING)
    }
#undef M
    i = (i + 1) & 3; sprintf(buf[i], "0x%04x", m); return buf[i];
}

static char msglog[16384];
static int logging;

static void logf_(const char *fmt, ...)
{
    va_list a; size_t n = strlen(msglog);
    if (n > sizeof(msglog) - 200) return;
    va_start(a, fmt); vsnprintf(msglog + n, sizeof(msglog) - n, fmt, a); va_end(a);
}

static void flushlog(const char *label) { P("%s:%s", label, msglog); msglog[0] = 0; }

static HWND wins[8]; static const char *wnames[8];
static const char *wname(HWND h)
{
    if (!h) return "0";
    for (int i = 0; i < 8; i++) if (wins[i] == h) return wnames[i];
    return "other";
}
static void setname(int i, HWND h, const char *n) { wins[i] = h; wnames[i] = n; }

/* Messages that come from themes, DWM, input methods and accessibility differ between any two Windows PCs. */
static int noise(UINT m)
{
    return m == WM_GETICON || m == WM_SETICON || m == 0x31f || m == 0x31e || m == 0x320 || m == 0x321 || m == WM_GETTEXT ||
           m == WM_GETTEXTLENGTH || m == WM_SETCURSOR || m == WM_NCHITTEST || (m >= 0x281 && m <= 0x291) || m == 0x90 ||
           m == 0xae || m == 0x60 || (m >= 0xc000) || m == 0x49 || m == 0x2a2 || m == 0x2e0 || m == 0x2e4;
}

static void record(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (!logging || noise(m)) return;
    logf_(" %s.%s", wname(h), mname(m));
    switch (m) {
    case WM_SIZE: logf_("(%d,%dx%d)", (int)wp, LOWORD(lp), HIWORD(lp)); break;
    case WM_MOVE: logf_("(%d,%d)", (short)LOWORD(lp), (short)HIWORD(lp)); break;
    case WM_ACTIVATE: logf_("(%d,%d,%s)", LOWORD(wp), HIWORD(wp) != 0, wname((HWND)lp)); break;
    case WM_ACTIVATEAPP: case WM_SHOWWINDOW: case WM_NCACTIVATE: case WM_ENABLE: logf_("(%d%s%d)", wp != 0, ",", m == WM_SHOWWINDOW ? (int)lp : 0); break;
    case WM_SETFOCUS: case WM_KILLFOCUS: logf_("(%s)", wname((HWND)wp)); break;
    case WM_WINDOWPOSCHANGING: case WM_WINDOWPOSCHANGED: { WINDOWPOS *p = (WINDOWPOS *)lp; logf_("(f=%x)", p->flags); break; }
    case WM_NCCALCSIZE: case WM_SYSCOMMAND: logf_("(%x)", (int)wp); break;
    case WM_DISPLAYCHANGE: logf_("(%d,%dx%d)", (int)wp, LOWORD(lp), HIWORD(lp)); break;
    case WM_CAPTURECHANGED: logf_("(%s)", wname((HWND)lp)); break;
    }
}

static LRESULT CALLBACK recproc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    record(h, m, wp, lp);
    return DefWindowProcA(h, m, wp, lp);
}

static HWND mkwin(const char *cls, DWORD style, DWORD ex, int x, int y, int w, int h, HWND parent)
{
    WNDCLASSA wc = {0};
    wc.lpfnWndProc = recproc; wc.hInstance = GetModuleHandleA(NULL); wc.lpszClassName = cls;
    wc.hCursor = LoadCursorA(NULL, (LPCSTR)IDC_ARROW); wc.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    RegisterClassA(&wc);
    return CreateWindowExA(ex, cls, cls, style, x, y, w, h, parent, NULL, wc.hInstance, NULL);
}

static void pump(int ms)
{
    DWORD end = GetTickCount() + ms; MSG msg;
    do {
        while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) { TranslateMessage(&msg); DispatchMessageA(&msg); }
        Sleep(10);
    } while ((int)(end - GetTickCount()) > 0);
}
