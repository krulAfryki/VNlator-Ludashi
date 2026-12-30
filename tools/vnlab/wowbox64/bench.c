/* bench.exe [name [n]]: small 32-bit loops like the ones games spend time in, each timed by itself.
 * Build: i686-w64-mingw32-gcc -O2 -march=i686 -mmmx -mfpmath=387 -fno-tree-vectorize -static bench.c -o bench.exe
 * Under qemu only ratios between translator builds or settings mean anything. */
#include <windows.h>
#include <mmintrin.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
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

/* ---- loops written as the engines' own assembly or their compilers build them ---- */
#define NOINL __attribute__((noinline))
/* per-pixel alpha blend with MMX, one pixel at a time (KiriKiri TVPAlphaBlend and many 2000s engines) */
static NOINL void palpha_row(unsigned *d, const unsigned *s, int c) {
    __asm__ volatile(
        "pxor %%mm7, %%mm7\n"
        "1:\n\t"
        "movl (%1), %%eax\n\t"
        "movd %%eax, %%mm1\n\t"
        "shrl $24, %%eax\n\t"
        "movd %%eax, %%mm2\n\t"
        "punpcklwd %%mm2, %%mm2\n\t"
        "punpckldq %%mm2, %%mm2\n\t"
        "movd (%0), %%mm0\n\t"
        "punpcklbw %%mm7, %%mm0\n\t"
        "punpcklbw %%mm7, %%mm1\n\t"
        "psubw %%mm0, %%mm1\n\t"
        "pmullw %%mm2, %%mm1\n\t"
        "psrlw $8, %%mm1\n\t"
        "paddb %%mm1, %%mm0\n\t"
        "packuswb %%mm0, %%mm0\n\t"
        "movd %%mm0, (%0)\n\t"
        "addl $4, %1\n\t"
        "addl $4, %0\n\t"
        "decl %2\n\t"
        "jnz 1b\n\t"
        "emms"
        : "+D"(d), "+S"(s), "+c"(c) :: "eax", "memory", "cc");
}
static void palpha(int n) {
    for (int k = 0; k < n; k++)
        for (int y = 0; y < H; y++) palpha_row(dst + y * W, src + y * W, W);
}
/* the same with SSE2, four pixels at a time (krkrz, CatSystem2 and most newer engines) */
__attribute__((target("sse2"))) static NOINL void salpha_row(unsigned *d, const unsigned *s, int c) {
    __asm__ volatile(
        "pxor %%xmm7, %%xmm7\n"
        "1:\n\t"
        "movdqu (%1), %%xmm1\n\t"
        "movdqu (%0), %%xmm0\n\t"
        "movdqa %%xmm1, %%xmm3\n\t"
        "movdqa %%xmm0, %%xmm4\n\t"
        "punpcklbw %%xmm7, %%xmm1\n\t"
        "punpckhbw %%xmm7, %%xmm3\n\t"
        "punpcklbw %%xmm7, %%xmm0\n\t"
        "punpckhbw %%xmm7, %%xmm4\n\t"
        "pshuflw $0xff, %%xmm1, %%xmm2\n\t"
        "pshuflw $0xff, %%xmm3, %%xmm5\n\t"
        "pshufhw $0xff, %%xmm2, %%xmm2\n\t"
        "pshufhw $0xff, %%xmm5, %%xmm5\n\t"
        "psubw %%xmm0, %%xmm1\n\t"
        "psubw %%xmm4, %%xmm3\n\t"
        "pmullw %%xmm2, %%xmm1\n\t"
        "pmullw %%xmm5, %%xmm3\n\t"
        "psrlw $8, %%xmm1\n\t"
        "psrlw $8, %%xmm3\n\t"
        "paddb %%xmm1, %%xmm0\n\t"
        "paddb %%xmm3, %%xmm4\n\t"
        "packuswb %%xmm4, %%xmm0\n\t"
        "movdqu %%xmm0, (%0)\n\t"
        "addl $16, %1\n\t"
        "addl $16, %0\n\t"
        "subl $4, %2\n\t"
        "jg 1b"
        : "+D"(d), "+S"(s), "+c"(c) :: "memory", "cc");
}
static void salpha(int n) {
    for (int k = 0; k < n; k++)
        for (int y = 0; y < H; y++) salpha_row(dst + y * W, src + y * W, W);
}
/* Huffman decode as zlib / PNG / JPEG do it: a bit buffer, a table, shifts by CL */
static unsigned short htab[512];
static NOINL unsigned huff_run(const unsigned char *in, unsigned len, unsigned char *o) {
    unsigned hold = 0, bits = 0, ip = 0, op = 0;
    while (ip < len) {
        while (bits <= 24 && ip < len) { hold |= (unsigned)in[ip++] << bits; bits += 8; }
        unsigned e = htab[hold & 511], l = e & 15;
        hold >>= l;
        bits -= l;
        if (e & 0x8000) {                               /* a literal */
            o[op++ & 0x1ffff] = (unsigned char)(e >> 4);
        } else {                                        /* extra bits of a length */
            unsigned x = (e >> 4) & 7, v = hold & ((1u << x) - 1);
            hold >>= x;
            bits -= x;
            o[op++ & 0x1ffff] = (unsigned char)(v + l);
        }
    }
    return op;
}
static volatile unsigned uret;
static void huff(int n) {
    for (int k = 0; k < n; k++) uret = huff_run(packed, sizeof packed, unpacked);
}
/* memcpy and memset of many small sizes, as a CRT does them: REP MOVSD/STOSD and the tail with REP MOVSB/STOSB */
static NOINL void rcopy(void *d, const void *s, unsigned len) {
    unsigned c = len >> 2;
    __asm__ volatile("rep movsl\n\tmovl %3, %%ecx\n\tandl $3, %%ecx\n\trep movsb"
                     : "+D"(d), "+S"(s), "+c"(c) : "r"(len) : "memory", "cc");
}
static NOINL void rfill(void *d, unsigned v, unsigned len) {
    unsigned c = len >> 2;
    __asm__ volatile("rep stosl\n\tmovl %2, %%ecx\n\tandl $3, %%ecx\n\trep stosb"
                     : "+D"(d), "+c"(c) : "r"(len), "a"(v) : "memory", "cc");
}
static void memsmall(int n) {
    for (int k = 0; k < n; k++)
        for (int i = 0; i < 4000; i++) {
            unsigned len = 1 + (i * 37) % 67, at = (i * 61) % 4096;
            rcopy(unpacked + at, packed + (at ^ 21), len);
            rfill(unpacked + 8192 + at, 0x20202020u, len);
        }
}
static void memlarge(int n) {
    for (int k = 0; k < n; k++) {
        rcopy(dst, src, sizeof src);
        rfill(dst, k, sizeof dst / 2);
        rcopy((char *)dst + 1, src, sizeof src / 2);   /* misaligned destination */
    }
}
/* strings as Delphi, Borland and MSVC code does them: REPNE SCASB, REPE CMPSB, and a word at a time strlen */
static char strs[64][96];
static NOINL unsigned slen_scas(const char *s) {
    unsigned n;
    __asm__ volatile("cld\n\tmovl $-1, %%ecx\n\txorl %%eax, %%eax\n\trepne scasb\n\tnotl %%ecx\n\tdecl %%ecx"
                     : "=c"(n), "+D"(s) :: "eax", "memory", "cc");
    return n;
}
static NOINL int scmp(const char *a, const char *b, unsigned n) {
    int r;
    __asm__ volatile("xorl %%eax, %%eax\n\trepe cmpsb\n\tje 1f\n\tsbbl %%eax, %%eax\n\torl $1, %%eax\n1:"
                     : "=&a"(r), "+S"(a), "+D"(b), "+c"(n) :: "memory", "cc");
    return r;
}
static NOINL unsigned slen_word(const char *s) {
    const char *p = s;
    while ((uintptr_t)p & 3) if (!*p++) return p - 1 - s;
    for (;;) {
        unsigned v = *(const unsigned *)p;
        unsigned t = ((v + 0x7efefeffu) ^ ~v) & 0x81010100u;
        p += 4;
        if (!t) continue;
        for (int i = -4; i < 0; i++) if (!p[i]) return p + i - s;
    }
}
static void strings(int n) {
    unsigned s = 0;
    for (int k = 0; k < n * 20; k++)
        for (int i = 0; i < 64; i++) {
            s += slen_scas(strs[i]) + slen_word(strs[i]);
            s += scmp(strs[i], strs[(i + 1) & 63], 40);
        }
    uret = s;
}
/* C++ virtual calls: the object's table, this in ECX, a frame and saved registers in each method */
struct obj;
typedef int (__thiscall *method)(struct obj *, int);
struct obj { const method *v; int a, b; };
static NOINL __attribute__((optimize("no-omit-frame-pointer"))) int __thiscall m_add(struct obj *o, int x) { return o->a += x; }
static NOINL __attribute__((optimize("no-omit-frame-pointer"))) int __thiscall m_xor(struct obj *o, int x) { return o->b ^= x + o->a; }
static NOINL __attribute__((optimize("no-omit-frame-pointer"))) int __thiscall m_two(struct obj *o, int x) { return o->v[0](o, x) + o->v[1](o, x >> 1); }
static const method vt[] = {m_add, m_xor, m_two};
static void virt(int n) {
    static struct obj o[16];
    struct obj *volatile p = o;
    int s = 0;
    for (int i = 0; i < 16; i++) o[i].v = vt;
    for (int k = 0; k < n * 100000; k++) {
        struct obj *q = p + (k & 15);
        s += q->v[k % 3](q, k);
    }
    sink = s;
}
/* a byte code machine as script interpreters are: table jump, SETcc, CMOVcc, a stack in memory */
static NOINL int vm_run(const unsigned char *code, int *stack, int n) {
    int sp = 8, acc = 1;
    for (int pc = 0; pc < n; pc++) {
        unsigned op = code[pc];
        switch (op & 15) {
            case 0: stack[sp++ & 63] = acc; break;
            case 1: acc += stack[--sp & 63]; break;
            case 2: acc -= stack[--sp & 63]; break;
            case 3: acc = acc < stack[sp & 63]; break;
            case 4: acc = acc == stack[(sp - 1) & 63]; break;
            case 5: acc = acc > 100 ? 100 : acc; break;
            case 6: if (acc) pc += op >> 6; break;
            case 7: acc *= 3; break;
            case 8: acc = acc < 0 ? -acc : acc; break;
            case 9: acc ^= op << 3; break;
            case 10: acc >>= 1; break;
            case 11: stack[(op >> 4) & 63] = acc; break;
            case 12: acc = stack[(op >> 4) & 63]; break;
            case 13: acc += op >> 4; break;
            case 14: acc = (unsigned)acc / 7; break;
            default: acc &= 0xffff; break;
        }
    }
    return acc;
}
static void vm(int n) {
    static int stack[64];
    int s = 0;
    for (int k = 0; k < n * 40; k++) s += vm_run(packed, stack, 4096);
    sink = s;
}
/* x87 image scaling as old engines do it: FILD, FMUL, FADD, FISTP per value, once with the control word
 * switched around each conversion (truncation) */
