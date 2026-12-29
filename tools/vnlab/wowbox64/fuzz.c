/* Differential test of 32-bit x86 code: the same exe runs on an x86 PC and on WoWBox64.
 * A seed gives a random but legal program (1-30 instructions with branches, loops and calls), run on fixed
 * addresses with a given starting state; the output is a hash of registers, defined flags, memory, XMM, MMX and
 * x87 values. Flags x86 leaves undefined are tracked per instruction and never read or compared.
 *
 *   fuzz.exe run <first> <count> <groups> <knobs>     one "seed hash" line each
 *   fuzz.exe jobs <file>                              lines "id seed groups knobs dropmask"
 *   fuzz.exe dump <seed> <groups> <knobs> <dropmask>  the items and the final state
 * groups: 1 integer, 2 strings, 4 x87, 8 MMX, 16 SSE integer, 32 SSE float
 *         64 control flow: jump tables through memory, indirect calls, RET n, loops that write their memory operand, FS:,
 *         and faults (division by zero, access violation) that a handler records and steps over
 * knobs:  1 flags after a shift/rotate by an unknown CL count of 0 or an immediate 32 are not compared (known)
 *           and flags are not carried into a CALL (what SAFEFLAGS=1 gives up)
 *         2 NaNs compare equal (FASTNAN presets)   4 no NaN/infinity/denormal/huge inputs, default MXCSR
 *         8 no immediate bit offsets above the operand size   16 no FILD qword into arithmetic (rounds twice in double)
 *         32 default MXCSR   64 code starts just before a page boundary
 *         128 flags seen by a fault handler not compared
 *         256 read or write of an access violation not compared (x86 says write for a read-modify-write)
 *   fuzz.exe threads <n> <first> <count> <groups> <knobs>   the seeds on n threads at once (own data for each)
 */
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>

#define CF 0x001
#define PF 0x004
#define AF 0x010
#define ZF 0x040
#define SF 0x080
#define DF 0x400
#define OF 0x800
#define ALL (CF|PF|AF|ZF|SF|OF)

#define NT 4
#define DSPAN 0x40000u
static uint32_t databs = 0x30000000u;    /* of the seed being generated or set up: thread slot * DSPAN */
#define DATA databs               /* integer operands, 4 KiB */
#define FDAT (DATA + 0x1000)      /* float operands, 2 KiB */
#define AUX  (DATA + 0x2000)      /* loop counters and scratch, not compared */
#define XOUT (DATA + 0x3000)      /* x87 / MMX values at the end */
#define STK_TOP (DATA + 0x20000)
#define STK_INIT (STK_TOP - 512)
#define CODE 0x40000000u
#define SLOT 0x2000u
#define NSLOT 4096u

enum { K_PLAIN, K_IF, K_LOOP, K_CALL, K_END };
typedef struct {
    uint8_t code[160];
    int len, kind, cc, pair, variant;
    unsigned rd, def, undef;       /* flags read, surely written, left undefined */
    int fault_off, fault_len;      /* an instruction that faults; the handler continues behind it */
    unsigned fextra, uat;          /* flags undefined at the fault by this item itself, and on entry */
    int x87, sp;                   /* stack depth changes */
    int x87need, x87tmp;          /* registers that must be in use, and free */
} Item;

#define MAXI 64
static Item it[MAXI];
static int nit;
static uint32_t rs;
static unsigned groups, knobs;
static unsigned sgroups;           /* this seed's mix */

static uint32_t rnd(void) { rs ^= rs << 13; rs ^= rs >> 17; rs ^= rs << 5; return rs; }
static uint32_t rn(uint32_t n) { return rnd() % n; }
static uint32_t interesting(void) {
    static const uint32_t v[] = { 0, 1, 2, 3, 7, 8, 9, 15, 16, 17, 31, 32, 33, 0x7f, 0x80, 0x81, 0xfe, 0xff, 0x100,
        0x7fff, 0x8000, 0x8001, 0xffff, 0x10000, 0x7ffffffe, 0x7fffffff, 0x80000000, 0x80000001, 0xfffffffe,
        0xffffffff, 0x01010101, 0x80808080, 0x0f0f0f0f, 0x99999999, 0x12345678 };
    uint32_t k = rn(10);
    if (k < 5) return v[rn(sizeof v / 4)];
    if (k < 6) return rnd() & 0xff;
    return rnd();
}

/* ---------- emitting into the current item ---------- */
static Item *cur;
static void b(int x) { cur->code[cur->len++] = (uint8_t)x; }
static void d16(uint32_t x) { b(x); b(x >> 8); }
static void d32(uint32_t x) { d16(x); d16(x >> 16); }
static void imm(int size, uint32_t x) { if (size == 8) b(x); else if (size == 16) d16(x); else d32(x); }
static void mov_ri(int r, uint32_t v) { b(0xb8 + r); d32(v); }
static int reg(void) { static const int r[] = { 0, 1, 2, 3, 5, 6, 7 }; return r[rn(7)]; }
static int sreg(int size) { return size == 8 ? (int)rn(8) : reg(); }
static int gsize(void) { uint32_t k = rn(10); return k < 4 ? 32 : k < 7 ? 16 : 8; }
static void pfx66(int size) { if (size == 16) b(0x66); }
static void rr(int r, int rm) { b(0xc0 | (r << 3) | rm); }

/* A memory operand: first the register setup (mem_setup), then, after the opcode, the ModRM bytes (mem_modrm). */
typedef struct { int form, base, index, scale; uint32_t disp; } Mem;
static int incall;
static Mem mem_setup(uint32_t area, uint32_t span, int align, int avoid) {
    Mem m = { 0, 0, 0, 0, 0 };
    uint32_t a = area + (rn(span / align) * align);
    int form = rn(8);
    if (rn(8) == 0 && align == 1) a = area + (rn(span / 16) * 16) + 13 + rn(3);    /* across a 16 byte line */
    if (form >= 5) form = 0;
    m.base = reg(); m.index = reg(); m.scale = rn(4);
    if (avoid >= 0) { if (m.base == avoid || m.index == avoid) form = 0; }
    if (form == 1) { mov_ri(m.base, a - 0x40); m.disp = 0x40; }
    if (form == 2) {                                         /* [base + disp], base keeps its low byte */
        if (m.base < 4 && align == 1) { b(0x0f); b(0xb6); rr(m.base, m.base); m.disp = a > area + 0x200 ? a - 0x100 : a; }
        else form = 0;
    }
    if (form == 3) {                                         /* [base + index*scale + disp] */
        if (m.base < 4 && m.index < 4 && m.base != m.index && align == 1) {
            b(0x0f); b(0xb6); rr(m.base, m.base); b(0x0f); b(0xb6); rr(m.index, m.index);
            m.disp = area + rn(64);
        } else form = 0;
    }
    if (form == 4) {                                         /* [esp + disp8] above the stack pointer */
        if (area == DATA && align == 1 && !incall) m.disp = rn(100); else form = 0;   /* not in a CALL: the return address */
    }
    if (form == 0) m.disp = a;
    m.form = form;
    return m;
}
static void mem_modrm(int r, Mem m) {
    if (m.form == 0) { b(0x05 | (r << 3)); d32(m.disp); }
    else if (m.form == 1) { b(0x40 | (r << 3) | m.base); b(m.disp); }
    else if (m.form == 2) { b(0x80 | (r << 3) | m.base); d32(m.disp); }
    else if (m.form == 3) { b(0x84 | (r << 3)); b((m.scale << 6) | (m.index << 3) | m.base); d32(m.disp); }
    else { b(0x44 | (r << 3)); b(0x24); b(m.disp); }
}
static void seg(void) { if (rn(20) == 0) { static const int s[] = { 0x26, 0x36, 0x3e }; b(s[rn(3)]); } }

static unsigned ccflags(int cc) {
    static const unsigned f[8] = { OF, CF, ZF, CF | ZF, SF, PF, SF | OF, ZF | SF | OF };
    return f[cc >> 1];
}
static unsigned undef_sim;         /* linear estimate, so consumers mostly pick flags that are defined */
static int pick_cc(void) {
    for (int i = 0; i < 12; i++) { int cc = rn(16); if (!(ccflags(cc) & undef_sim)) return cc; }
    return 2 + rn(2);
}

