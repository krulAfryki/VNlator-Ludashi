/* x87 behaviour as compiled programs meet it: control words (precision, rounding, unmasked exceptions as Delphi's
 * 0x1332), FIST/FRNDINT, FXCH, compares, stack over- and underflow, FNSAVE/FRSTOR, FPREM, FXAM, 80-bit load/store,
 * MMX and EMMS. Prints "section/case values"; compare with the same exe on an x86 PC (fixed.py). */
#include <windows.h>
#include <stdio.h>
#include <string.h>
#include <stdint.h>

typedef unsigned long long u64;
typedef struct { uint8_t b[10]; } Ext;

#define A(...) __asm__ volatile(__VA_ARGS__)
static void setcw(uint16_t cw) { A("fninit\n fldcw %0" :: "m"(cw)); }
static void fld_d(double *p) { A("fldl %0" :: "m"(*p)); }
static u64 bits(double d) { u64 v; memcpy(&v, &d, 8); return v; }
static double dbl(u64 v) { double d; memcpy(&d, &v, 8); return d; }
static void pext(const char *n, const Ext *e) { printf("%s ", n); for (int i = 9; i >= 0; i--) printf("%02x", e->b[i]); printf("\n"); }

static const u64 vals[] = {
    0x3fe0000000000000ull /* .5 */, 0x3ff8000000000000ull /* 1.5 */, 0x4004000000000000ull /* 2.5 */,
    0xbfe0000000000000ull, 0xbff8000000000000ull, 0xc004000000000000ull, 0x3ff0000000000000ull, 0x0000000000000000ull,
    0x8000000000000000ull, 0x40dfffc000000000ull /* 32767 */, 0x40e0000000000000ull /* 32768 */, 0xc0e0002000000000ull,
    0x41dfffffffc00000ull /* 2^31-1 */, 0x41e0000000000000ull /* 2^31 */, 0xc1e0000000200000ull,
    0x43dfffffffffffffull, 0x43e0000000000000ull /* 2^63 */, 0x7ff0000000000000ull, 0xfff8000000000000ull,
    0x7ff8000000000001ull, 0x3fdfffffffffffffull, 0x4330000000000001ull, 0x3ff0000010000000ull, 0x400921fb54442d18ull };
#define NV (int)(sizeof vals / 8)

static void rounding(void)
{
    for (int pc = 0; pc < 4; pc++) {
        if (pc == 1) continue;                                   /* reserved */
        for (int rc = 0; rc < 4; rc++) {
            uint16_t cw = 0x007f | pc << 8 | rc << 10, back = 0;
            for (int i = 0; i < NV; i++) {
                double v = dbl(vals[i]); short s; int l; long long q; double r, m; float f;
                setcw(cw); fld_d(&v); A("fists %0" : "=m"(s)); A("fistl %0" : "=m"(l)); A("fistpll %0" : "=m"(q));
                fld_d(&v); A("frndint\n fstpl %0" : "=m"(r));
                fld_d(&v); A("fsts %0" : "=m"(f)); A("fstpl %0" : "=m"(m));
                A("fstcw %0" : "=m"(back));
                unsigned fb; memcpy(&fb, &f, 4);
                printf("round/pc%d rc%d v%d %04x %08x %016llx %016llx %08x %016llx cw=%04x\n", pc, rc, i, (uint16_t)s, l, q, bits(r), fb, bits(m), back);
            }
            /* arithmetic in this mode, stored as double and float */
            static const double n[] = { 1, 2, 10, -1, 7 }, d[] = { 3, 3, 7, 3, 9 };
            for (int i = 0; i < 5; i++) {
                double a = n[i], b = d[i], q, s2, p, sm; float fq, fs;
                setcw(cw);
                fld_d(&a); A("fdivl %0" :: "m"(b)); A("fsts %0" : "=m"(fq)); A("fstpl %0" : "=m"(q));
                fld_d(&a); A("fsqrt\n fstl %1\n fabs\n fsqrt\n fstps %0" : "=m"(fs), "=m"(s2));
                fld_d(&a); A("fldl %1\n fmulp %%st,%%st(1)\n fstpl %0" : "=m"(p) : "m"(q));
                fld_d(&a); A("faddl %1\n fsubl %2\n fstpl %0" : "=m"(sm) : "m"(q), "m"(b));
                unsigned x, y; memcpy(&x, &fq, 4); memcpy(&y, &fs, 4);
                printf("arith/pc%d rc%d %d div %016llx %08x sqrt %016llx %08x mul %016llx addsub %016llx\n", pc, rc, i, bits(q), x, bits(s2), y, bits(p), bits(sm));
            }
        }
    }
}

