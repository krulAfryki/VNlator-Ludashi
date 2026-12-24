/* mciqtz32: "play" again while a "play ... repeat" runs. The notify thread stops the graph for a moment at
 * every loop; a replay in that moment must not wait for a thread that keeps looping.
 * i686-w64-mingw32-gcc -O2 rv-mci-replay.c -o rv-mci-replay.exe -lwinmm ; rv-mci-replay.exe <clip> [seconds] */
#include <windows.h>
#include <mmsystem.h>
#include <stdio.h>

static volatile LONG plays;

static DWORD WINAPI watchdog(void *arg)
{
    LONG last = -1;
    for (;;)
    {
        Sleep(8000);
        if (plays == last) { printf("FAIL: stuck after %ld plays\n", plays); fflush(stdout); ExitProcess(1); }
        last = plays;
    }
}

int main(int argc, char **argv)
{
    int seconds = argc > 2 ? atoi(argv[2]) : 40;
    char cmd[1024];
    DWORD end, err;
    MSG msg;

    if (argc < 2) return 2;
    snprintf(cmd, sizeof(cmd), "open \"%s\" type mpegvideo alias m", argv[1]);
    if ((err = mciSendStringA(cmd, NULL, 0, NULL))) { printf("FAIL: open %lu\n", err); return 1; }
    mciSendStringA("set m time format milliseconds", NULL, 0, NULL);
    /* A very short loop: many loop boundaries per second. */
    if ((err = mciSendStringA("play m from 0 to 120 repeat", NULL, 0, NULL))) { printf("FAIL: play %lu\n", err); return 1; }
    CreateThread(NULL, 0, watchdog, NULL, 0, NULL);
    end = GetTickCount() + seconds * 1000;
    srand(1);
    while (GetTickCount() < end)
    {
        Sleep(100 + rand() % 500); /* some replays fall on a loop boundary */
        if ((err = mciSendStringA("play m from 0 to 120 repeat", NULL, 0, NULL))) { printf("FAIL: replay %lu\n", err); return 1; }
        InterlockedIncrement(&plays);
        while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
    }
    mciSendStringA("close m", NULL, 0, NULL);
    printf("PASS: %ld plays\n", plays);
    return 0;
}
