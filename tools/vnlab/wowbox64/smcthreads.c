// Threads that execute and rewrite code in the same pages, and exceptions raised in just-written code.
// Everything here is legal on x86 Windows; it must pass there (README.md). Each mode runs in a section of the exe
// (writable + executable, as programs that unpack code at run time have it) and in VirtualAlloc'ed memory.
//   smcthreads.exe [seconds per mode] [mode ...]     all modes, each in its own process with a time limit
//   smcthreads.exe -run <mode> <image|alloc> <seconds>
// Build: i686-w64-mingw32-gcc -O1 -march=i686 -msse2 -static smcthreads.c -o smcthreads.exe
#include <windows.h>
#include <emmintrin.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define PAGE 4096
#define MAXT 32
#define PAGES (2 * MAXT + 4)    // restart uses two per thread; the last page is the main thread's
static int nthreads = 8;        // SMC_THREADS, even

__asm__(".section .smcx,\"wx\"\n .balign 4096\n .globl _smc_image\n_smc_image:\n .space 278528\n .text\n");
extern unsigned char smc_image[];

typedef int (__cdecl *fn_t)(void);
static unsigned char* mem;
static volatile LONG stop, errors, rounds, faults_seen;
static int image;
// Where each thread of mode except stands, for the report of a hang: the last step reached, rounds done, exceptions its
// handler saw, the kind of exception and the address it is raised at.
enum { AT_START, AT_WRITE, AT_FLUSH, AT_RUN, AT_HANDLER, AT_HANDLED, AT_CHECKED, AT_END };
static const char* const steps[] = { "start", "writing code", "FlushInstructionCache", "running the code",
                                     "in the exception handler", "handler returned", "checked", "ended" };
static volatile struct { unsigned step, k, seen, code, addr, page; DWORD tid; } state[MAXT];
// No compiler TLS: its first use in a thread allocates, inside the exception handler.
static int self(void)
{
    DWORD tid = GetCurrentThreadId();
    for (int t = 0; t < MAXT; ++t) if (state[t].tid == tid) return t;
    return -1;
}
#define STEP(x) do { if (me >= 0) state[me].step = (x); } while (0)

static void fail(const char* what, unsigned a, unsigned b)
{
    if (InterlockedIncrement(&errors) <= 8) { printf("  wrong: %s got=%08x want=%08x\n", what, a, b); fflush(stdout); }
}

// mov eax, v; ret
static void put_fn(unsigned char* p, unsigned v) { p[0] = 0xb8; *(volatile unsigned*)(p + 1) = v; p[5] = 0xc3; }
static void flush(void* p, size_t n) { FlushInstructionCache(GetCurrentProcess(), p, n); }
static void check_fn(unsigned char* p, unsigned v, const char* what)
{
    unsigned r = ((fn_t)p)();
    if (r != v) fail(what, r, v);
}

/* ---- race: everybody runs code of one page and writes data into the same page ---- */
static DWORD WINAPI race_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* code = mem + 64 * t;                 // never rewritten
    volatile unsigned* data = (volatile unsigned*)(mem + 2048 + 64 * t);
    for (unsigned k = 0; !stop; ++k) {
        for (int i = 0; i < 4; ++i) {
            *data = k + i;                              // a legal write into a page with translated code
            check_fn(code, 0x1000 + t, "race code");
            check_fn(mem + 64 * ((t + 1 + i) % nthreads), 0x1000 + (t + 1 + i) % nthreads, "race neighbour");
            if (*data != k + i) fail("race data", *data, k + i);
        }
        InterlockedIncrement(&rounds);
    }
    return 0;
}

/* ---- share: each thread rewrites its own function, next to the others' ---- */
static DWORD WINAPI share_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* own = mem + PAGE + 256 + 32 * t;     // page 1: rewritten functions
    unsigned char* still = mem + PAGE + 2048 + 32 * t;  // page 1: functions nobody changes
    volatile unsigned* other = (volatile unsigned*)(mem + 2 * PAGE + 64 * t);
    for (unsigned k = 0; !stop; ++k) {
        put_fn(own, k * 17 + t);
        if (k & 1) flush(own, 6);
        check_fn(own, k * 17 + t, "share own");
        check_fn(still, 0x2000 + t, "share still");
        check_fn(mem + PAGE + 2048 + 32 * ((t + k) % nthreads), 0x2000 + (t + k) % nthreads, "share other");
        *other = k;                                     // neighbouring page
        InterlockedIncrement(&rounds);
    }
    return 0;
}

