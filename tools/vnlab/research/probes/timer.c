#include <windows.h>
#include <mmsystem.h>
#include <stdio.h>
int main(void) {
    FILE *f = fopen("C:\\timer-result.txt", "w");
    LARGE_INTEGER freq, a, b; QueryPerformanceFrequency(&freq);
    DWORD t0 = timeGetTime(), g0 = GetTickCount();
    QueryPerformanceCounter(&a);
    int i; for (i = 0; i < 3; i++) { Sleep(200); }
    QueryPerformanceCounter(&b);
    fprintf(f, "timeGetTime delta=%lu ms (expect ~600)\n", (unsigned long)(timeGetTime() - t0));
    fprintf(f, "GetTickCount delta=%lu ms\n", (unsigned long)(GetTickCount() - g0));
    fprintf(f, "QPC delta=%.1f ms freq=%lld\n", (b.QuadPart - a.QuadPart) * 1000.0 / freq.QuadPart, (long long)freq.QuadPart);
    /* polling loop like the engine: count iterations until timeGetTime moves 500 ms */
    DWORD s = timeGetTime(); long n = 0; HANDLE ev = CreateEventA(NULL, TRUE, FALSE, NULL);
    while (timeGetTime() - s < 500) { WaitForSingleObject(ev, 0); n++; }
    fprintf(f, "poll loop: %ld iterations in 500 ms of timeGetTime\n", n);
    fclose(f); return 0;
}
