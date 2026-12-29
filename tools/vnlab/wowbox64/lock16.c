/* LOCK with 16-bit operands and bit numbers, on aligned and misaligned addresses, interpreted and translated (patches
 * 0024, 0025). Compare with the same exe on an x86 PC (fixed.py). */
#include <windows.h>
#include <stdio.h>
#include <string.h>
#define T(name, ins) TT(INTERP, name, ins)
#define TT(interp_, name, ins) TTT(interp_, name, ins)
#define TTT(interp_, name, ins) for (int i = 0; i < 6; i++) { if (interp_ && !strcmp(name, "xchg")) continue; unsigned a, c, d, f; unsigned short v = 0x8001, w; memset(m, 0x5a, 64); memcpy(m + off[i], &v, 2); \
      __asm__ volatile(".if " #interp_ "\n .byte 0x66,0x0f,0xb1,0xc9\n .endif\n" "stc\n" "movl $0x1234,%%eax\n movl $7,%%ecx\n movl $0x8001,%%edx\n" ins "\n pushfl\n popl %3" \
          : "=&a"(a), "=&c"(c), "=&d"(d), "=&r"(f) : [p] "r"(m + off[i]) : "cc", "memory"); \
      memcpy(&w, m + off[i], 2); unsigned long long x, y; memcpy(&x, m + off[i], 8); memcpy(&y, m + off[i] + 8, 8); printf("lock/" #interp_ " %s %d %04x %08x %08x %08x %03x %02x %016llx %016llx\n", name, off[i], w, a, c, d, f & 0x8c5, m[off[i] ? off[i] - 1 : 63], x, y); fflush(stdout); }
int main(void)
{
    static __attribute__((aligned(16))) unsigned char m[64];
    static const int off[] = { 0, 1, 7, 13, 15, 31 };
/* first after a register CMPXCHG, which sends the block to the interpreter, then translated */
#define INTERP 1
    T("add", "lock addw %%ax,(%4)") T("or", "lock orw %%ax,(%4)") T("adc", "lock adcw %%ax,(%4)") T("sbb", "lock sbbw %%ax,(%4)")
    T("and", "lock andw %%ax,(%4)") T("sub", "lock subw %%ax,(%4)") T("xor", "lock xorw %%ax,(%4)")
    T("addi", "lock addw $0x1234,(%4)") T("subi8", "lock subw $-3,(%4)") T("adci", "lock adcw $5,(%4)") T("sbbi", "lock sbbw $5,(%4)")
    T("ori", "lock orw $5,(%4)") T("andi", "lock andw $5,(%4)") T("xori", "lock xorw $5,(%4)")
    T("inc", "lock incw (%4)") T("dec", "lock decw (%4)") T("neg", "lock negw (%4)") T("not", "lock notw (%4)")
    T("xadd", "lock xaddw %%ax,(%4)") T("cmpxchg-ne", "lock cmpxchgw %%cx,(%4)") T("cmpxchg-eq", "movw %%dx,%%ax\n lock cmpxchgw %%cx,(%4)")
    T("xchg", "xchgw %%ax,(%4)")
    T("bts", "lock btsw $4,(%4)") T("btr", "lock btrw $0,(%4)") T("btc", "lock btcw $15,(%4)")
    T("bts-r", "lock btsw %%cx,(%4)") T("btr-r", "lock btrw %%cx,(%4)") T("btc-r", "lock btcw %%cx,(%4)")
    T("add32", "lock addl %%eax,(%4)") T("cmpxchg32", "lock cmpxchgl %%ecx,(%4)") T("xadd32", "lock xaddl %%eax,(%4)") T("neg32", "lock negl (%4)")
    T("bts32", "lock btsl $4,(%4)") T("btsi40", "lock btsl $40,(%4)") T("btri63", "lock btrl $63,(%4)") T("btci255", "lock btcl $255,(%4)")
    T("btsi40nl", "btsl $40,(%4)") T("bti40", "btl $40,(%4)")
#undef INTERP
#define INTERP 0
    T("add", "lock addw %%ax,(%4)") T("or", "lock orw %%ax,(%4)") T("adc", "lock adcw %%ax,(%4)") T("sbb", "lock sbbw %%ax,(%4)")
    T("and", "lock andw %%ax,(%4)") T("sub", "lock subw %%ax,(%4)") T("xor", "lock xorw %%ax,(%4)")
    T("addi", "lock addw $0x1234,(%4)") T("subi8", "lock subw $-3,(%4)") T("adci", "lock adcw $5,(%4)") T("sbbi", "lock sbbw $5,(%4)")
    T("ori", "lock orw $5,(%4)") T("andi", "lock andw $5,(%4)") T("xori", "lock xorw $5,(%4)")
    T("inc", "lock incw (%4)") T("dec", "lock decw (%4)") T("neg", "lock negw (%4)") T("not", "lock notw (%4)")
    T("xadd", "lock xaddw %%ax,(%4)") T("cmpxchg-ne", "lock cmpxchgw %%cx,(%4)") T("cmpxchg-eq", "movw %%dx,%%ax\n lock cmpxchgw %%cx,(%4)")
    T("xchg", "xchgw %%ax,(%4)")
    T("bts", "lock btsw $4,(%4)") T("btr", "lock btrw $0,(%4)") T("btc", "lock btcw $15,(%4)")
    T("bts-r", "lock btsw %%cx,(%4)") T("btr-r", "lock btrw %%cx,(%4)") T("btc-r", "lock btcw %%cx,(%4)")
    T("add32", "lock addl %%eax,(%4)") T("cmpxchg32", "lock cmpxchgl %%ecx,(%4)") T("xadd32", "lock xaddl %%eax,(%4)") T("neg32", "lock negl (%4)")
    T("bts32", "lock btsl $4,(%4)") T("btsi40", "lock btsl $40,(%4)") T("btri63", "lock btrl $63,(%4)") T("btci255", "lock btcl $255,(%4)")
    T("btsi40nl", "btsl $40,(%4)") T("bti40", "btl $40,(%4)")
    printf("done\n");
    return 0;
}