/* ---- span: immediates and unaligned stores across a page border ---- */
static DWORD WINAPI span_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* edge = mem + PAGE * (3 + t);         // border between page 2+t and 3+t
    unsigned char* f = edge - 3;                        // b8 | imm: 2 bytes before, 2 after
    for (unsigned k = 0; !stop; ++k) {
        put_fn(f, k * 0x01010101u + t);
        check_fn(f, k * 0x01010101u + t, "span immediate");
        put_fn(edge + 64, k);                           // code on the second page
        put_fn(edge - 64, ~k);                          // code on the first
        check_fn(edge + 64, k, "span second");
        check_fn(edge - 64, ~k, "span first");
        volatile unsigned* u = (volatile unsigned*)(edge - 2);
        f[0] = 0x90;
        *u = k;                                         // one store on both pages
        if (*u != k) fail("span store", *u, k);
        check_fn(edge - 64, ~k, "span after");
        InterlockedIncrement(&rounds);
    }
    return 0;
}

/* ---- block: code decrypted by string and vector copies, then run here or by another thread ---- */
#define BLK 256
static void gen_blob(unsigned char* b, unsigned v)   // nops, mov eax,v; ret near the end
{
    memset(b, 0x90, BLK);
    put_fn(b + BLK - 16, v);
}
static void copy_crypt(unsigned char* d, const unsigned char* plain, int how, unsigned char key)
{
    unsigned char __attribute__((aligned(16))) c[BLK];
    for (int i = 0; i < BLK; ++i) c[i] = plain[i] ^ key;
    const void* s = c;
    void* dd = d;
    unsigned n = BLK;
    switch (how) {
        case 0: __asm__ volatile("rep movsb" : "+S"(s), "+D"(dd), "+c"(n) : : "memory"); break;
        case 1: n = BLK / 4; __asm__ volatile("rep movsl" : "+S"(s), "+D"(dd), "+c"(n) : : "memory"); break;
        case 2: n = BLK / 4; __asm__ volatile("rep stosl" : "+D"(dd), "+c"(n) : "a"(0xccccccccu) : "memory"); memcpy(d, c, BLK); break;
        case 3: for (int i = 0; i < BLK; ++i) ((volatile unsigned char*)d)[i] = c[i]; break;
        case 4: for (int i = 0; i < BLK; i += 2) *(volatile unsigned short*)(d + i) = *(unsigned short*)(c + i); break;
        case 5: for (int i = 0; i < BLK; i += 4) *(volatile unsigned*)(d + i) = *(unsigned*)(c + i); break;
        case 6: for (int i = 0; i < BLK; i += 8) _mm_storel_epi64((__m128i*)(d + i), _mm_loadl_epi64((__m128i*)(c + i))); break;
        default: for (int i = 0; i < BLK; i += 16) _mm_storeu_si128((__m128i*)(d + i), _mm_load_si128((__m128i*)(c + i))); break;
    }
    if (how < 3) for (int i = 0; i < BLK; ++i) d[i] ^= key;
    else for (int i = 0; i < BLK; i += 4) *(volatile unsigned*)(d + i) ^= key * 0x01010101u;
}
static volatile LONG handoff[MAXT];
static DWORD WINAPI block_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char plain[BLK];
    unsigned char* own = mem + PAGE * (t / 4) + 1024 * (t % 4);             // pages 0..7
    unsigned char* give = mem + PAGE * (MAXT / 4) + PAGE * (t / 4) + 1024 * (t % 4); // pages 8..15, run by t^1
    int peer = t ^ 1;
    unsigned seen = 0;
    for (unsigned k = 1; !stop; ++k) {
        gen_blob(plain, k * 3 + t);
        copy_crypt(own, plain, k & 7, (unsigned char)k);
        check_fn(own, k * 3 + t, "block own");
        if (!handoff[t]) {                          // hand a new function to the peer
            gen_blob(plain, 0x5000 + t);
            put_fn(plain + BLK - 16, k);
            copy_crypt(give, plain, (k + 3) & 7, (unsigned char)(k + 1));
            flush(give, BLK);
            *(volatile unsigned*)(mem + PAGE * (MAXT / 4) + PAGE * (t / 4) + 1024 * (t % 4) + BLK) = k;
            InterlockedExchange(&handoff[t], k);
        }
        LONG v = InterlockedCompareExchange(&handoff[peer], 0, 0);
        if (v && (unsigned)v != seen) {             // run what the peer wrote (it waits until taken)
            int regs[4];
            __asm__ volatile("cpuid" : "=a"(regs[0]), "=b"(regs[1]), "=c"(regs[2]), "=d"(regs[3]) : "a"(0));
            check_fn(mem + PAGE * (MAXT / 4) + PAGE * (peer / 4) + 1024 * (peer % 4), v, "block peer");
            InterlockedExchange(&handoff[peer], 0);
            seen = v;
        }
        InterlockedIncrement(&rounds);
    }
    return 0;
}

