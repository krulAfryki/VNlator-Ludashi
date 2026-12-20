/* Repro for Akatsuki no Goei: DirectDraw on a child window, then the game's
 * windowed -> borderless switch (menu removed, caption removed, child resized)
 * on the main thread while a second thread keeps presenting. */
#define WIN32_LEAN_AND_MEAN
#define COBJMACROS
#include <windows.h>
#include <ddraw.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define STYLE_CHILD   0x56000000u  /* observed child style */
#define STYLE_FULL    0x96080000u  /* observed toplevel style after switch */

static int use_child = 1, xthread = 0, offset = 0, pump = 0, gdi = 0;
static volatile LONG phase = 0;
static volatile LONG beat = 0;
static void hb_sleep(DWORD ms){ while(ms){ DWORD d = ms>200?200:ms; Sleep(d); ms-=d; InterlockedIncrement(&beat);} }     /* main thread: last step started */
static volatile LONG frames = 0;
static volatile LONG stop_pres = 0;
static volatile LONG attach_clipper = 1;
static DWORD t0;
static HWND top, child;
static LPDIRECTDRAW dd;
static LPDIRECTDRAWSURFACE prim, back;
static LPDIRECTDRAWCLIPPER clip;

static void log_step(const char *s) {
    InterlockedIncrement(&beat);
    printf("[%6lu] %s\n", (unsigned long)(GetTickCount() - t0), s);
    fflush(stdout);
}

static DWORD WINAPI presenter(LPVOID arg) {
    int mode = (int)(INT_PTR)arg;
    (void)mode;
    while (!stop_pres) {
        RECT r = {0, 0, 1280, 720};
        if (gdi && child) {
            HDC dc = GetDC(child);
            if (dc) { StretchBlt(dc, 0, 0, 1280, 701, dc, 0, 0, 1280, 701, SRCCOPY); ReleaseDC(child, dc); }
        }
        if (back && prim) {
            HRESULT hr = IDirectDrawSurface_Blt(prim, NULL, back, NULL, DDBLT_WAIT, NULL);
            if (hr != DD_OK) {
                static int n; if (n++ < 5) printf("Blt hr=%08lx\n", (unsigned long)hr);
            }
        }
        InterlockedIncrement(&frames);
        (void)r;
        Sleep(8);
    }
    return 0;
}

static DWORD WINAPI watchdog(LPVOID arg) {
    LONG last = -1;
    int stuck = 0;
    (void)arg;
    for (;;) {
        Sleep(1000);
        LONG p = beat;
        if (p == last) {
            stuck++;
            if (stuck >= 4) {
                printf("[%6lu] WATCHDOG: main stuck in phase %ld for %d s, frames=%ld\n",
                       (unsigned long)(GetTickCount() - t0), (long)phase, stuck, (long)frames);
                fflush(stdout);
                ExitProcess(3);
            }
        } else { stuck = 0; last = p; }
    }
    return 0;
}

static LRESULT CALLBACK wndproc(HWND h, UINT m, WPARAM w, LPARAM l) {
    return DefWindowProcA(h, m, w, l);
}


static HMENU menu_g;
static HINSTANCE hi;

static DWORD WINAPI maker(LPVOID arg) {
    (void)arg;
    top = CreateWindowExA(0, "AkaDD", "Aka", WS_OVERLAPPEDWINDOW | WS_VISIBLE,
                          offset ? 100 : 0, offset ? 60 : 0, 1296, 839, NULL, menu_g, hi, NULL);
    child = CreateWindowExA(0, "AkaDD", "", 0x56000000u,
                            0, 0, 1280, 701, top, NULL, hi, NULL);
    ShowWindow(top, SW_SHOW);
    UpdateWindow(top);
    if (pump) {
        MSG m;
        while (GetMessageA(&m, NULL, 0, 0) > 0) { TranslateMessage(&m); DispatchMessageA(&m); }
    }
    return 0;
}

