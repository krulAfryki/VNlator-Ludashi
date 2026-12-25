/* bench.exe [name]: small 32-bit loops like the ones games spend time in, each timed by itself.
 * Build: i686-w64-mingw32-gcc -O2 -march=i686 -mmmx -mfpmath=387 -fno-tree-vectorize -static bench.c -o bench.exe
 * Under qemu only ratios between translator builds or settings mean anything. */
#include <windows.h>
#include <mmintrin.h>
#include <stdio.h>
#include <string.h>

#define W 640
#define H 360
static unsigned src[W * H], dst[W * H];
static unsigned char packed[1 << 16], unpacked[1 << 17];
static float pts[3000], out[3000];

static double now(void) {
    LARGE_INTEGER f, c;
    QueryPerformanceFrequency(&f);
    QueryPerformanceCounter(&c);
    return c.QuadPart * 1000.0 / f.QuadPart;
}

/* memcpy-like blit: rows copied with REP MOVSD, and a keyed copy in plain C */
static void blit(int n) {
    for (int k = 0; k < n; k++) {
        for (int y = 0; y < H; y++) {
            unsigned *s = src + y * W, *d = dst + y * W;
            int c = W;
            __asm__ volatile("rep movsl" : "+S"(s), "+D"(d), "+c"(c) :: "memory");
        }
        for (int i = 0; i < W * H; i += 1) if (src[i] >> 24) dst[i] = src[i];
    }
}
/* MMX alpha blend, two pixels at a time */
static void mmx(int n) {
    __m64 zero = _mm_setzero_si64(), a = _mm_set1_pi16(96), ia = _mm_set1_pi16(160);
    for (int k = 0; k < n; k++)
        for (int i = 0; i < W * H; i += 2) {
            __m64 s = *(__m64 *)(src + i), d = *(__m64 *)(dst + i);
            __m64 lo = _mm_add_pi16(_mm_mullo_pi16(_mm_unpacklo_pi8(s, zero), a), _mm_mullo_pi16(_mm_unpacklo_pi8(d, zero), ia));
            __m64 hi = _mm_add_pi16(_mm_mullo_pi16(_mm_unpackhi_pi8(s, zero), a), _mm_mullo_pi16(_mm_unpackhi_pi8(d, zero), ia));
            *(__m64 *)(dst + i) = _mm_packs_pu16(_mm_srli_pi16(lo, 8), _mm_srli_pi16(hi, 8));
        }
    _mm_empty();
}
/* x87 math: transform points by a matrix, float in and out */
static const float M[9] = {0.36f, 0.48f, -0.8f, -0.8f, 0.6f, 0.01f, 0.48f, 0.64f, 0.6f};
static void x87(int n) {
    for (int k = 0; k < n; k++)
        for (int i = 0; i < 3000; i += 3) {
            float x = pts[i], y = pts[i + 1], z = pts[i + 2];
            out[i] = M[0] * x + M[1] * y + M[2] * z;
            out[i + 1] = M[3] * x + M[4] * y + M[5] * z;
            out[i + 2] = M[6] * x + M[7] * y + M[8] * z + (int)(x * 100.0f);
        }
}
/* the same with SSE2, as newer compilers build it: doubles, conversions both ways, compares */
__attribute__((target("sse2,fpmath=sse"))) static void sse(int n) {
    for (int k = 0; k < n; k++)
        for (int i = 0; i < 3000; i += 3) {
            double x = pts[i], y = pts[i + 1], z = pts[i + 2];
            double r = M[0] * x + M[1] * y + M[2] * z;
            if (r < 0) r = -r;
            out[i] = (float)r;
            out[i + 1] = (float)(int)(x * 255.0 + 0.5) + (float)(int)(y * 100.0f);
            out[i + 2] = (float)(M[6] * x + M[7] * y + M[8] * z);
        }
}
/* x87 float to int with the rounding mode changed around it: the classic (int) cast of old compilers */
static void ftol(int n) {
    for (int k = 0; k < n; k++)
        for (int i = 0; i < 3000; i++) out[i] = (float)((int)(pts[i] * 255.0f) & 255);
}
/* LZSS-like decode: byte loads and stores, shifts, branches */
static void decode(int n) {
    for (int k = 0; k < n; k++) {
        unsigned ip = 0, op = 0, flags = 0;
        while (ip < sizeof packed - 3 && op < sizeof unpacked - 20) {
            flags >>= 1;
            if (!(flags & 0x100)) flags = packed[ip++] | 0xff00;
            if (flags & 1) unpacked[op++] = packed[ip++];
            else {
                unsigned b0 = packed[ip++], b1 = packed[ip++];
                unsigned off = (b0 | (b1 & 0xf0) << 4) + 1, len = (b1 & 15) + 3;
                while (len--) { unpacked[op] = op >= off ? unpacked[op - off] : 0; op++; }
            }
        }
    }
}
/* dword copies at every alignment, as in unpackers and 24-bit blitters */
static void unal(int n) {
    for (int k = 0; k < n; k++)
        for (int a = 0; a < 16; a++) {
            const unsigned char *s = packed + a;
            unsigned char *d = unpacked + ((a * 5) & 15);
            for (int i = 0; i < 16384; i++, s += 3, d += 3) *(volatile unsigned *)d = *(const volatile unsigned *)s;
        }
}
/* many small calls, as in script interpreters and Delphi code */
__attribute__((noinline)) static int f1(int x) { return x * 3 + 1; }
__attribute__((noinline)) static int f2(int x) { return f1(x) ^ (x >> 2); }
__attribute__((noinline)) static int f3(int x) { return f2(x + 7) + f1(x); }
static volatile int sink;
static void calls(int n) {
    int s = 0;
    for (int k = 0; k < n * 200000; k++) s += f3(s + k);
    sink = s;
}
/* a script interpreter: indirect jumps through a table, values in memory */
static void interp(int n) {
    static unsigned char code[4096];
    static int reg[8];
    for (int i = 0; i < 4096; i++) code[i] = (i * 7 + (i >> 3)) & 7;
    for (int k = 0; k < n * 40; k++)
        for (int pc = 0; pc < 4096; pc++)
            switch (code[pc]) {
                case 0: reg[0] += reg[1]; break;
                case 1: reg[1] ^= pc; break;
                case 2: reg[2] += 3; break;
                case 3: reg[3] = reg[2] >> 1; break;
                case 4: if (reg[3] & 1) reg[4]++; break;
                case 5: reg[5] += reg[4] * 5; break;
                case 6: reg[6] = reg[5] - reg[0]; break;
                default: reg[7] += reg[6] < 0; break;
            }
    sink = reg[7];
}