/* ---- protect: VirtualProtect and FlushInstructionCache while others do the same ---- */
static CRITICAL_SECTION shared_lock;
static DWORD WINAPI protect_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* own = mem + PAGE * t;
    unsigned char* shared = mem + PAGE * MAXT;          // run by all, written under a lock
    DWORD old;
    for (unsigned k = 0; !stop; ++k) {
        if (!VirtualProtect(own, PAGE, (k & 1) ? PAGE_READWRITE : PAGE_EXECUTE_READWRITE, &old)) fail("protect rw", GetLastError(), 0);
        put_fn(own + 16, k);
        if (!VirtualProtect(own, PAGE, (k & 2) ? PAGE_EXECUTE_READ : PAGE_EXECUTE_READWRITE, &old)) fail("protect rx", GetLastError(), 0);
        if (k & 4) flush(own, 64);
        check_fn(own + 16, k, "protect own");
        check_fn(shared + 32 * t, 0x3000 + t, "protect shared");
        if (!(k & 15)) {                                // shared page: RX <-> RWX while it runs, then write into it
            EnterCriticalSection(&shared_lock);
            VirtualProtect(shared, PAGE, PAGE_EXECUTE_READ, &old);
            VirtualProtect(shared, PAGE, PAGE_EXECUTE_READWRITE, &old);
            put_fn(shared + 2048, k);
            check_fn(shared + 2048, k, "protect written");
            LeaveCriticalSection(&shared_lock);
        }
        EnterCriticalSection(&shared_lock);             // a write to the shared code page from every thread
        ((volatile unsigned*)(shared + 3072))[t] = k;
        LeaveCriticalSection(&shared_lock);
        InterlockedIncrement(&rounds);
    }
    return 0;
}
/* ---- exceptions in just-written code ---- */
typedef struct {
    unsigned esp, addr, code, len, count, resume;               // resume: a plain write that must fault
    unsigned char* unlock;                                      // restart: a store that faults half way
    unsigned eip, sp, sp1, eax, ecx, esi, edi, got;
} expect_t;
static DWORD tls;
static const unsigned R_EAX_V = 0x11111111, R_EBX = 0x22222222, R_ECX = 0x33333333, R_EDX = 0x44444444,
                      R_ESI = 0x55555555, R_EDI = 0x66666666, R_EBP = 0x77777777;
