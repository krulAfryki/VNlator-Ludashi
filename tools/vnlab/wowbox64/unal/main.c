// unal.exe [threads]: see gen.py. Prints one line per failing instruction form and "unal: PASS" or "unal: FAIL n".
#include <windows.h>
#include <stdio.h>
#include <string.h>
#include <setjmp.h>
#include "unal.h"
#include "nf.h"
typedef void (*fn)(struct st *, unsigned char *);
extern const int nops, nforms;
extern const char *const opnames[], *const formnames[];
extern const unsigned opflags[], opalign[];
extern const fn table[][NF];
static const unsigned char value[16] = {0x8d,0x97,0x2a,0x41,0x03,0x00,0x00,0x40,0x9c,0x75,0x00,0x88,0x3c,0xe4,0x37,0x3e};
static volatile long fails;
static int shown, opfails;
static void set(struct st *s, int round)
{
    memset(s, 0, sizeof(*s));
    s->eax = 0x76543210u ^ (round * 0x01010101u); s->edx = 0x89abcdefu; s->mm = 0x1122334455667788ull;
    for (int i = 0; i < 16; i++) s->xmm[i] = 0x10 + i * 7;
    double d = 1234.5 + round; long double l = d; memcpy(s->st, &l, 10);
}
static void *jb[5];
static volatile DWORD exc_code;
static volatile int armed;
static void __cdecl bail(void) { __builtin_longjmp(jb, 1); }
static LONG CALLBACK veh(EXCEPTION_POINTERS *e)
{
    if (!armed || e->ExceptionRecord->ExceptionCode == 0x406d1388 || (e->ExceptionRecord->ExceptionCode >> 30) < 2) return EXCEPTION_CONTINUE_SEARCH;
    armed = 0; exc_code = e->ExceptionRecord->ExceptionCode;
    e->ContextRecord->Eip = (DWORD)bail;
    return EXCEPTION_CONTINUE_EXECUTION;
}
static void one(int o, int f, unsigned char *area, unsigned char *ref, int off, int round)
{
    struct st a, b;
    int i;
    /* reference: the plain form on a 64 byte aligned address */
    for (i = 0; i < 64; i++) ((volatile unsigned char *)ref)[i] = 0xa5 ^ i;
    for (i = 0; i < 16; i++) ((volatile unsigned char *)ref)[16 + i] = value[i] + (round & 1) * i;
    set(&b, round);
    table[o][0](&b, ref + 16);
    for (i = 0; i < 64; i++) ((volatile unsigned char *)area)[off - 16 + i] = 0xa5 ^ i;
    for (i = 0; i < 16; i++) ((volatile unsigned char *)area)[off + i] = value[i] + (round & 1) * i;
    set(&a, round);
    if (__builtin_setjmp(jb)) {
        __asm__ volatile("emms; fninit; cld");
        InterlockedIncrement(&fails);
        if (opfails++ < 1) { printf("EXCEPTION %08lx %s %s line+%d\n", exc_code, opnames[o], formnames[f], off & 15); fflush(stdout); }
        return;
    }
    armed = 1;
    table[o][f](&a, area + off);
    armed = 0;
    a.flags &= opflags[o]; b.flags &= opflags[o];
    if (memcmp(&a, &b, 52) || memcmp(area + off - 16, ref, 48)) {
        InterlockedIncrement(&fails);
        if (opfails++ < 1) {
            printf("BAD %s %s line+%d round=%d: eax %08x/%08x edx %08x/%08x fl %x/%x mm %08lx/%08lx xmm %02x%02x/%02x%02x st %02x%02x/%02x%02x mem",
                   opnames[o], formnames[f], off & 15, round, a.eax, b.eax, a.edx, b.edx, a.flags, b.flags, (unsigned long)a.mm, (unsigned long)b.mm,
                   a.xmm[0], a.xmm[1], b.xmm[0], b.xmm[1], a.st[0], a.st[1], b.st[0], b.st[1]);
            for (i = 0; i < 48; i++) if (area[off - 16 + i] != ref[i]) printf(" [%d]%02x/%02x", i - 16, area[off - 16 + i], ref[i]);
            { const unsigned char *x = (void *)&a, *y = (void *)&b; for (i = 0; i < 52; i++) if (x[i] != y[i]) printf(" st[%d]%02x/%02x", i, x[i], y[i]); }
            printf("\n"); fflush(stdout);
        }
    }
}
int main(int argc, char **argv)
{
    static const int offs[] = {0, 1, 6, 9, 13, 14, 15};
    unsigned char *big = VirtualAlloc(NULL, 0x40000, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    unsigned char *ref = VirtualAlloc(NULL, 0x1000, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    int first = argc > 1 ? atoi(argv[1]) : 0, last = argc > 2 ? atoi(argv[2]) : nops;
    AddVectoredExceptionHandler(1, veh);
    for (int o = first; o < last && o < nops; o++) {
        opfails = 0;
        for (int f = 0; f < nforms; f++) {
            if (!table[o][f]) continue;
            /* the first run is aligned, so the block is built before it meets a misaligned address */
            one(o, f, big, ref, 0x20000, 0);
            for (unsigned k = 0; k < sizeof(offs) / sizeof(*offs); k++) if (!(offs[k] & (opalign[o] - 1))) one(o, f, big, ref, 0x20000 + 32 + offs[k], k);
            if (opalign[o] == 1) one(o, f, big, ref, 0x20000 - 3, 1);   /* crosses a page */
        }
        if (opfails) { printf("FAILS %s %d\n", opnames[o], opfails); fflush(stdout); }
        if (getenv("UNAL_TRACE")) { printf("done %s\n", opnames[o]); fflush(stdout); }
    }
    printf(fails ? "unal: FAIL %ld (%d instructions, %d forms)\n" : "unal: PASS %ld (%d instructions, %d forms)\n", fails, nops, nforms);
    return fails != 0;
}
