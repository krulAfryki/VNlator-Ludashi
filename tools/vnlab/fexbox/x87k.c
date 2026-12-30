/* x87 loops as 32-bit compilers of the visual novel years wrote them, and the same work natively.
 *   ftol   MSVC 6 _ftol: fnstcw, set truncation, fldcw, fistp qword, fldcw, for every conversion (also Delphi Trunc)
 *   trunc  fistp dword with truncation set once        round  fistp dword with the default rounding
 *   fild   int to float: fild, fmul, fstp              chain  fld, fmul, fadd, fstp (vertex and audio transforms)
 *   cmp    fld, fcomp, fnstsw ax, test ah: a float compare and branch          sum  a float sum kept in ST
 * Prints "name ms" (best of 5). x86: build as x87 code (-mfpmath=387). Native: gcc -O2 -fno-tree-vectorize. */
#include <stdio.h>
#include <string.h>
#ifdef _WIN32
#include <windows.h>
static double now(void) { LARGE_INTEGER c, f; QueryPerformanceCounter(&c); QueryPerformanceFrequency(&f); return c.QuadPart * 1000.0 / f.QuadPart; }
#else
#include <time.h>
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000.0 + t.tv_nsec / 1e6; }
#endif
#define N 4096
static float A[N], B[N], D[N];
static int I[N], O[N];
static volatile float scale = 1.37f, bias = 0.25f;
#define NOINL __attribute__((noinline, noclone))

#if defined(__i386__)
NOINL static void k_ftol(void) {
    float s = scale;
    for (int i = 0; i < N; i++) {
        long long q; unsigned short cw, cw2;
        __asm__ volatile("flds %3; fmuls %4; fnstcw %1; movw %1, %%ax; orb $0x0c, %%ah; movw %%ax, %2; fldcw %2; fistpll %0; fldcw %1"
                         : "=m"(q), "=m"(cw), "=m"(cw2) : "m"(A[i]), "m"(s) : "eax");
        O[i] = (int)q;
    }
}
static unsigned short cw_old, cw_trunc;
NOINL static void k_trunc(void) {
    float s = scale;
    __asm__ volatile("fnstcw %0; movw %0, %%ax; orb $0x0c, %%ah; movw %%ax, %1; fldcw %1" : "=m"(cw_old), "=m"(cw_trunc) : : "eax");
    for (int i = 0; i < N; i++) __asm__ volatile("flds %1; fmuls %2; fistpl %0" : "=m"(O[i]) : "m"(A[i]), "m"(s));
    __asm__ volatile("fldcw %0" : : "m"(cw_old));
}
NOINL static void k_round(void) {
    float s = scale;
    for (int i = 0; i < N; i++) __asm__ volatile("flds %1; fmuls %2; fistpl %0" : "=m"(O[i]) : "m"(A[i]), "m"(s));
}
NOINL static void k_fild(void) {
    float s = scale;
    for (int i = 0; i < N; i++) __asm__ volatile("fildl %1; fmuls %2; fstps %0" : "=m"(D[i]) : "m"(I[i]), "m"(s));
}
NOINL static void k_chain(void) {
    float c = bias;
    for (int i = 0; i < N; i++) __asm__ volatile("flds %1; fmuls %2; fadds %3; fstps %0" : "=m"(D[i]) : "m"(A[i]), "m"(B[i]), "m"(c));
}
NOINL static void k_cmp(void) {
    int n = 0;
    for (int i = 0; i < N; i++) {
        unsigned char below;
        __asm__ volatile("flds %1; fcomps %2; fnstsw %%ax; testb $0x01, %%ah; setne %0" : "=q"(below) : "m"(A[i]), "m"(B[i]) : "eax", "cc");
        if (below) n += i; else n ^= i;
    }
    O[0] = n;
}
NOINL static void k_sum(void) {
    float r;
    const float *p = A, *end = A + N;
    __asm__ volatile("fldz; 1: fadds (%1); addl $4, %1; cmpl %2, %1; jne 1b; fstps %0" : "=m"(r), "+r"(p) : "r"(end) : "cc", "memory");
    D[0] = r;
}
#else
NOINL static void k_ftol(void) { float s = scale; for (int i = 0; i < N; i++) O[i] = (int)(long long)((double)A[i] * s); }
NOINL static void k_trunc(void) { float s = scale; for (int i = 0; i < N; i++) O[i] = (int)((double)A[i] * s); }
NOINL static void k_round(void) { float s = scale; for (int i = 0; i < N; i++) O[i] = (int)__builtin_lrint((double)A[i] * s); }
NOINL static void k_fild(void) { float s = scale; for (int i = 0; i < N; i++) D[i] = (float)((double)I[i] * s); }
NOINL static void k_chain(void) { float c = bias; for (int i = 0; i < N; i++) D[i] = (float)((double)A[i] * B[i] + c); }
NOINL static void k_cmp(void) { int n = 0; for (int i = 0; i < N; i++) { if (A[i] < B[i]) n += i; else n ^= i; } O[0] = n; }
NOINL static void k_sum(void) { double r = 0; for (int i = 0; i < N; i++) r += A[i]; D[0] = (float)r; }
#endif

int main(void) {
    static const struct { const char *name; void (*fn)(void); } k[] = {
        {"ftol", k_ftol}, {"trunc", k_trunc}, {"round", k_round}, {"fild", k_fild}, {"chain", k_chain}, {"cmp", k_cmp}, {"sum", k_sum}};
    static volatile unsigned sink;
    unsigned x = 1;
    for (int i = 0; i < N; i++) {
        x = x * 214013u + 2531011u;
        A[i] = (float)((int)(x >> 16) - 32768) / 7.0f;
        x = x * 214013u + 2531011u;
        B[i] = (float)((int)(x >> 16) - 32768) / 7.0f;
        I[i] = (int)(x >> 8) - 8388608;
    }
    for (int j = 0; j < (int)(sizeof k / sizeof *k); j++) {
        double best = 1e30;
        for (int round = 0; round < 6; round++) {
            double a = now();
            for (int rep = 0; rep < 200; rep++) { k[j].fn(); sink += (unsigned)O[rep] + (unsigned)D[rep]; }
            double d = now() - a;
            if (round && d < best) best = d;
        }
        printf("%s %.2f\n", k[j].name, best);
        fflush(stdout);
    }
    return 0;
}
