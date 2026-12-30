#include "w2.h"
#include <mmsystem.h>
/* How long waits last next to a message loop. Times in ms, rounded to 5. */
static int r5(double v) { return (int)((v + 2.5) / 5) * 5; }
static LARGE_INTEGER freq;
static double now(void) { LARGE_INTEGER c; QueryPerformanceCounter(&c); return c.QuadPart * 1000.0 / freq.QuadPart; }
static void frames(const char *label, int kind, HANDLE timer, HWND h)
{
    double t = now(), d; MSG msg; int i; DWORD last;
    for (i = 0; i < 100; i++)
    {
        switch (kind)
        {
        case 0: Sleep(1); break;
        case 1: Sleep(10); break;
        case 2: Sleep(16); break;
        case 3: MsgWaitForMultipleObjects(0, NULL, FALSE, 1, QS_ALLINPUT); break;
        case 4: MsgWaitForMultipleObjects(0, NULL, FALSE, 16, QS_ALLINPUT); break;
        case 5: WaitForSingleObject(GetCurrentProcess(), 1); break;
        case 6: WaitForSingleObject(GetCurrentProcess(), 16); break;
        case 7: last = timeGetTime(); while (timeGetTime() - last < 16) Sleep(0); break;
        case 8: last = GetTickCount(); while (GetTickCount() - last < 16) Sleep(1); break;
        case 9: WaitMessage(); break;
        case 10: { LARGE_INTEGER due; due.QuadPart = -166667; SetWaitableTimer(timer, &due, 0, 0, 0, FALSE); WaitForSingleObject(timer, 1000); break; }
        case 11: GetMessageA(&msg, NULL, 0, 0); break;
        }
        while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
    }
    d = now() - t; P("%s: 100 rounds=%d", label, r5(d));
}
int main(void)
{
    static const char *names[] = { "sleep1", "sleep10", "sleep16", "msgwait1", "msgwait16", "wait1", "wait16", "spin timeGetTime 16", "spin tickcount 16", "waitmessage timer16", "waitable 16.7", "getmessage timer16" };
    HWND h = mkwin("w6p", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 20, 20, 200, 100, NULL); HANDLE timer, hi; int period, i; DWORD a, b; LARGE_INTEGER due;
    QueryPerformanceFrequency(&freq); pump(200); timer = CreateWaitableTimerA(NULL, FALSE, NULL);
    for (period = 0; period < 2; period++)
    {
        if (period) timeBeginPeriod(1);
        P("-- timeBeginPeriod=%d", period);
        for (a = GetTickCount(); (b = GetTickCount()) == a;) ; P("tickcount step=%lu", b - a);
        for (a = timeGetTime(); (b = timeGetTime()) == a;) ; P("timegettime step=%lu", b - a);
        for (i = 0; i < 12; i++)
        {
            if (i == 9 || i == 11) SetTimer(h, 1, 16, NULL);
            frames(names[i], i, timer, h); KillTimer(h, 1);
        }
    }
    hi = CreateWaitableTimerExW(NULL, NULL, 2 /* high resolution */, TIMER_ALL_ACCESS); P("high resolution timer=%d err=%lu", hi != NULL, hi ? 0 : GetLastError());
    due.QuadPart = -10000; if (hi) { double t = now(); for (i = 0; i < 100; i++) { SetWaitableTimer(hi, &due, 0, 0, 0, FALSE); WaitForSingleObject(hi, 1000); } P("high resolution 1 ms x100=%d", r5(now() - t)); }
    { HANDLE m = CreateWaitableTimerA(NULL, TRUE, NULL); due.QuadPart = -500000; SetWaitableTimer(m, &due, 0, 0, 0, FALSE);
      P("manual before=%lu after=%lu again=%lu", WaitForSingleObject(m, 0), WaitForSingleObject(m, 500), WaitForSingleObject(m, 0));
      P("cancel signalled=%d state=%lu", CancelWaitableTimer(m), WaitForSingleObject(m, 0)); }
    { HANDLE s = CreateWaitableTimerA(NULL, FALSE, NULL); FILETIME ft; int n = 0; double t; GetSystemTimeAsFileTime(&ft); due.LowPart = ft.dwLowDateTime; due.HighPart = ft.dwHighDateTime; due.QuadPart += 500000;
      P("absolute set=%d wait=%lu", SetWaitableTimer(s, &due, 0, 0, 0, FALSE), WaitForSingleObject(s, 500));
      due.QuadPart = -100000; SetWaitableTimer(s, &due, 10, 0, 0, FALSE); for (t = now(); now() - t < 500;) n += WaitForSingleObject(s, 100) == WAIT_OBJECT_0; P("periodic 10 ms in 500=%d", r5(n)); }
    return 0;
}
