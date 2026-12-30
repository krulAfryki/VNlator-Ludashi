/* Hang test for ddraw/0004 (wait for the present): one thread updates the primary all the time while the
 * thread owning the window moves and resizes it, sleeps without pumping messages, draws on it and uses
 * DirectDraw from its window procedure. Prints "ok" at the end; a hang is a failure (run with a timeout).
 *   i686-w64-mingw32-gcc -O2 gdiperf-presentwait.c -lddraw -lgdi32 -ldxguid -static */
#define COBJMACROS
#define INITGUID
#include <windows.h>
#include <ddraw.h>
#include <stdio.h>

static IDirectDraw7 *dd;
static IDirectDrawSurface7 *primary, *sys;
static volatile LONG done, in_proc;

static LRESULT WINAPI proc(HWND w, UINT m, WPARAM wp, LPARAM lp)
{
    if ((m == WM_WINDOWPOSCHANGED || m == WM_PAINT) && primary && !done)
    {
        RECT r = {0, 0, 16, 16};
        InterlockedIncrement(&in_proc);
        IDirectDrawSurface7_Blt(primary, &r, sys, &r, DDBLT_WAIT, NULL);
    }
    return DefWindowProcA(w, m, wp, lp);
}

static DWORD WINAPI blitter(void *arg)
{
    int i;
    for (i = 0; i < 3000; i++)
    {
        RECT r = {(i * 7) % 300, (i * 5) % 200, 0, 0};
        r.right = r.left + 40; r.bottom = r.top + 30;
        IDirectDrawSurface7_Blt(primary, &r, sys, &r, DDBLT_WAIT, NULL);
    }
    done = 1;
    return 0;
}

int main(int argc, char **argv)
{
    DDSURFACEDESC2 d = { sizeof(d) };
    IDirectDrawClipper *clip;
    WNDCLASSA wc = {0};
    HANDLE thread;
    HWND wnd;
    MSG msg;
    int i, full = argc > 1;

    wc.lpfnWndProc = proc; wc.lpszClassName = "pw"; wc.hInstance = GetModuleHandleA(NULL); RegisterClassA(&wc);
    wnd = CreateWindowA("pw", "pw", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 0, 640, 480, NULL, NULL, wc.hInstance, NULL);
    if (FAILED(DirectDrawCreateEx(NULL, (void **)&dd, &IID_IDirectDraw7, NULL))) return 1;
    IDirectDraw7_SetCooperativeLevel(dd, wnd, full ? DDSCL_EXCLUSIVE | DDSCL_FULLSCREEN : DDSCL_NORMAL);
    if (full) IDirectDraw7_SetDisplayMode(dd, 640, 480, 32, 0, 0);
    d.dwFlags = DDSD_CAPS; d.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE;
    if (FAILED(IDirectDraw7_CreateSurface(dd, &d, &primary, NULL))) return 2;
    if (!full)
    {
        IDirectDraw7_CreateClipper(dd, 0, &clip, NULL); IDirectDrawClipper_SetHWnd(clip, 0, wnd);
        IDirectDrawSurface7_SetClipper(primary, clip);
    }
    memset(&d, 0, sizeof(d)); d.dwSize = sizeof(d);
    d.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT; d.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY;
    d.dwWidth = 640; d.dwHeight = 480;
    if (FAILED(IDirectDraw7_CreateSurface(dd, &d, &sys, NULL))) return 3;

    thread = CreateThread(NULL, 0, blitter, NULL, 0, NULL);
    for (i = 0; !done; i++)
    {
        HDC dc;
        if (!full) SetWindowPos(wnd, NULL, i % 50, i % 40, 500 + i % 140, 360 + i % 120, SWP_NOZORDER | SWP_NOACTIVATE);
        InvalidateRect(wnd, NULL, FALSE);
        while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
        dc = GetDC(wnd); TextOutA(dc, 10, 10, "gdi", 3); ReleaseDC(wnd, dc);
        if (i % 10 == 9) Sleep(50); /* not pumping */
    }
    WaitForSingleObject(thread, INFINITE);
    printf("ok: %d rounds of the window thread, %ld updates from the window procedure\n", i, in_proc);
    fflush(stdout);
    ExitProcess(0);
}
