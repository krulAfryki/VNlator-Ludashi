/* The short MOV forms with an fs: address (64 a0-a3, 66 64 a1/a3), offsets below and above 255, translated and, after a
 * register CMPXCHG, interpreted. Every line must be the same everywhere (patch 0027). Uses TlsSlots. */
#include <windows.h>
#include <stdio.h>
#define ONE(off) do { \
    unsigned a = 0, b = 0, c = 0, d; \
    __writefsdword(off, 0xd06e3665u + off); \
    __asm__ volatile("movl %%fs:" #off ",%%eax" : "=a"(a)); \
    __asm__ volatile("movw %%fs:" #off ",%%ax" : "=a"(b) : "0"(0)); \
    __asm__ volatile("movb %%fs:" #off ",%%al" : "=a"(c) : "0"(0)); \
    __asm__ volatile(".byte 0x66,0x0f,0xb1,0xc9\n movl %%fs:" #off ",%%eax" : "=a"(d) : "0"(0) : "cc"); \
    printf("%04x load %08x %04x %02x %08x", off, a, b, c, d); \
    __asm__ volatile("movl %%eax,%%fs:" #off :: "a"(0x12345678)); printf(" store %08lx", __readfsdword(off)); \
    __asm__ volatile("movw %%ax,%%fs:" #off :: "a"(0xbeef)); printf(" %08lx", __readfsdword(off)); \
    __asm__ volatile("movb %%al,%%fs:" #off :: "a"(0x55)); printf(" %08lx\n", __readfsdword(off)); \
    __writefsdword(off, 0); } while (0)
int main(void) {
    setvbuf(stdout, NULL, _IONBF, 0);
    for (int round = 0; round < 3; round++) { ONE(0xe90); ONE(0xe94); ONE(0xf00); ONE(0xf04); }
    return 0;
}