/* ---------- integer instructions ---------- */
static void g_alu(void) {
    static const int base[] = { 0x00, 0x08, 0x10, 0x18, 0x20, 0x28, 0x30, 0x38 };
    int op = rn(8), size = gsize(), form = rn(6);
    int w = size != 8;
    if (op == 2 || op == 3) cur->rd |= CF;
    cur->def = ALL; if (op == 1 || op == 4 || op == 6) { cur->def = ALL & ~AF; cur->undef = AF; }
    if (form == 0) { pfx66(size); b(base[op] + w + (rn(2) ? 2 : 0)); int r = sreg(size), s = sreg(size); rr(r, s); }
    else if (form == 1) { Mem m = mem_setup(DATA, 0xf00, 1, -1); seg(); if (rn(6) == 0 && op != 7) b(0xf0); pfx66(size); b(base[op] + w); mem_modrm(sreg(size), m); }
    else if (form == 2) { Mem m = mem_setup(DATA, 0xf00, 1, -1); pfx66(size); b(base[op] + w + 2); mem_modrm(sreg(size), m); }
    else if (form == 3) {
        uint32_t v = interesting(); int sx = w && rn(2);
        pfx66(size); b(sx ? 0x83 : w ? 0x81 : 0x80); rr(op, sreg(size)); if (sx) b(v); else imm(size, v);
    } else if (form == 4) {
        Mem m = mem_setup(DATA, 0xf00, 1, -1); uint32_t v = interesting(); int sx = w && rn(2);
        if (rn(6) == 0 && op != 7) b(0xf0);
        pfx66(size); b(sx ? 0x83 : w ? 0x81 : 0x80); mem_modrm(op, m); if (sx) b(v); else imm(size, v);
    } else { pfx66(size); b(base[op] + 4 + w); imm(size, interesting()); }
}
static void g_unary(void) {
    int size = gsize(), w = size != 8, op = rn(5), memf = rn(3) == 0;
    Mem m = { 0 };
    if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
    if (memf && rn(5) == 0 && op != 4) b(0xf0);
    pfx66(size);
    if (op <= 1) {           /* inc dec */
        cur->def = ALL & ~CF;
        if (!memf && w && rn(2)) { b(0x40 + op * 8 + reg()); return; }
        b(0xfe + w); if (memf) mem_modrm(op, m); else rr(op, sreg(size));
    } else if (op == 2) { b(0xf6 + w); if (memf) mem_modrm(3, m); else rr(3, sreg(size)); cur->def = ALL; }  /* neg */
    else if (op == 3) { b(0xf6 + w); if (memf) mem_modrm(2, m); else rr(2, sreg(size)); }                       /* not */
    else {                   /* test */
        cur->def = ALL & ~AF; cur->undef = AF;
        if (rn(2)) { b(0x84 + w); if (memf) mem_modrm(sreg(size), m); else rr(sreg(size), sreg(size)); }
        else { b(0xf6 + w); if (memf) mem_modrm(0, m); else rr(0, sreg(size)); imm(size, interesting()); }
    }
}
static void shift_flags(int op, int size, int known, int c) {
    int m = c & 31;
    if (op == 4 || op == 5 || op == 7) {
        if (!known) { cur->undef = OF | AF | ((size < 32 && op != 7) ? CF : 0); if (knobs & 1) cur->undef |= ALL; return; }
        if (!m) return;
        cur->def = SF | ZF | PF;
        cur->undef = AF;
        if (op != 7 && m >= size) cur->undef |= CF; else cur->def |= CF;
        if (m == 1) cur->def |= OF; else cur->undef |= OF;
    } else {
        int eff = m;
        if (op == 2 || op == 3) { cur->rd |= CF; if (size == 8) eff = m % 9; if (size == 16) eff = m % 17; }
        if (!known) { cur->undef = OF; if (knobs & 1) cur->undef |= CF; return; }
        if (!m) return;
        if (eff) cur->def |= CF;
        if (m == 1) cur->def |= OF; else cur->undef |= OF;
    }
}
static void g_shift(void) {
    int size = gsize(), w = size != 8, op = rn(8), memf = rn(5) == 0, how = rn(4);
    if (op == 6) op = 4;
    int c = rn(3) ? (int)rn(34) : (int)(interesting() & 0xff);
    if ((knobs & 1) && how == 1 && c && !(c & 31)) c = 1;
    if (how >= 2) c &= 0xff;
    if (how == 3) c &= 31;
    Mem m = { 0 };
    if (how >= 2) { b(0xb1); b(c); }                          /* mov cl, c */
    if (memf) m = mem_setup(DATA, 0xf00, 1, how ? 1 : -1);
    pfx66(size);
    int known = 1;
    if (how == 0) { b(0xd0 + w); c = 1; }
    else if (how == 1) b(0xc0 + w);
    else { b(0xd2 + w); if (rn(2)) { known = 0; } }
    if (!known) {                                              /* use whatever CL holds */
        cur->len = 0; memf = 0; pfx66(size); b(0xd2 + w);
    }
    if (memf) mem_modrm(op, m); else rr(op, sreg(size));
    if (how == 1) b(c);
    shift_flags(op, size, known, c);
    if ((knobs & 1) && how >= 2 && known && !(c & 31)) cur->undef = ALL;
}
static void g_shld(void) {
    int size = rn(2) ? 32 : 16, right = rn(2), how = rn(3), memf = rn(4) == 0;
    int c = rn(size == 16 ? 17 : 32);
    Mem m = { 0 };
    if (how == 1) { b(0xb1); b(c + (size == 32 && rn(3) == 0 ? 32 : 0)); }
    if (how == 2 && size == 16) how = 1, b(0xb1), b(c);
    if (memf) m = mem_setup(DATA, 0xf00, 1, how ? 1 : -1);
    pfx66(size); b(0x0f); b((right ? 0xac : 0xa4) + (how ? 1 : 0));
    if (memf) mem_modrm(reg(), m); else rr(reg(), reg());
    if (!how) b(c);
    if (how == 2) { cur->undef = OF | AF; if (knobs & 1) cur->undef = ALL; return; }
    if (!(c & 31)) { if ((knobs & 1) && how) cur->undef = ALL; return; }
    cur->def = SF | ZF | PF | CF; cur->undef = AF;
    if ((c & 31) == 1) cur->def |= OF; else cur->undef |= OF;
}
static void g_muldiv(void) {
    int size = gsize(), w = size != 8, k = rn(6), memf = rn(4) == 0;
    Mem m = { 0 };
    if (k <= 1) {                                              /* mul imul, one operand */
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        pfx66(size); b(0xf6 + w); if (memf) mem_modrm(4 + k, m); else rr(4 + k, sreg(size));
        cur->def = CF | OF; cur->undef = SF | ZF | AF | PF;
    } else if (k <= 3) {                                       /* imul r, r/m [, imm] */
        if (size == 8) size = 32;
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        int sx = rn(2);
        pfx66(size);
        if (k == 2) { b(0x0f); b(0xaf); } else b(sx ? 0x6b : 0x69);
        if (memf) mem_modrm(reg(), m); else rr(reg(), reg());
        if (k == 3) { if (sx) b(interesting()); else imm(size, interesting()); }
        cur->def = CF | OF; cur->undef = SF | ZF | AF | PF;
    } else {                                                   /* div idiv with operands that cannot fault */
        int sig = k == 5;
        int r = rn(2) ? 3 : 6;                                  /* ebx or esi (8 bit: bl / dh) */
        uint32_t v = interesting();
        if (size == 8) r = rn(2) ? 3 : 1;
        uint32_t mask = size == 32 ? 0xffffffffu : (1u << size) - 1;
        v &= mask; if (v < 2 || v == mask) v = 3 + rn(100);
        if (size == 8) { b(0xb0 + r); b(v); } else { pfx66(size); b(0xb8 + r); imm(size, v); }
        if (sig) {
            if (size == 8) { b(0x66); b(0x98); }                /* cbw */
            else if (size == 16) { b(0x66); b(0x99); }          /* cwd */
            else b(0x99);                                       /* cdq */
        } else {
            if (size == 8) { b(0xb4); b(rn(v)); }               /* mov ah, x < divisor */
            else { pfx66(size); b(0xba); imm(size, rn(v)); }
        }
        if (memf) {                                            /* the same divisor from memory */
            uint32_t a = AUX + 0x100;
            if (size == 8) { b(0x88); b(0x05 | (r << 3)); } else { pfx66(size); b(0x89); b(0x05 | (r << 3)); }
            d32(a);
            pfx66(size); b(0xf6 + w); b(0x05 | ((6 + sig) << 3)); d32(a);
        } else { pfx66(size); b(0xf6 + w); rr(6 + sig, r); }
        cur->undef = ALL;
    }
}
static void g_bit(void) {
    int k = rn(7), size = rn(2) ? 32 : 16, memf = rn(3) == 0;
    Mem m = { 0 };
    if (k < 3) {                                               /* bt bts btr btc */
        static const int rop[] = { 0xa3, 0xab, 0xb3, 0xbb };
        int op = rn(4), idx = reg(), immf = rn(2);
        if (!immf && memf) { b(0x0f); b(0xbe); idx = rn(4); rr(idx, idx); }   /* movsx: -128..127 bits */
        if (memf) m = mem_setup(DATA + 0x40, 0xe00, 1, immf ? -1 : idx);
        if (memf && op && rn(5) == 0) b(0xf0);
        pfx66(size); b(0x0f);
        if (immf) { b(0xba); if (memf) mem_modrm(4 + op, m); else rr(4 + op, reg()); b((knobs & 8) ? rn(size) : rnd()); }
        else { b(rop[op]); if (memf) mem_modrm(idx, m); else rr(idx, reg()); }
        cur->def = CF; cur->undef = OF | SF | AF | PF;
    } else if (k < 5) {                                        /* bsf bsr */
        int src = reg();
        if (rn(4) == 0) mov_ri(src, rn(2) ? 0 : 1u << rn(32));
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        pfx66(size); b(0x0f); b(rn(2) ? 0xbc : 0xbd); if (memf) mem_modrm(reg(), m); else rr(reg(), src);
        cur->def = ZF; cur->undef = ALL & ~ZF;
    } else if (k == 5) {                                       /* popcnt */
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        pfx66(size); b(0xf3); if (size == 16) { cur->len--; b(0xf3); }
        b(0x0f); b(0xb8); if (memf) mem_modrm(reg(), m); else rr(reg(), reg());
        cur->def = ALL;
    } else { b(0x0f); b(0xc8 + reg()); }                        /* bswap */
}
static void g_move(void) {
    int k = rn(12), size = gsize(), w = size != 8;
    Mem m = { 0 };
    switch (k) {
    case 0: mov_ri(reg(), interesting()); break;
    case 1: b(0xb0 + rn(8)); b(interesting()); break;
    case 2: pfx66(size); b(0x88 + w); rr(sreg(size), sreg(size)); break;
    case 3: m = mem_setup(DATA, 0xf00, 1, -1); seg(); pfx66(size); b((rn(2) ? 0x88 : 0x8a) + w); mem_modrm(sreg(size), m); break;
    case 4: {                                                  /* movzx movsx */
        int src8 = rn(2), memf = rn(3) == 0;
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        if (rn(3) == 0) b(0x66);
        b(0x0f); b((rn(2) ? 0xbe : 0xb6) + !src8); if (memf) mem_modrm(reg(), m); else rr(reg(), rn(8));
    } break;
    case 5: {                                                  /* lea, all forms */
        int r = reg(), mod = rn(3), rm = rn(8);
        if (rn(8) == 0) {                                      /* 16 bit address form */
            b(0x67); if (rn(2)) b(0x66); b(0x8d); b((mod << 6) | (r << 3) | rm);
            if (mod == 1) b(rnd()); else if (mod == 2 || (mod == 0 && rm == 6)) d16(rnd());
            break;
        }
        if (rn(6) == 0) b(0x66);
        b(0x8d); b((mod << 6) | (r << 3) | rm);
        if (rm == 4) { int sib = rnd() & 0xff; b(sib); if (mod == 0 && (sib & 7) == 5) d32(interesting()); }
        else if (mod == 0 && rm == 5) d32(interesting());
        if (mod == 1) b(rnd()); else if (mod == 2) d32(interesting());
    } break;
    case 6: {                                                  /* xchg */
        int memf = rn(3) == 0;
        if (memf) { m = mem_setup(DATA, 0xf00, 1, -1); pfx66(size); b(0x86 + w); mem_modrm(sreg(size), m); }
        else if (w && rn(2)) { pfx66(size); b(0x90 + reg()); }
        else { pfx66(size); b(0x86 + w); rr(sreg(size), sreg(size)); }
    } break;
    case 7: {                                                  /* cmpxchg xadd */
        int memf = rn(2), xadd = rn(2), r = sreg(size), s = sreg(size);
        if (!xadd && rn(2)) { pfx66(size); b(0x89 - !w); rr(s, 0); }           /* so that it matches */
        if (memf) { m = mem_setup(DATA, 0xf00, 1, -1); if (rn(2)) b(0xf0); }
        pfx66(size); b(0x0f); b((xadd ? 0xc0 : 0xb0) + w); if (memf) mem_modrm(r, m); else rr(r, s);
        cur->def = ALL;
    } break;
    case 8: {                                                  /* cmpxchg8b */
        uint32_t a = DATA + rn(0xf00 / 8) * 8 + (rn(6) == 0 ? rn(8) : 0);
        if (rn(2)) { b(0xa1); d32(a); b(0x8b); b(0x15); d32(a + 4); }
        if (rn(2)) b(0xf0);
        b(0x0f); b(0xc7); b(0x0d); d32(a); cur->def = ZF;
    } break;
    case 9: { static const int o[] = { 0x98, 0x99 }; if (rn(2)) b(0x66); b(o[rn(2)]); } break;   /* cbw cwde cwd cdq */
    case 10: { int src = reg(); if (rn(2)) b(0x66); b(0x89); rr(src, reg()); } break;
    default: b(0x0f); b(0xb6); rr(0, 0); b(0xbb); d32(DATA + rn(0xe00)); b(0xd7); break;          /* xlat */
    }
}
static void g_flag(void) {                                     /* consumers and direct flag instructions */
    int k = rn(12);
    Mem m = { 0 };
    int cc = pick_cc();
    switch (k) {
    case 0: case 1: case 2: {
        int memf = rn(5) == 0;
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        b(0x0f); b(0x90 + cc); if (memf) mem_modrm(0, m); else rr(rn(8), rn(8));
        cur->rd = ccflags(cc);
    } break;
    case 3: case 4: {
        int memf = rn(5) == 0;
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        if (rn(3) == 0) b(0x66);
        b(0x0f); b(0x40 + cc); if (memf) mem_modrm(reg(), m); else rr(reg(), reg());
        cur->rd = ccflags(cc);
    } break;
    case 5:
        if (!(undef_sim & (SF | ZF | AF | PF | CF))) { b(0x9f); cur->rd = SF | ZF | AF | PF | CF; }
        else { b(0x0f); b(0x92); rr(0, rn(8)); cur->rd = CF; }
        break;
    case 6: b(0x9e); cur->def = SF | ZF | AF | PF | CF; break;
    case 7: { int o = rn(3); b(o == 0 ? 0xf8 : o == 1 ? 0xf9 : 0xf5); cur->def = CF; if (o == 2) cur->rd = CF; } break;
    case 8:
        if (!(undef_sim & ALL)) { b(0x9c); b(0x58 + reg()); cur->rd = ALL; }
        else { b(0x9c); b(0x9c); b(0x58); b(0x25); d32(ALL & ~undef_sim); b(0x9d); cur->rd = ALL & ~undef_sim; }
        break;
    case 9: {                                                  /* popf with chosen flags */
        int r = reg(); if (rn(2)) mov_ri(r, rnd());
        b(0x50 + r); b(0x81); b(0x24); b(0x24); d32(ALL | DF); b(0x9d); cur->def = ALL;
    } break;
    case 10: b(rn(2) ? 0xfd : 0xfc); break;                      /* std cld */
    default: {                                                  /* adc/sbb of two registers */
        int size = gsize(); pfx66(size); b((rn(2) ? 0x10 : 0x18) + (size != 8)); rr(sreg(size), sreg(size));
        cur->rd = CF; cur->def = ALL;
    } break;
    }
}
static void g_stack(void) {
    int k = rn(9);
    Mem m = { 0 };
    switch (k) {
    case 0: b(0x50 + rn(8)); cur->sp = 1; break;
    case 1: b(0x58 + reg()); cur->sp = -1; break;
    case 2: if (rn(2)) { b(0x6a); b(rnd()); } else { b(0x68); d32(interesting()); } cur->sp = 1; break;
    case 3: m = mem_setup(DATA, 0xf00, 1, -1); b(0xff); mem_modrm(6, m); cur->sp = 1; break;
    case 4: m = mem_setup(DATA, 0xf00, 1, -1); b(0x8f); mem_modrm(0, m); cur->sp = -1; break;
    case 5: {                                                  /* pusha ... popa */
        b(0x60); for (int i = rn(3); i >= 0; i--) mov_ri(reg(), interesting());
        if (rn(2)) { b(0x8b); b(0x44); b(0x24); b(rn(8) * 4); }
        b(0x61);
    } break;
    case 6: {                                                  /* enter ... leave */
        int lvl = rn(3) ? 0 : 1 + rn(3);
        b(0x55); b(0xbd); d32(DATA + 0x800 + rn(64) * 4);
        b(0xc8); d16(rn(8) * 4); b(lvl);
        { int below = 4 * (1 + rn(3)); if (groups & 64) below = 0; b(0x8b); b(0x45); b(0x100 - below); }    /* 64: a fault leaves its own data below ESP */
        b(0xc9); b(0x5d);
    } break;
    case 7: b(0x66); b(0x50 + reg()); b(0x66); b(0x58 + reg()); break;
    default:                                                   /* push/pop through esp forms */
        b(0x50 + reg()); b(0xff); b(0x34); b(0x24); b(0x8f); b(0x04); b(0x24); b(0x58 + reg()); break;
    }
}
static void g_bcd(void) {
    int k = rn(6);
    if (rn(2)) { b(0x66); b(0xb8); d16(rnd()); }
    switch (k) {
    case 0: b(0x27); cur->rd = AF | CF; cur->def = SF | ZF | PF | AF | CF; cur->undef = OF; break;
    case 1: b(0x2f); cur->rd = AF | CF; cur->def = SF | ZF | PF | AF | CF; cur->undef = OF; break;
    case 2: b(0x37); cur->rd = AF; cur->def = AF | CF; cur->undef = OF | SF | ZF | PF; break;
    case 3: b(0x3f); cur->rd = AF; cur->def = AF | CF; cur->undef = OF | SF | ZF | PF; break;
    case 4: b(0xd4); b(1 + rn(255)); cur->def = SF | ZF | PF; cur->undef = OF | AF | CF; break;
    default: b(0xd5); b(rnd()); cur->def = SF | ZF | PF; cur->undef = OF | AF | CF; break;
    }
}
static void g_string(void) {
    static const int ops[] = { 0xa4, 0xaa, 0xac, 0xa6, 0xae };
    int op = ops[rn(5)], size = gsize(), w = size != 8;
    int rep = rn(4);                    /* 0 none, 1 F3, 2 F2, 3 F3 */
    uint32_t src = DATA + 0x400 + rn(0x300), dst = DATA + 0x800 + rn(0x300);
    if (rn(4) == 0) dst = src + rn(17) - 8;                     /* overlapping */
    int cmp = op == 0xa6 || op == 0xae;
    int cnt = rn(3) ? (int)rn(6) : (int)rn(70);
    int unknown = 0;
    if (rn(6) == 0) { b(0x0f); b(0xb6); b(0xc9); unknown = 1; }    /* movzx ecx, cl */
    else if (rn(8)) mov_ri(1, cnt); else { mov_ri(1, 0); cnt = 0; }
    if (rep == 0 && rn(3) == 0) unknown = 0;
    mov_ri(6, src); mov_ri(7, dst);
    if (cmp && rn(2)) {                                        /* make a run equal first */
        b(0x56); b(0x57); b(0x51); b(0x50);
        mov_ri(1, rn(40)); if (op == 0xae) { b(0x89); b(0xf0); } b(0xfc);
        if (op == 0xa6) { b(0xf3); b(0xa4); } else { b(0xf3); b(0xaa); }
        b(0x58); b(0x59); b(0x5f); b(0x5e);
    }
    if (rn(3) == 0) b(rn(2) ? 0xfd : 0xfc);
    if (rep) b(rep == 2 && cmp ? 0xf2 : 0xf3);
    pfx66(size); b(op + w);
    if (cmp) {
        if (!rep || (!unknown && cnt)) cur->def = ALL;
    }
}

