/* What x86 memory order costs on this ARM CPU, per way of getting it. Times in ns per element (load + store) for
 * byte and dword copies, and for a value written and read back at once (stack variables, script registers).
 * gcc -O2 -march=armv8.4-a+rcpc micro.c -o micro */
#define _GNU_SOURCE
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

#define N 4096
static uint8_t a[N * 4 + 64] __attribute__((aligned(64))), b[N * 4 + 64] __attribute__((aligned(64)));

static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1e9 + t.tv_nsec; }

#define COPY(name, ld, st) \
    static void name(void) { \
        uint8_t *s = a, *d = b, *e = a + STEP * N; uint32_t v; \
        __asm__ volatile("1: " ld "\n\t add %0, %0, %4\n\t" st "\n\t add %1, %1, %4\n\t cmp %0, %3\n\t b.ne 1b" \
                         : "+r"(s), "+r"(d), "=&r"(v) : "r"(e), "i"(STEP) : "memory", "cc"); \
    }
#define STEP 1
COPY(b_plain, "ldrb %w2, [%0]", "strb %w2, [%1]")
COPY(b_ld, "ldapurb %w2, [%0]", "strb %w2, [%1]")
COPY(b_st, "ldrb %w2, [%0]", "stlurb %w2, [%1]")
COPY(b_both, "ldapurb %w2, [%0]", "stlurb %w2, [%1]")
COPY(b_ldst, "ldapurb %w2, [%0]", "dmb ishst\n\t strb %w2, [%1]")
COPY(b_ldish, "ldrb %w2, [%0]", "dmb ish\n\t strb %w2, [%1]")
COPY(b_ldishld, "ldrb %w2, [%0]\n\t dmb ishld", "dmb ishst\n\t strb %w2, [%1]")
#undef STEP
#define STEP 4
COPY(w_plain, "ldr %w2, [%0]", "str %w2, [%1]")
COPY(w_ld, "ldapur %w2, [%0]", "str %w2, [%1]")
COPY(w_st, "ldr %w2, [%0]", "stlur %w2, [%1]")
COPY(w_both, "ldapur %w2, [%0]", "stlur %w2, [%1]")
COPY(w_ldst, "ldapur %w2, [%0]", "dmb ishst\n\t str %w2, [%1]")
COPY(w_ldish, "ldr %w2, [%0]", "dmb ish\n\t str %w2, [%1]")
COPY(w_ldishld, "ldr %w2, [%0]\n\t dmb ishld", "dmb ishst\n\t str %w2, [%1]")

static void f_plain(void) { long n = N; uint32_t v = 1; __asm__ volatile("1: str %w1, [%2]\n\t ldr %w1, [%2]\n\t add %w1, %w1, #1\n\t subs %0, %0, #1\n\t b.ne 1b" : "+r"(n), "+r"(v) : "r"(b) : "memory", "cc"); }
static void f_ld(void) { long n = N; uint32_t v = 1; __asm__ volatile("1: str %w1, [%2]\n\t ldapur %w1, [%2]\n\t add %w1, %w1, #1\n\t subs %0, %0, #1\n\t b.ne 1b" : "+r"(n), "+r"(v) : "r"(b) : "memory", "cc"); }
static void f_st(void) { long n = N; uint32_t v = 1; __asm__ volatile("1: stlur %w1, [%2]\n\t ldr %w1, [%2]\n\t add %w1, %w1, #1\n\t subs %0, %0, #1\n\t b.ne 1b" : "+r"(n), "+r"(v) : "r"(b) : "memory", "cc"); }
static void f_both(void) { long n = N; uint32_t v = 1; __asm__ volatile("1: stlur %w1, [%2]\n\t ldapur %w1, [%2]\n\t add %w1, %w1, #1\n\t subs %0, %0, #1\n\t b.ne 1b" : "+r"(n), "+r"(v) : "r"(b) : "memory", "cc"); }
static void f_ldst(void) { long n = N; uint32_t v = 1; __asm__ volatile("1: dmb ishst\n\t str %w1, [%2]\n\t ldapur %w1, [%2]\n\t add %w1, %w1, #1\n\t subs %0, %0, #1\n\t b.ne 1b" : "+r"(n), "+r"(v) : "r"(b) : "memory", "cc"); }
static void f_ldish(void) { long n = N; uint32_t v = 1; __asm__ volatile("1: dmb ish\n\t str %w1, [%2]\n\t ldr %w1, [%2]\n\t add %w1, %w1, #1\n\t subs %0, %0, #1\n\t b.ne 1b" : "+r"(n), "+r"(v) : "r"(b) : "memory", "cc"); }
static void f_ldishld(void) { long n = N; uint32_t v = 1; __asm__ volatile("1: dmb ishst\n\t str %w1, [%2]\n\t ldr %w1, [%2]\n\t dmb ishld\n\t add %w1, %w1, #1\n\t subs %0, %0, #1\n\t b.ne 1b" : "+r"(n), "+r"(v) : "r"(b) : "memory", "cc"); }

