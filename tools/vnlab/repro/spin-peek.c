/* A window that polls for input without a pause, like some old engines while they wait for the reader. Does SpinWatch
 * (app) take it for an endless loop? Modes: peek = PeekMessage only, time = also timeGetTime and GetAsyncKeyState,
 * yield = also Sleep(0), loop = computes and asks for nothing (a real hang).
 * i686-w64-mingw32-gcc -O2 -mwindows spin-peek.c -o spin-peek.exe -lwinmm */
#include <windows.h>
#include <mmsystem.h>
#include <string.h>
int WINAPI WinMain(HINSTANCE h, HINSTANCE p, LPSTR mode, int show)
{
    volatile unsigned n = 0;
    MSG m;
    CreateWindowA("static", "spin", WS_POPUP | WS_VISIBLE, 0, 0, 640, 480, 0, 0, h, 0);
    for (DWORD start = GetTickCount(); GetTickCount() - start < 25000;)
    {
        if (strstr(mode, "loop")) { n++; continue; }
        while (PeekMessageA(&m, 0, 0, 0, PM_REMOVE)) DispatchMessageA(&m);
        if (strstr(mode, "time")) { n += timeGetTime(); n += GetAsyncKeyState(VK_RETURN); }
        if (strstr(mode, "yield")) Sleep(0);
    }
    return 0;
}
