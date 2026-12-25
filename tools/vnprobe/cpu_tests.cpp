// seh.* and cpu.*: CPU behaviour that 32-bit games, packers and copy protections depend on and
// that an x86 emulator has to reproduce (exception codes and registers, self-modifying code,
// RDTSC, x87 integer copies). 32-bit only: 64-bit games use another emulator path.
// Every expectation is what x86 Windows does.
#include "common.h"

#ifdef __i386__
#include <cstring>
#include <cstdint>

namespace {

struct Seen {
    DWORD code, flags, nparams, eax, edx, eip;
    ULONG_PTR info0, info1;
    uint32_t address;
};

static Seen g_seen[64];
static volatile int g_count;
static int g_skip;            // bytes to step over, 0 = run the instruction again
static void (*g_fix)(Seen&, CONTEXT*);
static volatile bool g_armed;

static LONG CALLBACK handler(EXCEPTION_POINTERS* e) {
    if (!g_armed) return EXCEPTION_CONTINUE_SEARCH;
    EXCEPTION_RECORD* r = e->ExceptionRecord;
    CONTEXT* c = e->ContextRecord;
    if (r->ExceptionCode >= 0xe0000000 || r->ExceptionCode == 0x406d1388) return EXCEPTION_CONTINUE_SEARCH;
    if (g_count >= 64) return EXCEPTION_CONTINUE_SEARCH;   // looping: let it crash
    Seen& s = g_seen[g_count];
    s.code = r->ExceptionCode; s.flags = r->ExceptionFlags; s.nparams = r->NumberParameters;
    s.info0 = r->NumberParameters > 0 ? r->ExceptionInformation[0] : 0;
    s.info1 = r->NumberParameters > 1 ? r->ExceptionInformation[1] : 0;
    s.address = (uint32_t)(uintptr_t)r->ExceptionAddress;
    s.eax = c->Eax; s.edx = c->Edx; s.eip = c->Eip;
    g_count++;
    c->Eip += g_skip;
    if (g_fix) g_fix(s, c);
    return EXCEPTION_CONTINUE_EXECUTION;
}

struct Armed {
    PVOID h;
    Armed(int skip, void (*fix)(Seen&, CONTEXT*) = NULL) {
        g_count = 0; g_skip = skip; g_fix = fix;
        h = AddVectoredExceptionHandler(1, handler);
        g_armed = true;
    }
    ~Armed() { g_armed = false; RemoveVectoredExceptionHandler(h); }
};

static std::string dump(const Seen& s) {
    return fmt("code=%08lx flags=%lu params=%lu info=%08lx,%08lx addr=%08x eip=%08lx eax=%08lx",
               s.code, s.flags, s.nparams, (unsigned long)s.info0, (unsigned long)s.info1, s.address, s.eip, s.eax);
}

// One exception with the given code, continuable, at instruction `at`, with EAX intact.
static Result expectOne(DWORD code, uint32_t at, uint32_t eax) {
    if (g_count != 1) return res(ST_FAIL, "%d exceptions, expected 1%s%s", g_count, g_count ? "; first " : "", g_count ? dump(g_seen[0]).c_str() : "");
    const Seen& s = g_seen[0];
    if (s.code != code || s.flags != 0 || s.address != at || s.eip != at || s.eax != eax)
        return res(ST_FAIL, "got %s; expected code=%08lx flags=0 addr=eip=%08x eax=%08x", dump(s).c_str(), code, at, eax);
    return res(ST_PASS, "%s", dump(s).c_str());
}

static char* page(DWORD protect, DWORD type = MEM_COMMIT | MEM_RESERVE, size_t size = 4096) {
    return (char*)VirtualAlloc(NULL, size, type, protect);
}

// A write to a read-only page. Also checks that flags and an XMM register survive the round trip.
__attribute__((target("sse2"))) static Result writeFault() {
    char* ro = page(PAGE_READONLY);
    uint32_t at = 0, xmm = 0; unsigned char zf = 0;
    {
        Armed a(3);
        __asm__ volatile(
            "movl $1f, %0\n\t"
            "movl $0x01020304, %%eax\n\t"
            "movd %%eax, %%xmm1\n\t"
            "paddd %%xmm1, %%xmm1\n\t"
            "movl $0x11223344, %%eax\n\t"
            "cmpl %%eax, %%eax\n\t"
            "1: .byte 0xc6, 0x01, 0x00\n\t"      /* movb $0, (%ecx) */
            "sete %2\n\t"
            "movd %%xmm1, %1\n\t"
            : "=m"(at), "=r"(xmm), "=q"(zf)
            : "c"(ro)
            : "eax", "memory", "cc", "xmm1");
    }
    Result r = expectOne(EXCEPTION_ACCESS_VIOLATION, at, 0x11223344);
    if (r.st != ST_PASS) return r;
    const Seen& s = g_seen[0];
    if (s.nparams != 2 || s.info0 != 1 || s.info1 != (ULONG_PTR)ro) return res(ST_FAIL, "wrong access info: %s", dump(s).c_str());
    if (!zf || xmm != 0x02040608) return res(ST_FAIL, "state lost after continuing: zf=%d xmm1=%08x (expected 1, 02040608)", zf, xmm);
    return r;
}

static Result readFault() {
    char* na = page(PAGE_NOACCESS);
    uint32_t at = 0;
    {
        Armed a(2);
        __asm__ volatile(
            "movl $1f, %0\n\t"
            "movl $0x55, %%eax\n\t"
            "1: .byte 0x8a, 0x11\n\t"            /* movb (%ecx), %dl */
            : "=m"(at) : "c"(na) : "eax", "edx", "memory");
    }
    Result r = expectOne(EXCEPTION_ACCESS_VIOLATION, at, 0x55);
    if (r.st == ST_PASS && (g_seen[0].nparams != 2 || g_seen[0].info0 != 0 || g_seen[0].info1 != (ULONG_PTR)na))
        return res(ST_FAIL, "wrong access info: %s", dump(g_seen[0]).c_str());
    return r;
}

// Commit-on-fault buffer (growing allocators, some engines' image caches): the handler commits
// the page and the faulting store runs again, in the middle of an SSE fill loop.
static void commitPage(Seen& s, CONTEXT*) {
    if (s.code == EXCEPTION_ACCESS_VIOLATION && s.nparams == 2)
        VirtualAlloc((void*)(s.info1 & ~(ULONG_PTR)4095), 4096, MEM_COMMIT, PAGE_READWRITE);
}
__attribute__((target("sse2"))) static Result commitOnWrite() {
    const int pages = 8, size = pages * 4096;
    uint32_t* mem = (uint32_t*)page(PAGE_NOACCESS, MEM_RESERVE, size);
    {
        Armed a(0, commitPage);
        __asm__ volatile(
            "movl $1, %%eax\n\t"
            "movd %%eax, %%xmm2\n\t"
            "pshufd $0, %%xmm2, %%xmm2\n\t"
            "movdqa %%xmm2, %%xmm3\n\t"
            "1:\n\t"
            "movdqu %%xmm3, (%%edi)\n\t"
            "paddd %%xmm2, %%xmm3\n\t"
            "addl $16, %%edi\n\t"
            "decl %%ecx\n\t"
            "jnz 1b\n\t"
            : "+D"(mem)
            : "c"(size / 16)
            : "eax", "memory", "cc", "xmm2", "xmm3");
    }
    mem -= size / 4;
    if (g_count != pages) return res(ST_FAIL, "%d faults for %d pages%s%s", g_count, pages, g_count ? "; first " : "", g_count ? dump(g_seen[0]).c_str() : "");
    for (int i = 0; i < size / 4; i++)
        if (mem[i] != (uint32_t)(i / 4 + 1)) return res(ST_FAIL, "wrong data at dword %d: %u (registers lost at a fault)", i, mem[i]);
    return res(ST_PASS, "%d pages committed by the handler, data intact", pages);
}

#define PRIV_TEST(insn, len)                                                   \
    {                                                                          \
        Armed a(len);                                                          \
        __asm__ volatile("movl $1f, %0\n\t"                                    \
                         "movl $0x22, %%eax\n\t"                               \
                         "1: " insn "\n\t"                                     \
                         : "=m"(at) : "d"(0x3f8) : "eax", "memory");           \
    }

static Result priv() {
    uint32_t at = 0;
    std::string got;
    PRIV_TEST("hlt", 1)
    Result r = expectOne(EXCEPTION_PRIV_INSTRUCTION, at, 0x22);
    if (r.st != ST_PASS) return res(ST_FAIL, "hlt: %s", r.msg.c_str());
    got = "hlt " + r.msg;
    PRIV_TEST("cli", 1)
    r = expectOne(EXCEPTION_PRIV_INSTRUCTION, at, 0x22);
    if (r.st != ST_PASS) return res(ST_FAIL, "cli: %s", r.msg.c_str());
    PRIV_TEST(".byte 0xec", 1)   // inb %dx, %al: virtual machine detection probes ports
    r = expectOne(EXCEPTION_PRIV_INSTRUCTION, at, 0x22);
    if (r.st != ST_PASS) return res(ST_FAIL, "in: %s", r.msg.c_str());
    return res(ST_PASS, "%s; cli, in too", got.c_str());
}

static Result int3() {
    uint32_t at = 0;
    {
        Armed a(1);
        __asm__ volatile("movl $1f, %0\n\t"
                         "movl $0x33, %%eax\n\t"
                         "1: int3\n\t"
                         : "=m"(at) :: "eax", "memory");
    }
    Result r = expectOne(EXCEPTION_BREAKPOINT, at, 0x33);
    if (r.st == ST_PASS && g_seen[0].nparams < 1) return res(ST_FAIL, "breakpoint without parameters: %s", dump(g_seen[0]).c_str());
    return r;
}

static Result div0() {
    uint32_t at = 0;
    {
        Armed a(2);
        __asm__ volatile("movl $1f, %0\n\t"
                         "movl $0x1234, %%eax\n\t"
                         "xorl %%edx, %%edx\n\t"
                         "1: .byte 0xf7, 0xf1\n\t"   /* divl %ecx */
                         : "=m"(at) : "c"(0) : "eax", "edx", "memory", "cc");
    }
    return expectOne(EXCEPTION_INT_DIVIDE_BY_ZERO, at, 0x1234);
}

static Result illegal() {
    uint32_t at = 0;
    {
        Armed a(2);
        __asm__ volatile("movl $1f, %0\n\t"
                         "movl $0x44, %%eax\n\t"
                         "1: ud2\n\t"
                         : "=m"(at) :: "eax", "memory");
    }
    return expectOne(EXCEPTION_ILLEGAL_INSTRUCTION, at, 0x44);
}

// Trap flag (anti-debug code and unpackers): set by popf it traps after the next instruction,
// set again by the handler it traps after exactly one more.
static void stepAgain(Seen&, CONTEXT* c) {
    if (g_count == 1) c->EFlags |= 0x100;
    else c->EFlags &= ~0x100;
}
static Result singleStep() {
    uint32_t first = 0, second = 0, edx = 0;
    {
        Armed a(0, stepAgain);
        __asm__ volatile("movl $2f, %0\n\t"
                         "movl $3f, %1\n\t"
                         "xorl %%edx, %%edx\n\t"
                         "pushfl\n\t"
                         "orl $0x100, (%%esp)\n\t"
                         "popfl\n\t"
                         "incl %%edx\n\t"
                         "2: incl %%edx\n\t"
                         "3: incl %%edx\n\t"
                         "incl %%edx\n\t"
                         : "=m"(first), "=m"(second), "=d"(edx) :: "memory", "cc");
    }
    if (g_count != 2) return res(ST_FAIL, "%d traps, expected 2%s%s", g_count, g_count ? "; first " : "", g_count ? dump(g_seen[0]).c_str() : "");
    const uint32_t want[2] = {first, second};
    for (int i = 0; i < 2; i++) {
        const Seen& s = g_seen[i];
        if (s.code != EXCEPTION_SINGLE_STEP || s.flags || s.address != want[i] || s.eip != want[i] || s.edx != (DWORD)(i + 1))
            return res(ST_FAIL, "trap %d: %s edx=%lu; expected code=80000004 at %08x edx=%d", i + 1, dump(s).c_str(), s.edx, want[i], i + 1);
    }
    if (edx != 4) return res(ST_FAIL, "edx=%u after stepping, expected 4", edx);
    return res(ST_PASS, "2 traps at the expected instructions");
}

static Result guardPage() {
    // Well inside its own region: Wine takes a guard page that touches the top of a thread
    // stack for stack growth and raises nothing.
    char* g = page(PAGE_READWRITE, MEM_COMMIT | MEM_RESERVE, 0x20000) + 0x10000;
    DWORD old;
    VirtualProtect(g, 4096, PAGE_READWRITE | PAGE_GUARD, &old);
    MEMORY_BASIC_INFORMATION m = {};
    VirtualQuery(g, &m, sizeof m);
    {
        Armed a(0);
        *(volatile uint32_t*)(g + 16) = 0xcafef00d;
        *(volatile uint32_t*)(g + 20) = 1;   // the guard is gone after the first hit
    }
    if (g_count != 1) return res(ST_FAIL, "%d exceptions, expected 1 (page %p protect=%lx)%s%s", g_count, g, m.Protect, g_count ? "; first " : "", g_count ? dump(g_seen[0]).c_str() : "");
    const Seen& s = g_seen[0];
    if (s.code != (DWORD)STATUS_GUARD_PAGE_VIOLATION || s.flags || s.nparams != 2 || s.info0 != 1 || s.info1 != (ULONG_PTR)(g + 16))
        return res(ST_FAIL, "got %s", dump(s).c_str());
    if (*(uint32_t*)(g + 16) != 0xcafef00d) return res(ST_FAIL, "the retried write is lost");
    return res(ST_PASS, "%s", dump(s).c_str());
}

// The guard page is first touched in the middle of a loop that keeps a sum in an XMM register,
// another on the x87 stack and the loop counter's flags: the program must go on with all of them.
__attribute__((target("sse2"))) static Result guardInLoop() {
    char* g = page(PAGE_READWRITE, MEM_COMMIT | MEM_RESERVE, 0x20000) + 0x10000;
    DWORD old;
    VirtualProtect(g + 4096, 4096, PAGE_READWRITE | PAGE_GUARD, &old);
    uint32_t xmm = 0; int32_t fpu = 0;
    {
        Armed a(0);
        char* at = g;
        int n = 2048;   // two pages of dwords
        __asm__ volatile("pxor %%xmm1, %%xmm1\n\t"
                         "movl $1, %%eax\n\t"
                         "movd %%eax, %%xmm2\n\t"
                         "fldz\n\t"
                         "1:\n\t"
                         "paddd %%xmm2, %%xmm1\n\t"
                         "fld1\n\t"
                         "faddp\n\t"
                         "movl %1, (%0)\n\t"
                         "addl $4, %0\n\t"
                         "decl %1\n\t"
                         "jnz 1b\n\t"
                         "movd %%xmm1, %2\n\t"
                         "fistpl %3\n\t"
                         : "+r"(at), "+r"(n), "=&r"(xmm), "=m"(fpu) :: "eax", "memory", "cc", "xmm1", "xmm2", "st");
    }
    if (g_count != 1) return res(ST_FAIL, "%d exceptions, expected 1", g_count);
    const Seen& s = g_seen[0];
    if (s.code != (DWORD)STATUS_GUARD_PAGE_VIOLATION || s.info1 != (ULONG_PTR)(g + 4096)) return res(ST_FAIL, "got %s", dump(s).c_str());
    if (s.address != s.eip) return res(ST_FAIL, "exception address %08x is not the instruction (eip %08lx)", s.address, s.eip);
    int lost = 0;
    for (int i = 0; i < 2048; i++) if (((uint32_t*)g)[i] != (uint32_t)(2048 - i)) lost++;
    if (xmm != 2048 || fpu != 2048 || lost)
        return res(ST_FAIL, "state lost after the handler: xmm=%u fpu=%d (both 2048), %d stores wrong", xmm, (int)fpu, lost);
    return res(ST_PASS, "sums and stores intact");
}

// Old code and runtimes probe pointers; a hang here freezes the game at 100% CPU.
static Result badPtr() {
    char* rw = page(PAGE_READWRITE);
    char* ro = page(PAGE_READONLY);
    char* na = page(PAGE_NOACCESS);
    char* gone = page(PAGE_READWRITE);
    VirtualFree(gone, 0, MEM_RELEASE);
    BOOL a = IsBadWritePtr(rw, 4), b = IsBadWritePtr(ro, 4), c = IsBadWritePtr(na, 4), d = IsBadWritePtr(gone, 4);
    BOOL e = IsBadReadPtr(ro, 4), f = IsBadReadPtr(na, 4);
    std::string s = fmt("IsBadWritePtr rw=%d ro=%d noaccess=%d freed=%d, IsBadReadPtr ro=%d noaccess=%d", a, b, c, d, e, f);
    return res(!a && b && c && d && !e && f ? ST_PASS : ST_FAIL, "%s", s.c_str());
}

// 64-bit copies through the FPU (old blitters and memcpy): needs 80-bit precision or an emulator
// that keeps the integer exact.
__attribute__((noinline)) static void fildCopy(void* dst, const void* src, int n) {
    __asm__ volatile("1:\n\t"
                     "fildll (%1)\n\t"
                     "fistpll (%0)\n\t"
                     "addl $8, %1\n\t"
                     "addl $8, %0\n\t"
                     "decl %2\n\t"
                     "jnz 1b\n\t"
                     : "+r"(dst), "+r"(src), "+r"(n) :: "memory", "cc");
}
static Result fildTest() {
    const int n = 512;
    static uint64_t src[n], dst[n];
    uint64_t v = 0x123456789abcdef1ull;
    for (int i = 0; i < n; i++) { src[i] = v; v = v * 6364136223846793005ull + 1442695040888963407ull; }
    src[0] = 0x7fffffffffffffffull; src[1] = 0x8000000000000001ull; src[2] = 0x0020000000000001ull; src[3] = 0xfffffffffffffffeull;
    fildCopy(dst, src, n);
    int bad = 0, first = -1;
    for (int i = 0; i < n; i++) if (src[i] != dst[i]) { bad++; if (first < 0) first = i; }
    if (bad) return res(ST_FAIL, "FILD/FISTP copy changed %d of %d values, e.g. %016llx -> %016llx (x87 precision reduced)",
                        bad, n, (unsigned long long)src[first], (unsigned long long)dst[first]);
    return res(ST_PASS, "%d 64-bit values copied exactly", n);
}

// The write of a 64-bit FILD/FISTP copy (Delphi's Move) faults on a page the handler then opens:
// the value waiting on the x87 stack must still be there.
static char* g_closed;
static void openPage(Seen&, CONTEXT*) { DWORD old; VirtualProtect(g_closed, 4096, PAGE_READWRITE, &old); }
static Result faultInX87Copy() {
    static uint64_t src[1024];
    for (int i = 0; i < 1024; i++) src[i] = 0x123456789abcdef1ull + i * 0x100000001ull;
    char* d = page(PAGE_READWRITE, MEM_COMMIT | MEM_RESERVE, 0x2000);
    g_closed = d + 4096;
    DWORD old;
    VirtualProtect(g_closed, 4096, PAGE_READONLY, &old);
    {
        Armed a(0, openPage);
        fildCopy(d, src, 1024);
    }
    if (g_count != 1) return res(ST_FAIL, "%d exceptions, expected 1%s%s", g_count, g_count ? "; first " : "", g_count ? dump(g_seen[0]).c_str() : "");
    int bad = 0, first = -1;
    for (int i = 0; i < 1024; i++) if (((uint64_t*)d)[i] != src[i]) { bad++; if (first < 0) first = i; }
    if (bad) return res(ST_FAIL, "%d values wrong after the fault, first at %d: %016llx", bad, first, (unsigned long long)((uint64_t*)d)[first]);
    return res(ST_PASS, "copy intact");
}

static uint64_t rdtsc() {
    uint32_t lo, hi;
    __asm__ volatile("rdtsc" : "=a"(lo), "=d"(hi));
    return ((uint64_t)hi << 32) | lo;
}
static Result rdtscRate() {
    double t0 = nowMs();
    uint64_t c0 = rdtsc();
    Sleep(300);
    double t1 = nowMs();
    uint64_t c1 = rdtsc();
    double mhz = (c1 - c0) / (t1 - t0) / 1000.0;
    Status st = mhz >= 1000 ? ST_PASS : mhz > 0 ? ST_WARN : ST_FAIL;
    return res(st, "RDTSC runs at %.0f MHz (PCs: 1000 MHz or more; speed checks divide by this)", mhz);
}

typedef uint32_t (__cdecl *Fn1)(uint32_t);

// Write code, run it, rewrite it, run it again (packers, script JITs, patch DLLs).
static Result smc() {
    unsigned char* code = (unsigned char*)page(PAGE_EXECUTE_READWRITE);
    Fn1 f = (Fn1)code;
    for (uint32_t i = 1; i <= 200; i++) {
        uint32_t v = i * 0x01010101u;
        code[0] = 0xb8; memcpy(code + 1, &v, 4); code[5] = 0xc3;   // mov eax, v; ret
        FlushInstructionCache(GetCurrentProcess(), code, 6);
        for (int k = 0; k < 50; k++) {
            uint32_t got = f(0);
            if (got != v) return res(ST_FAIL, "rewrite %u: ran stale code (%08x, expected %08x)", i, got, v);
        }
    }
    // Once more without FlushInstructionCache: x86 does not need it.
    for (uint32_t i = 1; i <= 200; i++) {
        memcpy(code + 1, &i, 4);
        uint32_t got = f(0);
        if (got != i) return res(ST_FAIL, "unflushed rewrite %u: ran stale code (%08x)", i, got);
    }
    return res(ST_PASS, "400 rewrites, never stale");
}

// Code that patches itself, and data written on the same page as running code.
static Result selfModSamePage() {
    unsigned char* code = (unsigned char*)page(PAGE_EXECUTE_READWRITE);
    //  mov eax,[esp+4]; mov [imm],eax; mov eax,imm32; ret
    unsigned char self[] = {0x8b, 0x44, 0x24, 0x04, 0xa3, 0, 0, 0, 0, 0xb8, 0, 0, 0, 0, 0xc3};
    uint32_t imm = (uint32_t)(uintptr_t)(code + 10);
    memcpy(self + 5, &imm, 4);
    memcpy(code, self, sizeof self);
    //  at +64: inc dword [counter]; mov eax,7; ret
    uint32_t* counter = (uint32_t*)(code + 2048);
    unsigned char data[] = {0xff, 0x05, 0, 0, 0, 0, 0xb8, 7, 0, 0, 0, 0xc3};
    uint32_t c = (uint32_t)(uintptr_t)counter;
    memcpy(data + 2, &c, 4);
    memcpy(code + 64, data, sizeof data);
    FlushInstructionCache(GetCurrentProcess(), code, 4096);
    Fn1 patch = (Fn1)code, count = (Fn1)(code + 64);
    for (uint32_t i = 1; i <= 2000; i++) {
        uint32_t got = patch(i);
        if (got != i) return res(ST_FAIL, "self-patch %u returned %u (ran the old instruction)", i, got);
        if (count(0) != 7) return res(ST_FAIL, "call %u on the data page returned garbage", i);
    }
    if (*counter != 2000) return res(ST_FAIL, "counter on the code page = %u, expected 2000", *counter);
    return res(ST_PASS, "2000 self-patches and same-page data writes");
}

// Plain accesses at every address: ARM instructions that keep x86 order fault when an access crosses 16 bytes.
static Result unaligned() {
    unsigned char* p = (unsigned char*)VirtualAlloc(nullptr, 8192, MEM_COMMIT, PAGE_READWRITE);
    auto fill = [&](unsigned at) { for (unsigned i = 0; i < 16; i++) p[at - 4 + i] = (unsigned char)(0xa0 + i); };
    unsigned checks = 0;
    for (int round = 0; round < 3; round++)
        for (unsigned at = 4096 - 80; at < 4096 + 80; at++) {
            uint32_t v = 0;
            fill(at);
            __asm__ volatile("movl (%1), %0" : "=r"(v) : "r"(p + at) : "memory");
            if (v != 0xa7a6a5a4) return res(ST_FAIL, "dword read at %u gave %08x", at, v);
            __asm__ volatile("movzwl (%1), %0" : "=r"(v) : "r"(p + at) : "memory");
            if (v != 0xa5a4) return res(ST_FAIL, "word read at %u gave %08x", at, v);
            __asm__ volatile("movswl (%1), %0" : "=r"(v) : "r"(p + at) : "memory");
            if (v != 0xffffa5a4) return res(ST_FAIL, "signed word read at %u gave %08x", at, v);
            __asm__ volatile("movl $0x11223344, (%0); movw $0x5566, 4(%0); addl $1, (%0); incw 5(%0)" :: "r"(p + at) : "memory", "cc");
            static const unsigned char want[] = {0xa2, 0xa3, 0x45, 0x33, 0x22, 0x11, 0x66, 0x56, 0xaa, 0xab};
            if (memcmp(p + at - 2, want, sizeof want))
                return res(ST_FAIL, "stores at %u left %02x %02x %02x %02x %02x %02x %02x %02x", at, p[at], p[at + 1], p[at + 2], p[at + 3],
                           p[at + 4], p[at + 5], p[at + 6], p[at + 7]);
            checks += 5;
        }
    VirtualFree(p, 0, MEM_RELEASE);
    return res(ST_PASS, "%u reads and writes at every address", checks);
}

// New code run at once by four threads on unaligned data: the translator repairs such code while others run it.
struct SharedCode {
    unsigned char* code;
    volatile LONG ready, bad;
};
const int SHARED_FUNCTIONS = 400;

static DWORD WINAPI sharedCodeThread(void* arg) {
    SharedCode* sc = (SharedCode*)arg;
    unsigned char buf[256];
    uint32_t v = GetCurrentThreadId() * 2654435761u;
    for (int f = 0; f < SHARED_FUNCTIONS; f++) {
        // meet the others before each function, so that all of them run it for the first time together
        InterlockedIncrement(&sc->ready);
        while (sc->ready < (f + 1) * 4) YieldProcessor();
        typedef uint32_t(__cdecl * Copy)(unsigned char*);
        Copy copy = (Copy)(sc->code + f * 16);
        for (int i = 0; i < 64; i++) {
            unsigned char* p = buf + 16 + i;
            uint32_t w = 0;
            v += 0x9e3779b9;
            memcpy(p, &v, 4);
            uint32_t got = copy(p);
            memcpy(&w, p + 100, 4);
            if (got != v || w != v) InterlockedIncrement(&sc->bad);
        }
    }
    return 0;
}

static Result unalignedThreads() {
    // mov eax,[esp+4]; mov ecx,[eax]; mov [eax+100],ecx; mov eax,ecx; ret
    static const unsigned char fn[] = {0x8b, 0x44, 0x24, 0x04, 0x8b, 0x08, 0x89, 0x48, 0x64, 0x89, 0xc8, 0xc3};
    SharedCode sc = {};
    sc.code = (unsigned char*)VirtualAlloc(nullptr, SHARED_FUNCTIONS * 16, MEM_COMMIT, PAGE_EXECUTE_READWRITE);
    for (int f = 0; f < SHARED_FUNCTIONS; f++) memcpy(sc.code + f * 16, fn, sizeof fn);
    FlushInstructionCache(GetCurrentProcess(), sc.code, SHARED_FUNCTIONS * 16);
    HANDLE th[4];
    for (HANDLE& h : th) h = CreateThread(nullptr, 0, sharedCodeThread, &sc, 0, nullptr);
    if (WaitForMultipleObjects(4, th, TRUE, 20000) != WAIT_OBJECT_0) return res(ST_FAIL, "threads did not finish");
    for (HANDLE h : th) CloseHandle(h);
    VirtualFree(sc.code, 0, MEM_RELEASE);
    if (sc.bad) return res(ST_FAIL, "%ld wrong copies", (long)sc.bad);
    return res(ST_PASS, "%d new functions run by 4 threads at once", SHARED_FUNCTIONS);
}

}  // namespace

