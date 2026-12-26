/* "play ... wait" while the program ends the playback from its window procedure (a message sent
 * while the call waits, e.g. WM_ACTIVATEAPP) or from its MCI yield procedure (skip a movie).
 * The play call has to return. Before mciqtz32/0005 it looped forever after "stop" or "close".
 *   i686-w64-mingw32-gcc -O1 -static mci-wait-stop.c -o mci-wait-stop.exe -lwinmm -luser32
 *   mci-wait-stop.exe <media file> [sent|yield] [stop|close|seek]
 * Prints PASS (returned) or FAIL (still waiting after 10 s). Vanilla ignores "wait" and returns at once. */
#include <windows.h>
#include <mmsystem.h>
#include <stdio.h>
#include <string.h>

static const char *action;
static HWND window;
static int done;

static void act(void)
{
    char cmd[64];
    if (done++) return;
    if (!strcmp(action, "seek")) strcpy(cmd, "seek m to start");
    else sprintf(cmd, "%s m", action);
    printf("%s -> %lu\n", cmd, mciSendStringA(cmd, NULL, 0, NULL));
}

static LRESULT CALLBACK proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp)
{
    if (msg == WM_APP) { act(); return 0; }
    return DefWindowProcA(hwnd, msg, wp, lp);
}

static DWORD start;
static UINT CALLBACK yield(MCIDEVICEID id, DWORD data)
{
    MSG msg;
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
    if (GetTickCount() - start > 1000) act();
    return 0;
}

static DWORD WINAPI sender(void *arg)
{
    Sleep(1000);
    SendMessageA(window, WM_APP, 0, 0);
    return 0;
}

static DWORD WINAPI watchdog(void *arg)
{
    Sleep(10000);
    printf("FAIL: play wait did not return\n");
    TerminateProcess(GetCurrentProcess(), 1);
    return 0;
}

int main(int argc, char **argv)
{
    WNDCLASSA wc = {0};
    char cmd[512];
    DWORD err;

    setvbuf(stdout, NULL, _IONBF, 0);
    if (argc < 4) return 2;
    action = argv[3];
    wc.lpfnWndProc = proc;
    wc.lpszClassName = "w";
    RegisterClassA(&wc);
    window = CreateWindowA("w", "w", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 0, 640, 480, 0, 0, 0, 0);

    sprintf(cmd, "open \"%s\" type mpegvideo alias m", argv[1]);
    if ((err = mciSendStringA(cmd, NULL, 0, NULL))) { printf("open %lu\n", err); return 1; }
    start = GetTickCount();
    if (!strcmp(argv[2], "yield")) mciSetYieldProc(mciGetDeviceIDA("m"), yield, 0);
    else CreateThread(NULL, 0, sender, NULL, 0, NULL);
    CreateThread(NULL, 0, watchdog, NULL, 0, NULL);
    err = mciSendStringA("play m wait", NULL, 0, NULL);
    printf("play returned %lu after %lu ms\nPASS\n", err, GetTickCount() - start);
    mciSendStringA("close m", NULL, 0, NULL);
    return 0;
}
