// cpu.x87_*, cpu.cvt*, cpu.*call* and seh.unwind: results that compilers of the 1998-2012 games
// (Delphi, MSVC without SSE) rely on. A translator that computes x87 in float or double, ignores
// the rounding mode or saturates on overflow gives other numbers than a PC, and a game's timer or
// animation loop may then never end. Every expectation is what x86 does.
#include "common.h"
#ifdef __i386__
#include <xmmintrin.h>
#endif

#ifdef __i386__
#include <cstring>
#include <cstdint>
#include <cmath>

#define MMX_MUL_HASH 0xdfab0fb6u   // computed on an x86 PC

namespace {

// FPU control word: precision (0 = 24 bit, 2 = 53 bit, 3 = 64 bit) and rounding
// (0 nearest, 1 down, 2 up, 3 toward zero). All exceptions masked.
struct Fpu {
    uint16_t old;
    Fpu(int pc, int rc) {
        __asm__ volatile("fnstcw %0" : "=m"(old));
        uint16_t cw = (uint16_t)(0x007f | (pc << 8) | (rc << 10));
        __asm__ volatile("fldcw %0" :: "m"(cw));
    }
    ~Fpu() { __asm__ volatile("fldcw %0" :: "m"(old)); }
};
static const int PCS[3] = {0, 2, 3};
static const char* pcName(int pc) { return pc == 0 ? "24-bit" : pc == 2 ? "53-bit" : "64-bit"; }

static std::string hex64(uint64_t v) { return fmt("%08x%08x", (unsigned)(v >> 32), (unsigned)v); }

// Sum kept on the FPU stack, operands from float variables: "for i := 1 to n do total := total + x".
__attribute__((noinline)) static double sumLoop(float start, float x, int n) {
    double r;
    __asm__ volatile("flds %2\n\t"
                     "1: fadds %3\n\t"
                     "decl %1\n\t"
                     "jnz 1b\n\t"
                     "fstpl %0"
                     : "=m"(r), "+r"(n) : "m"(start), "m"(x) : "cc", "memory");
    return r;
}
// "while t < limit do t := t + step": returns the number of steps, 100000 = never ends.
__attribute__((noinline)) static int waitLoop(float start, float step, float limit) {
    int n = 0;
    __asm__ volatile("flds %1\n\t"              // limit
                     "flds %2\n\t"              // t
                     "1: fadds %3\n\t"
                     "incl %0\n\t"
                     "cmpl $100000, %0\n\t"
                     "je 2f\n\t"
                     "fcom %%st(1)\n\t"
                     "fnstsw %%ax\n\t"
                     "sahf\n\t"
                     "jb 1b\n\t"
                     "2: fstp %%st(0)\n\t"
                     "fstp %%st(0)"
                     : "+r"(n) : "m"(limit), "m"(start), "m"(step) : "eax", "cc", "memory");
    return n;
}
#define FOP(name, op)                                                                    \
    __attribute__((noinline)) static double name(float a, float b) {                     \
        double r;                                                                        \
        __asm__ volatile("flds %1\n\t" op " %2\n\t" "fstpl %0"                           \
                         : "=m"(r) : "m"(a), "m"(b));                                    \
        return r;                                                                        \
    }
FOP(fmulOp, "fmuls")
FOP(fdivOp, "fdivs")
__attribute__((noinline)) static double fsqrtOp(float a) {
    double r;
    __asm__ volatile("flds %1\n\t" "fsqrt\n\t" "fstpl %0" : "=m"(r) : "m"(a));
    return r;
}
__attribute__((noinline)) static double addSub(float big, float small) {   // (big + small) - big
    double r;
    __asm__ volatile("flds %1\n\t" "fadds %2\n\t" "fsubs %1\n\t" "fstpl %0" : "=m"(r) : "m"(big), "m"(small));
    return r;
}
__attribute__((noinline)) static int64_t roundProduct(float a, float b) {  // Delphi Round(a * b)
    int64_t r;
    __asm__ volatile("flds %1\n\t" "fmuls %2\n\t" "fistpll %0" : "=m"(r) : "m"(a), "m"(b));
    return r;
}
// The same through registers: fld a; fld b; faddp; with the values staying live over a jump.
__attribute__((noinline)) static double regAcross(float a, float b) {
    double r;
    __asm__ volatile("flds %1\n\t"
                     "flds %2\n\t"
                     "jmp 1f\n\t"
                     ".balign 16\n\t"
                     "1: faddp\n\t"
                     "fstpl %0"
                     : "=m"(r) : "m"(a), "m"(b));
    return r;
}

// Appends every wrong value to `out`, so one run shows all of them.
static void x87FloatAt(int pc, std::string& out) {
    volatile float one = 1.0f, big = 16777216.0f, tenth = 0.1f, near1 = 1.0000001f, three = 3.0f,
                   m1 = 16777215.0f, e8 = 1e8f, two = 2.0f, f20 = 16777220.0f, zero = 0.0f;
    double sum, small, prod, div, root, lost, sumR;
    int steps;
    int64_t rnd;
    {
        Fpu f(pc, 0);
        sum = sumLoop(big, one, 100);
        small = sumLoop(zero, tenth, 1000);
        steps = waitLoop(big, one, f20);
        prod = fmulOp(near1, near1);
        div = fdivOp(one, three);
        root = fsqrtOp(two);
        lost = addSub(e8, one);
        rnd = roundProduct(m1, three);
        sumR = regAcross(big, one);
    }
    bool s = pc == 0;
    const struct { const char* name; double got, want; } c[] = {
        {"2^24 + 100 ones", sum, s ? 16777216.0 : 16777316.0},
        {"1000 x 0.1f", small, s ? 99.999046325683594 : 100.00000149011612},
        {"wait loop steps (100000 = never ends)", (double)steps, s ? 100000.0 : 4.0},
        {"1.0000001 squared", prod, s ? 1.000000238418579 : 1.0000002384185933},
        {"1/3", div, s ? (double)(1.0f / 3.0f) : 1.0 / 3.0},
        {"sqrt 2", root, s ? (double)1.41421354f : 1.4142135623730951},
        {"(1e8+1)-1e8", lost, s ? 0.0 : 1.0},
        {"Round(16777215*3)", (double)rnd, s ? 50331644.0 : 50331645.0},
        {"2^24 + 1 in registers", sumR, s ? 16777216.0 : 16777217.0},
    };
    for (const auto& k : c)
        if (k.got != k.want) out += fmt("%s%s %s=%.17g (PC %.17g)", out.empty() ? "" : "; ", pcName(pc), k.name, k.got, k.want);
}
// The usual settings: 53 bit (C runtimes), 64 bit (Delphi, C++ Builder).
static Result x87Float() {
    std::string bad;
    x87FloatAt(2, bad);
    x87FloatAt(3, bad);
    if (!bad.empty()) return res(ST_FAIL, "%s", bad.c_str());
    return res(ST_PASS, "float operands keep the precision the program asked for");
}
// 24 bit: what Direct3D 9 sets for a game that does not ask to keep the FPU.
static Result x87Float24() {
    std::string bad;
    x87FloatAt(0, bad);
    if (!bad.empty()) return res(ST_FAIL, "%s", bad.c_str());
    return res(ST_PASS, "24-bit precision rounds to float");
}

// FIST/FISTP and FRNDINT follow the rounding field; a value that does not fit gives the
// "integer indefinite" (only the sign bit set), never the largest number.
static double roundBy(double v, int rc) {
    if (v != v) return v;
    double f = floor(v), c = ceil(v);
    if (f == v) return v;
    switch (rc) {
        case 1: return f;
        case 2: return c;
        case 3: return v < 0 ? c : f;
    }
    double df = v - f, dc = c - v;
    if (df != dc) return df < dc ? f : c;
    return fmod(f, 2.0) == 0 ? f : c;
}
static int64_t expectInt(double v, int rc, int size) {
    double r = roundBy(v, rc);
    double lim = size == 2 ? 32768.0 : size == 4 ? 2147483648.0 : 9223372036854775808.0;
    int64_t ind = size == 2 ? -32768 : size == 4 ? INT32_MIN : INT64_MIN;
    if (r != r || r >= lim || r < -lim) return ind;
    return (int64_t)r;
}
__attribute__((noinline)) static void fistAll(const double* v, int16_t* w, int32_t* d, int64_t* q, double* rn) {
    __asm__ volatile("fldl (%0)\n\t" "fistps (%1)\n\t" "fstp %%st(0)\n\t"
                     "fldl (%0)\n\t" "fistpl (%2)\n\t"
                     "fldl (%0)\n\t" "fistpll (%3)\n\t"
                     "fldl (%0)\n\t" "frndint\n\t" "fstpl (%4)"
                     :: "r"(v), "r"(w), "r"(d), "r"(q), "r"(rn) : "memory");
}
__attribute__((noinline)) static void fistFloat(const float* v, int32_t* d, int64_t* q) {
    __asm__ volatile("flds (%0)\n\t" "fistl (%1)\n\t" "fistpll (%2)" :: "r"(v), "r"(d), "r"(q) : "memory");
}
// Delphi Trunc and C casts: change the rounding field, convert, restore.
__attribute__((noinline)) static int64_t truncCw(const double* v) {
    uint16_t cw, cwz;
    int64_t r;
    __asm__ volatile("fldl (%3)\n\t" "fnstcw %1\n\t" "movw %1, %%ax\n\t" "orw $0x0c00, %%ax\n\t"
                     "movw %%ax, %2\n\t" "fldcw %2\n\t" "fistpll %0\n\t" "fldcw %1"
                     : "=m"(r), "=m"(cw), "=m"(cwz) : "r"(v) : "eax", "memory");
    return r;
}
static const double VALUES[] = {0.5, 1.5, 2.5, -0.5, -1.5, -2.5, 1.25, -1.75, 32767.5, -32768.5, 40000.0,
                                2147483646.5, 2147483647.5, -2147483648.5, 3000000000.0, -3000000000.0,
                                4294967299.0, 9007199254740993.0, 1e19, -1e19, 0.0, INFINITY, -INFINITY, NAN};
static Result x87Int() {
    for (int rc = 0; rc < 4; rc++) {
        Fpu f(3, rc);
        for (double v : VALUES) {
            int16_t w; int32_t d; int64_t q; double rn;
            fistAll(&v, &w, &d, &q, &rn);
            int16_t ew = (int16_t)expectInt(v, rc, 2);
            int32_t ed = (int32_t)expectInt(v, rc, 4);
            int64_t eq = expectInt(v, rc, 8);
            if (w != ew || d != ed || q != eq)
                return res(ST_FAIL, "FIST of %g, rounding %d: %d %d %s, a PC gives %d %d %s", v, rc, w, (int)d,
                           hex64((uint64_t)q).c_str(), ew, (int)ed, hex64((uint64_t)eq).c_str());
            double ern = (v != v || v - v != 0) ? v : roundBy(v, rc);
            if (v == v && rn != ern) return res(ST_FAIL, "FRNDINT of %g, rounding %d = %.17g, a PC gives %.17g", v, rc, rn, ern);
            float fv = (float)v;
            fistFloat(&fv, &d, &q);
            ed = (int32_t)expectInt(fv, rc, 4);
            eq = expectInt(fv, rc, 8);
            if (d != ed || q != eq)
                return res(ST_FAIL, "FIST of float %g, rounding %d: %d %s, a PC gives %d %s", fv, rc, (int)d,
                           hex64((uint64_t)q).c_str(), (int)ed, hex64((uint64_t)eq).c_str());
            if (rc == 0) {
                int64_t t = truncCw(&v), et = expectInt(v, 3, 8);
                if (t != et) return res(ST_FAIL, "Trunc(%g) with FLDCW = %s, a PC gives %s", v, hex64((uint64_t)t).c_str(), hex64((uint64_t)et).c_str());
            }
        }
    }
    return res(ST_PASS, "FIST/FRNDINT follow the rounding mode, overflow gives the indefinite value");
}

// Arithmetic results stored to float follow the rounding field too (interval code, some 3D math).
static Result x87RoundArith() {
    volatile float a = 1.0f, tiny = 1e-10f;
    float up, down;
    {
        Fpu f(3, 2);
        __asm__ volatile("flds %1\n\t" "fadds %2\n\t" "fstps %0" : "=m"(up) : "m"(a), "m"(tiny));
    }
    {
        Fpu f(3, 1);
        __asm__ volatile("flds %1\n\t" "fsubs %2\n\t" "fstps %0" : "=m"(down) : "m"(a), "m"(tiny));
    }
    if (up == 1.0f || down == 1.0f) return res(ST_WARN, "rounding mode ignored for float results: 1+tiny rounded up = %.9g, 1-tiny rounded down = %.9g", up, down);
    return res(ST_PASS, "float results follow the rounding mode");
}

__attribute__((target("sse2"))) static Result cvt() {
    static const double v[] = {2.5, 3.5, -2.5, 1e10, -1e10, 2147483647.6, NAN, INFINITY};
    for (double x : v) {
        for (int rc = 0; rc < 4; rc++) {
            uint32_t mx = 0x1f80 | (rc << 13), old;
            float fx = (float)x;
            int32_t a, b, c, d;
            __asm__ volatile("stmxcsr %4\n\t" "ldmxcsr %5\n\t"
                             "cvtsd2si %6, %0\n\t" "cvttsd2si %6, %1\n\t"
                             "cvtss2si %7, %2\n\t" "cvttss2si %7, %3\n\t"
                             "ldmxcsr %4"
                             : "=&r"(a), "=&r"(b), "=&r"(c), "=&r"(d), "=m"(old)
                             : "m"(mx), "m"(x), "m"(fx));
            int32_t ea = (int32_t)expectInt(x, rc, 4), eb = (int32_t)expectInt(x, 3, 4);
            int32_t ec = (int32_t)expectInt(fx, rc, 4), ed = (int32_t)expectInt(fx, 3, 4);
            if (a != ea || b != eb || c != ec || d != ed)
                return res(ST_FAIL, "%g, MXCSR rounding %d: cvtsd2si %d cvttsd2si %d cvtss2si %d cvttss2si %d, a PC gives %d %d %d %d",
                           x, rc, (int)a, (int)b, (int)c, (int)d, (int)ea, (int)eb, (int)ec, (int)ed);
        }
    }
    // Packed forms (audio mixers and blitters).
    float in[4] = {2.5f, -3e9f, 3e9f, NAN};
    int32_t out[4], trunc[4];
    __asm__ volatile("movups %2, %%xmm0\n\t" "cvtps2dq %%xmm0, %%xmm1\n\t" "cvttps2dq %%xmm0, %%xmm2\n\t"
                     "movups %%xmm1, %0\n\t" "movups %%xmm2, %1"
                     : "=m"(out), "=m"(trunc) : "m"(in) : "xmm0", "xmm1", "xmm2");
    for (int i = 0; i < 4; i++) {
        int32_t e = (int32_t)expectInt(in[i], 0, 4);
        if (out[i] != e || trunc[i] != e) return res(ST_FAIL, "packed convert of %g: %d / %d, a PC gives %d", in[i], (int)out[i], (int)trunc[i], (int)e);
    }
    return res(ST_PASS, "SSE conversions match");
}

#define COMPARE(name, load)                                                                        \
    __attribute__((noinline)) static uint32_t name(double a, double b) {                            \
        float fa = (float)a, fb = (float)b;                                                         \
        uint32_t sw, fl;                                                                            \
        (void)fa; (void)fb;                                                                         \
        load                                                                                        \
        return (sw & 0x4500) | (fl & 0x45) << 16;                                                   \
    }
COMPARE(cmpDouble, __asm__ volatile("fldl %3\n\t" "fldl %2\n\t" "fcom %%st(1)\n\t" "fnstsw %%ax\n\t" "movl %%eax, %0\n\t"
                                    "sahf\n\t" "lahf\n\t" "movzbl %%ah, %1\n\t" "fstp %%st(0)\n\t" "fstp %%st(0)"
                                    : "=&r"(sw), "=r"(fl) : "m"(a), "m"(b) : "eax", "cc");)
COMPARE(cmpFloat, __asm__ volatile("flds %2\n\t" "fcomps %3\n\t" "fnstsw %%ax\n\t" "movl %%eax, %0\n\t"
                                   "sahf\n\t" "lahf\n\t" "movzbl %%ah, %1"
                                   : "=&r"(sw), "=r"(fl) : "m"(fa), "m"(fb) : "eax", "cc");)
COMPARE(cmpPP, __asm__ volatile("flds %3\n\t" "flds %2\n\t" "fcompp\n\t" "fnstsw %%ax\n\t" "movl %%eax, %0\n\t"
                                "sahf\n\t" "lahf\n\t" "movzbl %%ah, %1"
                                : "=&r"(sw), "=r"(fl) : "m"(fa), "m"(fb) : "eax", "cc");)
__attribute__((noinline)) static uint32_t cmpI(double a, double b) {
    uint32_t fl;
    __asm__ volatile("fldl %2\n\t" "fldl %1\n\t" "fucomi %%st(1)\n\t" "lahf\n\t" "movzbl %%ah, %0\n\t"
                     "fstp %%st(0)\n\t" "fstp %%st(0)"
                     : "=r"(fl) : "m"(a), "m"(b) : "eax", "cc");
    return fl & 0x45;
}
static Result x87Compare() {
    static const double p[][2] = {{1, 2}, {2, 1}, {1, 1}, {NAN, 1}, {1, NAN}, {INFINITY, INFINITY}, {-0.0, 0.0}, {-1, 1}};
    for (auto& q : p) {
        double a = q[0], b = q[1];
        uint32_t f = (a != a || b != b) ? 0x45 : a < b ? 0x01 : a == b ? 0x40 : 0;   // ZF PF CF
        uint32_t want = (f << 8) | (f << 16);
        uint32_t d = cmpDouble(a, b), s = cmpFloat(a, b), pp = cmpPP(a, b), i = cmpI(a, b);
        if (d != want || s != want || pp != want || i != f)
            return res(ST_FAIL, "compare %g with %g: fcom %06x fcomps %06x fcompp %06x fucomi %02x, a PC gives %06x/%02x",
                       a, b, d, s, pp, i, want, f);
    }
    return res(ST_PASS, "FCOM/FCOMPP/FUCOMI flags match, NaN included");
}

static void randomFill(void* p, size_t n, uint64_t seed) {
    uint8_t* b = (uint8_t*)p;
    for (size_t i = 0; i < n; i++) { seed = seed * 6364136223846793005ull + 1442695040888963407ull; b[i] = seed >> 56; }
}
// Delphi's Move: the first and last 8 bytes are loaded into the FPU, a loop copies the rest
// with FILD/FISTP, then the two saved values are stored.
__attribute__((noinline)) static void delphiMove(const uint8_t* s, uint8_t* d, int n) {
    int i = 16 - n;
    const uint8_t* se = s + n - 8;
    uint8_t* de = d + n - 8;
    __asm__ volatile("fildll (%3)\n\t"               // the last 8 bytes
                     "fildll (%2)\n\t"               // the first 8
                     "cmpl $0, %0\n\t"
                     "jns 2f\n\t"
                     ".balign 16\n\t"
                     "1: fildll (%3,%0)\n\t"
                     "fistpll (%4,%0)\n\t"
                     "addl $8, %0\n\t"
                     "js 1b\n\t"
                     "2: fistpll (%1)\n\t"
                     "fistpll (%4)"
                     : "+r"(i), "+r"(d), "+r"(s), "+r"(se), "+r"(de) :: "memory", "cc");
}
__attribute__((noinline)) static void keepSix(const uint64_t* s, uint64_t* d) {
    __asm__ volatile("fildll 0(%0)\n\t" "fildll 8(%0)\n\t" "fildll 16(%0)\n\t"
                     "fildll 24(%0)\n\t" "fildll 32(%0)\n\t" "fildll 40(%0)\n\t"
                     "call 1f\n\t"
                     "jmp 2f\n\t"
                     "1: ret\n\t"
                     ".balign 16\n\t"
                     "2: fxch %%st(5)\n\t" "fxch %%st(5)\n\t"
                     "fistpll 40(%1)\n\t" "fistpll 32(%1)\n\t" "fistpll 24(%1)\n\t"
                     "fistpll 16(%1)\n\t" "fistpll 8(%1)\n\t" "fistpll 0(%1)"
                     :: "r"(s), "r"(d) : "memory", "cc");
}
static Result x87Move() {
    static uint8_t src[256], dst[256 + 16];
    for (int i = 0; i < 3; i++) {
        Fpu f(PCS[i], 0);
        for (int n = 16; n <= 256; n += 8) {
            randomFill(src, sizeof src, n * 31 + i);
            memset(dst, 0xaa, sizeof dst);
            delphiMove(src, dst, n);
            // The two saved values: first qword of the block goes to the start, last to the end.
            if (memcmp(dst, src, n) || dst[n] != 0xaa) {
                int k = 0;
                while (k < n && dst[k] == src[k]) k++;
                return res(ST_FAIL, "%s precision: FILD/FISTP block copy of %d bytes differs at byte %d (%02x, source %02x)",
                           pcName(PCS[i]), n, k, dst[k], src[k]);
            }
        }
        uint64_t s[6], d[6];
        for (int r = 0; r < 100; r++) {
            randomFill(s, sizeof s, r * 77 + 5);
            keepSix(s, d);
            for (int k = 0; k < 6; k++)
                if (s[k] != d[k]) return res(ST_FAIL, "%s precision: a 64-bit value kept in the FPU over a call changed %s -> %s",
                                             pcName(PCS[i]), hex64(s[k]).c_str(), hex64(d[k]).c_str());
        }
    }
    return res(ST_PASS, "64-bit copies through the FPU are exact, also over loops and calls");
}

// 80-bit load and store keep any bit pattern.
__attribute__((noinline)) static void copyT(const uint8_t* s, uint8_t* d) {
    __asm__ volatile("fldt (%0)\n\t" "fstpt (%1)" :: "r"(s), "r"(d) : "memory");
}
__attribute__((noinline)) static void copyT2(const uint8_t* s, uint8_t* d) {   // two values live over a jump
    __asm__ volatile("fldt (%0)\n\t" "fldt 10(%0)\n\t" "jmp 1f\n\t" ".balign 16\n\t"
                     "1: fstpt 10(%1)\n\t" "fstpt (%1)"
                     :: "r"(s), "r"(d) : "memory");
}
static Result x87Tbyte() {
    static uint8_t s[20], d[20];
    for (int r = 0; r < 2000; r++) {
        randomFill(s, sizeof s, r * 13 + 1);
        if (r % 3 == 0) { s[9] = 0x3f; s[8] = 0xff; s[7] |= 0x80; s[19] = 0x40; s[18] = 0x3e; s[17] |= 0x80; }  // normal numbers, 64 bits
        memset(d, 0, sizeof d);
        copyT(s, d);
        if (memcmp(s, d, 10)) return res(ST_FAIL, "FLD/FSTP tbyte changed %02x%02x:%s -> %02x%02x:%s", s[9], s[8], hex64(*(uint64_t*)s).c_str(),
                                         d[9], d[8], hex64(*(uint64_t*)d).c_str());
        memset(d, 0, sizeof d);
        copyT2(s, d);
        if (memcmp(s, d, 20)) return res(ST_FAIL, "two tbyte values over a jump changed (%02x%02x:%s -> %02x%02x:%s)", s[9], s[8],
                                         hex64(*(uint64_t*)s).c_str(), d[9], d[8], hex64(*(uint64_t*)d).c_str());
    }
    return res(ST_PASS, "80-bit values copied bit for bit");
}

// Flags that travel over CALL and RET (hand-written runtime routines, Delphi's assembler helpers).
static Result flagsCall() {
    uint32_t r[6] = {0};
    for (int i = 0; i < 100; i++) {
        __asm__ volatile(
            "xorl %%eax, %%eax\n\t"
            "stc\n\t"
            "call 1f\n\t"                       // carry into a function
            "movl %%eax, 0(%0)\n\t"
            "movl $3, %%ecx\n\t"
            "call 2f\n\t"                       // less-than out of a function
            "setl 4(%0)\n\t"
            "movl $9, %%ecx\n\t"
            "call 2f\n\t"
            "setg 5(%0)\n\t"
            "movl $0x7fffffff, %%eax\n\t"
            "call 3f\n\t"                       // overflow and sign out of a function
            "seto 6(%0)\n\t"
            "sets 7(%0)\n\t"
            "call 4f\n\t"                       // carry out, through a tail jump
            "sbbl %%eax, %%eax\n\t"
            "movl %%eax, 8(%0)\n\t"
            "movl $5, %%ecx\n\t"
            "cmpl $5, %%ecx\n\t"
            "call 5f\n\t"                       // flags through a function that does not touch them
            "sete 12(%0)\n\t"
            "movl $1, %%eax\n\t"
            "shrl $1, %%eax\n\t"
            "movl $6f, %%edx\n\t"
            "jmp *%%edx\n\t"                    // and over an indirect jump
            "6: adcl $10, %%eax\n\t"
            "movl %%eax, 16(%0)\n\t"
            "jmp 9f\n\t"
            "1: adcl $0, %%eax\n\t" "ret\n\t"
            "2: cmpl $5, %%ecx\n\t" "ret\n\t"
            "3: addl $1, %%eax\n\t" "ret\n\t"
            "4: movl $1, %%eax\n\t" "addl $-1, %%eax\n\t" "jmp 5f\n\t"
            "5: ret\n\t"
            "9:"
            :: "r"(r) : "eax", "ecx", "edx", "memory", "cc");
        const uint8_t* b = (const uint8_t*)r;
        if (r[0] != 1 || b[4] != 1 || b[5] != 1 || b[6] != 1 || b[7] != 1 || r[2] != 0xffffffff || b[12] != 1 || r[4] != 11)
            return res(ST_FAIL, "flags lost: adc=%u setl=%d setg=%d seto=%d sets=%d sbb=%08x sete=%d adc2=%u (want 1 1 1 1 1 ffffffff 1 11)",
                       r[0], b[4], b[5], b[6], b[7], r[2], b[12], r[4]);
    }
    return res(ST_PASS, "flags survive call, return and jumps");
}

// Return addresses used as data: CALL/POP, PUSH/RET, a callee that changes where it returns.
static Result retTricks() {
    uint32_t sum = 0;
    for (int i = 0; i < 1000; i++) {
        uint32_t got;
        __asm__ volatile(
            "xorl %%eax, %%eax\n\t"
            "call 1f\n\t"
            "1: popl %%edx\n\t"                  // call/pop
            "pushl $2f\n\t"
            "ret\n\t"                            // push/ret
            "2: addl $1, %%eax\n\t"
            "call 3f\n\t"
            "addl $100, %%eax\n\t"               // skipped by the callee
            "4: addl $10, %%eax\n\t"
            "call 5f\n\t"
            "6: addl $1000, %%eax\n\t"
            "jmp 9f\n\t"
            "3: movl $4b, (%%esp)\n\t" "ret\n\t"
            "5: popl %%edx\n\t" "jmp *%%edx\n\t"  // return without RET
            "9: movl %%eax, %0\n\t"
            : "=r"(got) :: "eax", "edx", "memory", "cc");
        sum += got;
    }
    if (sum != 1011000) return res(ST_FAIL, "sum %u, expected 1011000", sum);
    return res(ST_PASS, "changed and faked return addresses work");
}

// An exception many calls deep, handled far up: the handler cuts the stack back, as Delphi's and
// MSVC's unwinding do. Returns after it must still go to the right place.
__attribute__((naked)) static void deep() {   // EAX = depth, faults at the bottom
    __asm__("1: decl %eax\n\t"
            "jz 2f\n\t"
            "pushl %eax\n\t"
            "call 1b\n\t"
            "popl %eax\n\t"
            "ret\n\t"
            "2: ud2\n\t"
            "ret");
}
static uint32_t g_resumeEip, g_resumeEsp, g_resumeEbp;
static volatile int g_caught;
static LONG CALLBACK unwinder(EXCEPTION_POINTERS* e) {
    if (e->ExceptionRecord->ExceptionCode != EXCEPTION_ILLEGAL_INSTRUCTION) return EXCEPTION_CONTINUE_SEARCH;
    g_caught++;
    e->ContextRecord->Eip = g_resumeEip;
    e->ContextRecord->Esp = g_resumeEsp;
    e->ContextRecord->Ebp = g_resumeEbp;
    return EXCEPTION_CONTINUE_EXECUTION;
}
__attribute__((noinline)) static int leaf(int x) { __asm__ volatile(""); return x + 1; }
__attribute__((noinline)) static int mid(int x) { return leaf(x) + leaf(x + 1); }
static Result unwind() {
    g_caught = 0;
    PVOID h = AddVectoredExceptionHandler(1, unwinder);
    int bad = 0;
    for (int i = 0; i < 300 && !bad; i++) {
        __asm__ volatile("movl $3f, %0\n\t"
                         "movl %%esp, %1\n\t"
                         "movl %%ebp, %2\n\t"
                         "movl $40, %%eax\n\t"
                         "call *%3\n\t"
                         "3:"
                         : "=m"(g_resumeEip), "=m"(g_resumeEsp), "=m"(g_resumeEbp)
                         : "r"(deep) : "eax", "ecx", "edx", "memory", "cc");
        if (mid(i) != 2 * i + 3) bad = 1;
    }
    RemoveVectoredExceptionHandler(h);
    if (bad || g_caught != 300) return res(ST_FAIL, "%d of 300 exceptions, returns afterwards %s", g_caught, bad ? "wrong" : "ok");
    return res(ST_PASS, "300 exceptions from 40 calls deep, returns intact");
}

// REP string instructions on overlapping regions copy element by element: decompressors use a
// short distance to repeat a pattern, forwards and (STD) backwards.
static void repMove(uint8_t* d, const uint8_t* s, uint32_t n, int width, bool down) {
    if (down) {
        d += (n - 1) * width; s += (n - 1) * width;
        if (width == 1) __asm__ volatile("std; rep movsb; cld" : "+D"(d), "+S"(s), "+c"(n) :: "memory");
        else if (width == 2) __asm__ volatile("std; rep movsw; cld" : "+D"(d), "+S"(s), "+c"(n) :: "memory");
        else __asm__ volatile("std; rep movsl; cld" : "+D"(d), "+S"(s), "+c"(n) :: "memory");
    } else {
        if (width == 1) __asm__ volatile("rep movsb" : "+D"(d), "+S"(s), "+c"(n) :: "memory");
        else if (width == 2) __asm__ volatile("rep movsw" : "+D"(d), "+S"(s), "+c"(n) :: "memory");
        else __asm__ volatile("rep movsl" : "+D"(d), "+S"(s), "+c"(n) :: "memory");
    }
}
// The same, one element at a time in C: what the processor has to produce.
static void slowMove(uint8_t* d, const uint8_t* s, uint32_t n, int width, bool down) {
    for (uint32_t k = 0; k < n; k++) {
        uint32_t i = down ? n - 1 - k : k;
        uint8_t t[4];
        for (int b = 0; b < width; b++) t[b] = ((volatile const uint8_t*)s)[i * width + b];
        for (int b = 0; b < width; b++) ((volatile uint8_t*)d)[i * width + b] = t[b];
    }
}
static Result repOverlap() {
    static uint8_t a[1024], b[1024];
    static const uint32_t counts[] = {0, 1, 2, 3, 7, 16, 17, 63, 200};
    int cases = 0;
    for (int width = 1; width <= 4; width *= 2)
        for (int down = 0; down < 2; down++)
            for (int off = -17; off <= 17; off++)
                for (uint32_t c : counts) {
                    for (int i = 0; i < 1024; i++) a[i] = b[i] = (uint8_t)(i * 31 + 7);
                    if (c) {
                        repMove(a + 100 + off, a + 100, c, width, down);
                        slowMove(b + 100 + off, b + 100, c, width, down);
                    }
                    cases++;
                    if (memcmp(a, b, sizeof a))
                        return res(ST_FAIL, "rep movs%c %s, count %u, destination %+d: wrong bytes", width == 1 ? 'b' : width == 2 ? 'w' : 'd', down ? "backwards" : "forwards", c, off);
                }
    // REP STOS and REPE CMPS / REPNE SCAS leave ECX, ESI/EDI and the flags of the last element.
    for (int i = 0; i < 1024; i++) a[i] = b[i] = (uint8_t)(i >> 3);
    b[300] ^= 1;
    uint32_t n = 1000; const uint8_t* si = a; const uint8_t* di = b; uint8_t below;
    __asm__ volatile("repe cmpsb; setb %3" : "+S"(si), "+D"(di), "+c"(n), "=q"(below) :: "memory", "cc");
    uint32_t n2 = 1000; const uint8_t* di2 = a; uint8_t found;
    __asm__ volatile("repne scasb; sete %2" : "+D"(di2), "+c"(n2), "=q"(found) : "a"(100) : "memory", "cc");
    if (si - a != 301 || n != 699 || below != (a[300] < b[300]) || di2 - a != 801 || n2 != 199 || !found)
        return res(ST_FAIL, "repe cmpsb stopped at %d (ecx %u, below %d), repne scasb at %d (ecx %u, found %d)", (int)(si - a), n, below, (int)(di2 - a), n2, found);
    return res(ST_PASS, "%d overlapping copies and the compare/scan registers as on a PC", cases);
}

// MMX pixel arithmetic of software blitters (alpha blend, add/sub with saturation).
static uint8_t clamp8(int v) { return v < 0 ? 0 : v > 255 ? 255 : (uint8_t)v; }
__attribute__((target("mmx,sse"))) static Result mmxBlit() {
    static uint8_t s[4096], d[4096], add[4096], sub[4096], blend[4096], mul[4096], avg[4096];
    for (int i = 0; i < 4096; i++) { s[i] = (uint8_t)((i * 2654435761u) >> 11); d[i] = (uint8_t)((i * 40503u) >> 5); }
    const int alpha = 77;
    __m64 zero = _mm_setzero_si64(), wa = _mm_set1_pi16(alpha);
    for (int i = 0; i < 4096; i += 8) {
        __m64 ms = *(__m64*)(s + i), md = *(__m64*)(d + i);
        *(__m64*)(add + i) = _mm_adds_pu8(ms, md);
        *(__m64*)(sub + i) = _mm_subs_pu8(ms, md);
        *(__m64*)(avg + i) = _mm_avg_pu8(ms, md);
        __m64 lo = _mm_unpacklo_pi8(md, zero), hi = _mm_unpackhi_pi8(md, zero);
        __m64 dlo = _mm_sub_pi16(_mm_unpacklo_pi8(ms, zero), lo), dhi = _mm_sub_pi16(_mm_unpackhi_pi8(ms, zero), hi);
        lo = _mm_add_pi16(lo, _mm_srai_pi16(_mm_mullo_pi16(dlo, wa), 8));
        hi = _mm_add_pi16(hi, _mm_srai_pi16(_mm_mullo_pi16(dhi, wa), 8));
        *(__m64*)(blend + i) = _mm_packs_pu16(lo, hi);
        __m64 ml = _mm_mulhi_pi16(_mm_unpacklo_pi8(ms, md), _mm_unpacklo_pi8(md, ms));
        __m64 mh = _mm_madd_pi16(_mm_unpackhi_pi8(ms, zero), _mm_unpackhi_pi8(md, zero));
        *(__m64*)(mul + i) = _mm_packs_pu16(ml, _mm_packs_pi32(mh, mh));
    }
    _mm_empty();
    for (int i = 0; i < 4096; i++) {
        int x = s[i], y = d[i];
        const char* what = NULL;
        if (add[i] != clamp8(x + y)) what = "paddusb";
        else if (sub[i] != clamp8(x - y)) what = "psubusb";
        else if (avg[i] != (x + y + 1) / 2) what = "pavgb";
        else if (blend[i] != clamp8(y + (int)(int16_t)(uint16_t)((x - y) * alpha) / 256 - ((int16_t)(uint16_t)((x - y) * alpha) % 256 < 0))) what = "alpha blend";
        if (what) return res(ST_FAIL, "%s of %d and %d is wrong", what, x, y);
    }
    uint32_t h = 2166136261u;           // the multiply results, against the value a PC computes
    for (int i = 0; i < 4096; i++) h = (h ^ mul[i]) * 16777619u;
    // The x87 stack must be usable again after EMMS.
    volatile float one = 1.0f, two = 2.0f;
    if (one + two != 3.0f) return res(ST_FAIL, "float math wrong after EMMS");
    if (h != MMX_MUL_HASH) return res(ST_FAIL, "pmulhw/pmaddwd/pack results differ (hash %08x)", h);
    return res(ST_PASS, "saturation, average, blend and multiply as on a PC");
}

}  // namespace