/* ---------- x87 ---------- */
static int x87d;                   /* generator's depth */
static void fmem(int op, int reg_, int bytes) { Mem m = mem_setup(FDAT, 0x700, bytes > 8 ? 16 : bytes, -1); b(op); mem_modrm(reg_, m); }
static void g_x87(int neutral) {
    for (int tries = 0; tries < 20; tries++) {
        int k = rn(16);
        if (x87d == 0 && k > 2 && k != 12 && k != 13) k = rn(3);
        if (neutral && (k <= 2)) continue;
        cur->x87need = 0;
        switch (k) {
        case 0: case 1:
            if (x87d >= 7) continue;
            switch (rn(7)) {
            case 0: fmem(0xd9, 0, 4); break;
            case 1: fmem(0xdd, 0, 8); break;
            case 2: fmem(0xdb, 0, 4); break;                     /* fild m32 */
            case 3: fmem(0xdf, 0, 2); break;                     /* fild m16 */
            case 4: b(0xd9); b(rn(2) ? 0xe8 : 0xee); break;      /* fld1 fldz */
            case 5: if (x87d) { b(0xd9); b(0xc0 + rn(x87d)); cur->x87need = x87d; } else fmem(0xdd, 0, 8); break;
            default: { if (knobs & 16) { fmem(0xdd, 0, 8); break; } Mem m = mem_setup(DATA, 0xf00, 8, -1); b(0xdf); mem_modrm(5, m); } break;   /* fild m64 */
            }
            cur->x87 = 1; break;
        case 2:
            if (!x87d) continue;
            cur->x87need = 1; cur->x87 = -1;
            switch (rn(6)) {
            case 0: fmem(0xd9, 3, 4); break;
            case 1: fmem(0xdd, 3, 8); break;
            case 2: fmem(0xdb, 3, 4); break;
            case 3: fmem(0xdf, 3, 2); break;
            case 4: fmem(0xdf, 7, 8); break;                     /* fistp m64 */
            default: b(0xdd); b(0xd8 + rn(x87d)); cur->x87need = x87d; break;
            }
            break;
        case 3:                                                 /* store without pop */
            cur->x87need = 1;
            switch (rn(5)) {
            case 0: fmem(0xd9, 2, 4); break;
            case 1: fmem(0xdd, 2, 8); break;
            case 2: fmem(0xdb, 2, 4); break;
            case 3: fmem(0xdf, 2, 2); break;
            default: b(0xdd); b(0xd0 + rn(x87d)); cur->x87need = x87d; break;
            }
            break;
        case 4: {                                               /* arithmetic with memory */
            static const int r[] = { 0, 1, 4, 5, 6, 7 };
            int t = rn(3); cur->x87need = 1;
            fmem(t == 0 ? 0xd8 : t == 1 ? 0xdc : 0xda, r[rn(6)], t == 1 ? 8 : 4);
        } break;
        case 5: {                                               /* st/st(i), no pop */
            static const int o[] = { 0xc0, 0xc8, 0xe0, 0xe8, 0xf0, 0xf8 };
            int i = rn(x87d); cur->x87need = i + 1; b(rn(2) ? 0xd8 : 0xdc); b(o[rn(6)] + i);
        } break;
        case 6: {                                               /* with pop */
            static const int o[] = { 0xc0, 0xc8, 0xe0, 0xe8, 0xf0, 0xf8 };
            if (neutral || x87d < 2) continue;
            int i = 1 + rn(x87d - 1); b(0xde); b(o[rn(6)] + i); cur->x87need = i + 1; cur->x87 = -1;
        } break;
        case 7: { static const int o[] = { 0xe0, 0xe1, 0xfa, 0xfc }; cur->x87need = 1; b(0xd9); b(o[rn(4)]); } break;  /* fchs fabs fsqrt frndint */
        case 8: { int i = rn(x87d); cur->x87need = i + 1; b(0xd9); b(0xc8 + i); } break;   /* fxch */
        case 9: {                                               /* fcomi fucomi */
            int i = rn(x87d); cur->x87need = i + 1; b(0xdb); b((rn(2) ? 0xf0 : 0xe8) + i);
            cur->def = ZF | PF | CF; cur->undef = OF | SF | AF;
        } break;
        case 10: {                                              /* fcom + fnstsw + sahf / test ah */
            cur->x87need = 1;
            int how = rn(4), i = rn(x87d);
            if (how == 0) { cur->x87need = i + 1; b(0xd8); b(0xd0 + i); }
            else if (how == 1) { cur->x87need = i + 1; b(0xdd); b(0xe0 + i); }   /* fucom */
            else if (how == 2) { b(0xd9); b(0xe4); }             /* ftst */
            else fmem(0xdc, 2, 8);                               /* fcom m64 */
            b(0xdf); b(0xe0);
            if (rn(2)) { b(0x9e); b(0x0f); b(0x92); b(0xc3); b(0x0f); b(0x94); b(0xc7); b(0x0f); b(0x9a); b(0xc2); cur->def = CF | ZF | PF; cur->undef = SF | AF; b(0xb8); d32(rnd()); }
            else { b(0xf6); b(0xc4); b(rn(2) ? 0x41 : rn(2) ? 0x05 : 0x45); cur->def = ALL & ~AF; cur->undef = AF; b(0xb8); d32(rnd()); }
        } break;
        case 11: {                                              /* fcmovcc */
            static const unsigned f[] = { CF, ZF, CF | ZF, PF };
            int c = rn(4), n = rn(2), i = rn(x87d); cur->x87need = i + 1; b(n ? 0xdb : 0xda); b(0xc0 + 8 * c + i); cur->rd = f[c];
        } break;
        case 12: { if (x87d >= 7) continue; cur->x87tmp = 1; uint32_t a = DATA + rn(0x1d0) * 8; b(0xdf); b(0x2d); d32(a); b(0xdf); b(0x3d); d32(a + 8 * (1 + rn(4))); } break;  /* fild/fistp qword copy */
        case 13: {                                              /* ftol: change rounding, store, restore */
            if (!x87d || x87d >= 7) continue;
            cur->x87tmp = 1;
            uint32_t cw = 0x027f | (rn(4) << 10);
            b(0x66); b(0xc7); b(0x05); d32(AUX + 0x110); d16(cw);
            b(0xd9); b(0x2d); d32(AUX + 0x110);
            cur->x87need = 1;
            if (rn(3) == 0) { b(0xd9); b(0xc0); b(0xd9); b(0xfc); b(0xdd); b(0x1d); d32(FDAT + rn(0xe0) * 8); }
            else { int t = rn(3); b(t == 0 ? 0xdf : t == 1 ? 0xdb : 0xd9); b(t == 0 ? 0x15 : t == 1 ? 0x15 : 0x15); d32(FDAT + rn(0xe0) * 8); }
            b(0x66); b(0xc7); b(0x05); d32(AUX + 0x110); d16(0x027f); b(0xd9); b(0x2d); d32(AUX + 0x110);
        } break;
        case 14: { static const int o[] = { 0xf6, 0xf7 }; if (x87d < 2) continue; b(0xd9); b(o[rn(2)]); cur->x87need = x87d; } break;   /* fdecstp fincstp */
        default: { if (x87d >= 7) continue; cur->x87tmp = 1; int i = rn(x87d); cur->x87need = i + 1; b(0xd9); b(0xc0 + i); b(0xdd); b(0xd9); } break;
        }
        if (k == 14) {                                          /* undo at once: the tags stay usable */
            int op = cur->code[1]; b(0xd9); b(op == 0xf6 ? 0xf7 : 0xf6);
        }
        x87d += cur->x87;
        return;
    }
    cur->len = 0; cur->x87 = 0; cur->rd = cur->def = cur->undef = 0; cur->x87need = cur->x87tmp = 0;
    b(0x90);
}

