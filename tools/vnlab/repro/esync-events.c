/* Which signals of a manual-reset event get to a waiting thread? Compare WINEESYNC=1 and 0 (esync-capable Wine).
 *
 * Variants (each round: the waiter is blocked, then the setter signals):
 *   set       SetEvent, event stays signalled                     (control)
 *   setreset  SetEvent, ResetEvent at once
 *   pulse     PulseEvent
 *   sleep1    SetEvent, Sleep(1), ResetEvent
 *   updown    a mouse button: SetEvent(down) ResetEvent(up), 90 ms, SetEvent(up) ResetEvent(down)
 *   multi     like setreset, the waiter waits for two events with a 16 ms timeout in a loop
 *
 * i686-w64-mingw32-gcc -O2 -Wall -o esync-events.exe esync-events.c
 * esync-events.exe [rounds]
 */
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>

enum { SET, SETRESET, PULSE, SLEEP1, UPDOWN, MULTI, VARIANTS };
static const char *names[VARIANTS] = { "set", "setreset", "pulse", "sleep1", "updown", "multi" };

static HANDLE ev, up, other, go, done;
static volatile LONG variant, seen, stop_round;

static DWORD WINAPI waiter(void *arg)
{
    for (;;)
    {
        WaitForSingleObject(go, INFINITE);
        if (variant < 0) return 0;
        SetEvent(done); /* about to wait */
        if (variant == MULTI)
        {
            HANDLE h[2] = { ev, other };
            DWORD ret, start = GetTickCount();
            do ret = WaitForMultipleObjects(2, h, FALSE, 16);
            while (ret == WAIT_TIMEOUT && GetTickCount() - start < 100);
            if (ret == WAIT_OBJECT_0) seen++;
        }
        else if (variant == UPDOWN)
        {
            if (WaitForSingleObject(ev, 300) == WAIT_OBJECT_0 && WaitForSingleObject(up, 300) == WAIT_OBJECT_0) seen++;
        }
        else if (WaitForSingleObject(ev, 100) == WAIT_OBJECT_0) seen++;
        SetEvent(done); /* finished */
    }
}

int main(int argc, char **argv)
{
    int rounds = argc > 1 ? atoi(argv[1]) : 200, v, i;
    HANDLE thread;

    ev = CreateEventA(NULL, TRUE, FALSE, NULL);
    up = CreateEventA(NULL, TRUE, FALSE, NULL);
    other = CreateEventA(NULL, TRUE, FALSE, NULL);
    go = CreateEventA(NULL, FALSE, FALSE, NULL);
    done = CreateEventA(NULL, FALSE, FALSE, NULL);
    thread = CreateThread(NULL, 0, waiter, NULL, 0, NULL);

    for (v = 0; v < VARIANTS; v++)
    {
        seen = 0;
        for (i = 0; i < rounds; i++)
        {
            ResetEvent(ev);
            ResetEvent(up);
            variant = v;
            SetEvent(go);
            WaitForSingleObject(done, INFINITE);
            Sleep(5); /* the waiter is blocked now */
            switch (v)
            {
            case SET: SetEvent(ev); break;
            case SETRESET: case MULTI: SetEvent(ev); ResetEvent(ev); break;
            case PULSE: PulseEvent(ev); break;
            case SLEEP1: SetEvent(ev); Sleep(1); ResetEvent(ev); break;
            case UPDOWN:
                SetEvent(ev); ResetEvent(up);
                Sleep(90);
                SetEvent(up); ResetEvent(ev);
                break;
            }
            WaitForSingleObject(done, INFINITE);
        }
        printf("%-9s seen %4ld of %d, lost %ld\n", names[v], seen, rounds, rounds - seen);
        fflush(stdout);
    }
    variant = -1;
    SetEvent(go);
    WaitForSingleObject(thread, INFINITE);
    return 0;
}
