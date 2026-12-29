/* Flags that are live into a loop head (the first instruction of the loop keeps them when CL is 0): the values from
 * before the loop on the first pass, those of the DEC that closes the loop afterwards (patch 0028). */
#include <stdio.h>
static volatile unsigned ctr;
#define U(name, pre, body) do { unsigned r; \
  __asm__ volatile("pushl %%ebp\n movl $0x1388fff8,%%ebp\n movl $8,%%edi\n movl $0x1234,%%edx\n xorl %%ebx,%%ebx\n" pre \
    "\n movl $4,_ctr\n 1: " body "\n sete %%bl\n decl _ctr\n jnz 1b\n popl %%ebp" : "=b"(r) :: "eax","ecx","edx","edi","cc","memory"); \
  printf("%-10s %u\n", name, r); } while (0)
int main(void) {
    for (int round = 0; round < 2; round++) {
        U("cx",     "movl $0,%%ecx\n subl %%edi,%%ebp", "shlw %%cl,%%cx");
        U("cx+set", "movl $0,%%ecx\n subl %%edi,%%ebp\n sete %%ah", "shlw %%cl,%%cx");
        U("dx+set", "movl $0,%%ecx\n subl %%edi,%%ebp\n sete %%ah", "shlw %%cl,%%dx");
        U("edx+set", "movl $0,%%ecx\n subl %%edi,%%ebp\n sete %%ah", "shll %%cl,%%edx");
        U("cmp+set", "movl $0,%%ecx\n cmpl %%edi,%%edi\n sete %%ah", "rorl %%cl,%%edx");
        U("sar16",  "movl $0,%%ecx\n subl %%edi,%%ebp\n setc %%ah", "sarw %%cl,%%dx");
    }
    return 0;
}