/* ---------- MMX / SSE ---------- */
static const uint8_t mmx_ops[] = {
    0x60,0x61,0x62,0x63,0x64,0x65,0x66,0x67,0x68,0x69,0x6a,0x6b,0x74,0x75,0x76,0xd1,0xd2,0xd3,0xd4,0xd5,0xd8,0xd9,0xda,0xdb,0xdc,0xdd,0xde,0xdf,
    0xe0,0xe1,0xe2,0xe3,0xe4,0xe5,0xe8,0xe9,0xea,0xeb,0xec,0xed,0xee,0xef,0xf1,0xf2,0xf3,0xf4,0xf5,0xf6,0xf8,0xf9,0xfa,0xfb,0xfc,0xfd,0xfe };
static void g_mmx(void) {
    int k = rn(10), r = rn(8), s = rn(8), memf = rn(3) == 0;
    Mem m = { 0 };
    if (k < 5) {
        if (memf) m = mem_setup(DATA, 0xf00, 1, -1);
        b(0x0f); b(mmx_ops[rn(sizeof mmx_ops)]); if (memf) mem_modrm(r, m); else rr(r, s);
    } else if (k == 5) { b(0x0f); int g = 0x71 + rn(3); b(g); static const int sub[] = { 2, 4, 6 }; int o = sub[rn(3)]; if (g == 0x73 && o == 4) o = 2; rr(o, r); b(rn(70)); }
    else if (k == 6) { if (memf) m = mem_setup(DATA, 0xf00, 1, -1); b(0x0f); b(rn(2) ? 0x6e : 0x7e); if (memf) mem_modrm(r, m); else rr(r, reg()); }
    else if (k == 7) { if (memf) m = mem_setup(DATA, 0xf00, 1, -1); b(0x0f); b(rn(2) ? 0x6f : 0x7f); if (memf) mem_modrm(r, m); else rr(r, s); }
    else if (k == 8) {                                          /* SSE-era MMX: pshufw pmovmskb pinsrw pextrw */
        int t = rn(4); b(0x0f);
        if (t == 0) { b(0x70); rr(r, s); b(rnd()); }
        else if (t == 1) { b(0xd7); rr(reg(), s); }
        else if (t == 2) { b(0xc4); rr(r, reg()); b(rn(8)); }
        else { b(0xc5); rr(reg(), s); b(rn(8)); }
    } else {                                                   /* a mixing loop body as compilers write it */
        uint32_t a = DATA + rn(0x1d0) * 8;
        b(0x0f); b(0x6f); b(0x05 | (r << 3)); d32(a);
        b(0x0f); b(0x60); rr(r, s); b(0x0f); b(0xd5); rr(r, (s + 1) & 7); b(0x0f); b(0x71); rr(2, r); b(8);
        b(0x0f); b(0x67); rr(r, r); b(0x0f); b(0x7e); b(0x05 | (r << 3)); d32(a + 8);
    }
}

/* prefix, map (1 = 0F, 2 = 0F38, 3 = 0F3A), opcode, flags: how operands look */
enum { S_XX, S_XXI, S_ALIGN = 0x10, S_MEMONLY = 0x20, S_REGONLY = 0x40, S_R32SRC = 0x100, S_R32DST = 0x200, S_STORE = 0x400,
       S_UNAL = 0x800, S_SH = 0x1000, S_MM = 0x2000 };
typedef struct { uint8_t pfx, map, op; uint16_t f; uint8_t isfloat; } Sse;
static Sse sse[600];
static int nsse;
static void add(int p, int map, int op, int f, int fl) { Sse s = { (uint8_t)p, (uint8_t)map, (uint8_t)op, (uint16_t)f, (uint8_t)fl }; sse[nsse++] = s; }
static void build_sse(void) {
    static const int allp[] = { 0, 0x66, 0xf3, 0xf2 };
    /* integer and moves (group 16) */
    for (unsigned i = 0; i < sizeof mmx_ops; i++) add(0x66, 1, mmx_ops[i], 0, 0);
    add(0x66,1,0x6c,0,0); add(0x66,1,0x6d,0,0); add(0x66,1,0xd4,0,0);
    add(0x66,1,0x6f,0,0); add(0x66,1,0x7f,S_STORE,0); add(0xf3,1,0x6f,S_UNAL,0); add(0xf3,1,0x7f,S_STORE|S_UNAL,0);
    add(0x66,1,0x6e,S_R32SRC,0); add(0x66,1,0x7e,S_R32SRC|S_STORE,0); add(0xf3,1,0x7e,S_UNAL,0); add(0x66,1,0xd6,S_STORE|S_UNAL,0);
    add(0x66,1,0x70,S_XXI,0); add(0xf2,1,0x70,S_XXI,0); add(0xf3,1,0x70,S_XXI,0);
    add(0x66,1,0x71,S_SH,0); add(0x66,1,0x72,S_SH,0); add(0x66,1,0x73,S_SH,0);
    add(0x66,1,0xd7,S_REGONLY|S_R32DST,0); add(0x66,1,0xc4,S_XXI|S_R32SRC,0); add(0x66,1,0xc5,S_XXI|S_R32DST|S_REGONLY,0);
    add(0xf2,1,0xf0,S_MEMONLY|S_UNAL,0);
    static const int m38[] = { 0,1,2,3,4,5,6,7,8,9,10,11,0x1c,0x1d,0x1e,0x20,0x21,0x22,0x23,0x24,0x25,0x28,0x29,0x2b,0x30,0x31,0x32,0x33,0x34,0x35,0x37,
                              0x38,0x39,0x3a,0x3b,0x3c,0x3d,0x3e,0x3f,0x40,0x41,0x10,0x17 };
    for (unsigned i = 0; i < sizeof m38 / 4; i++) add(0x66, 2, m38[i], 0, 0);
    add(0x66,3,0x0e,S_XXI,0); add(0x66,3,0x0f,S_XXI,0); add(0x66,3,0x42,S_XXI,0);
    add(0x66,3,0x14,S_XXI|S_R32SRC|S_STORE,0); add(0x66,3,0x15,S_XXI|S_R32SRC|S_STORE,0); add(0x66,3,0x16,S_XXI|S_R32SRC|S_STORE,0); add(0x66,3,0x17,S_XXI|S_R32SRC|S_STORE,0);
    add(0x66,3,0x20,S_XXI|S_R32SRC,0); add(0x66,3,0x22,S_XXI|S_R32SRC,0);
    add(0xf2,2,0xf0,S_R32DST|S_R32SRC,0); add(0xf2,2,0xf1,S_R32DST|S_R32SRC,0);   /* crc32 */
    /* float (group 32) */
    for (int i = 0; i < 4; i++) {
        int p = allp[i];
        add(p,1,0x10,S_UNAL,1); add(p,1,0x11,S_STORE|S_UNAL,1);
        add(p,1,0x51,0,1); add(p,1,0x58,0,1); add(p,1,0x59,0,1); add(p,1,0x5c,0,1); add(p,1,0x5d,0,1); add(p,1,0x5e,0,1); add(p,1,0x5f,0,1);
        add(p,1,0x5a,0,1); add(p,1,0xc2,S_XXI,1);
    }
    add(0,1,0x5b,0,1); add(0x66,1,0x5b,0,1); add(0xf3,1,0x5b,0,1);
    add(0x66,1,0xe6,0,1); add(0xf3,1,0xe6,S_UNAL,1); add(0xf2,1,0xe6,0,1);
    for (int i = 0; i < 2; i++) {
        int p = allp[i];
        add(p,1,0x14,0,1); add(p,1,0x15,0,1); add(p,1,0x28,0,1); add(p,1,0x29,S_STORE,1);
        add(p,1,0x54,0,1); add(p,1,0x55,0,1); add(p,1,0x56,0,1); add(p,1,0x57,0,1); add(p,1,0xc6,S_XXI,1);
        add(p,1,0x50,S_REGONLY|S_R32DST,1); add(p,1,0x2e,0,1); add(p,1,0x2f,0,1);
        add(p,1,0x12,p?S_MEMONLY:0,1); add(p,1,0x13,S_MEMONLY|S_STORE,1); add(p,1,0x16,p?S_MEMONLY:0,1); add(p,1,0x17,S_MEMONLY|S_STORE,1);
    }
    add(0xf3,1,0x2a,S_R32SRC,1); add(0xf2,1,0x2a,S_R32SRC,1);
    add(0xf3,1,0x2c,S_R32DST,1); add(0xf2,1,0x2c,S_R32DST,1); add(0xf3,1,0x2d,S_R32DST,1); add(0xf2,1,0x2d,S_R32DST,1);
    add(0xf2,1,0x12,S_UNAL,1); add(0xf3,1,0x12,0,1); add(0xf3,1,0x16,0,1);
    add(0x66,1,0x7c,0,1); add(0xf2,1,0x7c,0,1); add(0x66,1,0x7d,0,1); add(0xf2,1,0x7d,0,1); add(0x66,1,0xd0,0,1); add(0xf2,1,0xd0,0,1);
    add(0x66,3,0x08,S_XXI,1); add(0x66,3,0x09,S_XXI,1); add(0x66,3,0x0a,S_XXI,1); add(0x66,3,0x0b,S_XXI,1);
    add(0x66,3,0x0c,S_XXI,1); add(0x66,3,0x0d,S_XXI,1); add(0x66,3,0x21,S_XXI,1); add(0x66,3,0x40,S_XXI,1); add(0x66,3,0x41,S_XXI,1);
    add(0x66,2,0x14,0,1); add(0x66,2,0x15,0,1);
}
static void g_sse(int isfloat) {
    Sse s;
    do s = sse[rn(nsse)]; while (s.isfloat != isfloat);
    int memf = (s.f & S_MEMONLY) || (!(s.f & S_REGONLY) && !(s.f & S_SH) && rn(3) == 0);
    int x = rn(8), y = rn(8);
    Mem m = { 0 };
    int bytes = 16;
    if (s.pfx == 0xf3) bytes = 4;
    if (s.pfx == 0xf2) bytes = 8;
    if (s.pfx == 0xf3 && (s.op == 0x6f || s.op == 0x7f || s.op == 0x70 || s.op == 0xe6 || s.op == 0x5b || s.op == 0x16 || s.op == 0x12)) bytes = 16;
    if (s.pfx == 0xf2 && (s.op == 0x70 || s.op == 0xe6 || s.op == 0x7c || s.op == 0x7d || s.op == 0xd0 || s.op == 0xf0)) bytes = 16;
    int align = (bytes == 16 && !(s.f & S_UNAL)) ? 16 : 1;
    if (memf) m = mem_setup(isfloat ? FDAT : DATA, isfloat ? 0x700 : 0xf00, align, -1);
    if (memf && align == 1 && m.form == 0 && rn(2)) m.disp &= ~3u;
    if (s.pfx) b(s.pfx);
    b(0x0f); if (s.map == 2) b(0x38); if (s.map == 3) b(0x3a);
    b(s.op);
    if (s.f & S_SH) {
        static const int sub71[] = { 2, 4, 6 }, sub73[] = { 2, 3, 6, 7 };
        rr(s.op == 0x73 ? sub73[rn(4)] : sub71[rn(3)], x); b(rn(36));
        return;
    }
    int rfield = x, rm = y;
    if (s.f & S_R32DST) rfield = reg();
    if (s.f & S_R32SRC) rm = reg();
    if (s.map == 2 && s.pfx == 0xf2) { rfield = reg(); rm = s.op == 0xf0 ? rn(8) : reg(); }
    if (memf) mem_modrm(rfield, m); else rr(rfield, rm);
    if (s.f & S_XXI || (s.map == 3)) {
        int v = rnd() & 0xff;
        if (s.map == 1 && s.op == 0xc2) v = rn(8);
        b(v);
    }
    if ((s.map == 1 && (s.op == 0x2e || s.op == 0x2f)) || (s.map == 2 && s.op == 0x17)) cur->def = ALL;
}