static LONG CALLBACK veh(EXCEPTION_POINTERS* p)
{
    EXCEPTION_RECORD* r = p->ExceptionRecord;
    CONTEXT* c = p->ContextRecord;
    expect_t* e = TlsGetValue(tls);
    int me = self();
    if (me >= 0) { state[me].step = AT_HANDLER; state[me].seen++; }
    if (e && e->unlock && r->ExceptionCode == EXCEPTION_ACCESS_VIOLATION && r->ExceptionInformation[0] == 1) {
        // the registers as they were before the instruction, or between two turns of REP
        if (r->ExceptionInformation[1] != e->addr) fail("fault address", r->ExceptionInformation[1], e->addr);
        if (c->Eip != e->eip) fail("fault eip", c->Eip, e->eip);
        if (c->Esp != e->sp) fail("fault esp", c->Esp, e->sp);
        if (c->Eax != e->eax) fail("fault eax", c->Eax, e->eax);
        if (c->Ecx != e->ecx) fail("fault ecx", c->Ecx, e->ecx);
        if (c->Esi != e->esi) fail("fault esi", c->Esi, e->esi);
        if (c->Edi != e->edi) fail("fault edi", c->Edi, e->edi);
        DWORD old;
        VirtualProtect(e->unlock, PAGE, PAGE_EXECUTE_READWRITE, &old);
        e->got++;
        return EXCEPTION_CONTINUE_EXECUTION;                    // the instruction goes on from where it was
    }
    if (e && e->resume && r->ExceptionCode == EXCEPTION_ACCESS_VIOLATION && r->ExceptionInformation[0] == 1
        && r->ExceptionInformation[1] == e->addr) {
        e->count++;
        c->Eip = e->resume;
        return EXCEPTION_CONTINUE_EXECUTION;
    }
    if (!e || !e->code) {
        MEMORY_BASIC_INFORMATION mbi = {0};
        void* a = r->NumberParameters == 2 ? (void*)r->ExceptionInformation[1] : r->ExceptionAddress;
        VirtualQuery(a, &mbi, sizeof(mbi));
        if (InterlockedIncrement(&faults_seen) > 1) Sleep(INFINITE);       // one report, then the process goes
        {
            printf("  UNEXPECTED exception %08lx at eip=%08lx %s addr=%p protect=%lx\n", r->ExceptionCode, c->Eip,
                   r->NumberParameters == 2 ? (r->ExceptionInformation[0] == 1 ? "write" : "read") : "", a, mbi.Protect);
            printf("    eax=%08lx ebx=%08lx ecx=%08lx edx=%08lx esi=%08lx edi=%08lx ebp=%08lx esp=%08lx smc=%p mem=%p\n    stack:",
                   c->Eax, c->Ebx, c->Ecx, c->Edx, c->Esi, c->Edi, c->Ebp, c->Esp, smc_image, mem);
            for (int i = 0; i < 6; ++i) printf(" %08x", ((unsigned*)(UINT_PTR)c->Esp)[i]);
            printf("\n");
            fflush(stdout);
        }
        TerminateProcess(GetCurrentProcess(), 3);    // no clean exit: other threads are anywhere
    }
    if (r->ExceptionCode != e->code) fail("exception code", r->ExceptionCode, e->code);
    if (c->Eip != e->addr) { fail("eip", c->Eip, e->addr); fail("  in the exception", r->ExceptionCode, r->NumberParameters ? r->ExceptionInformation[0] : 0); }
    if ((unsigned)(UINT_PTR)r->ExceptionAddress != e->addr) fail("exception address", (unsigned)(UINT_PTR)r->ExceptionAddress, e->addr);
    if (c->Esp != *(unsigned*)(UINT_PTR)e->esp) fail("esp", c->Esp, *(unsigned*)(UINT_PTR)e->esp);
    if (c->Eax != R_EAX_V) fail("eax", c->Eax, R_EAX_V);
    if (c->Ebx != R_EBX) fail("ebx", c->Ebx, R_EBX);
    if (c->Ecx != R_ECX) fail("ecx", c->Ecx, R_ECX);
    if (c->Edx != R_EDX) fail("edx", c->Edx, R_EDX);
    if (c->Esi != R_ESI) fail("esi", c->Esi, R_ESI);
    if (c->Edi != R_EDI) fail("edi", c->Edi, R_EDI);
    if (c->Ebp != R_EBP) fail("ebp", c->Ebp, R_EBP);
    if ((c->EFlags & 0x8c5) != 0x44) fail("eflags", c->EFlags & 0x8c5, 0x44);     // cmp eax,eax: ZF PF
    e->count++;
    c->Eip += e->len;
    c->Eax += 1;
    c->EFlags &= ~0x100;
    STEP(AT_HANDLED);
    return EXCEPTION_CONTINUE_EXECUTION;
}
static DWORD WINAPI except_thread(void* arg)
{
    static const struct { unsigned char b[5]; int n, len; DWORD code; } kind[] = {
        { {0xcc}, 1, 1, EXCEPTION_BREAKPOINT },
        { {0xf4}, 1, 1, EXCEPTION_PRIV_INSTRUCTION },               // hlt
        { {0x0f, 0x0b}, 2, 2, EXCEPTION_ILLEGAL_INSTRUCTION },      // ud2
        { {0xa1, 0, 0, 0, 0}, 5, 5, EXCEPTION_ACCESS_VIOLATION },   // mov eax,[0]
        { {0x90, 0x90}, 2, 0, EXCEPTION_SINGLE_STEP },              // trap flag set before
    };
    int t = (int)(INT_PTR)arg;
    expect_t e = {0};
    TlsSetValue(tls, &e);
    unsigned char* page = mem + PAGE * (t / 4) + 1024 * (t % 4);
    int me = t;
    state[t].tid = GetCurrentThreadId();    // also set by the main thread, which may be late
    state[t].page = (unsigned)(UINT_PTR)page;
    for (unsigned k = 0; !stop; ++k) {
        state[t].k = k; STEP(AT_WRITE);
        int w = (k + t) % 5;
        unsigned char* p = page + (k % 7);
        unsigned* espv = (unsigned*)(page + 512);
        *p++ = 0x53; *p++ = 0x56; *p++ = 0x57; *p++ = 0x55;                 // push ebx esi edi ebp
#define MOV(op, v) do { *p++ = op; *(unsigned*)p = v; p += 4; } while (0)
        MOV(0xbb, R_EBX); MOV(0xb9, R_ECX); MOV(0xba, R_EDX); MOV(0xbe, R_ESI); MOV(0xbf, R_EDI); MOV(0xbd, R_EBP);
        MOV(0xb8, R_EAX_V);
        *p++ = 0x89; *p++ = 0x25; *(unsigned**)p = espv; p += 4;           // mov [espv], esp
        *p++ = 0x39; *p++ = 0xc0;                                           // cmp eax, eax
        if (w == 4) {
            *p++ = 0x9c;                                                    // pushfd
            *p++ = 0x81; *p++ = 0x0c; *p++ = 0x24; *(unsigned*)p = 0x100; p += 4;   // or dword [esp], 0x100
            *p++ = 0x9d;                                                    // popfd: the trap follows the next nop
        }
        e.addr = (unsigned)(UINT_PTR)p + (w == 4 ? 1 : 0);   // a trap reports the instruction after
        e.len = kind[w].len; e.code = kind[w].code; e.esp = (unsigned)(UINT_PTR)espv;
        state[t].code = kind[w].code; state[t].addr = e.addr;
        memcpy(p, kind[w].b, kind[w].n); p += kind[w].n;
        *p++ = 0x5d; *p++ = 0x5f; *p++ = 0x5e; *p++ = 0x5b; *p++ = 0xc3;   // pop ebp edi esi ebx; ret
        STEP(AT_FLUSH);
        flush(page, 512);
        unsigned want = R_EAX_V + 1, before = e.count;
        STEP(AT_RUN);
        unsigned r = ((fn_t)(page + (k % 7)))();
        if (r != want) fail("handler result", r, want);
        if (e.count != before + 1) fail("handler count", e.count - before, 1);
        e.code = 0;
        STEP(AT_CHECKED);
        InterlockedIncrement(&rounds);
    }
    STEP(AT_END);
    return 0;
}