static int ipts[3000], iout[3000];
static NOINL void fscale_row(const int *in, int *o, int c, const float *k, const float *add) {
    __asm__ volatile(
        "1:\n\t"
        "fildl (%0)\n\t"
        "fmuls (%3)\n\t"
        "fadds (%4)\n\t"
        "fistpl (%1)\n\t"
        "addl $4, %0\n\t"
        "addl $4, %1\n\t"
        "decl %2\n\t"
        "jnz 1b"
        : "+S"(in), "+D"(o), "+c"(c) : "r"(k), "r"(add) : "memory", "cc");
}
static void fscale(int n) {
    static const float k = 0.625f, add = 0.5f;
    for (int i = 0; i < n * 4; i++) fscale_row(ipts, iout, 3000, &k, &add);
}
/* integer math of game logic: signed division, division by a constant, 64-bit add and multiply */
static void imath(int n) {
    long long acc = 0;
    static volatile int div = 7;
    int s = 1;
    for (int k = 0; k < n * 20000; k++) {
        s += k / div + k % 100 + (k * 1000) / 1024;
        acc += (long long)s * k;
    }
    sink = s + (int)(acc >> 32);
}

/* locks as critical sections, reference counts and interlocked flags use them (Wine, DXVK, C++ runtimes) */
static NOINL void lock_round(volatile int *p) {
    __asm__ volatile(
        "movl $-1, %%eax\n xorl %%ecx, %%ecx\n lock cmpxchgl %%ecx, (%0)\n jne 1f\n"     /* enter */
        "lock incl 4(%0)\n lock decl 4(%0)\n"
        "movl $1, %%eax\n lock xaddl %%eax, 8(%0)\n"
        "movl $1, %%eax\n xchgl %%eax, 12(%0)\n"
        "lock addl $2, 16(%0)\n"
        "1:\n movl $-1, (%0)\n"
        : : "r"(p) : "eax", "ecx", "memory", "cc");
}
static void locks(int n) {
    static volatile int cs[16] __attribute__((aligned(64)));
    cs[0] = -1;
    for (int k = 0; k < n * 20000; k++) lock_round(cs);
    sink = cs[8 / 4] + cs[16 / 4];
}