/* ---------- control flow (group 64) ---------- */
/* Every item is position independent: the code takes its own address with CALL/POP. All end with flags fully set. */
#define JTAB (AUX + 0x600)
#define TLS_FIRST (0xe10 + 4 * 32)          /* TEB TlsSlots 32..47: nothing else uses them here */
static int lowreg(void) { static const int r[] = { 0, 2, 3 }; return r[rn(3)]; }
static void full_flags(int r, int s) { static const int o[] = { 0x01, 0x29, 0x39, 0x11, 0x19 }; int k = rn(3); b(o[k]); rr(s, r); }
static void here(int r) { b(0xe8); d32(0); b(0x58 + r); }           /* r = address of the POP */
static void patch32(int at, int32_t v) { memcpy(cur->code + at, &v, 4); }
static void g_flow(void) {
    int k = rn(5);
    int a = reg(), c = reg(), t = reg();
    while (c == a) c = reg();
    while (t == a || t == c) t = reg();
    cur->def = ALL;
    switch (k) {
    case 0: {                                                   /* jump table in memory, the flags carried across */
        int idx = reg();
        while (idx == t) idx = reg();
        b(0x9c); b(0x50 + idx); b(0x50 + t);                     /* pushfd; push idx; push t */
        b(0x0f); b(0xb6); b(0x05 | (idx << 3)); d32(DATA + rn(0xf00));
        b(0x83); b(0xe0 + idx); b(3);                             /* and idx, 3 */
        here(t);
        int pop = cur->len - 1, fix[4], back[4];
        for (int i = 0; i < 4; i++) {                             /* lea t,[t+d]; mov [tab],t; lea t,[t-d] */
            b(0x8d); b(0x80 | (t << 3) | t); fix[i] = cur->len; d32(0);
            b(0x89); b(0x05 | (t << 3)); d32(JTAB + 4 * i);
            b(0x8d); b(0x80 | (t << 3) | t); back[i] = cur->len; d32(0);
        }
        b(0x8b); b(0x04 | (t << 3)); b(0x85 | (idx << 3)); d32(JTAB);     /* mov t,[tab+idx*4] */
        b(0x89); b(0x05 | (t << 3)); d32(JTAB + 16);
        b(0x58 + t); b(0x58 + idx); b(0x9d);                      /* pop t; pop idx; popfd */
        b(0xff); b(0x25); d32(JTAB + 16);                          /* jmp [tab+16] */
        int ends[3], cond = rn(3);
        for (int i = 0; i < 4; i++) {
            int32_t d = cur->len - pop; patch32(fix[i], d); patch32(back[i], -d);
            if (cond == 0) { b(0x11); rr(c, a); cur->rd = CF; }     /* adc a, c */
            else if (cond == 1) { b(0x0f); b(0x42 + i); rr(a, c); b(0x19); rr(c, a); cur->rd = OF | CF | ZF; }   /* cmovcc; sbb */
            else full_flags(a, c);
            if (i < 3) { b(0xeb); ends[i] = cur->len; b(0); }
        }
        for (int i = 0; i < 3; i++) cur->code[ends[i]] = cur->len - ends[i] - 1;
        if (cond == 1) cur->rd = CF | OF | ZF;
    } break;
    case 1: {                                                   /* calls through a register and memory, RET n */
        int how = rn(3);
        b(0x50 + a); b(0x50 + c);                                 /* two arguments */
        here(t);
        int pop = cur->len - 1;
        b(0x8d); b(0x80 | (t << 3) | t); int pos = cur->len; d32(0);     /* lea t, [t + function] */
        if (how == 2) { b(0x89); b(0x05 | (t << 3)); d32(JTAB + 20); b(0xff); b(0x15); d32(JTAB + 20); }
        else if (how == 1) { b(0x50 + t); b(0xff); b(0x14); b(0x24); b(0x8d); b(0x64); b(0x24); b(4); }   /* call [esp] */
        else { b(0xff); b(0xd0 + t); }
        b(0xeb); int over = cur->len; b(0);
        patch32(pos, cur->len - pop);
        b(0x8b); b(0x44 | (a << 3)); b(0x24); b(how == 1 ? 8 : 4);    /* mov a, [argument] */
        b(0x03); b(0x44 | (a << 3)); b(0x24); b(how == 1 ? 12 : 8);
        full_flags(a, c);
        b(0xc2); d16(how == 1 ? 0 : 8);
        cur->code[over] = cur->len - over - 1;
        if (how == 1) { b(0x8d); b(0x64); b(0x24); b(8); }
        full_flags(c, a);
    } break;
    case 2: {                                                   /* a loop that reads and writes its memory operand */
        uint32_t m = DATA + rn(0x3b0) * 4;
        if (rn(5) == 0) m += rn(4);
        int v = rn(6);
        while (a == 1) a = reg();
        while (c == 1 || c == a) c = reg();
        mov_ri(1, 1 + rn(40));
        int top = cur->len;
        switch (v) {
        case 0: b(0x01); b(0x05 | (a << 3)); d32(m); b(0x13); b(0x05 | (a << 3)); d32(m); break;      /* add [m],a; adc a,[m] */
        case 1: b(0xfe); b(0x05); d32(m); b(0x0f); b(0xb6); b(0x05 | (a << 3)); d32(m); b(0x01); rr(a, c); break;
        case 2: b(0x31); b(0x04 | (a << 3)); b(0x8d); d32(m); b(0x11); b(0x05 | (a << 3)); d32(m + 4); break;   /* xor [m+ecx*4] */
        case 3: b(0xc1); b(0x05); d32(m); b(1 + rn(7)); b(0x19); b(0x05 | (a << 3)); d32(m); break;       /* rol; sbb [m],a */
        case 4: b(0x66); b(0xff); b(0x0d); d32(m); b(0x66); b(0x3b); b(0x05 | (a << 3)); d32(m); b(0x0f); b(0x92); b(0xc0 + lowreg()); break;
        default: b(0x0f); b(0xc1); b(0x05 | (a << 3)); d32(m); b(0x87); b(0x05 | (c << 3)); d32(m); break;   /* xadd, xchg */
        }
        b(0x49); b(0x75); b(top - cur->len - 1);                  /* dec ecx; jnz */
        full_flags(a, c);
    } break;
    case 3: {                                                   /* FS: thread data */
        uint32_t o = TLS_FIRST + 4 * rn(14);
        for (int i = 1 + rn(4); i > 0; i--) {
            b(0x64);
            switch (rn(7)) {
            case 0: b(0x89); b(0x05 | (a << 3)); d32(o); break;
            case 1: b(0x8b); b(0x05 | (c << 3)); d32(o); break;
            case 2: b(0x01); b(0x05 | (a << 3)); d32(o); break;
            case 3: b(0xff); b(0x35); d32(o); b(0x64); b(0x8f); b(0x05); d32(o + 4); break;   /* push fs:; pop fs: */
            case 4: b(0x0f); b(0xb7); b(0x05 | (c << 3)); d32(o + 2); break;
            case 5: b(0xf0); b(0x0f); b(0xc1); b(0x05 | (a << 3)); d32(o); break;
            default: b(0xa1); d32(o); break;
            }
        }
        b(0x50 + t); b(0x64); b(0x8b); b(0x05 | (t << 3)); d32(0x18);    /* through the TEB's own address */
        b(0x01); b(0x80 | (c << 3) | t); d32(o + 8);               /* add [t + off], c */
        b(0x03); b(0x80 | (a << 3) | t); d32(o);
        b(0x58 + t);
        full_flags(a, c);
    } break;
    default: {                                                  /* faults, stepped over by the handler */
        int v = rn(4);
        int d = t == 5 ? 3 : t;
        if (v == 0) {                                          /* division by zero */
            if (d == 0 || d == 2) d = 3;
            b(0x50 + d); b(0x31); rr(d, d);
            cur->fault_off = cur->len; b(0xf7); rr(6 + rn(2), d); cur->fault_len = 2; cur->fextra = AF;
        } else {
            uint32_t bad = 0x2ffff000u;
            if (rn(2)) bad = 0x10 + rn(64) * 4;
            b(0x50 + d); mov_ri(d, bad);
            cur->fault_off = cur->len;
            if (v == 1) b(0x8b);
            else if (v == 2) b(0x89);
            else { static const int o[] = { 0x01, 0x11, 0x29, 0x31, 0x87, 0x39 }; b(o[rn(6)]); }
            b((a << 3) | d); cur->fault_len = 2;
            cur->rd = CF;
        }
        b(0x58 + d);
        full_flags(a, c);
    } break;
    }
}

