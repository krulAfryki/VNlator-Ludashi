/* REP MOVS and REP STOS against an element-by-element model (every small distance, alignment and length, both
 * directions, EFLAGS kept), and the registers a handler sees when they, or POP to memory, fault on a page that it
 * then commits (lazily committed buffers, guard pages). Passes under x86 Wine. Build: see build-exes.sh */
#include <windows.h>
#include <stdio.h>
#include <string.h>

static int fails, checks;
static void bad(const char *what, const char *fmt, ...)
{
    va_list ap;
    if (++fails > 20) return;
    printf("BAD %s: ", what);
    va_start(ap, fmt);
    vprintf(fmt, ap);
    va_end(ap);
    printf("\n");
}

struct regs { unsigned si, di, c, flags; };
/* flags_in carries DF for the backward runs; CLD afterwards, as C code expects */
#define RUN(insn) \
    __asm__ volatile("pushl %4\n popfl\n " insn "\n pushfl\n popl %3\n cld" \
                     : "+S"(r->si), "+D"(r->di), "+c"(r->c), "=&r"(r->flags) : "g"(flags_in), "a"(value) : "memory", "cc")

/* 0 movsb 1 movsw 2 movsl 3 stosb 4 stosw 5 stosl */
static const char *const name[] = { "movsb", "movsw", "movsl", "stosb", "stosw", "stosl" };
static const int size_of[] = { 1, 2, 4, 1, 2, 4 };
static void run(int op, int back, struct regs *r, unsigned value, unsigned flags_in)
{
    if (back) flags_in |= 0x400;
    switch (op) {
    case 0: RUN("rep movsb"); break;
    case 1: RUN("rep movsw"); break;
    case 2: RUN("rep movsl"); break;
    case 3: RUN("rep stosb"); break;
    case 4: RUN("rep stosw"); break;
    case 5: RUN("rep stosl"); break;
    }
}
static void model(int op, int back, unsigned char *d, const unsigned char *s, unsigned n, unsigned value)
{
    int size = size_of[op], step = back ? -size : size;
    while (n--) {
        unsigned v = value;
        if (op < 3) memcpy(&v, s, size);
        memcpy(d, &v, size);
        s += step;
        d += step;
    }
}

#define SPAN 40000
static unsigned char a[SPAN] __attribute__((aligned(4096))), b[SPAN] __attribute__((aligned(4096)));

static void one(int op, int back, int sofs, int dofs, unsigned n)
{
    int size = size_of[op];
    unsigned len = n * size, value = 0x5a17c3e9;
    /* b holds the model's result, a the instruction's: same contents before */
    int lo = (sofs < dofs ? sofs : dofs) - (back ? (int)len : 0) - 64, hi = (sofs > dofs ? sofs : dofs) + (back ? 0 : (int)len) + 64;
    if (lo < 0 || hi >= SPAN) return;
    for (int i = lo; i < hi; i++) a[i] = b[i] = (unsigned char)(i * 7 + (i >> 8) + 1);
    model(op, back, b + dofs, b + sofs, n, value);
    struct regs r = { (unsigned)(a + sofs), (unsigned)(a + dofs), n, 0 };
    unsigned flags_in = 0x202 | (n & 1 ? 0x8d5 : 0x041);
    run(op, back, &r, value, flags_in);
    checks++;
    int step = back ? -size : size;
    if (memcmp(a + lo, b + lo, hi - lo)) {
        int i = lo;
        while (i < hi && a[i] == b[i]) i++;
        bad(name[op], "back=%d src=%d dst=%d n=%u: byte at dst%+d is %02x, want %02x", back, sofs, dofs, n, i - dofs, a[i], b[i]);
    }
    if (r.c || r.di != (unsigned)(a + dofs) + n * step || r.si != (unsigned)(a + sofs) + (op < 3 ? n * step : 0))
        bad(name[op], "back=%d src=%d dst=%d n=%u: esi %+d edi %+d ecx %u", back, sofs, dofs, n,
            (int)(r.si - (unsigned)(a + sofs)), (int)(r.di - (unsigned)(a + dofs)), r.c);
    if ((r.flags & 0x8d5) != (flags_in & 0x8d5)) bad(name[op], "back=%d n=%u: flags %03x, want %03x", back, n, r.flags & 0x8d5, flags_in & 0x8d5);
}

