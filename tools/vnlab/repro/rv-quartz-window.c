/* The DirectShow video window belongs to the graph's thread. A program positions it from another
 * thread and goes on at once (quartz/0002, 0006, 0032).
 * Usage: rv-win.exe <movie> [own] [old] [stuck]     own = child of the program's window, old = the
 * old video renderer. stuck = the window thread hangs until the caller's call returns (the Majikoi
 * cycle): every call is timed and has to return. A watchdog lets the thread go after 3 s and the
 * line says "no limit". Prints "ok"/"FAIL" lines; the exit code is the number of failures. Stock Wine
 * fails the full-screen lines without "old" (E_NOTIMPL there) and, with "old", keeps the screen
 * size after leaving full screen.
 * i686-w64-mingw32-gcc -O2 -municode rv-quartz-window.c -o rv-win.exe -lstrmiids -lole32 -loleaut32 -luuid */
#define COBJMACROS
#define NO_DSHOW_STRSAFE
#include <windows.h>
#include <dshow.h>
#include <stdio.h>

static IVideoWindow *window;
static int failures;

static void pump(DWORD ms)
{
    DWORD end = GetTickCount() + ms;
    MSG msg;

    do
    {
        while (PeekMessageW(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&msg);
        Sleep(5);
    } while (GetTickCount() < end);
}

static void check(const char *what, long x, long y, long width, long height)
{
    long got[4];
    BOOL ok;

    IVideoWindow_GetWindowPosition(window, &got[0], &got[1], &got[2], &got[3]);
    ok = got[0] == x && got[1] == y && got[2] == width && got[3] == height;
    printf("%s: %s: %ld,%ld %ldx%ld, want %ld,%ld %ldx%ld\n", ok ? "ok" : "FAIL", what,
            got[0], got[1], got[2], got[3], x, y, width, height);
    if (!ok) failures++;
}

static void reset(void)
{
    IVideoWindow_SetWindowPosition(window, 0, 0, 200, 160);
    pump(150);
    IVideoWindow_SetWindowPosition(window, 100, 50, 320, 240);
}

static HANDLE release_event, done_event, stuck_event;
static WNDPROC original_proc;
static HWND video;
static BOOL released_by_watchdog;

static LRESULT CALLBACK stuck_proc(HWND hwnd, UINT msg, WPARAM wparam, LPARAM lparam)
{
    if (msg == WM_APP + 77)
    {
        SetEvent(stuck_event);
        WaitForSingleObject(release_event, INFINITE);
        return 0;
    }
    return CallWindowProcW(original_proc, hwnd, msg, wparam, lparam);
}

static BOOL CALLBACK find_video(HWND hwnd, LPARAM unused)
{
    WCHAR name[64];
    DWORD pid;

    GetWindowThreadProcessId(hwnd, &pid);
    GetWindowTextW(hwnd, name, 64);
    if (pid == GetCurrentProcessId() && !wcscmp(name, L"ActiveMovie Window")) video = hwnd;
    else if (pid == GetCurrentProcessId()) EnumChildWindows(hwnd, find_video, 0);
    return !video;
}

static DWORD WINAPI watchdog(void *arg)
{
    if (WaitForSingleObject(done_event, 3000) == WAIT_TIMEOUT)
    {
        released_by_watchdog = TRUE;
        SetEvent(release_event);
    }
    return 0;
}

static void stick(void)
{
    ResetEvent(release_event);
    released_by_watchdog = FALSE;
    SendNotifyMessageW(video, WM_APP + 77, 0, 0);
    WaitForSingleObject(stuck_event, 5000);
}

static void unstick(void)
{
    SetEvent(release_event);
    pump(300);
}

static DWORD total;

#define TIMED(call) do { \
    DWORD start, took; \
    HANDLE thread; \
    BOOL before = released_by_watchdog; \
    ResetEvent(done_event); \
    thread = CreateThread(NULL, 0, watchdog, NULL, 0, NULL); \
    start = GetTickCount(); \
    call; \
    took = GetTickCount() - start; \
    SetEvent(done_event); \
    WaitForSingleObject(thread, INFINITE); \
    CloseHandle(thread); \
    total += took; \
    printf("    %-44s %5lu ms%s\n", #call, took, released_by_watchdog && !before ? "  no limit" : ""); \
} while (0)

#define ALONE(call) do { stick(); TIMED(call); unstick(); } while (0)

static void test_stuck(IMediaControl *control, HWND owner, BOOL own)
{
    LONG style = own ? WS_CHILD | WS_CLIPSIBLINGS : WS_CAPTION | WS_CLIPCHILDREN, left;
    OAHWND parent = own ? (OAHWND)owner : 0;

    release_event = CreateEventW(NULL, TRUE, FALSE, NULL);
    done_event = CreateEventW(NULL, TRUE, FALSE, NULL);
    stuck_event = CreateEventW(NULL, FALSE, FALSE, NULL);
    EnumWindows(find_video, 0);
    if (!video && own) EnumChildWindows(owner, find_video, 0);
    if (!video) { printf("FAIL: no video window\n"); failures++; return; }
    if (GetWindowThreadProcessId(video, NULL) == GetCurrentThreadId())
    {
        printf("video window on the calling thread: nothing to test\n");
        return;
    }
    original_proc = (WNDPROC)SetWindowLongPtrW(video, GWLP_WNDPROC, (LONG_PTR)stuck_proc);
    IVideoWindow_SetWindowPosition(window, 0, 0, 200, 160);
    pump(200);

    printf("each call alone, window thread stuck:\n");
    ALONE(IVideoWindow_SetWindowPosition(window, 100, 50, 320, 240));
    ALONE(IVideoWindow_put_Visible(window, OATRUE));
    ALONE(IVideoWindow_put_WindowState(window, SW_SHOWNORMAL));
    ALONE(IVideoWindow_SetWindowForeground(window, OATRUE));
    ALONE(IVideoWindow_GetWindowPosition(window, &left, &left, &left, &left));
    ALONE(IVideoWindow_put_Left(window, 10));
    ALONE(IVideoWindow_put_Top(window, 10));
    ALONE(IVideoWindow_put_Width(window, 330));
    ALONE(IVideoWindow_put_Height(window, 250));
    ALONE(IVideoWindow_put_Owner(window, parent));
    ALONE(IVideoWindow_put_WindowStyle(window, style));
    ALONE(IVideoWindow_put_FullScreenMode(window, OATRUE));
    ALONE(IVideoWindow_put_FullScreenMode(window, OAFALSE));
    ALONE(IMediaControl_Pause(control));
    ALONE(IMediaControl_Run(control));

    printf("movie start (stopped graph), one hang:\n");
    IMediaControl_Stop(control);
    pump(300);
    total = 0;
    stick();
    TIMED(IVideoWindow_put_Owner(window, parent));
    TIMED(IVideoWindow_put_WindowStyle(window, style));
    TIMED(IVideoWindow_SetWindowPosition(window, 30, 40, 320, 240));
    TIMED(IVideoWindow_put_Visible(window, OATRUE));
    TIMED(IMediaControl_Run(control));
    printf("    total %lu ms\n", total);
    unstick();

    printf("movie start without put_Owner (stopped graph), one hang:\n");
    IMediaControl_Stop(control);
    pump(300);
    total = 0;
    stick();
    TIMED(IVideoWindow_SetWindowPosition(window, 30, 40, 320, 240));
    TIMED(IVideoWindow_put_Visible(window, OATRUE));
    TIMED(IMediaControl_Run(control));
    printf("    total %lu ms\n", total);
    if (total > 1000) { printf("FAIL: waits add up\n"); failures++; }
    unstick();

    printf("the calls that are queued, during playback, one hang:\n");
    total = 0;
    stick();
    TIMED(IVideoWindow_SetWindowPosition(window, 100, 50, 320, 240));
    TIMED(IVideoWindow_put_Visible(window, OATRUE));
    TIMED(IVideoWindow_put_WindowState(window, SW_SHOWNORMAL));
    TIMED(IVideoWindow_SetWindowForeground(window, OATRUE));
    TIMED(IVideoWindow_put_FullScreenMode(window, OATRUE));
    TIMED(IVideoWindow_put_FullScreenMode(window, OAFALSE));
    TIMED(IVideoWindow_SetWindowPosition(window, 20, 30, 400, 300));
    printf("    total %lu ms\n", total);
    if (total > 1000) { printf("FAIL: waits add up\n"); failures++; }
    unstick();
    check("after the hang, last requested position", 20, 30, 400, 300);

    /* put_Left waits for the window thread; the top it keeps must be the queued one. */
    IVideoWindow_SetWindowPosition(window, 0, 0, 200, 160);
    pump(200);
    total = 0;
    stick();
    TIMED(IVideoWindow_SetWindowPosition(window, 100, 50, 320, 240));
    TIMED(IVideoWindow_put_Left(window, 10));
    unstick();
    check("SetWindowPosition + put_Left in one hang", 10, 50, 320, 240);
    SetWindowLongPtrW(video, GWLP_WNDPROC, (LONG_PTR)original_proc);
}

int wmain(int argc, WCHAR **argv)
{
    IGraphBuilder *graph;
    IMediaControl *control;
    IBaseFilter *renderer;
    BOOL own = FALSE, old = FALSE, stuck = FALSE;
    HWND owner;
    HRESULT hr;
    int i;

    setvbuf(stdout, NULL, _IONBF, 0);
    for (i = 2; i < argc; ++i)
    {
        if (!wcscmp(argv[i], L"own")) own = TRUE;
        if (!wcscmp(argv[i], L"old")) old = TRUE;
        if (!wcscmp(argv[i], L"stuck")) stuck = TRUE;
    }
    CoInitialize(NULL);
    owner = CreateWindowW(L"static", L"owner", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 50, 50, 800, 600, 0, 0, 0, 0);
    CoCreateInstance(&CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, &IID_IGraphBuilder, (void **)&graph);
    if (old)
    {
        CoCreateInstance(&CLSID_VideoRenderer, NULL, CLSCTX_INPROC_SERVER, &IID_IBaseFilter, (void **)&renderer);
        IGraphBuilder_AddFilter(graph, renderer, L"renderer");
    }
    hr = IGraphBuilder_RenderFile(graph, argv[1], NULL);
    if (FAILED(hr)) { printf("RenderFile %#lx\n", hr); return 2; }
    IGraphBuilder_QueryInterface(graph, &IID_IVideoWindow, (void **)&window);
    IGraphBuilder_QueryInterface(graph, &IID_IMediaControl, (void **)&control);
    if (own)
    {
        IVideoWindow_put_Owner(window, (OAHWND)owner);
        IVideoWindow_put_WindowStyle(window, WS_CHILD | WS_CLIPSIBLINGS);
    }
    IMediaControl_Run(control);
    pump(500);

    if (stuck)
    {
        test_stuck(control, owner, own);
        goto done;
    }

    reset(); check("at once", 100, 50, 320, 240);
    reset(); IVideoWindow_put_Left(window, 10); pump(200); check("put_Left", 10, 50, 320, 240);
    reset(); IVideoWindow_put_Top(window, 10); pump(200); check("put_Top", 100, 10, 320, 240);
    reset(); IVideoWindow_put_Width(window, 400); pump(200); check("put_Width", 100, 50, 400, 240);
    reset(); IVideoWindow_put_Height(window, 300); pump(200); check("put_Height", 100, 50, 320, 300);

    reset(); pump(200);
    hr = IVideoWindow_put_FullScreenMode(window, OATRUE);
    if (SUCCEEDED(hr))
    {
        check("full screen at once", 0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN));
        pump(300);
        IVideoWindow_put_FullScreenMode(window, OAFALSE);
        IVideoWindow_SetWindowPosition(window, 20, 30, 400, 300);
        pump(300);
        check("leave full screen, position", 20, 30, 400, 300);
        IVideoWindow_put_FullScreenMode(window, OATRUE);
        pump(300);
        IVideoWindow_put_FullScreenMode(window, OAFALSE);
        IVideoWindow_put_Width(window, 500);
        pump(300);
        check("leave full screen, put_Width", 20, 30, 500, 300);
    }
    else { printf("FAIL: put_FullScreenMode %#lx\n", hr); failures++; }

done:
    IMediaControl_Stop(control);
    IVideoWindow_put_Visible(window, OAFALSE);
    IVideoWindow_put_Owner(window, 0);
    IMediaControl_Release(control);
    IVideoWindow_Release(window);
    IGraphBuilder_Release(graph);
    return failures;
}