static void fxch_chains(void)
{
    double in[8], out[8];
    setcw(0x027f);
    for (int i = 0; i < 8; i++) in[i] = i * 3 + 1;
    for (int i = 7; i >= 0; i--) fld_d(&in[i]);
    for (int k = 0; k < 40; k++) {
        A("fxch %st(3)\n fxch %st(5)\n fadd %st(3),%st\n fxch %st(7)\n fsub %st,%st(2)\n fxch %st(1)");
        if (k & 1) A("fxch %st(6)\n fmul %st(4),%st\n fdiv %st(4),%st");
        if (k % 7 == 3) A("fxch %st(2)\n fxch %st(2)\n fxch %st(4)\n fchs");
    }
    for (int i = 0; i < 8; i++) A("fstpl %0" : "=m"(out[i]));
    printf("fxch/chain"); for (int i = 0; i < 8; i++) printf(" %016llx", bits(out[i])); printf("\n");
}

static void compares(void)
{
    static const double v[] = { 1, 2, -1, 0, -0.0, 1e300, -1e300 };
    double x[9]; int n = 7;
    memcpy(x, v, sizeof v); x[n++] = dbl(0x7ff8000000000000ull); x[n++] = dbl(0x7ff0000000000000ull);
    for (int i = 0; i < n; i++)
        for (int j = 0; j < n; j++) {
            uint16_t s1, s2, s3, s4, s5; unsigned f1, f2, f3; float fj = (float)x[j]; int ij = j - 3;
            setcw(0x027f);
            fld_d(&x[j]); fld_d(&x[i]);
            A("fcom %%st(1)\n fnstsw %%ax" : "=a"(s1));
            A("fucom %%st(1)\n fnstsw %0" : "=m"(s2));
            A("fcoms %1\n fnstsw %%ax" : "=a"(s3) : "m"(fj));
            A("ficoml %1\n fnstsw %%ax" : "=a"(s4) : "m"(ij));
            A("ftst\n fnstsw %%ax" : "=a"(s5));
            A("fcomi %%st(1),%%st\n pushfl\n popl %0" : "=r"(f1));
            A("fucomi %%st(1),%%st\n pushfl\n popl %0" : "=r"(f2));
            A("fcom %%st(1)\n fnstsw %%ax\n sahf\n pushfl\n popl %0" : "=r"(f3) :: "eax", "cc");
            printf("cmp/%d %d sw=%04x %04x %04x %04x %04x fl=%03x %03x %03x\n", i, j, s1 & 0x7f00, s2 & 0x7f00, s3 & 0x7f00,
                   s4 & 0x7f00, s5 & 0x7f00, f1 & 0x8d5, f2 & 0x8d5, f3 & 0x45);
        }
}

static void stack(void)
{
    setcw(0x027f);
    double o[10]; uint16_t sw; unsigned env[7];
    for (int i = 0; i < 9; i++) { double v = i + 1; fld_d(&v); A("fnstsw %0" : "=m"(sw)); printf("stack/push %d sw=%04x\n", i, sw & 0x3a41); }
    A("fnstenv %0" : "=m"(env)); printf("stack/over tag=%04x\n", env[2] & 0xffff);
    A("fnclex");
    for (int i = 0; i < 10; i++) { A("fstpl %0\n fnstsw %1" : "=m"(o[i]), "=m"(sw)); printf("stack/pop %d %016llx sw=%04x\n", i, bits(o[i]), sw & 0x3a41); A("fnclex"); }
    setcw(0x027f);
    double a = 5, r; fld_d(&a); A("fadd %%st(3),%%st\n fnstsw %1\n fstpl %0" : "=m"(r), "=m"(sw)); printf("stack/empty-operand %016llx sw=%04x\n", bits(r), sw & 0x0041);
    setcw(0x027f);
    fld_d(&a); A("fxch %%st(2)\n fnstsw %0" : "=m"(sw)); A("fstpl %0" : "=m"(r)); printf("stack/fxch-empty %016llx sw=%04x\n", bits(r), sw & 0x0041);
}