/* ---------- programs ---------- */
static Item *newitem(int kind) {
    Item *i = &it[nit++];
    memset(i, 0, sizeof *i);
    i->kind = kind; i->pair = -1;
    cur = i;
    return i;
}
static void gen_one(int neutral) {
    newitem(K_PLAIN);
    if ((groups & 64) && rn(5) == 0) { g_flow(); undef_sim = (undef_sim & ~cur->def) | cur->undef; return; }
    for (;;) {
        int k = rn(100);
        if (k < 14) { if (!(sgroups & 1)) continue; g_alu(); }
        else if (k < 19) { if (!(sgroups & 1)) continue; g_unary(); }
        else if (k < 28) { if (!(sgroups & 1)) continue; g_shift(); }
        else if (k < 31) { if (!(sgroups & 1)) continue; g_shld(); }
        else if (k < 36) { if (!(sgroups & 1)) continue; g_muldiv(); }
        else if (k < 42) { if (!(sgroups & 1)) continue; g_bit(); }
        else if (k < 52) { if (!(sgroups & 1)) continue; g_move(); }
        else if (k < 68) { g_flag(); }
        else if (k < 72) { if (neutral || !(sgroups & 1)) continue; g_stack(); }
        else if (k < 73) { if (!(sgroups & 1) || rn(3)) continue; g_bcd(); }
        else {
            unsigned want = sgroups & (2 | 4 | 8 | 16 | 32);
            if (!want) continue;
            int g;
            do g = 2 << rn(5); while (!(want & g));
            if (g == 2) g_string();
            else if (g == 4) g_x87(neutral);
            else if (g == 8) g_mmx();
            else g_sse(g == 32);
        }
        break;
    }
    undef_sim = (undef_sim & ~cur->def) | cur->undef;
}
static int nblocks;
static void gen_seq(int budget, int depth) {
    while (budget > 0 && nit < MAXI - 8) {
        if (depth < 2 && rn(100) < 12 && nblocks < 5) {
            nblocks++;
            int at = nit, kind = rn(10) < 5 ? K_IF : rn(2) ? K_LOOP : K_CALL;
            Item *i = newitem(kind);
            if (kind == K_IF) { i->cc = rn(8) == 0 ? 16 : pick_cc(); i->rd = i->cc < 16 ? ccflags(i->cc) : 0; }
            if (kind == K_LOOP) {
                i->variant = rn(5);
                i->cc = 1 + rn(4);      /* rounds */
                if (i->variant >= 3) nblocks = 9;                    /* loop/loopz bodies must not nest */
            }
            unsigned before = undef_sim;
            int x87before = x87d;
            int inner = 1 + rn(budget > 6 ? 6 : budget);
            int variant = i->variant, was = incall;
            if (kind == K_CALL) incall = 1;
            gen_seq(inner, depth + 1);
            incall = was;
            (void)x87before;
            Item *e = newitem(K_END);
            e->pair = at; it[at].pair = nit - 1;
            if (kind == K_LOOP) {
                if (variant == 1) { e->def = ALL & ~CF; }               /* dec [mem]; jnz */
                if (variant == 4) { e->rd = ZF; }                       /* loopz */
                undef_sim = (undef_sim & ~e->def);
            }
            if (kind == K_IF) undef_sim |= before;
            budget -= inner + 1;
            continue;
        }
        gen_one(depth > 0);
        budget--;
    }
}
static void generate(uint32_t seed) {
    rs = seed * 2654435761u ^ 0x9e3779b9u; if (!rs) rs = 1;
    for (int i = 0; i < 8; i++) rnd();
    unsigned g = groups;
    /* one mix per seed: MMX and x87 share registers, SSE float values stay numbers without integer SSE */
    sgroups = g & 1;
    unsigned extra[] = { 2, 4, 8, 16, 32 };
    for (int i = 0; i < 5; i++) if ((g & extra[i]) && rn(3) == 0) sgroups |= extra[i];
    if (!sgroups || sgroups == 1) { if (g & 62) { do sgroups |= g & (2u << rn(5)); while (!(sgroups & ~1u)); } else sgroups = 1; }
    if ((sgroups & 4) && (sgroups & 8)) sgroups &= rn(2) ? ~4u : ~8u;
    if ((sgroups & 16) && (sgroups & 32) && (knobs & 4)) sgroups &= rn(2) ? ~16u : ~32u;
    if (!(g & 1)) sgroups &= ~1u;
    nit = 0; incall = 0; x87d = 0; undef_sim = 0; nblocks = 0;
    int total = rn(4) == 0 ? 1 + rn(5) : 4 + rn(27);
    gen_seq(total, 0);
}

/* Which items run: the dropped ones are left out, then anything that would read an undefined flag or an empty
 * x87/stack slot is dropped too (a fixed point over loops). The result depends only on the program and the mask. */
static unsigned final_undef;
static int final_x87;
static uint64_t validate(uint64_t drop) {
    for (;;) {
        for (int i = 0; i < nit; i++)
            if (it[i].pair >= 0 && ((drop >> i) & 1)) drop |= 1ull << it[i].pair;
        unsigned atloop[MAXI] = { 0 }, ifsave[MAXI];
        int x87save[MAXI], spsave[MAXI], floor[MAXI], nf;
        unsigned u = 0; int x = 0, sp = 0, bad = -1;
        for (int pass = 0; pass < 3 && bad < 0; pass++) {
            u = 0; x = 0; sp = 0; nf = 0; floor[0] = 0;
            for (int i = 0; i < nit && bad < 0; i++) {
                if ((drop >> i) & 1) continue;
                Item *c = &it[i];
                if (c->kind == K_IF) {
                    if (c->rd & u) { bad = i; break; }
                    ifsave[i] = u; x87save[i] = x; spsave[i] = sp; floor[++nf] = sp;
                } else if (c->kind == K_LOOP) {
                    u |= atloop[i]; x87save[i] = x; spsave[i] = sp; floor[++nf] = sp;
                } else if (c->kind == K_CALL) {
                    x87save[i] = x; spsave[i] = sp; sp++; floor[++nf] = sp;
                    if (knobs & 1) u = ALL;     /* SAFEFLAGS=1 drops the flags a CALL carries into the function */
                } else if (c->kind == K_END) {
                    Item *s = &it[c->pair];
                    nf--;
                    if (s->kind == K_IF) u |= ifsave[c->pair];
                    if (s->kind == K_CALL) sp--;
                    if (s->kind == K_LOOP) {
                        if (c->rd & u) { bad = c->pair; break; }
                        u = (u & ~c->def) | c->undef;
                        atloop[c->pair] |= u;
                    }
                    if (x != x87save[c->pair] || sp != spsave[c->pair]) {
                        for (int j = i - 1; j > c->pair; j--)
                            if (!((drop >> j) & 1) && it[j].kind == K_PLAIN && (it[j].x87 || it[j].sp)) { bad = j; break; }
                        if (bad < 0) bad = c->pair;
                    }
                } else {
                    c->uat = u;
                    if ((c->rd & u) || x < c->x87need || x + c->x87 > 8 || x + c->x87 < 0 || sp + c->sp < floor[nf] || sp + c->sp > 40 || x + c->x87tmp > 7) { bad = i; break; }
                    x += c->x87; sp += c->sp;
                    u = (u & ~c->def) | c->undef;
                }
            }
        }
        if (bad < 0) { final_undef = u; final_x87 = x; return drop; }
        drop |= 1ull << bad;
    }
}

/* ---------- assembling and running ---------- */
typedef struct {
    uint32_t regs[8];
    uint32_t flags;
    uint32_t mxcsr;
    uint8_t xmm[8][16];
    uint64_t mm[8];
} State;
State st_in[NT] __asm__("_st_in"), st_out[NT] __asm__("_st_out");           /* 232 bytes each */
uint32_t host_esp[NT] __asm__("_host_esp"), code_entry[NT] __asm__("_code_entry"), exit_mx __asm__("_exit_mx") = 0x1f80;
void run_code0(void), run_code1(void), run_code2(void), run_code3(void);
extern char exit_stub0[], exit_stub1[], exit_stub2[], exit_stub3[];
static void (*const run_code[NT])(void) = { run_code0, run_code1, run_code2, run_code3 };
static char *const exit_stub[NT] = { exit_stub0, exit_stub1, exit_stub2, exit_stub3 };
__asm__(
    ".text\n"
    ".macro TRAMP n\n"
    ".globl _run_code\\n\n_run_code\\n:\n"
    "  pushl %ebp\n pushl %ebx\n pushl %esi\n pushl %edi\n"
    "  movl %esp, _host_esp+4*\\n\n"
    "  movups _st_in+232*\\n+40, %xmm0\n movups _st_in+232*\\n+56, %xmm1\n movups _st_in+232*\\n+72, %xmm2\n movups _st_in+232*\\n+88, %xmm3\n"
    "  movups _st_in+232*\\n+104, %xmm4\n movups _st_in+232*\\n+120, %xmm5\n movups _st_in+232*\\n+136, %xmm6\n movups _st_in+232*\\n+152, %xmm7\n"
    "  ldmxcsr _st_in+232*\\n+36\n"
    "  movq _st_in+232*\\n+168, %mm0\n movq _st_in+232*\\n+176, %mm1\n movq _st_in+232*\\n+184, %mm2\n movq _st_in+232*\\n+192, %mm3\n"
    "  movq _st_in+232*\\n+200, %mm4\n movq _st_in+232*\\n+208, %mm5\n movq _st_in+232*\\n+216, %mm6\n movq _st_in+232*\\n+224, %mm7\n"
    "  emms\n"
    "  movl _st_in+232*\\n+16, %esp\n"
    "  pushl _st_in+232*\\n+32\n popfl\n"
    "  movl _st_in+232*\\n+0, %eax\n movl _st_in+232*\\n+4, %ecx\n movl _st_in+232*\\n+8, %edx\n movl _st_in+232*\\n+12, %ebx\n"
    "  movl _st_in+232*\\n+20, %ebp\n movl _st_in+232*\\n+24, %esi\n movl _st_in+232*\\n+28, %edi\n"
    "  jmpl *_code_entry+4*\\n\n"
    ".globl _exit_stub\\n\n_exit_stub\\n:\n"
    "  movl %eax, _st_out+232*\\n+0\n movl %ecx, _st_out+232*\\n+4\n movl %edx, _st_out+232*\\n+8\n movl %ebx, _st_out+232*\\n+12\n"
    "  movl %esp, _st_out+232*\\n+16\n movl %ebp, _st_out+232*\\n+20\n movl %esi, _st_out+232*\\n+24\n movl %edi, _st_out+232*\\n+28\n"
    "  pushfl\n popl _st_out+232*\\n+32\n cld\n"
    "  stmxcsr _st_out+232*\\n+36\n"
    "  movups %xmm0, _st_out+232*\\n+40\n movups %xmm1, _st_out+232*\\n+56\n movups %xmm2, _st_out+232*\\n+72\n movups %xmm3, _st_out+232*\\n+88\n"
    "  movups %xmm4, _st_out+232*\\n+104\n movups %xmm5, _st_out+232*\\n+120\n movups %xmm6, _st_out+232*\\n+136\n movups %xmm7, _st_out+232*\\n+152\n"
    "  emms\n fninit\n"
    "  ldmxcsr _exit_mx\n"
    "  movl _host_esp+4*\\n, %esp\n"
    "  popl %edi\n popl %esi\n popl %ebx\n popl %ebp\n ret\n"
    ".endm\n TRAMP 0\n TRAMP 1\n TRAMP 2\n TRAMP 3\n");