/* sound mixing as Wine's dsound and FAudio do it (both run emulated): 16 bit to float, volume, mix, clamp, back;
 * and the SSE moves and shuffles of vector maths */
__attribute__((target("sse2"))) static NOINL void mix_sse(short *out_, const short *a, const short *b, int n) {
    static const float k[4] __attribute__((aligned(16))) = { 1 / 32768.f, 1 / 32768.f, 1 / 32768.f, 1 / 32768.f },
        vol[4] __attribute__((aligned(16))) = { 0.7f, 0.5f, 0.7f, 0.5f },
        hi[4] __attribute__((aligned(16))) = { 32767.f, 32767.f, 32767.f, 32767.f };
    for (int i = 0; i + 4 <= n; i += 4)
        __asm__ volatile(
            "movq (%1), %%xmm0\n punpcklwd %%xmm0, %%xmm0\n psrad $16, %%xmm0\n cvtdq2ps %%xmm0, %%xmm0\n mulps %3, %%xmm0\n"
            "movq (%2), %%xmm1\n punpcklwd %%xmm1, %%xmm1\n psrad $16, %%xmm1\n cvtdq2ps %%xmm1, %%xmm1\n mulps %3, %%xmm1\n"
            "mulps %4, %%xmm0\n addps %%xmm1, %%xmm0\n divps %3, %%xmm0\n minps %5, %%xmm0\n"
            "shufps $0xb1, %%xmm0, %%xmm0\n pshufd $0xb1, %%xmm0, %%xmm0\n movhlps %%xmm0, %%xmm2\n movlhps %%xmm2, %%xmm0\n"
            "cvtps2dq %%xmm0, %%xmm0\n packssdw %%xmm0, %%xmm0\n movq %%xmm0, (%0)\n"
            : : "r"(out_ + i), "r"(a + i), "r"(b + i), "m"(k[0]), "m"(vol[0]), "m"(hi[0]) : "xmm0", "xmm1", "xmm2", "memory");
}
__attribute__((target("sse2"))) static NOINL void mix_scalar(short *out_, const short *a, const short *b, int n) {
    for (int i = 0; i < n; i++) {
        float x;
        int r;
        __asm__ volatile("cvtsi2ssl %1, %%xmm0\n mulss %3, %%xmm0\n cvtsi2ssl %2, %%xmm1\n addss %%xmm1, %%xmm0\n"
                         "cvttss2si %%xmm0, %0\n" : "=r"(r), "+m"(*(int[]){ a[i] }), "+m"(*(int[]){ b[i] }) : "m"(*(const float[]){ 0.7f })
                         : "xmm0", "xmm1");
        x = r;
        if (x > 32767) x = 32767;
        out_[i] = x < -32768 ? -32768 : (short)x;
    }
}
static void audio(int n) {
    static short a[4096], b[4096], o[4096];
    for (int i = 0; i < 4096; i++) a[i] = i * 37, b[i] = i * 101;
    for (int k = 0; k < n * 4; k++) { mix_sse(o, a, b, 4096); mix_scalar(o, b, o, 1024); }
    sink = o[5];
}