static void save(void)
{
    static uint8_t img[108]; double in[5] = { 1.25, -2, 3e100, 4, 5 }, out[5], junk = 9;
    uint16_t cw, sw; unsigned env[7];
    for (int depth = 1; depth <= 5; depth += 2) {
        setcw(0x0e7f);
        for (int i = 0; i < depth; i++) fld_d(&in[i]);
        A("fcom %st(0)");
        A("fnsave %0" : "=m"(img));
        A("fnstcw %0\n fnstsw %1" : "=m"(cw), "=m"(sw));
        printf("save/after %d cw=%04x sw=%04x img cw=%04x sw=%04x tag=%04x st0=", depth, cw, sw, *(uint16_t *)img, *(uint16_t *)(img + 4), *(uint16_t *)(img + 8));
        for (int i = 9; i >= 0; i--) printf("%02x", img[28 + i]);
        printf("\n");
        for (int i = 0; i < 8; i++) fld_d(&junk);
        A("frstor %0" :: "m"(img));
        A("fnstcw %0\n fnstsw %1" : "=m"(cw), "=m"(sw));
        A("fnstenv %0" : "=m"(env));
        printf("save/restored %d cw=%04x sw=%04x tag=%04x", depth, cw, sw, env[2] & 0xffff);
        A("fldcw %0" :: "m"(cw));
        for (int i = 0; i < depth; i++) { A("fstpl %0" : "=m"(out[i])); printf(" %016llx", bits(out[i])); }
        printf("\n");
        setcw(0x027f);
        for (int i = 0; i < depth; i++) fld_d(&in[i]);
        A("fnstenv %0" : "=m"(env));
        A("fldenv %0" :: "m"(env));
        printf("save/env %d sw=%04x tag=%04x", depth, env[1] & 0xffff, env[2] & 0xffff);
        for (int i = 0; i < depth; i++) { A("fstpl %0" : "=m"(out[i])); printf(" %016llx", bits(out[i])); }
        printf("\n");
    }
}

static void prem(void)
{
    static const double a[] = { 100, -100, 5, 1e20, 1e300, 7.5, 3, 1048577, 1048579, 0.9999999999999999, 10, -7, 1e-310, 1e308, 6, -0.0, 5 },
                        b[] = { 7, 7, 3, 3.5, 3, -2, 100, 2, 2, 0.3333333333333333, -3, -2, 3e-320, 1e-310, 4, 3, 1e999 };
    for (int i = 0; i < 17; i++)
        for (int one = 0; one < 2; one++) {
            double r, x = a[i], y = b[i]; uint16_t sw; int rounds = 0;
            setcw(0x027f); fld_d(&y); fld_d(&x);
            do {
                if (one) A("fprem1\n fnstsw %%ax" : "=a"(sw)); else A("fprem\n fnstsw %%ax" : "=a"(sw));
            } while ((sw & 0x400) && ++rounds < 100);
            A("fstpl %0\n fstp %%st(0)" : "=m"(r));
            printf("prem/%d %d %016llx cc=%04x more=%d\n", one, i, bits(r), sw & 0x4700, rounds > 0);
        }
}

static void misc(void)
{
    for (int i = 0; i < NV; i++) {
        double v = dbl(vals[i]), m, e, s; uint16_t sw; double two = 3;
        setcw(0x027f); fld_d(&v); A("fxam\n fnstsw %%ax" : "=a"(sw)); printf("misc/fxam %d %04x", i, sw & 0x4700);
        A("fxtract\n fstpl %0\n fstpl %1" : "=m"(m), "=m"(e)); printf(" xtract %016llx %016llx", bits(m), bits(e));
        fld_d(&two); fld_d(&v); A("fscale\n fstpl %0\n fstp %%st(0)" : "=m"(s)); printf(" scale %016llx\n", bits(s));
    }
    setcw(0x027f);
    { uint16_t sw; double r; setcw(0x027f); A("fxam\n fnstsw %%ax" : "=a"(sw)); printf("misc/fxam-empty %04x\n", sw & 0x4500);
      A("fld1\n fldz\n fldpi\n fldl2e\n fldl2t\n fldlg2\n fldln2");
      printf("misc/const"); for (int i = 0; i < 7; i++) { A("fstpl %0" : "=m"(r)); printf(" %016llx", bits(r)); } printf("\n"); }
    static const double t[] = { 0.25, -0.5, 1, 2, 10, 0.75 };
    for (int i = 0; i < 6; i++) {
        double x = t[i]; float f[6];
        setcw(0x027f);
        fld_d(&x); A("fsin\n fstps %0" : "=m"(f[0]));
        fld_d(&x); A("fcos\n fstps %0" : "=m"(f[1]));
        fld_d(&x); A("fptan\n fstp %%st(0)\n fstps %0" : "=m"(f[2]));
        fld_d(&x); A("fld1\n fpatan\n fstps %0" : "=m"(f[3]));
        fld_d(&x); A("fabs\n fld1\n fxch\n fyl2x\n fstps %0" : "=m"(f[4]));
        fld_d(&x); A("fld %%st(0)\n frndint\n fxch\n fsub %%st(1),%%st\n f2xm1\n fld1\n faddp\n fscale\n fstps %0\n fstp %%st(0)" : "=m"(f[5]));
        printf("misc/trans %d", i); for (int k = 0; k < 6; k++) { unsigned u; memcpy(&u, &f[k], 4); printf(" %08x", u); } printf("\n");
    }
}