/* per thread: what the handler needs and saw */
typedef struct {
    int slot, fault_code, faulted, nft;
    uint32_t fault_ip, base, stk;
    struct { uint32_t at, to; unsigned mask; } ft[MAXI];
    uint64_t fh;
} Run;
static __thread Run *me;
static uint64_t fnv(uint64_t h, const void *p, size_t n) {
    const uint8_t *c = p;
    while (n--) h = (h ^ *c++) * 1099511628211ull;
    return h;
}
static int dumping;
static LONG WINAPI on_fault(EXCEPTION_POINTERS *e) {
    DWORD c = e->ExceptionRecord->ExceptionCode;
    Run *m = me;
    if (!m) return EXCEPTION_CONTINUE_SEARCH;
    if ((c >> 28) != 0xc && c != 0x80000002 && c != 0x80000003 && c != 0x80000004 && c != 0x80000001) return EXCEPTION_CONTINUE_SEARCH;
    CONTEXT *x = e->ContextRecord;
    for (int i = 0; i < m->nft; i++)
        if (m->ft[i].at == x->Eip) {                     /* an intended fault: note what is visible, step over it */
            uint32_t v[14] = { c, x->Eip - m->base, x->Eax, x->Ecx, x->Edx, x->Ebx, x->Esp, x->Ebp, x->Esi, x->Edi,
                               x->EFlags & m->ft[i].mask, 0, 0, 0 };
            if (c == 0xc0000005) { v[11] = e->ExceptionRecord->ExceptionInformation[0]; v[12] = e->ExceptionRecord->ExceptionInformation[1]; }
            if (knobs & 256) v[11] = 0;
            m->fh = fnv(m->fh, v, sizeof v);
            m->fh = fnv(m->fh, (void *)(uintptr_t)(0x30000000u + m->slot * DSPAN), 0x1800);
            if (dumping) { printf("fault"); for (int k = 0; k < 13; k++) printf(" %08x", (unsigned)v[k]); printf("\n"); }
            x->Eip = m->ft[i].to;
            return EXCEPTION_CONTINUE_EXECUTION;
        }
    if (m->fault_code) return EXCEPTION_CONTINUE_SEARCH;
    m->fault_code = c; m->fault_ip = x->Eip;
    x->Eip = (DWORD)(uintptr_t)exit_stub[m->slot];
    x->Esp = m->stk;
    x->EFlags &= ~0x400;
    return EXCEPTION_CONTINUE_EXECUTION;
}

static uint8_t *out;
static void e1(int x) { *out++ = (uint8_t)x; }
static void e32(uint32_t x) { memcpy(out, &x, 4); out += 4; }
static void assemble(uint32_t seed, uint64_t drop, Run *m) {
    uint8_t *base = (uint8_t *)(uintptr_t)(CODE + (seed % NSLOT) * SLOT);
    if (knobs & 64) base += 0x1000 - 1 - seed % 61;    /* the code runs over a page boundary */
    m->base = (uint32_t)(uintptr_t)base; m->nft = 0;
    uint8_t *patch[MAXI], *top[MAXI];
    out = base;
    int has_x87 = sgroups & 4;
    e1(0xfc);                                          /* cld */
    if (has_x87) {
        e1(0xdb); e1(0xe3);                              /* fninit */
        e1(0xd9); e1(0x2d); e32((uint32_t)(uintptr_t)(AUX + 0x118));   /* fldcw: 53 bit, as Windows */
    }
    for (int i = 0; i < nit; i++) {
        if ((drop >> i) & 1) continue;
        Item *c = &it[i];
        uint32_t ctr = AUX + 0x400 + 8 * (c->kind == K_END ? c->pair : i);
        if (c->kind == K_PLAIN) {
            if (c->fault_len) {
                int n = m->nft++;
                m->ft[n].at = (uint32_t)(uintptr_t)out + c->fault_off;
                m->ft[n].to = m->ft[n].at + c->fault_len;
                m->ft[n].mask = knobs & 128 ? 0 : (ALL | DF) & ~(c->uat | c->fextra);
            }
            memcpy(out, c->code, c->len); out += c->len;
        }
        else if (c->kind == K_IF) {
            if (c->cc < 16) { e1(0x0f); e1(0x80 + c->cc); e32(0); } else { e1(0xe9); e32(0); }
            patch[i] = out;
        } else if (c->kind == K_LOOP) {
            e1(0xc7); e1(0x05); e32(ctr); e32(c->cc);
            if (c->variant >= 3) { e1(0xb9); e32(c->cc); }         /* mov ecx, n for loop / loopz */
            top[i] = out;
            if (c->variant >= 3) { e1(0x89); e1(0x0d); e32(ctr); }  /* the body may change ecx */
        } else if (c->kind == K_CALL) {
            e1(0xe8); e32(5);                                 /* call body */
            patch[i] = out; e1(0xe9); e32(0);                  /* jmp past it */
        } else {
            Item *s = &it[c->pair];
            if (s->kind == K_IF) { int32_t d = out - patch[c->pair]; memcpy(patch[c->pair] - 4, &d, 4); }
            else if (s->kind == K_CALL) {
                e1(0xc3);
                int32_t d = out - (patch[c->pair] + 5); memcpy(patch[c->pair] + 1, &d, 4);
            } else if (s->variant == 1) {                        /* dec dword [ctr]; jnz */
                e1(0xff); e1(0x0d); e32(ctr); e1(0x0f); e1(0x85); e32((uint32_t)(top[c->pair] - (out + 4)));
            } else if (s->variant <= 2) {                        /* counter in memory, flags and ecx kept */
                e1(0x89); e1(0x0d); e32(ctr + 4);                 /* save ecx */
                e1(0x8b); e1(0x0d); e32(ctr);
                e1(0x8d); e1(0x49); e1(0xff);                      /* lea ecx,[ecx-1] */
                e1(0x89); e1(0x0d); e32(ctr);
                e1(0xe3); e1(6 + 5);                              /* jecxz done */
                e1(0x8b); e1(0x0d); e32(ctr + 4);
                e1(0xe9); e32((uint32_t)(top[c->pair] - (out + 4)));
                e1(0x8b); e1(0x0d); e32(ctr + 4);                 /* done: */
            } else {                                              /* loop / loopz back to the top */
                e1(0x8b); e1(0x0d); e32(ctr);
                e1(s->variant == 3 ? 0xe2 : 0xe1); e1(2);          /* loop/loopz again */
                e1(0xeb); e1(5);                                   /* out */
                e1(0xe9); e32((uint32_t)(top[c->pair] - (out + 4)));
            }
        }
    }
    if (has_x87) for (int i = 0; i < final_x87; i++) { e1(0xdd); e1(0x1d); e32(XOUT + 8 * i); }
    if (sgroups & 8) { for (int i = 0; i < 8; i++) { e1(0x0f); e1(0x7f); e1(0x05 | (i << 3)); e32(XOUT + 0x100 + 8 * i); } e1(0x0f); e1(0x77); }
    e1(0xe9); e32((uint32_t)((uint8_t *)exit_stub[m->slot] - (out + 4)));
    FlushInstructionCache(GetCurrentProcess(), base, out - base);
    code_entry[m->slot] = (uint32_t)(uintptr_t)base;
}

/* Special values travel as bits: a float passed through an x87 register changes (signalling NaN). */
static uint64_t special(void) {
    static const uint64_t sp[] = { 0x7ff8000000000000ull, 0xfff8000000000001ull, 0x7ff0000000000001ull, 0x7ff0000000000000ull,
        0xfff0000000000000ull, 0x0000000000000001ull, 0x800fffffffffffffull, 0x7fefffffffffffffull, 0x43e0000000000000ull,
        0x41dfffffffc00000ull, 0xc1e0000000200000ull, 0x41e0000000000000ull, 0x8000000000000000ull, 0x40dfffc000000000ull };
    return sp[rn(sizeof sp / 8)];
}
static double number(void) {
    static const double v[] = { 0.0, 1.0, -1.0, 0.5, -0.5, 1.5, 2.5, -2.5, 3.0, 100.0, 255.0, 256.0, 32767.0, -32768.0, 65535.0, 1e6, -1e6, 0.1, 1.0 / 3 };
    if (rn(2)) return v[rn(sizeof v / 8)];
    int whole = (int)rnd();                 /* one call per statement: every compiler draws them in the same order */
    whole >>= rn(28);
    return whole / (double)(1 << rn(12));
}
static uint32_t special_f(void) {
    static const uint32_t sp[] = { 0x7fc00000, 0xffc00001, 0x7f800001, 0x7f800000, 0xff800000, 0x00000001, 0x807fffff, 0x7f7fffff,
        0x4f000000, 0xcf000001, 0x80000000 };
    return sp[rn(sizeof sp / 4)];
}
static void init_state(uint32_t seed, int round, State *in) {
    rs = (seed + 77) * 2246822519u + round * 0x6c8e9cf5u; if (!rs) rs = 5;
    for (int i = 0; i < 8; i++) rnd();
    for (int i = 0; i < 8; i++) in->regs[i] = interesting();
    in->regs[4] = STK_INIT;
    in->flags = 0x202 | (rnd() & (ALL | DF));
    in->mxcsr = 0x1f80 | ((knobs & 36) || rn(3) ? 0 : (rn(4) << 13) | (rn(4) == 0 ? 0x8040 : 0));
    uint32_t *d = (uint32_t *)(uintptr_t)DATA;
    for (int i = 0; i < 0x1000 / 4; i++) d[i] = rn(3) == 0 ? interesting() : rnd();
    for (int i = 0x800 / 4; i < 0xc00 / 4; i++) if (rn(2)) d[i] = d[i - 0x400 / 4];
    uint8_t *f = (uint8_t *)(uintptr_t)FDAT;
    for (int i = 0; i < 0x800; i += 16) {
        int kind = rn(3);
        for (int j = 0; j < 16;) {
            int spec = !(knobs & 4) && rn(6) == 0;
            if (kind == 0 || (kind == 2 && rn(2))) {
                if (spec) { uint32_t v = special_f(); memcpy(f + i + j, &v, 4); }
                else { float v = (float)number(); memcpy(f + i + j, &v, 4); }
                j += 4; }
            else { if (j & 4) { float v = (float)number(); memcpy(f + i + j, &v, 4); j += 4; continue; } if (spec) { uint64_t v = special(); memcpy(f + i + j, &v, 8); }
                else { double v = number(); memcpy(f + i + j, &v, 8); }
                j += 8; }
        }
    }
    for (int i = 0; i < 8; i++) {
        if (sgroups & 32) memcpy(in->xmm[i], f + 16 * rn(0x80), 16);
        else for (int j = 0; j < 4; j++) { uint32_t v = interesting(); memcpy(in->xmm[i] + 4 * j, &v, 4); }
        uint32_t lo = interesting(), hi = interesting(); in->mm[i] = ((uint64_t)hi << 32) | lo;
    }
    uint32_t *a = (uint32_t *)(uintptr_t)AUX;
    memset(a, 0, 0x800);
    *(uint16_t *)(uintptr_t)(AUX + 0x118) = 0x027f;
    memset((void *)(uintptr_t)XOUT, 0, 0x200);
    uint32_t *s = (uint32_t *)(uintptr_t)(STK_TOP - 1024);
    for (int i = 0; i < 256; i++) s[i] = interesting();
    if (groups & 64) for (int i = 0; i < 16; i++) __writefsdword(TLS_FIRST + 4 * i, interesting());
}