void registerCpuTests() {
    addTest("cpu.unaligned", "unpackers and 24-bit blitters", 10000, unaligned);
    addTest("cpu.unaligned_threads", "decoder threads", 30000, unalignedThreads);
    registerX87Tests();
    addTest("seh.write_fault", "crash handlers, write traps of packers", 10000, writeFault);
    addTest("seh.read_fault", "crash handlers", 10000, readFault);
    addTest("seh.commit_on_write", "growing buffers that commit on fault", 10000, commitOnWrite);
    addTest("seh.priv", "packers, VM and debugger checks", 10000, priv);
    addTest("seh.int3", "anti-debug, packed exes", 10000, int3);
    addTest("seh.div0", "engines that rely on the exception", 10000, div0);
    addTest("seh.illegal", "CPU feature probes", 10000, illegal);
    addTest("seh.single_step", "protections that use the trap flag", 10000, singleStep);
    addTest("seh.guard_page", "packers, on-demand decryption", 10000, guardPage);
    addTest("seh.guard_in_loop", "on-demand decryption, stack probes", 10000, guardInLoop);
    addTest("seh.fault_in_x87_copy", "on-demand memory during Delphi Move", 10000, faultInX87Copy);
    addTest("seh.badptr", "IsBadWritePtr in old engines", 10000, badPtr);
    addTest("cpu.fild_copy", "old blitters and memory copies", 10000, fildTest);
    addTest("cpu.rdtsc_rate", "CPU speed checks, frame limiters", 10000, rdtscRate);
    addTest("cpu.smc", "packers, patch DLLs", 20000, smc);
    addTest("cpu.selfmod_same_page", "packed and protected exes", 20000, selfModSamePage);
}

#else
void registerCpuTests() {}
#endif