/* ---- mixed: code and the data it changes in the same 16 bytes ---- */
static DWORD WINAPI mixed_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* f = mem + 16 * t;
    unsigned* data = (unsigned*)(f + 12);
    f[0] = 0xff; f[1] = 0x05; *(unsigned**)(f + 2) = data;   // inc dword [data]
    f[6] = 0xa1; *(unsigned**)(f + 7) = data;                // mov eax, [data]
    f[11] = 0xc3;
    *data = 0;
    flush(f, 16);
    for (unsigned k = 1; !stop; ++k) {
        unsigned r = ((fn_t)f)();
        if (r != k) { fail("mixed", r, k); *data = k; }
        InterlockedIncrement(&rounds);
    }
    return 0;
}

/* ---- output: the system writes into a page that holds code which has run ---- */
static DWORD WINAPI output_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* page = mem + PAGE * t;
    for (unsigned k = 0; !stop; ++k) {
        put_fn(page, k);
        check_fn(page, k, "output code");
        switch (k % 3) {
            case 0: {
                LARGE_INTEGER* q = (LARGE_INTEGER*)(page + 1024);
                q->QuadPart = 0; check_fn(page, k, "output code");
                if (!QueryPerformanceCounter(q) || !q->QuadPart) fail("QueryPerformanceCounter into code page", GetLastError(), 0);
                break;
            }
            case 1: {
                MEMORY_BASIC_INFORMATION* m = (MEMORY_BASIC_INFORMATION*)(page + 1024);
                check_fn(page, k, "output code");
                if (!VirtualQuery(page, m, sizeof(*m))) fail("VirtualQuery into code page", GetLastError(), 0);
                break;
            }
            default: {
                SIZE_T got = 0;
                unsigned v = k;
                check_fn(page, k, "output code");
                if (!ReadProcessMemory(GetCurrentProcess(), &v, page + 1024, 4, &got) || *(unsigned*)(page + 1024) != k)
                    fail("ReadProcessMemory into code page", GetLastError(), 0);
            }
        }
        InterlockedIncrement(&rounds);
    }
    return 0;
}

/* ---- readonly: a write that must fault still faults ---- */
static DWORD WINAPI readonly_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* page = mem + PAGE * t;
    expect_t e = {0};
    DWORD old;
    TlsSetValue(tls, &e);
    for (unsigned k = 0; !stop; ++k) {
        VirtualProtect(page, PAGE, PAGE_EXECUTE_READWRITE, &old);
        put_fn(page, k);
        put_fn(page + 64, k);
        check_fn(page + 64, k, "readonly code");
        VirtualProtect(page, PAGE, (k & 1) ? PAGE_EXECUTE_READ : PAGE_READONLY, &old);
        if (k & 1) check_fn(page, k, "readonly code");
        unsigned before = e.count;
        e.addr = (unsigned)(UINT_PTR)(page + 220);
        __asm__ volatile("movl $0f, %0\n movb $1, (%1)\n0:" : "=m"(e.resume) : "r"(page + 220) : "memory");
        e.resume = 0;
        if (e.count != before + 1 || page[220]) fail("write to a read-only page did not fault", e.count - before, 1);
        MEMORY_BASIC_INFORMATION m;
        VirtualQuery(page, &m, sizeof(m));
        if (m.Protect != ((k & 1) ? PAGE_EXECUTE_READ : PAGE_READONLY)) fail("readonly protect", m.Protect, 0);
        InterlockedIncrement(&rounds);
    }
    return 0;
}

