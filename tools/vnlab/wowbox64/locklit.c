/* A locked x86 instruction is a full memory barrier (patch 0035: WoWBox64 leaves it to the ARM atomic).
 * Only real ARM hardware can answer; x86 and qemu on x86 always pass. Build: see build-exes.sh
 * "sb":    both threads write their own word, do a locked instruction, read the other's word: one of them must see
 *          the other's write. The control without a locked instruction shows that the test can see a reordering.
 * "mp":    data written before a locked write is seen by who sees that write with a locked read.
 * "after": a plain write after a locked write is not seen before it. */
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define N 20000
typedef struct { volatile LONG v; LONG pad[15]; } line_t;
static line_t x[N], y[N], arrive[2];
static unsigned char zbuf[2][192] __attribute__((aligned(64)));     /* what the threads lock, each its own */
static unsigned char seen[2][N];
static int form;

/* store 1 to mine, a locked instruction on z, load theirs; the last test kills the flags, so that the instruction
 * before it is translated without them unless it reads them itself */
#define SB(name, op) \
    static LONG name(volatile LONG *mine, volatile LONG *theirs, volatile LONG *z) { \
        LONG r; \
        __asm__ volatile("movl $1, %%ecx\n\t movl $1, (%1)\n\t" op "\n\t movl (%2), %0\n\t testl %%ecx, %%ecx" \
                         : "=&d"(r) : "r"(mine), "r"(theirs), "D"(z) : "eax", "ecx", "memory", "cc"); \
        return r; \
    }
SB(f_none, "")
SB(f_inc, "lock incl (%3)")
SB(f_dec, "lock decl (%3)")
SB(f_add, "lock addl %%ecx, (%3)")
SB(f_addi, "lock addl $5, (%3)")
SB(f_subi, "lock subl $5, (%3)")
SB(f_addl, "lock addl $0x12345, (%3)")
SB(f_xadd, "movl %%ecx, %%eax\n\t lock xaddl %%eax, (%3)")
SB(f_xchg, "movl %%ecx, %%eax\n\t xchgl %%eax, (%3)")
SB(f_lockxchg, "movl %%ecx, %%eax\n\t lock xchgl %%eax, (%3)")
SB(f_incf, "lock incl (%3)\n\t setz %%al")                  /* the flags are used */
SB(f_addf, "lock addl %%ecx, (%3)\n\t setc %%al")
SB(f_subf, "lock subl $5, (%3)\n\t setc %%al")
static const struct { const char *name; LONG (*f)(volatile LONG *, volatile LONG *, volatile LONG *); int off; } forms[] = {
    {"none", f_none, 0}, {"inc", f_inc, 0}, {"dec", f_dec, 0}, {"add", f_add, 0}, {"add imm8", f_addi, 0},
    {"sub imm8", f_subi, 0}, {"add imm32", f_addl, 0}, {"xadd", f_xadd, 0}, {"xchg", f_xchg, 0},
    {"lock xchg", f_lockxchg, 0}, {"inc+flags", f_incf, 0}, {"add+flags", f_addf, 0}, {"sub+flags", f_subf, 0},
    /* across a cache line: the other path of the translation */
    {"inc unaligned", f_inc, 62}, {"add unaligned", f_add, 62}, {"sub unaligned", f_subi, 62},
    {"xadd unaligned", f_xadd, 62}, {"xchg unaligned", f_xchg, 62}};

static void meet(int me, LONG k) {
    arrive[me].v = k;
    for (int spins = 0; arrive[!me].v < k; spins++)
        if (spins > 1000) SwitchToThread(); else YieldProcessor();
}
static DWORD WINAPI sb_thread(void *p) {
    int me = (int)(INT_PTR)p;
    volatile LONG *z = (volatile LONG *)(zbuf[me] + forms[form].off);
    unsigned rnd = me * 7919 + 1;
    for (int i = 0; i < N; i++) {
        meet(me, i + 1);
        rnd = rnd * 1103515245 + 12345;
        for (volatile int d = (rnd >> 16) & 15; d > 0; d--) {}
        seen[me][i] = (unsigned char)forms[form].f(me ? &y[i].v : &x[i].v, me ? &x[i].v : &y[i].v, z);
    }
    return 0;
}

static LONG xread(volatile LONG *p) { return InterlockedExchangeAdd(p, 0); }
static void writes_data(volatile LONG *a, volatile LONG *b) { *a = 1; __asm__ volatile("lock incl %0\n\t testl %%eax, %%eax" : "+m"(*b) :: "cc", "memory"); }
static void writes_after(volatile LONG *a, volatile LONG *b) { __asm__ volatile("lock incl %0\n\t testl %%eax, %%eax" : "+m"(*b) :: "cc", "memory"); *a = 1; }
static int test;                        /* 0: mp, 1: after */
static int bad_pairs;
static DWORD WINAPI pair_thread(void *p) {
    int me = (int)(INT_PTR)p;
    for (int i = 0; i < N; i++) {
        meet(me, i + 1);
        if (me == 0) {
            if (test == 0) writes_data(&x[i].v, &y[i].v);       /* data, then the locked flag */
            else writes_after(&x[i].v, &y[i].v);                /* the locked write, then a plain one */
        } else if (test == 0) {
            if (xread(&y[i].v) == 1 && x[i].v != 1) bad_pairs++;
        } else {
            if (xread(&x[i].v) == 1 && xread(&y[i].v) != 1) bad_pairs++;
        }
    }
    return 0;
}

static void both(LPTHREAD_START_ROUTINE f) {
    memset(x, 0, sizeof x);
    memset(y, 0, sizeof y);
    arrive[0].v = arrive[1].v = 0;
    HANDLE t[2];
    for (int i = 0; i < 2; i++) t[i] = CreateThread(0, 0, f, (void *)(INT_PTR)i, 0, 0);
    WaitForMultipleObjects(2, t, TRUE, INFINITE);
    CloseHandle(t[0]);
    CloseHandle(t[1]);
}

int main(int argc, char **argv) {
    DWORD ms = argc > 1 ? atoi(argv[1]) : 300;      /* per form */
    int bad = 0;
    long control = 0;
    for (form = 0; form < (int)(sizeof forms / sizeof *forms); form++) {
        long seen_bad = 0, rounds = 0;
        DWORD end = GetTickCount() + ms;
        do {
            both(sb_thread);
            for (int i = 0; i < N; i++) seen_bad += !seen[0][i] && !seen[1][i];
            rounds += N;
        } while ((long)(end - GetTickCount()) > 0);
        if (form == 0) control = seen_bad;
        else if (seen_bad) { bad++; printf("BAD sb %s: %ld of %ld reordered\n", forms[form].name, seen_bad, rounds); }
        fflush(stdout);
    }
    for (test = 0; test < 2; test++) {
        bad_pairs = 0;
        DWORD end = GetTickCount() + ms * 2;
        do both(pair_thread); while ((long)(end - GetTickCount()) > 0);
        if (bad_pairs) { bad++; printf("BAD %s: %d\n", test ? "after" : "mp", bad_pairs); }
    }
    printf(bad ? "locklit: FAIL %d, control %ld\n" : "locklit: PASS %d, control %ld\n", bad, control);
    return bad != 0;
}