/* system calls, as timers, events and thread queries make them: two that Wine answers itself, two that ask wineserver */
static void syscalls(int n) {
    HANDLE ev = CreateEventA(NULL, TRUE, FALSE, NULL);
    LARGE_INTEGER q;
    DWORD code;
    for (int k = 0; k < n * 100; k++) {
        QueryPerformanceCounter(&q);
        QueryPerformanceCounter(&q);
        QueryPerformanceCounter(&q);
        QueryPerformanceCounter(&q);
        if (!(k & 7)) { SetEvent(ev); ResetEvent(ev); GetExitCodeThread(GetCurrentThread(), &code); }
    }
    CloseHandle(ev);
}

int main(int argc, char **argv) {
    static const struct { const char *name; void (*f)(int); int n; } t[] = {
        {"blit", blit, 160}, {"mmx", mmx, 80}, {"x87", x87, 4000}, {"sse", sse, 4000}, {"ftol", ftol, 2000}, {"decode", decode, 240}, {"unal", unal, 80}, {"calls", calls, 40}, {"interp", interp, 40},
        {"palpha", palpha, 80}, {"salpha", salpha, 160}, {"huff", huff, 400}, {"memsmall", memsmall, 640}, {"memlarge", memlarge, 200},
        {"strings", strings, 640}, {"virt", virt, 80}, {"vm", vm, 40}, {"fscale", fscale, 400}, {"imath", imath, 400}, {"locks", locks, 200}, {"audio", audio, 100}, {"syscalls", syscalls, 400}};
    for (int i = 0; i < W * H; i++) src[i] = i * 2654435761u;
    for (unsigned i = 0; i < sizeof packed; i++) packed[i] = (i * 2654435761u) >> 13;
    for (int i = 0; i < 3000; i++) pts[i] = (float)((i * 37) % 1000) / 7.0f;
    for (int i = 0; i < 3000; i++) ipts[i] = (i * 7919) % 4096 - 100;
    for (int i = 0; i < 512; i++) htab[i] = (i & 1 ? 0x8000 : 0) | ((i * 181) & 0x7f0) | (3 + (i * 7) % 9);
    for (int i = 0; i < 64; i++) { memset(strs[i], 'a' + i % 3, 8 + (i * 13) % 70); strs[i][5] = 'a' + i % 26; }
    for (unsigned i = 0; i < sizeof t / sizeof *t; i++) {
        if (argc > 1 && strcmp(argv[1], t[i].name)) continue;
        if (argc > 2) {                 /* "name n": run that once, untimed (to count instructions) */
            t[i].f(atoi(argv[2]));
            continue;
        }
        t[i].f(1);                      /* translate first */
        double best = 1e30;
        for (int r = 0; r < 5; r++) {
            double a = now();
            t[i].f(t[i].n / 4 ? t[i].n / 4 : 1);
            double d = now() - a;
            if (d < best) best = d;
        }
        unsigned sum = 0;               /* keeps the stores alive */
        for (int k = 0; k < W * H; k++) sum += dst[k] + unpacked[k & 0x1ffff] + (int)out[k % 3000] + iout[k % 3000];
        printf("%s %.1f\n", t[i].name, best);
        sink = sum;
        fflush(stdout);
    }
    return 0;
}
