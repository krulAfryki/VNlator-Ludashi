/* vnk: loops modelled on what visual novel engines do (script interpreter, virtual calls, UTF-16 and Shift-JIS
 * strings, x87 zoom, plain C alpha blend, LZSS, locked counters), the same source translated and native.
 * Time of vnk.exe under WoWBox64 divided by vnk on the same ARM CPU is the gap to native. Both print "name ms".
 * Build: see build-exes.sh; native: gcc -O2 -march=armv8.2-a -fno-tree-vectorize vnk.c -o vnk */
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#ifdef _WIN32
#include <windows.h>
static double now(void) { LARGE_INTEGER c, f; QueryPerformanceCounter(&c); QueryPerformanceFrequency(&f); return c.QuadPart * 1000.0 / f.QuadPart; }
#else
#include <time.h>
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000.0 + t.tv_nsec / 1e6; }
#endif
#define NOINL __attribute__((noinline, noclone))
typedef uint16_t u16;

/* 1. script interpreter in the TJS/KiriKiri style: dispatch on opcode, tagged values, small helpers, refcounts */
typedef struct str { int refs, len; u16 s[24]; } str_t;
typedef struct val { int type; int i; str_t *s; } val_t;
NOINL int v_toint(const val_t *v) { if (v->type == 1) return v->i; if (v->type == 2) return v->s->len; return 0; }
NOINL void v_clear(val_t *v) { if (v->type == 2) v->s->refs--; v->type = 0; }
NOINL void v_copy(val_t *d, const val_t *s) { if (s->type == 2) s->s->refs++; v_clear(d); *d = *s; }
NOINL void v_setint(val_t *d, int i) { v_clear(d); d->type = 1; d->i = i; }
NOINL int k_interp(const uint8_t *code, int len, val_t *reg) {
    int acc = 0;
    for (int pc = 0; pc + 3 <= len; pc += 3) {
        val_t *a = &reg[code[pc + 1] & 15], *b = &reg[code[pc + 2] & 15];
        switch (code[pc]) {
            case 0: v_copy(a, b); break;
            case 1: v_setint(a, v_toint(a) + v_toint(b)); break;
            case 2: v_setint(a, v_toint(a) - v_toint(b)); break;
            case 3: if (v_toint(a) > v_toint(b)) acc++; break;
            case 4: v_setint(a, code[pc + 2]); break;
            case 5: acc += v_toint(a); break;
            case 6: v_clear(a); break;
            default: acc ^= v_toint(b); break;
        }
    }
    return acc;
}
/* 2. virtual methods */
struct obj; typedef int (*meth)(struct obj *, int);
struct obj { const meth *vt; int a, b; };
NOINL int m_add(struct obj *o, int x) { return o->a += x; }
NOINL int m_xor(struct obj *o, int x) { return o->b ^= x + o->a; }
NOINL int m_two(struct obj *o, int x) { return o->vt[0](o, x) + o->vt[1](o, x >> 1); }
NOINL int k_virt(struct obj *o, int n) { int s = 0; for (int k = 0; k < n; k++) { struct obj *q = o + (k & 15); s += q->vt[k % 3](q, k); } return s; }
/* 3. strings as engines handle them: UTF-16 compare and hash, Shift-JIS walking, byte strlen */
NOINL unsigned s_len(const char *s) { const char *p = s; while (*p) p++; return p - s; }
NOINL int s_wcmp(const u16 *a, const u16 *b) { while (*a && *a == *b) a++, b++; return *a - *b; }
NOINL unsigned s_hash(const u16 *s) { unsigned h = 0; while (*s) { h += *s++; h += h << 10; h ^= h >> 6; } return h; }
NOINL int s_sjis(const unsigned char *s) { int n = 0; while (*s) { unsigned c = *s++; if ((c >= 0x81 && c <= 0x9f) || (c >= 0xe0 && c <= 0xfc)) { if (*s) s++; } n++; } return n; }
NOINL unsigned k_strings(const char (*s)[64], const u16 (*w)[32]) {
    unsigned r = 0;
    for (int i = 0; i < 64; i++) r += s_len(s[i]) + s_sjis((const unsigned char *)s[i]) + s_hash(w[i]) + s_wcmp(w[i], w[(i + 1) & 63]);
    return r;
}
/* 4. float transform per pixel (zoom and pan of a picture), x87 as old compilers emit it */
NOINL void k_zoom(uint32_t *d, const uint32_t *s, int w, int h, float sc, float dx) {
    for (int y = 0; y < h; y++)
        for (int x = 0; x < w; x++) {
            int u = (int)(x * sc + dx), v = (int)(y * sc);
            d[y * w + x] = s[(v & (h - 1)) * w + (u & (w - 1))];
        }
}
/* 5. alpha blend in plain C (text and sprite drawing without MMX) */
NOINL void k_blend(uint32_t *d, const uint32_t *s, int n) {
    for (int i = 0; i < n; i++) {
        uint32_t a = s[i] >> 24;
        if (!a) continue;
        if (a == 255) { d[i] = s[i]; continue; }
        uint32_t rb = d[i] & 0xff00ff, g = d[i] & 0xff00;
        rb += (((s[i] & 0xff00ff) - rb) * a) >> 8;
        g += (((s[i] & 0xff00) - g) * a) >> 8;
        d[i] = (rb & 0xff00ff) | (g & 0xff00);
    }
}
/* 6. LZSS */
NOINL int k_lz(unsigned char *out, int outlen, const unsigned char *in, int inlen) {
    int ip = 0, op = 0; unsigned flags = 0;
    while (ip < inlen - 3 && op < outlen - 20) {
        flags >>= 1;
        if (!(flags & 0x100)) flags = in[ip++] | 0xff00;
        if (flags & 1) out[op++] = in[ip++];
        else { unsigned b0 = in[ip++], b1 = in[ip++]; unsigned off = (b0 | (b1 & 0xf0) << 4) + 1, n = (b1 & 15) + 3;
               while (n--) { out[op] = op >= (int)off ? out[op - off] : 0; op++; } }
    }
    return op;
}
/* 7. copy-on-write style object handling: critical section like locks around a lookup */
NOINL int k_lock(volatile int *cs, int *tab, int n) {
    int s = 0;
    for (int i = 0; i < n; i++) {
        __atomic_fetch_add(cs, 1, __ATOMIC_SEQ_CST);
        s += tab[i & 255];
        __atomic_fetch_sub(cs, 1, __ATOMIC_SEQ_CST);
    }
    return s;
}