int main(int argc, char **argv) {
    WNDCLASSA wc = {0};
    HRESULT hr;
    HMENU menu;
    HANDLE th;
    int i;
    for (i = 1; i < argc; i++) {
        if (!strcmp(argv[i], "top")) use_child = 0;
        if (!strcmp(argv[i], "xthread")) xthread = 1;
        if (!strcmp(argv[i], "offset")) offset = 1;
        if (!strcmp(argv[i], "pump")) { pump = 1; xthread = 1; }
        if (!strcmp(argv[i], "gdi")) gdi = 1;
    }
    t0 = GetTickCount();
    wc.lpfnWndProc = wndproc;
    wc.hInstance = GetModuleHandleA(NULL);
    hi = wc.hInstance;
    wc.lpszClassName = "AkaDD";
    wc.hCursor = LoadCursorA(NULL, (LPCSTR)IDC_ARROW);
    RegisterClassA(&wc);

    menu = CreateMenu();
    AppendMenuA(menu, MF_STRING, 1, "File");
    AppendMenuA(menu, MF_STRING, 2, "Help");
    menu_g = menu;
    if (xthread) {
        HANDLE mt = CreateThread(NULL, 0, maker, NULL, 0, NULL);
        if (!pump) WaitForSingleObject(mt, 5000);
        else Sleep(1500);
    } else {
        maker(NULL);
    }
    printf("mode: %s %s offset=%d pump=%d gdi=%d\n", use_child ? "child" : "top", xthread ? "xthread" : "same", offset, pump, gdi);
    log_step("windows created");

    hr = DirectDrawCreate(NULL, &dd, NULL);
    printf("DirectDrawCreate hr=%08lx\n", (unsigned long)hr);
    hr = IDirectDraw_SetCooperativeLevel(dd, use_child ? child : top, DDSCL_NORMAL);
    printf("SetCooperativeLevel hr=%08lx\n", (unsigned long)hr);
    {
        DDSURFACEDESC d = {0};
        d.dwSize = sizeof(d);
        d.dwFlags = DDSD_CAPS;
        d.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE;
        hr = IDirectDraw_CreateSurface(dd, &d, &prim, NULL);
        printf("primary hr=%08lx\n", (unsigned long)hr);
        IDirectDraw_CreateClipper(dd, 0, &clip, NULL);
        IDirectDrawClipper_SetHWnd(clip, 0, use_child ? child : top);
        IDirectDrawSurface_SetClipper(prim, clip);
        memset(&d, 0, sizeof(d));
        d.dwSize = sizeof(d);
        d.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT;
        d.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN | DDSCAPS_SYSTEMMEMORY;
        d.dwWidth = 1280; d.dwHeight = 720;
        hr = IDirectDraw_CreateSurface(dd, &d, &back, NULL);
        printf("back hr=%08lx\n", (unsigned long)hr);
        if (back) {
            DDBLTFX fx; memset(&fx, 0, sizeof(fx)); fx.dwSize = sizeof(fx); fx.dwFillColor = 0x00cc3300;
            IDirectDrawSurface_Blt(back, NULL, NULL, NULL, DDBLT_COLORFILL, &fx);
        }
    }
    th = CreateThread(NULL, 0, presenter, NULL, 0, NULL);
    CreateThread(NULL, 0, watchdog, NULL, 0, NULL);
    hb_sleep(3000);
    log_step("presenting; starting switch");

    /* the switch, main thread */
    InterlockedIncrement(&beat); phase = 1; log_step("SetMenu(NULL)");
    SetMenu(top, NULL);
    phase = 2; log_step("SetWindowLong style");
    SetWindowLongA(top, GWL_STYLE, STYLE_FULL);
    phase = 3; log_step("SetWindowPos toplevel fullscreen");
    SetWindowPos(top, HWND_TOP, 0, 0, 1280, 720, SWP_FRAMECHANGED | SWP_SHOWWINDOW | SWP_NOACTIVATE);
    phase = 4; log_step("SetWindowPos child 1280x720");
    SetWindowPos(child, HWND_TOP, 0, 0, 1280, 720, SWP_NOACTIVATE | SWP_SHOWWINDOW);
    phase = 5; log_step("switch done");
    hb_sleep(5000);
    phase = 6; log_step("second switch: child back to 1280x701 and toplevel 0x56000000-like");
    SetWindowPos(child, HWND_TOP, 0, 0, 1280, 701, SWP_NOACTIVATE | SWP_SHOWWINDOW);
    hb_sleep(3000);
    phase = 7; log_step("done, frames presented");
    printf("frames=%ld\n", (long)frames);
    stop_pres = 1;
    WaitForSingleObject(th, 2000);
    return 0;
}
