/* litmus.exe [seconds]: do two threads see each other's writes in x86 order? Only real ARM hardware can answer that.
 * Build: i686-w64-mingw32-gcc -O2 -static litmus.c -o litmus.exe
 * "message": one thread writes data, then a flag; the other must never see the flag without the data.
 * "lock":    a spin lock released by a plain store, as games and old C runtimes do; no increment may be lost.
 * A line ends with the number of violations: x86 always gives 0. */
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>

#define N 4096
static struct { volatile LONG v; LONG pad[15]; } data[N], flag[N];      /* a cache line each */
static volatile LONG turn, stop, lock_, start_;
static volatile LONG counter, extra[64];
static LONG bad, rounds, sums[2];

static DWORD WINAPI writer(void *p) {
    (void)p;
    for (LONG r = 1; !stop; r++) {
        for (int i = 0; i < N; i++) {
            data[(i * 67) % N].v = r;
            flag[i].v = r;
        }
        InterlockedExchange(&turn, r);
        while (turn == r && !stop) YieldProcessor();
    }
    return 0;
}
static DWORD WINAPI reader(void *p) {
    (void)p;
    for (LONG r = 1; !stop; r++) {
        for (int i = N - 1; i >= 0; i--) {
            LONG f = flag[i].v, d = data[(i * 67) % N].v;
            if (f == r && d != r) bad++;
        }
        while (turn != r && !stop) YieldProcessor();
        rounds++;
        InterlockedExchange(&turn, -r);
    }
    return 0;
}
static DWORD WINAPI locker(void *p) {
    LONG n = 0;
    InterlockedIncrement(&start_);
    while (start_ < 2) YieldProcessor();
    while (!stop) {
        while (InterlockedExchange(&lock_, 1)) YieldProcessor();
        LONG c = counter;
        extra[(c * 16) & 63] = c;
        counter = c + 1;
        lock_ = 0;                      /* plain store: enough on x86 */
        n++;
    }
    sums[(INT_PTR)p] = n;
    return 0;
}
static void run(LPTHREAD_START_ROUTINE a, LPTHREAD_START_ROUTINE b, DWORD ms) {
    HANDLE t[2] = { CreateThread(0, 0, a, 0, 0, 0), CreateThread(0, 0, b, (void *)1, 0, 0) };
    Sleep(ms);
    stop = 1;
    WaitForMultipleObjects(2, t, TRUE, INFINITE);
    stop = 0;
}
int main(int argc, char **argv) {
    DWORD ms = (argc > 1 ? atoi(argv[1]) : 5) * 1000;
    run(writer, reader, ms);
    printf("message rounds=%ld violations=%ld\n", rounds, bad);
    fflush(stdout);
    run(locker, locker, ms);
    printf("lock increments=%ld violations=%ld\n", sums[0] + sums[1], sums[0] + sums[1] - counter);
    return 0;
}
