#include "w2.h"
/* GetAsyncKeyState, GetKeyState and the mouse wheel: how engines poll for skip and backlog keys. */
static void keys(const char *label, int vk)
{
    BYTE st[256]; SHORT a1 = GetAsyncKeyState(vk), a2 = GetAsyncKeyState(vk), k = GetKeyState(vk); GetKeyboardState(st);
    P("%s: async=%04x again=%04x state=%04x table=%02x", label, (WORD)a1, (WORD)a2, (WORD)k, st[vk]);
}
static void key(int vk, int up) { INPUT in = {0}; in.type = INPUT_KEYBOARD; in.ki.wVk = vk; in.ki.wScan = MapVirtualKeyA(vk, 0); in.ki.dwFlags = up ? KEYEVENTF_KEYUP : 0; SendInput(1, &in, sizeof(in)); Sleep(50); }
static void mouse(DWORD flags, int data) { INPUT in = {0}; in.type = INPUT_MOUSE; in.mi.dwFlags = flags; in.mi.mouseData = data; SendInput(1, &in, sizeof(in)); Sleep(50); }
static HWND top, child;
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_MOUSEWHEEL || m == WM_MOUSEHWHEEL) logf_(" %s:%s(%d,%x)", h == top ? "top" : "child", m == WM_MOUSEWHEEL ? "wheel" : "hwheel", (short)HIWORD(wp), LOWORD(wp));
    if (m == WM_KEYDOWN || m == WM_KEYUP || m == WM_SYSKEYDOWN || m == WM_SYSKEYUP || m == WM_CHAR) logf_(" %s(%x,%08lx)", mname(m), (unsigned)wp, (long)lp & 0xe1000000);
    if (m == WM_LBUTTONDOWN || m == WM_LBUTTONDBLCLK || m == WM_LBUTTONUP || m == WM_RBUTTONDOWN || m == WM_XBUTTONDOWN) logf_(" %s:%s(%x)", h == top ? "top" : "child", mname(m), (unsigned)wp);
    return DefWindowProcA(h, m, wp, lp);
}
static void get(const char *label) { pump(100); flushlog(label); }
int main(void)
{
    WNDCLASSA wc = {0}; RECT r; int i; static const int vks[] = { VK_CONTROL, VK_LCONTROL, VK_RCONTROL, VK_SHIFT, VK_LSHIFT, VK_MENU, VK_RETURN };
    wc.style = CS_DBLCLKS; wc.lpfnWndProc = proc; wc.lpszClassName = "w6in"; RegisterClassA(&wc);
    top = CreateWindowA("w6in", "", WS_POPUP | WS_VISIBLE, 100, 100, 300, 200, 0, 0, 0, 0);
    child = CreateWindowA("w6in", "", WS_CHILD | WS_VISIBLE, 0, 0, 150, 200, top, 0, 0, 0);
    SetForegroundWindow(top); SetFocus(top); pump(300); msglog[0] = 0;
    keys("idle", 'A'); key('A', 0); keys("down, not pumped", 'A'); get("down"); keys("down, pumped", 'A'); key('A', 1); keys("up, not pumped", 'A'); get("up"); keys("up, pumped", 'A');
    key('B', 0); key('B', 1); keys("tap before first query", 'B'); get("tap");
    for (i = 0; i < 3; i++) { key('C', 0); } keys("repeat", 'C'); key('C', 1); get("repeat");
    key(VK_CAPITAL, 0); key(VK_CAPITAL, 1); get("caps"); keys("caps after", VK_CAPITAL); key(VK_CAPITAL, 0); key(VK_CAPITAL, 1); get("caps off");
    for (i = 0; i < 3; i++) { static const int down[] = { VK_CONTROL, VK_RCONTROL, VK_LSHIFT }; int j; key(down[i], 0); get("mod"); P("held %02x:", down[i]); for (j = 0; j < 7; j++) { char l[16]; sprintf(l, " vk %02x", vks[j]); keys(l, vks[j]); } key(down[i], 1); get("mod up"); }
    key(VK_CONTROL, 0); SetFocus(NULL); pump(100); keys("ctrl held without focus", VK_CONTROL); key(VK_CONTROL, 1); SetFocus(top); pump(100); keys("after release without focus", VK_CONTROL); msglog[0] = 0;
    GetWindowRect(top, &r);
    SetCursorPos(r.left + 200, r.top + 50); pump(100); msglog[0] = 0;
    mouse(MOUSEEVENTF_WHEEL, 120); get("wheel over top"); mouse(MOUSEEVENTF_WHEEL, -120); get("wheel down"); mouse(MOUSEEVENTF_WHEEL, 30); get("wheel 30"); mouse(MOUSEEVENTF_HWHEEL, 120); get("hwheel");
    SetCursorPos(r.left + 50, r.top + 50); pump(100); msglog[0] = 0; mouse(MOUSEEVENTF_WHEEL, 120); get("wheel over child, focus top");
    SetFocus(child); pump(100); msglog[0] = 0; SetCursorPos(r.left + 200, r.top + 50); pump(100); mouse(MOUSEEVENTF_WHEEL, 120); get("wheel over top, focus child");
    SetCursorPos(r.right + 40, r.top + 50); pump(100); msglog[0] = 0; mouse(MOUSEEVENTF_WHEEL, 120); get("wheel outside");
    SetCursorPos(r.left + 200, r.top + 50); pump(100); msglog[0] = 0;
    keys("lbutton idle", VK_LBUTTON); mouse(MOUSEEVENTF_LEFTDOWN, 0); keys("lbutton down", VK_LBUTTON); mouse(MOUSEEVENTF_LEFTUP, 0); keys("lbutton up", VK_LBUTTON); get("click");
    mouse(MOUSEEVENTF_LEFTDOWN, 0); mouse(MOUSEEVENTF_LEFTUP, 0); get("second click");
    mouse(MOUSEEVENTF_XDOWN, XBUTTON1); keys("xbutton", VK_XBUTTON1); mouse(MOUSEEVENTF_XUP, XBUTTON1); get("xbutton");
    SwapMouseButton(TRUE); mouse(MOUSEEVENTF_LEFTDOWN, 0); keys("swapped left is", VK_LBUTTON); keys("swapped right is", VK_RBUTTON); mouse(MOUSEEVENTF_LEFTUP, 0); SwapMouseButton(FALSE); get("swapped");
    { UINT lines = 0; SystemParametersInfoA(SPI_GETWHEELSCROLLLINES, 0, &lines, 0); P("wheel lines=%u doubleclick=%u present=%d", lines, GetDoubleClickTime(), GetSystemMetrics(SM_MOUSEWHEELPRESENT)); }
    return 0;
}