static void extended(void)
{
    /* Delphi's Extended and long double: values moved, not computed, keep all 80 bits */
    static const u64 mant[] = { 0x8000000000000001ull, 0xc90fdaa22168c235ull, 0xffffffffffffffffull, 0xa000000000000000ull, 0x8000000000000000ull, 0ull, 1ull };
    static const uint16_t exp_[] = { 0x3fff, 0x4000, 0x3ffe, 0x43ff /* beyond double */, 0x7fff, 0, 0 };
    for (int i = 0; i < 7; i++) {
        Ext in, a, b, c; memcpy(in.b, &mant[i], 8); memcpy(in.b + 8, &exp_[i], 2);
        volatile int k = 1;
        setcw(0x1372);
        A("fldt %0" :: "m"(in)); A("fstpt %0" : "=m"(a)); pext("ext/direct", &a);
        A("fldt %0" :: "m"(in)); A("fld1\n fxch\n fstpt %0\n fstp %%st(0)" : "=m"(b)); pext("ext/fxch", &b);
        A("fldt %0" :: "m"(in)); if (k) k = 2; A("fstpt %0" : "=m"(c)); pext("ext/branch", &c);
        A("fldt %0" :: "m"(in)); A("fld %%st(0)\n fstpt %0\n fstp %%st(0)" : "=m"(c)); pext("ext/dup", &c);
        double d; A("fldt %0" :: "m"(in)); A("fstpl %0" : "=m"(d)); printf("ext/todouble %016llx\n", bits(d));
        long long q; A("fldt %0" :: "m"(in)); A("fistpll %0" : "=m"(q)); printf("ext/toint %016llx\n", q);
    }
    /* 64 bit integers through the FPU (Delphi's Move, compilers' int64 copies): all bits stay */
    static const long long q[] = { 0x7fffffffffffffffll, 0x0123456789abcdefll, -0x123456789abcdefll, 0x20000000000001ll };
    for (int i = 0; i < 4; i++) {
        long long a, b, c; volatile int k = 1;
        setcw(0x027f);
        A("fildll %0" :: "m"(q[i])); A("fistpll %0" : "=m"(a));
        A("fildll %0" :: "m"(q[i])); if (k) k = 2; A("fistpll %0" : "=m"(b));
        A("fildll %0" :: "m"(q[i])); A("fildll %0\n fxch" :: "m"(q[0])); A("fistpll %0\n fstp %%st(0)" : "=m"(c));
        long long m[3] = { 0 };                 /* Delphi's Move: two or three loads, then the stores backwards */
        A("fildll %1\n fildll %2\n fildll %3\n fistpll 16+%0\n fistpll 8+%0\n fistpll %0" : "+m"(m) : "m"(q[i]), "m"(q[(i + 1) & 3]), "m"(q[(i + 2) & 3]));
        long long j1, j2, j3; volatile unsigned yes = 1;   /* the two halves of the copy in different blocks */
        setcw(0x027f);
        A("fildll %1\n jmp 1f\n 1: fistpll %0" : "=m"(j1) : "m"(q[i]));
        A("fildll %1\n cmpl $0,%2\n je 1f\n nop\n 1: fistpll %0" : "=m"(j2) : "m"(q[i]), "m"(yes) : "cc");
        A("fildll %1\n pushl $1f\n ret\n 1: fistpll %0" : "=m"(j3) : "m"(q[i]));
        long long j4, j5;                       /* one half interpreted (a register CMPXCHG sends the block there) */
        A("fildll %1\n .byte 0x66,0x0f,0xb1,0xc9\n fistpll %0" : "=m"(j4) : "m"(q[i]) : "eax", "cc");
        A(".byte 0x66,0x0f,0xb1,0xc9\n fildll %1\n jmp 1f\n 1: fistpll %0" : "=m"(j5) : "m"(q[i]) : "eax", "cc");
        printf("int64/split %d %016llx %016llx %016llx %016llx %016llx\n", i, j1, j2, j3, j4, j5);
        printf("int64/copy %d %016llx %016llx %016llx move %016llx %016llx %016llx\n", i, a, b, c, m[0], m[1], m[2]);
    }
}