int main(int argc, char **argv) {
    static const struct { const char *name; void (*f)(int); int n; } t[] = {
        {"blit", blit, 160}, {"mmx", mmx, 80}, {"x87", x87, 4000}, {"sse", sse, 4000}, {"ftol", ftol, 2000}, {"decode", decode, 240}, {"unal", unal, 80}, {"calls", calls, 40}, {"interp", interp, 40}};
    for (int i = 0; i < W * H; i++) src[i] = i * 2654435761u;
    for (unsigned i = 0; i < sizeof packed; i++) packed[i] = (i * 2654435761u) >> 13;
    for (int i = 0; i < 3000; i++) pts[i] = (float)((i * 37) % 1000) / 7.0f;
    for (unsigned i = 0; i < sizeof t / sizeof *t; i++) {
        if (argc > 1 && strcmp(argv[1], t[i].name)) continue;
        t[i].f(1);                      /* translate first */
        double best = 1e30;
        for (int r = 0; r < 5; r++) {
            double a = now();
            t[i].f(t[i].n / 4 ? t[i].n / 4 : 1);
            double d = now() - a;
            if (d < best) best = d;
        }
        unsigned sum = 0;               /* keeps the stores alive */
        for (int k = 0; k < W * H; k++) sum += dst[k] + unpacked[k & 0x1ffff] + (int)out[k % 3000];
        printf("%s %.1f\n", t[i].name, best);
        sink = sum;
        fflush(stdout);
    }
    return 0;
}
