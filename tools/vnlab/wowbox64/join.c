/* Flags across a join (patch 0021): flags are pending at a jump over an instruction that leaves none behind (a division,
 * POPF, an instruction done in C), and the code behind the join changes only some flags.
 * Also: SSE and x87 division between a partial flag writer and the read of the flags. Prints "join: PASS 0". */
#include <stdio.h>
#include <string.h>
#include <windows.h>

volatile int zero = 0, one = 1, seven = 7;

/* a - b leaves its flags pending; BT changes CF alone; JNC jumps over BODY; TAIL changes a flag; the flags are read in
 * the next block (behind an indirect jump). */
#define CASE(name, BODY, TAIL) \
    static __attribute__((noinline)) unsigned name(unsigned a, unsigned b, unsigned bit) { \
        unsigned r; \
        __asm__ volatile( \
            "movl %[a], %%eax\n cmpl %[b], %%eax\n" \
            "btl $0, %[bit]\n jnc 1f\n" \
            BODY "\n" AFTER "\n" \
            "1: " TAIL "\n" \
            "pushl $2f\n ret\n" \
            "2: pushfl\n popl %[r]\n" \
            : [r] "=&r"(r) : [a] "m"(a), [b] "m"(b), [bit] "r"(bit) : "eax", "ecx", "edx", "cc", "memory"); \
        return r; \
    }

#define DIVIDE "movl $100, %%eax\n xorl %%edx, %%edx\n movl $7, %%ecx\n divl %%ecx"
#define IDIVB "movl $100, %%eax\n movb $7, %%cl\n idivb %%cl"
#define POPFLAGS "pushfl\n popfl"
#define SINE "fld1\n fsin\n fstp %%st(0)"
#ifndef AFTER
#define AFTER "clc"                                 /* a partial flag writer between: the state at the join differs */
#endif
#define TAILBT "movl $4, %%edx\n btl $2, %%edx"            /* CF = 1 */
#define TAILBSF "movl $0, %%edx\n bsfl %%edx, %%ecx"       /* ZF = 1 */
#define TAILSTC "stc"

CASE(div_bt, DIVIDE, TAILBT)   CASE(div_bsf, DIVIDE, TAILBSF)   CASE(div_stc, DIVIDE, TAILSTC)
CASE(idiv_bt, IDIVB, TAILBT)   CASE(idiv_bsf, IDIVB, TAILBSF)   CASE(idiv_stc, IDIVB, TAILSTC)
CASE(popf_bt, POPFLAGS, TAILBT) CASE(popf_bsf, POPFLAGS, TAILBSF) CASE(popf_stc, POPFLAGS, TAILSTC)
CASE(fsin_bt, SINE, TAILBT)    CASE(fsin_bsf, SINE, TAILBSF)    CASE(fsin_stc, SINE, TAILSTC)

/* No join: a division that checks for a zero divisor (patch 0002) sits between a partial flag writer and the read. */
#define DCASE(name, DIVIDE_) \
    static __attribute__((noinline)) unsigned name(unsigned a, unsigned b, unsigned bit) { \
        unsigned r; (void)bit; \
        __asm__ volatile( \
            "movl %[a], %%eax\n cmpl %[b], %%eax\n" \
            "movl $0, %%edx\n bsfl %%edx, %%ecx\n" \
            DIVIDE_ "\n" \
            "pushl $2f\n ret\n" \
            "2: pushfl\n popl %[r]\n" \
            : [r] "=&r"(r) : [a] "m"(a), [b] "m"(b), [d] "m"(seven) : "eax", "ecx", "edx", "cc", "memory", "xmm0", "xmm1"); \
        return r; \
    }
DCASE(sse_div, "cvtsi2ss %[d], %%xmm1\n cvtsi2ss %[d], %%xmm0\n divss %%xmm1, %%xmm0")
DCASE(x87_idiv, "fld1\n fidivl %[d]\n fstp %%st(0)")

/* Misaligned LOCK CMPXCHG in the interpreter (patch 0022): the register form of 16-bit CMPXCHG is not translated, so
 * the rest of the block is interpreted. 1 - 0x80000002 sets CF, not SF; compared as 64 bits it looked different. */
static __attribute__((noinline)) unsigned interpreted_cmpxchg(void)
{
    static __attribute__((aligned(16))) unsigned char m[32];
    unsigned r, v = 0x80000002u;
    memcpy(m + 15, &v, 4);
    __asm__ volatile(".byte 0x66, 0x0f, 0xb1, 0xc9\n"                  /* cmpxchg cx, cx */
                     "movl $1, %%eax\n lock cmpxchgl %%edx, (%[p])\n"
                     "pushfl\n popl %[r]\n"
                     : [r] "=&r"(r) : [p] "r"(m + 15), "d"(5) : "eax", "ecx", "cc", "memory");
    return r & 0x8c1;                                                   /* OF SF ZF CF */
}

int main(void)
{
    static const struct { const char *name; unsigned (*f)(unsigned, unsigned, unsigned); unsigned flag; } t[] = {
#define T(n, fl) { #n, n, fl }
        T(div_bt, 1), T(div_bsf, 0x40), T(div_stc, 1), T(idiv_bt, 1), T(idiv_bsf, 0x40), T(idiv_stc, 1),
        T(popf_bt, 1), T(popf_bsf, 0x40), T(popf_stc, 1), T(fsin_bt, 1), T(fsin_bsf, 0x40), T(fsin_stc, 1), T(sse_div, 0x40), T(x87_idiv, 0x40),
    };
    static const unsigned in[][2] = { { 5, 3 }, { 3, 3 }, { 3, 5 }, { 0x80000000u, 1 } };
    int fail = 0;
    for (unsigned i = 0; i < sizeof t / sizeof *t; i++)
        for (unsigned j = 0; j < 4; j++)
            for (unsigned bit = 0; bit < 2; bit++)          /* 0 takes the jump over the body */
                for (int again = 0; again < 3; again++) {
                    unsigned r = t[i].f(in[j][0], in[j][1], bit);
                    if (!(r & t[i].flag)) {
                        if (again == 2) { printf("BAD %s a=%x b=%x body=%u flags=%03x\n", t[i].name, in[j][0], in[j][1], bit, r & 0xfff); fail++; }
                    }
                }
    unsigned c = interpreted_cmpxchg();
    if (c != 0x001) { printf("BAD interpreted_cmpxchg flags=%03x\n", c); fail++; }
    printf("join: %s %d\n", fail ? "FAIL" : "PASS", fail);
    return fail != 0;
}
