/* IVideoWindow get_Visible/get_WindowState right after a put from another thread than the window's,
 * while that thread is busy (quartz/0025). Usage: rv-vis.exe <movie>
 * i686-w64-mingw32-gcc -O2 rv-quartz-visible.c -o rv-vis.exe -lstrmiids -lole32 -loleaut32 -luuid */
#define COBJMACROS
#include <windows.h>
#include <dshow.h>
#include <stdio.h>

static WNDPROC original;
static int failures;

static LRESULT CALLBACK slow_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp)
{
    if (msg == WM_APP + 1) { Sleep(500); return 0; }
    return CallWindowProcW(original, hwnd, msg, wp, lp);
}

static BOOL CALLBACK find(HWND hwnd, LPARAM out)
{
    WCHAR name[64];
    DWORD pid;
    GetWindowThreadProcessId(hwnd, &pid);
    GetWindowTextW(hwnd, name, 64);
    if (pid == GetCurrentProcessId() && !wcscmp(name, L"ActiveMovie Window")) *(HWND *)out = hwnd;
    return TRUE;
}

static void check(const char *what, long got, long want)
{
    printf("%s: %s %ld, want %ld\n", got == want ? "ok" : "FAIL", what, got, want);
    if (got != want) failures++;
}

int wmain(int argc, WCHAR **argv)
{
    IGraphBuilder *graph;
    IVideoWindow *window;
    HWND hwnd = NULL;
    LONG value;
    HRESULT hr;
    int i;

    setvbuf(stdout, NULL, _IONBF, 0);
    CoInitialize(NULL);
    CoCreateInstance(&CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, &IID_IGraphBuilder, (void **)&graph);
    hr = IGraphBuilder_RenderFile(graph, argv[1], NULL);
    if (FAILED(hr)) { printf("RenderFile %#lx\n", hr); return 2; }
    IGraphBuilder_QueryInterface(graph, &IID_IVideoWindow, (void **)&window);
    EnumWindows(find, (LPARAM)&hwnd);
    if (!hwnd) { printf("no video window\n"); return 2; }
    original = (WNDPROC)SetWindowLongPtrW(hwnd, GWLP_WNDPROC, (LONG_PTR)slow_proc);

    for (i = 0; i < 2; ++i)
    {
        SendNotifyMessageW(hwnd, WM_APP + 1, 0, 0);
        IVideoWindow_put_Visible(window, OATRUE);
        IVideoWindow_get_Visible(window, &value);
        check("visible after put_Visible(TRUE)", value, OATRUE);
        IVideoWindow_get_WindowState(window, &value);
        check("state after put_Visible(TRUE)", value, SW_SHOW);
        Sleep(700);
        SendNotifyMessageW(hwnd, WM_APP + 1, 0, 0);
        IVideoWindow_put_Visible(window, OAFALSE);
        IVideoWindow_get_Visible(window, &value);
        check("visible after put_Visible(FALSE)", value, OAFALSE);
        IVideoWindow_get_WindowState(window, &value);
        check("state after put_Visible(FALSE)", value, SW_HIDE);
        Sleep(700);
        IVideoWindow_get_Visible(window, &value);
        check("visible once applied", value, OAFALSE);
    }
    IVideoWindow_put_WindowState(window, SW_SHOW);
    Sleep(200);
    IVideoWindow_get_Visible(window, &value);
    check("visible after put_WindowState(SW_SHOW)", value, OATRUE);
    IVideoWindow_Release(window);
    IGraphBuilder_Release(graph);
    return failures;
}
