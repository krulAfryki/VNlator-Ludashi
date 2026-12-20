#include <windows.h>
#include <stdio.h>
static FILE *f;
LRESULT CALLBACK wp(HWND h, UINT m, WPARAM w, LPARAM l) {
    if (m == WM_LBUTTONDOWN || m == WM_LBUTTONUP || m == WM_MOUSEMOVE) {
        fprintf(f, "msg=%x client=(%d,%d) wp=%lx\n", m, (short)LOWORD(l), (short)HIWORD(l), (unsigned long)w); fflush(f);
    }
    if (m == WM_DESTROY) PostQuitMessage(0);
    return DefWindowProcA(h, m, w, l);
}
int main(void) {
    f = fopen("C:\\mouse-result.txt", "w");
    WNDCLASSA c = {0}; c.lpfnWndProc = wp; c.hInstance = GetModuleHandleA(NULL); c.lpszClassName = "mt"; c.hCursor = LoadCursorA(NULL, IDC_ARROW);
    RegisterClassA(&c);
    RECT r = {0, 0, 400, 300}; AdjustWindowRect(&r, WS_OVERLAPPEDWINDOW, FALSE);
    HWND h = CreateWindowA("mt", "mouse", WS_OVERLAPPEDWINDOW, 100, 100, r.right - r.left, r.bottom - r.top, NULL, NULL, c.hInstance, NULL);
    ShowWindow(h, SW_SHOW); UpdateWindow(h);
    MSG m; DWORD end = GetTickCount() + 20000;
    while (GetTickCount() < end) { while (PeekMessageA(&m, NULL, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageA(&m); } Sleep(5); }
    fprintf(f, "done\n"); fclose(f); return 0;
}
