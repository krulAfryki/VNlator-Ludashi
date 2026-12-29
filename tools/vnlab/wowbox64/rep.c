/* REP CMPS and SCAS with ECX=0 change nothing: flags and pointers stay (FPC CompareByte and Delphi's RTL rely on it). */
#include <stdio.h>
static unsigned char a[64] = "abcdefgh", b[64] = "abcdefgh";
static int fails;
#define T(name, setup, insn) do { unsigned f, c = 0, si = (unsigned)a + 4, di = (unsigned)b + 4; unsigned char x = 0, y = 0; \
    __asm__ volatile(setup "\n" insn "\n pushfl\n popl %0" : "=r"(f), "+c"(c), "+S"(si), "+D"(di) : "a"(0x12345678) : "memory", "cc"); \
    f &= 0x8d5; \
    if (f != want || si != (unsigned)a + 4 || di != (unsigned)b + 4 || c) { fails++; printf("BAD %-22s flags %03x want %03x esi %+d edi %+d ecx %u\n", name, f, want, (int)(si - (unsigned)a) - 4, (int)(di - (unsigned)b) - 4, c); } } while (0)
#define ALL(tag, setup, w) do { unsigned want = w; \
    T("repe cmpsb " tag, setup, "repe cmpsb"); T("repe cmpsl " tag, setup, "repe cmpsl"); T("repne cmpsb " tag, setup, "repne cmpsb"); T("repe cmpsw " tag, setup, "repe cmpsw"); \
    T("repe scasb " tag, setup, "repe scasb"); T("repne scasb " tag, setup, "repne scasb"); T("repne scasl " tag, setup, "repne scasl"); T("rep movsl " tag, setup, "rep movsl"); \
    T("rep stosl " tag, setup, "rep stosl"); T("rep lodsb " tag, setup, "rep lodsb"); } while (0)
int main(void)
{
    ALL("after or 0", "orl %%ecx,%%ecx", 0x044);                        /* ZF PF */
    ALL("after sar", "movl $1,%%ecx\n sarl $1,%%ecx", 0x045);           /* ZF PF CF */
    ALL("after cmp less", "movl $1,%%edx\n cmpl $2,%%edx", 0x095);     /* CF PF AF SF */
    ALL("after add", "movl $0x7fffffff,%%edx\n addl $1,%%edx", 0x894); /* OF SF AF PF */
    /* the flags used by a jump directly, as compiled code does */
    for (int i = 0; i < 2; i++) {
        unsigned r, c = 0, si = (unsigned)a + 1, di = (unsigned)b + 1;
        __asm__ volatile("orl %%ecx,%%ecx\n repz cmpsb\n movl $1,%0\n je 1f\n movl $0,%0\n1:" : "=r"(r), "+c"(c), "+S"(si), "+D"(di) : : "cc", "memory");
        if (r != 1) { fails++; printf("BAD je after repz cmpsb ecx=0\n"); }
        __asm__ volatile("movl $1,%1\n subl $1,%1\n repz cmpsl\n movl $1,%0\n je 1f\n movl $0,%0\n1:" : "=r"(r), "+c"(c), "+S"(si), "+D"(di) : : "cc", "memory");
        if (r != 1) { fails++; printf("BAD je after repz cmpsl ecx=0\n"); }
    }
    printf(fails ? "rep: FAIL %d\n" : "rep: PASS %d\n", fails);
    return fails != 0;
}