static uint8_t code[3 * 4096]; static val_t reg[16]; static str_t strs[4];
static struct obj o[16]; static const meth vt[] = {m_add, m_xor, m_two};
static char bs[64][64]; static u16 ws[64][32];
static uint32_t pa[256 * 128], pb[256 * 128]; static unsigned char lzin[20000], lzout[60000];
/* the same numbers on every C runtime */
static uint32_t rnd(void) { static uint32_t x = 1; x = x * 214013u + 2531011u; return (x >> 16) & 0x7fff; }
static void init(void) {
    for (int i = 0; i < (int)sizeof code; i++) code[i] = (uint8_t)(rnd() >> 4);
    for (int i = 0; i < (int)sizeof code; i += 3) code[i] &= 7;
    for (int i = 0; i < 4; i++) strs[i].len = 5 + i;
    for (int i = 0; i < 16; i++) { reg[i].type = 1 + (i % 5 == 4); reg[i].i = i; reg[i].s = &strs[i & 3]; o[i].vt = vt; }
    for (int i = 0; i < 64; i++) { int n = 8 + (i * 13) % 50; for (int j = 0; j < n; j++) bs[i][j] = (char)(j % 7 == 3 ? 0x82 : 'a' + (i + j) % 26);
                                   for (int j = 0; j < 8 + i % 20; j++) ws[i][j] = (u16)(0x3040 + (i + j) % 80); }
    for (int i = 0; i < 256 * 128; i++) { pa[i] = rnd() * 65537u; pb[i] = rnd() * 2654435761u; if (i % 3 == 0) pb[i] |= 0xff000000; if (i % 5 == 0) pb[i] &= 0xffffff; }
    for (int i = 0; i < (int)sizeof lzin; i++) lzin[i] = (unsigned char)(rnd() >> 5);
}
static volatile int cs;
static int tab[256];
static unsigned run(int k) {
    unsigned r = 0;
    switch (k) {
        case 0: for (int i = 0; i < 40; i++) r += k_interp(code, sizeof code, reg); break;
        case 1: r += k_virt(o, 1000000); break;
        case 2: for (int i = 0; i < 400; i++) r += k_strings((const char (*)[64])bs, (const u16 (*)[32])ws); break;
        case 3: for (int i = 0; i < 100; i++) k_zoom(pa, pb, 256, 64, 0.8f, 3.f); break;
        case 4: for (int i = 0; i < 100; i++) k_blend(pa, pb, 256 * 64); break;
        case 5: for (int i = 0; i < 20; i++) r += k_lz(lzout, sizeof lzout, lzin, sizeof lzin); break;
        case 6: r += k_lock(&cs, tab, 300000); break;
    }
    return r + pa[77];
}
int main(void) {
    static const char *const names[] = {"interp", "virt", "strings", "zoom", "blend", "lz", "lock"};
    static volatile unsigned sink;
    init();
    for (int k = 0; k < 7; k++) {
        double best = 1e30;
        sink += run(k);
        for (int i = 0; i < 5; i++) {
            double a = now();
            sink += run(k);
            double d = now() - a;
            if (d < best) best = d;
        }
        printf("%s %.2f\n", names[k], best);
        fflush(stdout);
    }
    return 0;
}