static void canon(uint8_t *p, int n) {
    for (int i = 0; i + 8 <= n; i += 8) {
        uint64_t q; memcpy(&q, p + i, 8);
        if ((q & 0x7ff0000000000000ull) == 0x7ff0000000000000ull && (q & 0x000fffffffffffffull) && (q & 0x0008000000000000ull)) { q = 0x7ff8000000000000ull; memcpy(p + i, &q, 8); continue; }
        for (int j = 0; j < 8; j += 4) {
            uint32_t v; memcpy(&v, p + i + j, 4);
            if ((v & 0x7f800000) == 0x7f800000 && (v & 0x007fffff)) { v = 0x7fc00000; memcpy(p + i + j, &v, 4); }
        }
    }
}

static void dump_state(const State *o, const Run *m) {
    static const char *rname[] = { "eax", "ecx", "edx", "ebx", "esp", "ebp", "esi", "edi" };
    for (int i = 0; i < 8; i++) printf("%s=%08x ", rname[i], (unsigned)o->regs[i]);
    printf("\nflags=%03x (undefined %03x) mxcsr=%04x fault=%08x at %08x\n", (unsigned)o->flags & (ALL | DF) & ~final_undef, final_undef, (unsigned)o->mxcsr & ~0x3f, (unsigned)m->fault_code, (unsigned)m->fault_ip);
    for (int i = 0; i < 8; i++) { printf("xmm%d=", i); for (int j = 15; j >= 0; j--) printf("%02x", o->xmm[i][j]); printf(i & 1 ? "\n" : " "); }
    const uint32_t *xo = (const uint32_t *)(uintptr_t)XOUT;
    for (int i = 0; i < 8; i++) printf("st%d=%08x%08x ", i, (unsigned)xo[2 * i + 1], (unsigned)xo[2 * i]);
    printf("\n");
    for (int i = 0; i < 8; i++) printf("mm%d=%08x%08x ", i, (unsigned)xo[0x40 + 2 * i + 1], (unsigned)xo[0x40 + 2 * i]);
    printf("\n");
}
/* Everything but the run itself happens under one lock: the generator and the hashing use globals. */
static CRITICAL_SECTION lock;
static uint64_t run_seed(uint32_t seed, uint64_t drop, Run *m) {
    int t = m->slot;
    me = m;
    EnterCriticalSection(&lock);
    databs = 0x30000000u + t * DSPAN;
    generate(seed);
    drop = validate(drop);
    unsigned my_sgroups = sgroups, my_undef = final_undef;
    int my_x87 = final_x87;
    m->stk = STK_INIT;
    uint64_t h = 14695981039346656037ull;
    assemble(seed, drop, m);
    if (dumping) {
        printf("items (kept marked +):\n");
        for (int i = 0; i < nit; i++) {
            printf("%c %2d %s", (drop >> i) & 1 ? '-' : '+', i, it[i].kind == K_IF ? "IF" : it[i].kind == K_LOOP ? "LOOP" : it[i].kind == K_CALL ? "CALL" : it[i].kind == K_END ? "END" : "");
            if (it[i].kind == K_IF) printf(" cc=%d", it[i].cc);
            if (it[i].kind == K_LOOP) printf(" variant=%d n=%d", it[i].variant, it[i].cc);
            if (it[i].pair >= 0) printf(" pair=%d", it[i].pair);
            printf(" ");
            for (int j = 0; j < it[i].len; j++) printf("%02x", it[i].code[j]);
            printf("\n");
        }
        printf("nitems %d groups %u dropped %08x%08x\nCODE ", nit, sgroups, (unsigned)(drop >> 32), (unsigned)drop);
        for (uint8_t *p = (uint8_t *)(uintptr_t)code_entry[t]; p < out; p++) printf("%02x", *p);
        printf("\n");
    }
    fflush(stdout);
    for (int round = 0; round < 3; round++) {
        databs = 0x30000000u + t * DSPAN; sgroups = my_sgroups; final_undef = my_undef; final_x87 = my_x87;
        State *in = &st_in[t], *o = &st_out[t];
        init_state(seed, round, in);
        if (dumping) { printf("-- round %d in: ", round); for (int i = 0; i < 8; i++) printf("%08x ", (unsigned)in->regs[i]); printf("flags=%03x mxcsr=%04x\n", (unsigned)in->flags, (unsigned)in->mxcsr); fflush(stdout); }
        uint8_t *before = NULL;
        static uint8_t snap[0x2000];
        if (dumping) { memcpy(snap, (void *)(uintptr_t)DATA, 0x1800); before = snap; }
        memset(o, 0, sizeof *o);
        m->fault_code = 0;
        m->fh = 0;
        LeaveCriticalSection(&lock);
        run_code[t]();
        EnterCriticalSection(&lock);
        databs = 0x30000000u + t * DSPAN; sgroups = my_sgroups; final_undef = my_undef; final_x87 = my_x87;
        uint32_t fl = o->flags & (ALL | DF) & ~final_undef;
        uint32_t mx = o->mxcsr & ~0x3f;
        if (knobs & 2) {
            for (int i = 0; i < 8; i++) canon(o->xmm[i], 16);
            canon((uint8_t *)(uintptr_t)XOUT, 64);
        }
        uint32_t esp = o->regs[4];
        uint64_t r = 14695981039346656037ull;
        r = fnv(r, o->regs, sizeof o->regs);
        r = fnv(r, &fl, 4);
        r = fnv(r, &mx, 4);
        r = fnv(r, o->xmm, sizeof o->xmm);
        r = fnv(r, (void *)(uintptr_t)DATA, 0x1800);
        r = fnv(r, (void *)(uintptr_t)XOUT, 0x140);
        if (esp >= STK_TOP - 4096 && esp <= STK_TOP) r = fnv(r, (void *)(uintptr_t)esp, STK_TOP - esp);
        if (m->fault_code) { r = fnv(r, &m->fault_code, 4); m->faulted = m->fault_code; }
        if (groups & 64) {
            r = fnv(r, &m->fh, 8);
            for (int i = 0; i < 16; i++) { uint32_t v = __readfsdword(TLS_FIRST + 4 * i); r = fnv(r, &v, 4); }
        }
        h = fnv(h, &r, 8);
        if (dumping) {
            dump_state(o, m);
            for (int i = 0; i < 0x1800; i += 4)
                if (memcmp((void *)(uintptr_t)(DATA + i), before + i, 4)) printf("mem[%04x]=%08x ", i, *(unsigned *)(uintptr_t)(DATA + i));
            printf("\nstack:");
            if (esp >= STK_TOP - 4096 && esp <= STK_INIT) for (uint32_t a = esp; a < STK_INIT + 16; a += 4) printf(" %08x", *(unsigned *)(uintptr_t)a);
            printf("\nround hash %08x%08x\n", (unsigned)(r >> 32), (unsigned)r);
        }
    }
    LeaveCriticalSection(&lock);
    return h;
}

static void print_seed(uint32_t seed, Run *m) {
    uint64_t h = run_seed(seed, 0, m);
    char f[24] = "";
    if (m->faulted) sprintf(f, " fault %08x", (unsigned)m->faulted);
    printf("%u %08x%08x%s\n", (unsigned)seed, (unsigned)(h >> 32), (unsigned)h, f); fflush(stdout); m->faulted = 0;
}
static Run runs[NT];
static uint32_t t_first, t_count, t_n;
static DWORD WINAPI worker(void *arg) {                  /* thread t takes the seeds first+t, first+t+n, ... */
    Run *m = arg;
    for (uint32_t i = m->slot; i < t_count; i += t_n) print_seed(t_first + i, m);
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 3) return 2;
    for (int i = 0; i < NT; i++) {
        runs[i].slot = i;
        if (!VirtualAlloc((void *)(uintptr_t)(0x30000000u + i * DSPAN), 0x21000, MEM_RESERVE | MEM_COMMIT, PAGE_READWRITE)) { printf("cannot allocate\n"); return 1; }
    }
    if (!VirtualAlloc((void *)(uintptr_t)CODE, (NSLOT + 1) * SLOT, MEM_RESERVE | MEM_COMMIT, PAGE_EXECUTE_READWRITE)) {
        printf("cannot allocate\n"); return 1;
    }
    InitializeCriticalSection(&lock);
    AddVectoredExceptionHandler(1, on_fault);
    build_sse();
    setvbuf(stdout, NULL, _IOLBF, 4096);
    if (!strcmp(argv[1], "run") && argc >= 6) {
        uint32_t first = strtoul(argv[2], 0, 0), count = strtoul(argv[3], 0, 0);
        groups = strtoul(argv[4], 0, 0); knobs = strtoul(argv[5], 0, 0);
        for (uint32_t s = first; s < first + count; s++) print_seed(s, &runs[0]);
    } else if (!strcmp(argv[1], "threads") && argc >= 7) {
        HANDLE h[NT];
        t_n = strtoul(argv[2], 0, 0); t_first = strtoul(argv[3], 0, 0); t_count = strtoul(argv[4], 0, 0);
        groups = strtoul(argv[5], 0, 0); knobs = strtoul(argv[6], 0, 0);
        if (t_n < 1 || t_n > NT) return 2;
        for (uint32_t i = 0; i < t_n; i++) h[i] = CreateThread(0, 0, worker, &runs[i], 0, 0);
        WaitForMultipleObjects(t_n, h, TRUE, INFINITE);
    } else if (!strcmp(argv[1], "jobs")) {
        FILE *f = fopen(argv[2], "r");
        if (!f) return 1;
        unsigned id, seed, g, k; unsigned long long mask;
        while (fscanf(f, "%u %u %u %u %llx", &id, &seed, &g, &k, &mask) == 5) {
            groups = g; knobs = k;
            uint64_t h = run_seed(seed, mask, &runs[0]);
            printf("%u %08x%08x\n", id, (unsigned)(h >> 32), (unsigned)h); fflush(stdout);
        }
        fclose(f);
    } else if (!strcmp(argv[1], "dump") && argc >= 6) {
        uint32_t seed = strtoul(argv[2], 0, 0);
        groups = strtoul(argv[3], 0, 0); knobs = strtoul(argv[4], 0, 0);
        dumping = 1;
        run_seed(seed, strtoull(argv[5], 0, 16), &runs[0]);
    } else return 2;
    printf("done\n");
    return 0;
}