void registerX87Tests() {
    addTest("cpu.x87_float", "Delphi and old C++ games: float math at 53/64-bit precision", 20000, x87Float);
    addTest("cpu.x87_float24", "games under Direct3D 9 without FPU_PRESERVE", 20000, x87Float24);
    addTest("cpu.x87_int", "Round/Trunc and float to int casts", 20000, x87Int);
    addTest("cpu.x87_round_arith", "code that sets the rounding mode", 10000, x87RoundArith);
    addTest("cpu.x87_compare", "branches on float compares", 10000, x87Compare);
    addTest("cpu.x87_move", "Delphi Move, memcpy through the FPU", 20000, x87Move);
    addTest("cpu.x87_tbyte", "Extended variables", 20000, x87Tbyte);
    addTest("cpu.cvt", "SSE float to int", 10000, cvt);
    addTest("cpu.flags_call", "assembler runtime routines", 10000, flagsCall);
    addTest("cpu.ret_tricks", "packers, script engines", 10000, retTricks);
    addTest("cpu.rep_overlap", "LZ decompressors", 20000, repOverlap);
    addTest("cpu.mmx_blit", "software blitters and fades", 20000, mmxBlit);
    addTest("seh.unwind_deep", "exceptions used for control flow", 20000, unwind);
}

#else
void registerX87Tests() {}
#endif
