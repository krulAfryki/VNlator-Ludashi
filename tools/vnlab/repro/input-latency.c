/* Delay from an injected X event to the window message, for the loop styles of VN engines.
 * The window is 800x600 and redraws its whole client area every 15 ms. Driver: input-latency.py.
 * Build: i686-w64-mingw32-gcc -O2 input-latency.c -o input-latency.exe -lgdi32 -lwinmm
 * Usage: input-latency.exe MODE LOG SECONDS
 *   0  GetMessage in the window thread, a second thread draws and polls GetCursorPos (N2System style)
 *   1  PeekMessage until empty, then draw
 *   2  one message per frame
 *   3  GetMessage, a 15 ms multimedia timer posts a message that draws */
#include <windows.h>
#include <mmsystem.h>
#include <stdio.h>
#include <stdlib.h>

static FILE *out;
static HWND win;
static unsigned int bits[800 * 600], frame;

static void draw(void)
{
    BITMAPINFO bi = {{sizeof(BITMAPINFOHEADER), 800, -600, 1, 32, BI_RGB}};
    HDC dc = GetDC(win);
    bits[frame++ % (800 * 600)] ^= 0xffffff;
    SetDIBitsToDevice(dc, 0, 0, 800, 600, 0, 0, 0, 600, bits, &bi, DIB_RGB_COLORS);
    ReleaseDC(win, dc);
}

static double unix_now(void)
{
    FILETIME ft;
    ULARGE_INTEGER t;
    GetSystemTimePreciseAsFileTime(&ft);
    t.u.LowPart = ft.dwLowDateTime; t.u.HighPart = ft.dwHighDateTime;
    return t.QuadPart / 1e7 - 11644473600.0;
}

static LRESULT CALLBACK proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp)
{
    const char *name = msg == WM_MOUSEMOVE ? "move" : msg == WM_LBUTTONDOWN ? "down" : msg == WM_LBUTTONUP ? "up" : NULL;
    if (name)
    {
        POINT pt;
        fprintf(out, "%.6f %s %d %d\n", unix_now(), name, (short)LOWORD(lp), (short)HIWORD(lp));
        fflush(out);
        GetCursorPos(&pt);
        GetAsyncKeyState(VK_LBUTTON);
        SetCursor(LoadCursorA(NULL, pt.x & 1 ? (char *)IDC_ARROW : (char *)IDC_HAND));
        return 0;
    }
    if (msg == WM_DESTROY) PostQuitMessage(0);
    return DefWindowProcA(hwnd, msg, wp, lp);
}

static DWORD WINAPI draw_thread(void *arg)
{
    POINT pt;
    unsigned int n = 0;
    for (;;)
    {
        draw();
        if (!(n++ % 7)) GetCursorPos(&pt);
        Sleep(15);
    }
    return 0;
}

static void CALLBACK tick(UINT id, UINT msg, DWORD_PTR user, DWORD_PTR a, DWORD_PTR b)
{
    PostMessageA(win, WM_APP, 0, 0);
}

int main(int argc, char **argv)
{
    int mode = argc > 1 ? atoi(argv[1]) : 0;
    DWORD end = (argc > 3 ? atoi(argv[3]) : 60) * 1000, start;
    WNDCLASSA wc = {0, proc};
    RECT r = {0, 0, 800, 600};
    MSG msg;
    POINT origin = {0, 0};

    out = fopen(argc > 2 ? argv[2] : "latency.txt", "w");
    wc.lpszClassName = "latency";
    wc.hCursor = LoadCursorA(NULL, (char *)IDC_ARROW);
    RegisterClassA(&wc);
    AdjustWindowRect(&r, WS_OVERLAPPEDWINDOW, FALSE);
    win = CreateWindowA("latency", "latency", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 237, 44,
                        r.right - r.left, r.bottom - r.top, NULL, NULL, NULL, NULL);
    SetForegroundWindow(win);
    ClientToScreen(win, &origin);
    fprintf(out, "origin %ld %ld\n", origin.x, origin.y);
    fflush(out);
    timeBeginPeriod(1);
    start = GetTickCount();
    if (mode == 0) CreateThread(NULL, 0, draw_thread, NULL, 0, NULL);
    if (mode == 3) timeSetEvent(15, 1, tick, 0, TIME_PERIODIC);
    if (mode == 0) SetTimer(win, 1, 500, NULL);

    while (GetTickCount() - start < end)
    {
        if (mode == 0 || mode == 3)
        {
            if (!GetMessageA(&msg, NULL, 0, 0)) break;
            if (msg.message == WM_APP) draw();
            DispatchMessageA(&msg);
            continue;
        }
        while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE))
        {
            DispatchMessageA(&msg);
            if (mode == 2) break;
        }
        draw();
        Sleep(15);
    }
    fclose(out);
    return 0;
}