/* ---- restart: POP, MOVS, XCHG, PUSH and CALL whose store meets translated code or a page it may not write ---- */
static DWORD WINAPI restart_thread(void* arg)
{
    int t = (int)(INT_PTR)arg;
    unsigned char* first = mem + 2 * PAGE * t;                  // two pages of this thread
    unsigned char* second = first + PAGE;
    unsigned src[16];
    static expect_t all[MAXT];                               // static: ESP moves inside the asm below
    expect_t* e = &all[t];
    DWORD old;
    TlsSetValue(tls, e);
    for (unsigned k = 0; !stop; ++k) {
        int locked = k & 1;                                     // second page not writable, else only translated code on it
        int op = (k >> 1) % 4;
        for (int i = 0; i < 16; ++i) src[i] = k * 64 + i;
        put_fn(second + 512, k);
        check_fn(second + 512, k, "restart code");
        put_fn(first + 512, k);
        check_fn(first + 512, k, "restart code");
        if (locked) {
            VirtualProtect(second, PAGE, (k & 8) ? PAGE_NOACCESS : PAGE_EXECUTE_READ, &old);
            e->unlock = second;
        }
        e->got = 0;
        e->addr = (unsigned)(UINT_PTR)second;
        unsigned a = 0x12345678, c, si, di;
        switch (op) {
        case 0:                                                 // rep movsd from the first page into the second
        case 1:                                                 // movsd across the border
            c = op ? 1 : 16; si = (unsigned)(UINT_PTR)src; di = (unsigned)(UINT_PTR)second - (op ? 0 : 32);
            e->eax = a; e->ecx = op ? c : 8; e->esi = si + (op ? 0 : 32); e->edi = (unsigned)(UINT_PTR)second;
            if (!op)
                __asm__ volatile("movl %%esp, %4\n movl $1f, %5\n 1: rep movsl\n movl %%esp, %3"
                                 : "+S"(si), "+D"(di), "+c"(c), "=m"(e->sp1), "=m"(e->sp), "=m"(e->eip), "+a"(a) : : "memory");
            else
                __asm__ volatile("movl %%esp, %4\n movl $1f, %5\n 1: movsl\n movl %%esp, %3"
                                 : "+S"(si), "+D"(di), "+c"(c), "=m"(e->sp1), "=m"(e->sp), "=m"(e->eip), "+a"(a) : : "memory");
            if (si != (unsigned)(UINT_PTR)src + (op ? 4 : 64)) fail("movs esi", si, (unsigned)(UINT_PTR)src + (op ? 4 : 64));
            if (di != (unsigned)(UINT_PTR)second + (op ? 4 : 32)) fail("movs edi", di, (unsigned)(UINT_PTR)second + (op ? 4 : 32));
            if (c != (op ? 1u : 0u)) fail("movs ecx", c, op ? 1 : 0);
            if (memcmp(second - (op ? 0 : 32), src, op ? 4 : 64)) fail("movs data", *(unsigned*)second, src[op ? 0 : 8]);
            break;
        case 2:                                                 // pop into the page
            c = 7; si = 8; di = (unsigned)(UINT_PTR)second;
            e->eax = a; e->ecx = c; e->esi = si; e->edi = di;
            __asm__ volatile("pushl %6\n movl %%esp, %3\n movl $1f, %4\n 1: popl (%%edi)\n movl %%esp, %5"
                             : "+c"(c), "+S"(si), "+D"(di), "=m"(e->sp), "=m"(e->eip), "=m"(e->sp1) : "r"(k), "a"(a) : "memory");
            if (e->sp1 != e->sp + 4) fail("pop esp", e->sp1, e->sp + 4);
            if (*(unsigned*)second != k) fail("pop data", *(unsigned*)second, k);
            break;
        default:                                                // xchg with memory
            c = 7; si = 8; di = (unsigned)(UINT_PTR)second;
            *(unsigned*)(first + 1024) = 0;
            if (!locked) *(unsigned*)second = ~k;
            e->eax = a; e->ecx = c; e->esi = si; e->edi = di;
            __asm__ volatile("movl %%esp, %4\n movl $1f, %5\n 1: xchgl %%eax, (%%edi)\n movl %%esp, %6"
                             : "+a"(a), "+c"(c), "+S"(si), "+D"(di), "=m"(e->sp), "=m"(e->eip), "=m"(e->sp1) : : "memory");
            if (*(unsigned*)second != 0x12345678) fail("xchg data", *(unsigned*)second, 0x12345678);
            if (!locked && a != ~k) fail("xchg register", a, ~k);
            break;
        }
        if (e->got != (unsigned)locked) fail("restart faults", e->got, locked);
        e->unlock = NULL;
        VirtualProtect(second, PAGE, PAGE_EXECUTE_READWRITE, &old);
        if (!locked) {                                          // PUSH and CALL with the stack on a page with code
            put_fn(second + 512, k);
            check_fn(second + 512, k, "restart code");
            unsigned top = (unsigned)(UINT_PTR)second + 2048, ret, after;
            __asm__ volatile("movl %%esp, %%edi\n movl %3, %%esp\n pushl %4\n call 1f\n 1: movl $1b, %1\n"
                             " movl %%esp, %0\n movl %%edi, %%esp"
                             : "=&c"(after), "=&d"(ret) : "m"(k), "r"(top), "r"(k) : "edi", "memory");
            if (after != top - 8) fail("push esp", after, top - 8);
            if (((unsigned*)(UINT_PTR)top)[-1] != k) fail("push data", ((unsigned*)(UINT_PTR)top)[-1], k);
            if (((unsigned*)(UINT_PTR)top)[-2] != ret) fail("call return address", ((unsigned*)(UINT_PTR)top)[-2], ret);
        }
        InterlockedIncrement(&rounds);
    }
    return 0;
}