static void mmx(void)
{
    u64 a = 0x0123456789abcdefull, b = 0x1111111111111111ull, r; double v = 2.5, d; uint16_t sw; unsigned env[7];
    setcw(0x027f);
    for (int i = 0; i < 100; i++) {
        A("movq %1,%%mm0\n paddb %2,%%mm0\n movq %%mm0,%0\n emms" : "=m"(r) : "m"(a), "m"(b));
        fld_d(&v); A("fmul %%st(0),%%st\n fstpl %0" : "=m"(d));
        a = r; v = d > 100 ? 1.5 : d;
    }
    A("fnstenv %0" : "=m"(env));
    printf("mmx/loop %016llx %016llx sw=%04x tag=%04x\n", r, bits(d), env[1] & 0x3800, env[2] & 0xffff);
    A("movq %0,%%mm3" :: "m"(a)); A("fnstenv %0" : "=m"(env)); printf("mmx/tags sw=%04x tag=%04x\n", env[1] & 0x3800, env[2] & 0xffff);
    fld_d(&v); A("fnstsw %1\n fstpl %0" : "=m"(d), "=m"(sw)); printf("mmx/no-emms %016llx sw=%04x\n", bits(d), sw & 0x41);
    A("emms");
    A("fninit");
}

/* ---------- unmasked exceptions (Delphi: 0x1332) ---------- */
static void *resume;
static DWORD seen;
static LONG CALLBACK handler(EXCEPTION_POINTERS *p)
{
    seen = p->ExceptionRecord->ExceptionCode;
    if (!resume) return EXCEPTION_CONTINUE_SEARCH;
    p->ContextRecord->Eip = (DWORD)(uintptr_t)resume;
    p->ContextRecord->FloatSave.ControlWord = 0x37f;
    p->ContextRecord->FloatSave.StatusWord = 0;
    p->ContextRecord->FloatSave.TagWord = 0xffff;
    return EXCEPTION_CONTINUE_EXECUTION;
}
#define TRAP(name, x, y, ...) do { double a_ = x, b_ = y, r_ = 0; uint16_t cw_ = 0x1332; seen = 0; \
    A("fninit"); A("movl $1f, %0" : "=m"(resume)); \
    A("fldcw %3\n fldl %1\n fldl %2\n " __VA_ARGS__ "\n fstpl %0\n fwait\n 1:" : "=m"(r_) : "m"(b_), "m"(a_), "m"(cw_), "m"(b_)); \
    resume = 0; A("fninit"); printf("trap/" name " code=%08lx\n", seen); } while (0)

static void traps(void)
{
    double zero = 0; int iz = 0; float fz = 0;
    AddVectoredExceptionHandler(1, handler);
    TRAP("fdivp", 1, 0, "fdivp %%st,%%st(1)");
    TRAP("fdiv-st", 1, 0, "fdivr %%st(1),%%st");
    TRAP("fdivl", 1, 0, "fdivl %4");
    { A("fninit"); }
    (void)zero; (void)iz; (void)fz;
    TRAP("fsqrt-neg", -1, 0, "fsqrt");
    TRAP("zero-by-zero", 0, 0, "fdivp %%st,%%st(1)");
    TRAP("overflow", 1e308, 1e308, "fmulp %%st,%%st(1)\n fstl %0");
    TRAP("masked-ok", 1, 3, "fdivp %%st,%%st(1)");
}

int main(int argc, char **argv)
{
    static const struct { const char *name; void (*f)(void); } t[] = {
        { "round", rounding }, { "fxch", fxch_chains }, { "cmp", compares }, { "stack", stack }, { "save", save },
        { "prem", prem }, { "misc", misc }, { "ext", extended }, { "mmx", mmx }, { "trap", traps } };
    setvbuf(stdout, NULL, _IONBF, 0);
    for (int i = 0; i < (int)(sizeof t / sizeof *t); i++)
        if (argc < 2 || !strcmp(argv[1], t[i].name)) { t[i].f(); A("fninit"); }
    printf("done\n");
    return 0;
}