static void semantics(void)
{
    static const unsigned counts[] = { 0, 1, 2, 3, 7, 8, 9, 15, 16, 17, 31, 32, 33, 63, 64, 65, 100, 127, 129, 255, 256, 257, 300, 511, 1000, 1025, 2100 };
    static const int bases[] = { 0, 1, 4, 16, 31, 4064, 4090 };
    for (int op = 0; op < 6; op++)
        for (unsigned c = 0; c < sizeof counts / sizeof *counts; c++)
            for (unsigned k = 0; k < sizeof bases / sizeof *bases; k++) {
                int at = 12288 + bases[k];
                /* apart, then overlapping by every distance around the block size */
                one(op, 0, at + 16384, at, counts[c]);
                one(op, 0, at + 16385 + 4096, at, counts[c]);
                one(op, 1, at + 16384, at, counts[c]);
                if (op >= 3) continue;
                for (int d = -40; d <= 40; d++) {
                    if (counts[c] > 300 && (d % 5)) continue;
                    one(op, 0, at, at + d, counts[c]);
                    if (counts[c] <= 65) one(op, 1, at, at + d, counts[c]);
                }
                one(op, 0, at, at + 4095, counts[c]);
                one(op, 0, at, at + 4096 + 5, counts[c]);
                one(op, 0, at + 4096 + 5, at, counts[c]);
            }
}

/* a conditional right after the instruction must still see the flags of the compare before it */
static unsigned char set_l, set_e, set_a;
#define AFTER(insn) do { unsigned c = n, si = (unsigned)a + 100, di = (unsigned)b + dst_ofs; \
    __asm__ volatile("movl %[x], %%eax\n cmpl %[y], %%eax\n " insn "\n setl %[l]\n sete %[e]\n seta %[g]" \
                     : [l] "=m"(set_l), [e] "=m"(set_e), [g] "=m"(set_a), "+c"(c), "+S"(si), "+D"(di) : [x] "m"(x), [y] "r"(y) : "eax", "memory", "cc"); \
    checks++; \
    if (set_l != ((int)x < (int)y) || set_e != (x == y) || set_a != (x > y)) bad("flags", "after %s n=%u x=%u y=%u: %u %u %u", insn, n, x, y, set_l, set_e, set_a); } while (0)
static void flags_around(void)
{
    static const unsigned counts[] = { 0, 1, 5, 40, 100, 1000, 5000 };
    static const unsigned pairs[][2] = { { 1, 2 }, { 2, 1 }, { 7, 7 }, { 0xffffffff, 1 }, { 1, 0xffffffff } };
    for (unsigned c = 0; c < sizeof counts / sizeof *counts; c++)
        for (unsigned p = 0; p < 5; p++) {
            unsigned n = counts[c], x = pairs[p][1], y = pairs[p][0], dst_ofs = c & 1 ? 103 : 16384;
            AFTER("rep movsb");
            AFTER("rep movsl");
            AFTER("rep stosb");
            AFTER("rep stosl");
        }
}

