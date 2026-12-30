#include "w2.h"
#include <mmsystem.h>
/* SetTimer, multimedia timers and the clocks: frame pacing and message waits in engines. */
static int count[4];
static volatile LONG mm_one, mm_per;
static void CALLBACK tproc(HWND h, UINT m, UINT_PTR id, DWORD t) { count[id & 3]++; }
static void CALLBACK mmcb(UINT id, UINT msg, DWORD_PTR user, DWORD_PTR a, DWORD_PTR b) { InterlockedIncrement((LONG *)user); }
static const char *bucket(int v, int lo, int hi) { static char s[32]; if (v >= lo && v <= hi) return "ok"; sprintf(s, "OUT(%d)", v); return s; }

int main(void)
{
    HWND h = mkwin("w2t", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 20, 20, 200, 100, NULL);
    MSG msg; UINT_PTR r; int i, n; DWORD t0, t1; HANDLE ev; UINT id; TIMECAPS tc; LARGE_INTEGER f, q0, q1;
    pump(200);
    r = SetTimer(h, 1, 0, NULL); P("SetTimer(h,1,0)=%d", r != 0);
    for (n = 0, t0 = GetTickCount(); GetTickCount() - t0 < 500;) if (GetMessageA(&msg, NULL, 0, 0) && msg.message == WM_TIMER) n++;
    P("0 ms timer in 500 ms: %s", bucket(n, 20, 60));
    KillTimer(h, 1);
    r = SetTimer(NULL, 0, 50, tproc); P("thread timer id nonzero=%d big=%d", r != 0, r > 3); P("kill=%d", KillTimer(NULL, r));
    P("kill unknown=%d", KillTimer(h, 99));
    SetTimer(h, 2, 30, NULL); Sleep(200);
    P("pending before kill=%d", (HIWORD(GetQueueStatus(QS_TIMER)) & QS_TIMER) != 0);
    KillTimer(h, 2);
    P("WM_TIMER after KillTimer=%d", PeekMessageA(&msg, h, WM_TIMER, WM_TIMER, PM_REMOVE));
    SetTimer(h, 2, 10, NULL); Sleep(100);
    for (n = 0; PeekMessageA(&msg, h, WM_TIMER, WM_TIMER, PM_REMOVE) && n < 20;) n++;
    P("timers queued after 100 ms sleep: %s", bucket(n, 1, 2));
    SetTimer(h, 2, 5000, NULL); SetTimer(h, 2, 20, NULL); Sleep(100);
    P("reset shorter fires=%d", PeekMessageA(&msg, h, WM_TIMER, WM_TIMER, PM_REMOVE)); KillTimer(h, 2);
    SetTimer(h, 1, 10, NULL); SetTimer(h, 2, 10, NULL); Sleep(50);
    for (i = 0, count[0] = 0; i < 6; i++) { Sleep(20); if (PeekMessageA(&msg, h, WM_TIMER, WM_TIMER, PM_REMOVE)) printf(" %d", (int)msg.wParam); }
    P(" <- order of two expired timers"); KillTimer(h, 1); KillTimer(h, 2);
    timeGetDevCaps(&tc, sizeof(tc)); P("timecaps min=%u max=%u", tc.wPeriodMin, tc.wPeriodMax);
    P("timeBeginPeriod(1)=%u (0)=%u (100000000)=%u", timeBeginPeriod(1), timeBeginPeriod(0), timeBeginPeriod(100000000));
    P("timeEndPeriod(1)=%u again=%u never(7)=%u", timeEndPeriod(1), timeEndPeriod(1), timeEndPeriod(7));
    timeBeginPeriod(1);
    t0 = timeGetTime(); for (i = 0; i < 100; i++) Sleep(1); t1 = timeGetTime();
    P("100 x Sleep(1): %s", bucket(t1 - t0, 100, 250));
    QueryPerformanceFrequency(&f); P("qpc freq=%lld", f.QuadPart);
    QueryPerformanceCounter(&q0); Sleep(200); QueryPerformanceCounter(&q1);
    P("qpc over Sleep(200): %s", bucket((int)((q1.QuadPart - q0.QuadPart) * 1000 / f.QuadPart), 195, 240));
    P("timeGetTime-GetTickCount within 100: %s", bucket((int)(timeGetTime() - GetTickCount()), -100, 100));
    ev = CreateEventA(NULL, FALSE, FALSE, NULL);
    id = timeSetEvent(20, 1, (LPTIMECALLBACK)ev, 0, TIME_ONESHOT | TIME_CALLBACK_EVENT_SET);
    P("event oneshot id=%d wait=%lu", id != 0, WaitForSingleObject(ev, 500));
    P("kill finished oneshot=%u", timeKillEvent(id));
    id = timeSetEvent(10, 1, (LPTIMECALLBACK)ev, 0, TIME_PERIODIC | TIME_CALLBACK_EVENT_PULSE);
    for (n = 0, i = 0; i < 10; i++) n += WaitForSingleObject(ev, 200) == WAIT_OBJECT_0;
    P("event pulse periodic waits=%d kill=%u", n, timeKillEvent(id));
    id = timeSetEvent(10, 1, mmcb, (DWORD_PTR)&mm_per, TIME_PERIODIC | TIME_CALLBACK_FUNCTION);
    Sleep(500); P("periodic 10 ms in 500: %s", bucket(mm_per, 45, 52)); P("kill=%u again=%u", timeKillEvent(id), timeKillEvent(id));
    n = mm_per; Sleep(50); P("stopped=%d", n == mm_per);
    P("delay 0=%d delay huge=%d null cb=%d", timeSetEvent(0, 0, mmcb, (DWORD_PTR)&mm_one, 0) != 0, timeSetEvent(2000000, 0, mmcb, (DWORD_PTR)&mm_one, 0) != 0, timeSetEvent(10, 0, NULL, 0, 0) != 0);
    Sleep(50); P("delay 0 fired=%ld", mm_one);
    for (n = 0, i = 0; i < 40; i++) { id = timeSetEvent(1000, 0, mmcb, (DWORD_PTR)&mm_one, 0); n += id != 0; }
    P("40 timers created=%s", n >= 16 ? ">=16" : "fewer");
    n = MsgWaitForMultipleObjects(0, NULL, FALSE, 0, QS_ALLINPUT); P("MsgWait empty=%x", n);
    return 0;
}