/* What a locked x86 instruction costs with the barriers WoWBox64 puts around it, and with fewer: a plain store, then
 * an atomic add (or compare-and-swap) on another word, then a plain load, as a reference count in a game does it. */
#define LOCKED(name, before, op, after) \
    static void name(void) { \
        long n = N; uint32_t v = 0, one = 1; \
        __asm__ volatile("1: str %w0, [%2]\n\t" before "\n\t" op "\n\t" after "\n\t ldr %w1, [%2, #4]\n\t subs %0, %0, #1\n\t b.ne 1b" \
                         : "+r"(n), "+r"(v) : "r"(a), "r"(b), "r"(one) : "memory", "cc", "x9", "x10", "x11"); \
    }
#define ADD "ldaddal %w4, w9, [%3]"
#define LOOP "2: ldaxr w9, [%3]\n\t add w10, w9, %w4\n\t stlxr w11, w10, [%3]\n\t cbnz w11, 2b"
#define CAS "ldr w9, [%3]\n\t add w10, w9, %w4\n\t casal w9, w10, [%3]"
LOCKED(l_none, "", "", "")
LOCKED(l_add_both, "dmb ish", ADD, "dmb ish")
LOCKED(l_add_after, "", ADD, "dmb ish")
LOCKED(l_add_bare, "", ADD, "")
LOCKED(l_cas_both, "dmb ish", CAS, "dmb ish")
LOCKED(l_cas_bare, "", CAS, "")
static void locked(void) {
    static const struct { const char *name; void (*f)(void); } t[] = {
        {"store+load only", l_none}, {"dmb+ldaddal+dmb", l_add_both}, {"ldaddal+dmb", l_add_after},
        {"ldaddal", l_add_bare}, {"dmb+casal+dmb", l_cas_both}, {"casal", l_cas_bare}};
    for (unsigned i = 0; i < sizeof t / sizeof *t; i++) {
        double best = 1e30;
        for (int r = 0; r < 400; r++) { double s = now(); t[i].f(); s = now() - s; if (s < best) best = s; }
        printf("micro lock %-18s %6.2f ns\n", t[i].name, best / N);
    }
}

int main(void) {
    static const struct { const char *name; void (*b)(void), (*w)(void), (*f)(void); } t[] = {
        {"plain", b_plain, w_plain, f_plain}, {"ldapur+str", b_ld, w_ld, f_ld}, {"ldr+stlur", b_st, w_st, f_st},
        {"ldapur+stlur", b_both, w_both, f_both}, {"ldapur+dmb.st+str", b_ldst, w_ldst, f_ldst},
        {"ldr+dmb+str", b_ldish, w_ldish, f_ldish}, {"ldr+dmb.ld+dmb.st+str", b_ldishld, w_ldishld, f_ldishld}};
    for (unsigned i = 0; i < sizeof t / sizeof *t; i++) {
        double best[3] = {1e30, 1e30, 1e30};
        for (int r = 0; r < 400; r++)
            for (int k = 0; k < 3; k++) {
                double s = now();
                (k == 0 ? t[i].b : k == 1 ? t[i].w : t[i].f)();
                s = now() - s;
                if (s < best[k]) best[k] = s;
            }
        printf("micro %-22s byte copy %6.2f  dword copy %6.2f  write+read back %6.2f\n", t[i].name, best[0] / N, best[1] / N, best[2] / N);
    }
    locked();
    return 0;
}