/* ---- faults: the handler notes the registers, commits the page and goes on ---- */
static unsigned char *pages;                    /* page 0 committed, page 1 committed by the handler */
static struct { int n; unsigned si, di, c, sp, addr; } seen;
static LONG WINAPI commit(EXCEPTION_POINTERS *e)
{
    CONTEXT *c = e->ContextRecord;
    if (e->ExceptionRecord->ExceptionCode != EXCEPTION_ACCESS_VIOLATION || e->ExceptionRecord->NumberParameters < 2) return EXCEPTION_CONTINUE_SEARCH;
    unsigned addr = e->ExceptionRecord->ExceptionInformation[1];
    if (addr < (unsigned)pages || addr >= (unsigned)pages + 0x3000) return EXCEPTION_CONTINUE_SEARCH;
    if (!seen.n++) { seen.si = c->Esi; seen.di = c->Edi; seen.c = c->Ecx; seen.sp = c->Esp; seen.addr = addr; }
    if (seen.n > 4 || !VirtualAlloc((void *)(addr & ~0xfffu), 0x1000, MEM_COMMIT, PAGE_READWRITE)) return EXCEPTION_CONTINUE_SEARCH;
    return EXCEPTION_CONTINUE_EXECUTION;
}
static void fresh(void)
{
    VirtualFree(pages, 0x3000, MEM_DECOMMIT);
    VirtualAlloc(pages, 0x1000, MEM_COMMIT, PAGE_READWRITE);
    VirtualAlloc(pages + 0x2000, 0x1000, MEM_COMMIT, PAGE_READWRITE);
    memset(&seen, 0, sizeof seen);
}

/* the instruction's region starts [before] bytes below the missing page (above it when backwards) */
static void fault_string(int op, int back, int before, unsigned n, int source_missing)
{
    static unsigned char other[20000];
    int size = size_of[op], step = back ? -size : size;
    unsigned value = 0x5a17c3e9;
    /* forwards from page 0 into the missing page 1, backwards from page 2 down into it */
    unsigned char *region = back ? pages + 0x2000 + before - size : pages + 0x1000 - before;
    unsigned char *s = source_missing ? region : other + (back ? 15000 : 100) + 3;
    unsigned char *d = source_missing ? other + (back ? 15000 : 100) : region;
    fresh();
    for (int i = 0; i < (int)sizeof other; i++) other[i] = (unsigned char)(i * 11 + 3);
    if (source_missing) {
        unsigned char *p = back ? pages + 0x2000 : pages;
        for (int i = 0; i < 0x1000; i++) p[i] = (unsigned char)(i * 5 + 1);
    }

    struct regs r = { (unsigned)s, (unsigned)d, n, 0 };
    unsigned flags_in = 0x202;
    run(op, back, &r, value, flags_in);
    checks++;

    /* which element faults first */
    unsigned first = n;
    for (unsigned i = 0; i < n; i++) {
        unsigned char *p = (source_missing ? s : d) + (int)i * step;
        if (((p >= pages + 0x1000 && p < pages + 0x2000) || (p + size - 1 >= pages + 0x1000 && p + size - 1 < pages + 0x2000))) { first = i; break; }
    }
    if (first == n) { if (seen.n) bad(name[op], "unexpected fault, before=%d", before); return; }
    if (!seen.n) { bad(name[op], "no fault, before=%d n=%u", before, n); return; }
    unsigned wsi = (unsigned)s + (op < 3 ? (int)first * step : 0), wdi = (unsigned)d + (int)first * step;
    /* esi, edi and ecx name the same element, the one that faults; byte copies and fills may go by up to 8 at a time,
     * so theirs may name a few elements before it (they are written again) */
    unsigned at = n - seen.c, slack = size == 1 ? 7 : 0;
    if (at > first || first - at > slack || seen.di != (unsigned)d + (int)at * step ||
        seen.si != (unsigned)s + (op < 3 ? (int)at * step : 0))
        bad(name[op], "back=%d src_missing=%d before=%d n=%u: at the fault esi %+d edi %+d ecx %d (element %u)", back,
            source_missing, before, n, (int)(seen.si - wsi), (int)(seen.di - wdi), (int)(seen.c - (n - first)), first);
    if (r.c || r.di != (unsigned)d + (int)n * step || r.si != (unsigned)s + (op < 3 ? (int)n * step : 0))
        bad(name[op], "back=%d before=%d n=%u: after it esi %+d edi %+d ecx %u", back, before, n,
            (int)(r.si - (unsigned)s), (int)(r.di - (unsigned)d), r.c);
    for (unsigned i = 0; i < n; i++) {
        unsigned char *dp = d + (int)i * step, *sp = s + (int)i * step;
        unsigned v = value;
        if (op < 3) memcpy(&v, sp, size);
        if (memcmp(dp, &v, size)) { bad(name[op], "back=%d src_missing=%d before=%d n=%u: element %u not written", back, source_missing, before, n, i); break; }
    }
}

