/* more forms of 16-bit LOCK on odd addresses than lock16.c: prefix order, fs:, a page boundary, a page with code */
#include <windows.h>
#include <stdio.h>
#include <string.h>

static int fails, count;
static unsigned short expect_of(int op, unsigned short v, unsigned short a, unsigned short *reg)
{
    switch (op) {
    case 0: return (unsigned short)(v + a);                             /* add */
    case 1: return v | a;                                               /* or */
    case 2: *reg = v; return (unsigned short)(v + a);                   /* xadd */
    case 3: *reg = v; return a;                                         /* xchg */
    case 4: if (v != 0x8001) { *reg = v; return v; } return a;          /* cmpxchg, ax = 0x8001 */
    case 5: return (unsigned short)(v + 1);                             /* inc */
    case 6: return (unsigned short)-v;                                  /* neg */
    case 7: return v ^ a;                                               /* xor */
    }
    return v;
}
/* bytes of each operation on [ebx], with cx = operand, after the prefixes */
#define FORMS(p1, p2) \
    X(0, "add", p1, p2, "0x01,0x0b") X(1, "or", p1, p2, "0x09,0x0b") X(2, "xadd", p1, p2, "0x0f,0xc1,0x0b") \
    X(3, "xchg", p1, p2, "0x87,0x0b") X(4, "cmpxchg", p1, p2, "0x0f,0xb1,0x0b") X(5, "inc", p1, p2, "0xff,0x03") \
    X(6, "neg", p1, p2, "0xf7,0x1b") X(7, "xor", p1, p2, "0x31,0x0b")
#define X(op_, name, p1, p2, body) do { unsigned a = 0x8001, c = 0x1234, b = (unsigned)p - bias; \
    memcpy(p, &init, 2); \
    __asm__ volatile(".byte " p1 p2 body : "+a"(a), "+c"(c) : "b"(b) : "cc", "memory"); \
    unsigned short got, reg = 0x1234, areg = 0x8001, want; memcpy(&got, p, 2); \
    want = expect_of(op_, init, 0x1234, op_ == 4 ? &areg : &reg); count++; \
    if (got != want || (unsigned short)c != reg || (unsigned short)a != areg) { fails++; \
        printf("BAD %s %s%s at %s+%u: %04x/%04x/%04x want %04x/%04x/%04x\n", name, p1, p2, where, (unsigned)(p - base), got, c & 0xffff, a & 0xffff, want, reg, areg); } } while (0);

static void run(unsigned char *p, unsigned char *base, const char *where, int interp)
{
    unsigned bias = 0, teb;
    __asm__("movl %%fs:0x18, %0" : "=r"(teb));
    unsigned short init = 0x8001;
    for (int k = 0; k < 2; k++, init = 0x4321) {
        FORMS("0xf0,", "0x66,")
        FORMS("0x66,", "0xf0,")
        X(3, "xchg-nolock", "0x66,", "", "0x87,0x0b")
        if (interp) {    /* only for addresses inside the TEB: the fs segment has a limit on x86 */
            bias = teb;
            FORMS("0x64,0xf0,", "0x66,")
            FORMS("0x66,0x64,", "0xf0,")
            bias = 0;
        }
    }
}

int main(void)
{
    unsigned char *mem = VirtualAlloc(NULL, 0x3000, MEM_COMMIT, PAGE_EXECUTE_READWRITE);
    static const int off[] = { 1, 3, 5, 7, 9, 11, 13, 15, 31, 63, 65, 127 };
    for (int round = 0; round < 3; round++) {
        for (int i = 0; i < 12; i++) run(mem + off[i], mem, "data", 0);
        run(mem + 0xfff, mem, "page-cross", 0);
        unsigned char *slots;
        __asm__("movl %%fs:0x18, %0" : "=r"(slots));
        slots += 0xe10;        /* TlsSlots */
        for (int i = 0; i < 12; i++) run(slots + off[i], slots, "teb", 1);
        printf("data done %d\n", fails); fflush(stdout);
        /* a page with code that has run: write protected while the lock is carried out */
        for (int i = 0; i < 6; i++) {
            mem[0x2000] = 0xc3; ((void (*)(void))(mem + 0x2000))();
            run(mem + 0x2000 + off[i], mem, "code-page", 0);
            ((void (*)(void))(mem + 0x2000))();
        }
        mem[0x2000] = 0xc3; ((void (*)(void))(mem + 0x2000))();
        run(mem + 0x1fff, mem, "into-code-page", 0);
        printf("code done %d\n", fails); fflush(stdout);
    }
    printf(fails ? "lockx: FAIL %d of %d\n" : "lockx: PASS %d of %d\n", fails ? fails : count, count);
    return fails != 0;
}
