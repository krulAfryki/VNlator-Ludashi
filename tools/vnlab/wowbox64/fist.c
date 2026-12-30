/* FIST/FISTP to 16, 32 and 64 bit integers in all four rounding modes, on halves, limits and values out of range,
 * with a compare whose flags are used after the store (patch trial/x87-truncate-first). The output of an x86 PC is in
 * fixed-expected/fist.txt. */
#include <stdio.h>
#include <string.h>

static const unsigned long long values[] = {
    0x0000000000000000ull, 0x8000000000000000ull, 0x0000000000000001ull, 0x3fe0000000000000ull, 0xbfe0000000000000ull,
    0x3fefffffffffffffull, 0x3ff8000000000000ull, 0xbff8000000000000ull, 0x4004000000000000ull, 0xc004000000000000ull,
    0x40dfffe000000000ull /* 32767.5 */, 0x40e0000000000000ull, 0xc0e0000000000000ull, 0xc0e0002000000000ull,
    0x41dfffffffc00000ull /* 2^31-1 */, 0x41dfffffffe00000ull, 0x41e0000000000000ull, 0xc1e0000000000000ull,
    0xc1e0000000100000ull, 0xc1e0000000200000ull, 0x43dfffffffffffffull, 0x43e0000000000000ull, 0xc3e0000000000000ull,
    0xc3e0000000000001ull, 0x4415af1d78b58c40ull /* 1e20 */, 0x7fefffffffffffffull, 0x7ff0000000000000ull,
    0xfff0000000000000ull, 0x7ff8000000000000ull, 0xfff4000000000000ull, 0x400921fb54442d18ull, 0xc0fe240ca45a1cacull};

int main(void) {
    unsigned short old, cw;
    __asm__ volatile("fnstcw %0" : "=m"(old));
    for (int round = 0; round < 4; round++) {
        cw = (old & ~0x0c00) | round << 10;
        __asm__ volatile("fldcw %0" : : "m"(cw));
        for (int i = 0; i < (int)(sizeof values / sizeof *values); i++) {
            volatile double v;
            short s = 0, s2 = 0;
            int w = 0, w2 = 0;
            long long q = 0;
            unsigned char less, above;
            memcpy((void *)&v, &values[i], 8);
            __asm__ volatile("cmpl %3, %4; fldl %2; fistpl %0; setl %1" : "=m"(w), "=q"(less) : "m"(v), "r"(i), "r"(16) : "cc");
            __asm__ volatile("cmpl %3, %4; fldl %2; fistpll %0; seta %1" : "=m"(q), "=q"(above) : "m"(v), "r"(i), "r"(16) : "cc");
            __asm__ volatile("fldl %1; fistps %0" : "=m"(s) : "m"(v));
            __asm__ volatile("fldl %2; fistl %0; fistps %1" : "=m"(w2), "=m"(s2) : "m"(v));
            printf("r%d %016llx w %08x q %016llx s %04x %04x w2 %08x f %d%d\n", round, values[i], (unsigned)w,
                   (unsigned long long)q, (unsigned short)s, (unsigned short)s2, (unsigned)w2, less, above);
        }
    }
    __asm__ volatile("fldcw %0" : : "m"(old));
    return 0;
}