static const struct { const char* name; LPTHREAD_START_ROUTINE fn; } modes[] = {
    { "race", race_thread }, { "share", share_thread }, { "span", span_thread }, { "block", block_thread },
    { "protect", protect_thread }, { "except", except_thread }, { "mixed", mixed_thread },
    { "output", output_thread }, { "readonly", readonly_thread }, { "restart", restart_thread },
};
#define NMODES (int)(sizeof(modes) / sizeof(modes[0]))

// Modes that fail on WoWBox64 for a known reason: reported, but not counted. They must pass on x86.
static const char* known_failure(const char* name)
{
    if (!strcmp(name, "output"))
        return "the system writes into a write-protected code page from its side, where the write cannot be retried";
    return NULL;
}

// CPU time of a thread in ms: a thread that spins gets more, one that waits does not.
static unsigned cpu_ms(HANDLE h)
{
    FILETIME c, e, k, u;
    if (!GetThreadTimes(h, &c, &e, &k, &u)) return 0;
    return (unsigned)((((unsigned long long)k.dwHighDateTime << 32 | k.dwLowDateTime)
                       + ((unsigned long long)u.dwHighDateTime << 32 | u.dwLowDateTime)) / 10000);
}

// The threads that did not end: where they stand, whether they use the CPU, and their registers. Looked at twice, 2 s
// apart. WoWBox64 0.4.5-vn gives the registers a thread really has (patch 0009).
static void report_hang(const HANDLE* h)
{
    printf("  mem=%p, %d threads, main thread %04lx\n", mem, nthreads, GetCurrentThreadId());
    for (int look = 0; look < 2; ++look) {
        unsigned before[MAXT];
        for (int t = 0; t < nthreads; ++t) before[t] = cpu_ms(h[t]);
        Sleep(2000);
        for (int t = 0; t < nthreads; ++t) {
            if (WaitForSingleObject(h[t], 0) != WAIT_TIMEOUT) continue;
            unsigned used = cpu_ms(h[t]) - before[t];
            printf("  look %d: thread %d (%04lx) %s, round %u, exception %08x at %08x, handler ran %u times, page %08x,"
                   " %u ms CPU in 2 s\n", look, t, state[t].tid, state[t].step <= AT_END ? steps[state[t].step] : "?",
                   state[t].k, state[t].code, state[t].addr, state[t].seen, state[t].page, used);
            CONTEXT c = {0};
            c.ContextFlags = CONTEXT_CONTROL | CONTEXT_INTEGER;
            if (SuspendThread(h[t]) == (DWORD)-1) { printf("    cannot suspend: %lu\n", GetLastError()); continue; }
            if (GetThreadContext(h[t], &c)) {
                printf("    eip=%08lx esp=%08lx ebp=%08lx eax=%08lx ebx=%08lx ecx=%08lx edx=%08lx esi=%08lx edi=%08lx flags=%08lx\n",
                       c.Eip, c.Esp, c.Ebp, c.Eax, c.Ebx, c.Ecx, c.Edx, c.Esi, c.Edi, c.EFlags);
                unsigned stack[8]; SIZE_T got = 0;
                if (ReadProcessMemory(GetCurrentProcess(), (void*)(UINT_PTR)c.Esp, stack, sizeof(stack), &got))
                    printf("    stack %08x %08x %08x %08x %08x %08x %08x %08x\n", stack[0], stack[1], stack[2], stack[3],
                           stack[4], stack[5], stack[6], stack[7]);
            } else printf("    no context: %lu\n", GetLastError());
            ResumeThread(h[t]);
        }
    }
    printf("  modules: exe %p ntdll %p kernelbase %p\n", GetModuleHandleA(NULL), GetModuleHandleA("ntdll.dll"),
           GetModuleHandleA("kernelbase.dll"));
    fflush(stdout);
}