static void fault_pop(int esp_form, int word)
{
    fresh();
    unsigned char *target = pages + 0x1000 + 16;
    unsigned before_sp = 0, after_sp = 0;
    if (!word && !esp_form)
        __asm__ volatile("pushl $0x1234abcd\n movl %%esp,%0\n popl (%2)\n movl %%esp,%1" : "=&r"(before_sp), "=&r"(after_sp) : "r"(target) : "memory");
    else if (word)
        __asm__ volatile("pushl $0x1234abcd\n movl %%esp,%0\n popw (%2)\n movl %%esp,%1\n addl $2,%%esp" : "=&r"(before_sp), "=&r"(after_sp) : "r"(target) : "memory", "cc");
    else {
        /* pop dword [esp+ecx]: the address is computed with ESP after the pop */
        __asm__ volatile("pushl $0x1234abcd\n movl %%esp,%0\n movl %2,%%ecx\n subl %%esp,%%ecx\n subl $4,%%ecx\n popl (%%esp,%%ecx)\n movl %%esp,%1"
                         : "=&r"(before_sp), "=&r"(after_sp) : "r"(target) : "ecx", "memory", "cc");
    }
    checks++;
    if (!seen.n) { bad("pop", "no fault (esp form %d word %d)", esp_form, word); return; }
    if (seen.sp != before_sp) bad("pop", "esp form %d word %d: esp at the fault %+d", esp_form, word, (int)(seen.sp - before_sp));
    if (after_sp != before_sp + (word ? 2 : 4)) bad("pop", "esp form %d word %d: esp after %+d", esp_form, word, (int)(after_sp - before_sp));
    if (*(unsigned *)target != (word ? 0xabcd : 0x1234abcd)) bad("pop", "esp form %d word %d: stored %08x", esp_form, word, *(unsigned *)target);
}

static void faults(void)
{
    static const int before[] = { 1, 2, 3, 4, 5, 6, 8, 12, 16, 28, 31, 32, 33, 36, 40, 63, 64, 65, 96, 100, 128, 200, 512, 513 };
    static const unsigned counts[] = { 3, 9, 40, 80, 300, 700 };
    pages = VirtualAlloc(NULL, 0x3000, MEM_RESERVE, PAGE_NOACCESS);
    AddVectoredExceptionHandler(1, commit);
    for (int op = 0; op < 6; op++)
        for (unsigned k = 0; k < sizeof before / sizeof *before; k++)
            for (unsigned c = 0; c < sizeof counts / sizeof *counts; c++) {
                fault_string(op, 0, before[k], counts[c], 0);
                if (op < 3) fault_string(op, 0, before[k], counts[c], 1);
                if (k % 4 == 3) {               /* backwards: aligned starts only, the model is the same */
                    fault_string(op, 1, before[k], counts[c], 0);
                    if (op < 3) fault_string(op, 1, before[k], counts[c], 1);
                }
            }
    fault_pop(0, 0);
    fault_pop(1, 0);
    fault_pop(0, 1);
}

int main(int argc, char **argv)
{
    semantics();
    flags_around();
    printf("semantics: %d checks, %d bad\n", checks, fails);
    fflush(stdout);
    faults();
    printf(fails ? "movs: FAIL %d\n" : "movs: PASS %d\n", fails);
    return fails != 0;
}
