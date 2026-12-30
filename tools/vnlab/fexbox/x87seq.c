/* ARM only: what the float to integer conversion costs in the shape Box64 emits it, and what parts of it cost.
 * Each line does the same 4096 conversions (truncation mode set, as after the usual fldcw); "name ms", best of 5.
 *   box64   fld float, fmul, FISTP dword: control word from memory, three-branch rounding dispatch, FRINTZ,
 *           FRINT32Z, FCVTZS, store (dynarec_arm64_db.c + emit_x87_round_value)
 *   nodisp  without reading the control word and dispatching      nofrint  and without FRINTZ/FRINT32Z
 *   first   the truncate case tested first: one compare, then FRINT32Z alone (a candidate change, same results)
 *   box64q  FISTP qword (what _ftol uses): first the check for a value loaded by FILD qword, then the same dispatch
 *   firstq  the qword case with the truncate test first
 * gcc -O2 -march=armv8.5-a x87seq.c -o x87seq */
#include <stdio.h>
#include <time.h>
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000.0 + t.tv_nsec / 1e6; }
#define N 4096
static float A[N];
static int O[N];
static long long Q[N];
static struct { unsigned short cw, pad; unsigned top; unsigned long long ll[8][2]; } __attribute__((aligned(16))) emu = {0x0f7f};

#define LOOP(name, body)                                                                            \
    __attribute__((noinline)) static void name(void) {                                              \
        const float *src = A, *end = A + N; int *dst = O; void *e = &emu; double scale = 1.37;      \
        __asm__ volatile("fmov d8, %d3\n 1:\n ldr s10, [%0], #4\n fcvt d10, s10\n fmul d10, d10, d8\n" \
                         body "str w5, [%1], #4\n cmp %0, %2\n b.ne 1b\n"                           \
                         : "+r"(src), "+r"(dst) : "r"(end), "w"(scale), "r"(e) : "x5", "d8", "d10", "d24", "cc", "memory"); \
    }

LOOP(k_box64, "ldrh w5, [%4]\n ubfx w5, w5, #10, #2\n cbnz w5, 2f\n frintn d24, d10\n b 9f\n"
              "2: tbnz w5, #0, 3f\n frintp d24, d10\n b 9f\n"
              "3: tbnz w5, #1, 4f\n frintm d24, d10\n b 9f\n"
              "4: frintz d24, d10\n 9: frint32z d24, d24\n fcvtzs w5, d24\n")
LOOP(k_nodisp, "frintz d24, d10\n frint32z d24, d24\n fcvtzs w5, d24\n")
LOOP(k_nofrint, "fcvtzs w5, d10\n")
LOOP(k_first, "ldrh w5, [%4]\n ubfx w5, w5, #10, #2\n cmp w5, #3\n b.ne 2f\n frint32z d24, d10\n b 9f\n"
              "2: frintn d24, d10\n frint32z d24, d24\n 9: fcvtzs w5, d24\n")

#define LOOPQ(name, body)                                                                           \
    __attribute__((noinline)) static void name(void) {                                              \
        const float *src = A, *end = A + N; long long *dst = Q; void *e = &emu; double scale = 1.37;\
        __asm__ volatile("fmov d8, %d3\n 1:\n ldr s10, [%0], #4\n fcvt d10, s10\n fmul d10, d10, d8\n" \
                         body "str d24, [%1], #8\n cmp %0, %2\n b.ne 1b\n"                          \
                         : "+r"(src), "+r"(dst) : "r"(end), "w"(scale), "r"(e)                       \
                         : "x1", "x3", "x5", "d8", "d10", "d24", "cc", "memory");                    \
    }

#define LL "add x5, %4, #8\n ldr w1, [%4, #4]\n fmov x3, d10\n sub w1, w1, #1\n and w1, w1, #7\n" \
           "add x1, x5, x1, lsl #4\n ldr x5, [x1]\n sub x5, x5, x3\n cbnz x5, 6f\n ldr x5, [x1, #8]\n fmov d24, x5\n b 8f\n 6:\n"
LOOPQ(k_box64q, LL "ldrh w5, [%4]\n ubfx w5, w5, #10, #2\n cbnz w5, 2f\n frintn d24, d10\n b 9f\n"
                "2: tbnz w5, #0, 3f\n frintp d24, d10\n b 9f\n"
                "3: tbnz w5, #1, 4f\n frintm d24, d10\n b 9f\n"
                "4: frintz d24, d10\n 9: frint64z d24, d24\n fcvtzs d24, d24\n 8:\n")
LOOPQ(k_firstq, LL "ldrh w5, [%4]\n ubfx w5, w5, #10, #2\n cmp w5, #3\n b.ne 2f\n frint64z d24, d10\n b 9f\n"
                "2: frintn d24, d10\n frint64z d24, d24\n 9: fcvtzs d24, d24\n 8:\n")

int main(void) {
    static const struct { const char *name; void (*fn)(void); } k[] = {
        {"box64", k_box64}, {"nodisp", k_nodisp}, {"nofrint", k_nofrint}, {"first", k_first},
        {"box64q", k_box64q}, {"firstq", k_firstq}};
    static volatile int sink;
    for (int i = 0; i < N; i++) A[i] = (float)(i * 37 % 1000 - 500) / 7.0f;
    for (int j = 0; j < (int)(sizeof k / sizeof *k); j++) {
        double best = 1e30;
        for (int round = 0; round < 6; round++) {
            double a = now();
            for (int rep = 0; rep < 200; rep++) { k[j].fn(); sink += O[rep] + (int)Q[rep]; }
            double d = now() - a;
            if (round && d < best) best = d;
        }
        printf("%s %.2f\n", k[j].name, best);
    }
    return 0;
}