static int run_mode(const char* name, int seconds)
{
    int m = 0;
    while (m < NMODES && strcmp(modes[m].name, name)) ++m;
    if (m == NMODES) return 2;
    mem = image ? smc_image : VirtualAlloc(NULL, PAGES * PAGE, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    if (!mem) return 2;
    tls = TlsAlloc();
    AddVectoredExceptionHandler(1, veh);
    InitializeCriticalSection(&shared_lock);
    for (int t = 0; t < MAXT; ++t) {
        put_fn(mem + 64 * t, 0x1000 + t);
        put_fn(mem + PAGE + 2048 + 32 * t, 0x2000 + t);
        put_fn(mem + PAGE * MAXT + 32 * t, 0x3000 + t);
    }
    HANDLE h[MAXT];
    if (getenv("SMC_THREADS")) nthreads = atoi(getenv("SMC_THREADS")) & ~1;
    if (nthreads < 2 || nthreads > MAXT) return 2;
    for (int t = 0; t < nthreads; ++t) {
        DWORD tid;
        h[t] = CreateThread(NULL, 0, modes[m].fn, (void*)(INT_PTR)t, 0, &tid);
        state[t].tid = tid;
    }
    // The main thread stays busy, with code of its own that it rewrites now and then.
    unsigned char* mine = mem + PAGE * (PAGES - 1);
    volatile unsigned sum = 0;
    DWORD start = GetTickCount(), shown = 0;
    put_fn(mine, 1);
    for (unsigned k = 1, v = 1; GetTickCount() - start < (DWORD)seconds * 1000 && !errors; ++k) {
        for (int i = 0; i < 1000; ++i) sum += i ^ k;
        if (!(k & 255)) put_fn(mine, v = k);
        check_fn(mine, v, "main thread");
        DWORD second = (GetTickCount() - start) / 1000;
        if (getenv("SMC_TRACE") && second != shown) printf("  %s: second %lu rounds=%ld\n", name, shown = second, rounds);
    }
    stop = 1;
    int hung = WaitForMultipleObjects(nthreads, h, TRUE, 30000) == WAIT_TIMEOUT;
    printf("%s %s %s rounds=%ld errors=%ld\n", hung ? "HANG" : errors ? "FAIL" : "PASS", name, image ? "image" : "alloc", rounds, errors);
    fflush(stdout);
    if (hung) report_hang(h);
    ExitProcess(hung ? 4 : errors ? 1 : 0);
}

int main(int argc, char** argv)
{
    setvbuf(stdout, NULL, _IONBF, 0);
    if (argc > 1 && !strcmp(argv[1], "-run")) {
        image = !strcmp(argv[3], "image");
        return run_mode(argv[2], atoi(argv[4]));
    }
    int seconds = argc > 1 ? atoi(argv[1]) : 5, bad = 0, expected = 0;
    char self[MAX_PATH], cmd[MAX_PATH + 64];
    GetModuleFileNameA(NULL, self, sizeof(self));
    for (int m = 0; m < NMODES; ++m) {
        int wanted = argc <= 2;
        for (int i = 2; i < argc; ++i) wanted |= !strcmp(argv[i], modes[m].name);
        if (!wanted) continue;
        for (int where = 0; where < 2; ++where) {
            STARTUPINFOA si = { sizeof(si) };
            PROCESS_INFORMATION pi;
            const char* w = where ? "alloc" : "image";
            snprintf(cmd, sizeof(cmd), "\"%s\" -run %s %s %d", self, modes[m].name, w, seconds);
            si.dwFlags = STARTF_USESTDHANDLES;
            si.hStdOutput = GetStdHandle(STD_OUTPUT_HANDLE);
            si.hStdError = GetStdHandle(STD_ERROR_HANDLE);
            si.hStdInput = GetStdHandle(STD_INPUT_HANDLE);
            if (!CreateProcessA(NULL, cmd, NULL, NULL, TRUE, 0, NULL, NULL, &si, &pi)) { printf("FAIL %s %s cannot start\n", modes[m].name, w); bad++; continue; }
            DWORD code = 0;
            int before = bad;
            if (WaitForSingleObject(pi.hProcess, (seconds + 90) * 1000) == WAIT_TIMEOUT) {
                TerminateProcess(pi.hProcess, 4);
                printf("HANG %s %s (no answer)\n", modes[m].name, w);
                bad++;
            } else {
                GetExitCodeProcess(pi.hProcess, &code);
                if (code > 1) printf("FAIL %s %s process ended with %08lx\n", modes[m].name, w, code);
                bad += code != 0;
            }
            if (bad > before && known_failure(modes[m].name)) {
                printf("  expected: %s %s, %s\n", modes[m].name, w, known_failure(modes[m].name));
                bad = before;
                expected++;
            }
        }
    }
    printf("smcthreads: %d failed, %d expected failures\n", bad, expected);
    return bad != 0;
}
