// What a Delphi program does around exceptions and window thunks. Prints "exc: PASS" or one line per failure.
#include <windows.h>
#include <stdio.h>
#include <string.h>
static volatile long fails;
#define CHECK(c, ...) do { if (!(c)) { if (InterlockedIncrement(&fails) < 40) { printf("BAD " __VA_ARGS__); printf("\n"); fflush(stdout); } } } while (0)

/* a frame handler in fs:[0], as Delphi's try..except: the handler resumes at frame[2] with the frame's stack */
struct frame { struct frame *prev; void *handler; DWORD resume, esp, ebp, code, addr, info0, info1, eip, eax, ebx, ecx, edx, esi, edi, flags; };
static EXCEPTION_DISPOSITION __cdecl handler(EXCEPTION_RECORD *r, struct frame *f, CONTEXT *c, void *d)
{
    if (r->ExceptionFlags & 6) return ExceptionContinueSearch;
    f->code = r->ExceptionCode; f->addr = (DWORD)r->ExceptionAddress;
    f->info0 = r->NumberParameters > 0 ? r->ExceptionInformation[0] : 9; f->info1 = r->NumberParameters > 1 ? r->ExceptionInformation[1] : 9;
    f->eip = c->Eip; f->eax = c->Eax; f->ebx = c->Ebx; f->ecx = c->Ecx; f->edx = c->Edx; f->esi = c->Esi; f->edi = c->Edi; f->flags = c->EFlags;
    c->Eip = f->resume; c->Esp = f->esp; c->Ebp = f->ebp;
    return ExceptionContinueExecution;
}
/* runs one instruction with eax=a, ecx=p, the others known; returns 1 if it raised */
#define TRY(f, a, p, insn, out) do { int raised_; unsigned r_; \
    memset(&(f), 0, sizeof(f)); (f).handler = (void *)handler; \
    __asm__ volatile( \
        "pushl %%ebp\n pushl %%ebx\n" \
        "movl %%fs:0, %%edx\n movl %%edx, 0(%%edi)\n movl %%edi, %%fs:0\n" \
        "pushl %%edi\n movl $8f, 8(%%edi)\n movl %%esp, 12(%%edi)\n movl %%ebp, 16(%%edi)\n" \
        "movl $0x0b0b0b0b, %%ebx\n movl $0x0d0d0d0d, %%edx\n movl $0x05050505, %%esi\n cld\n stc\n" \
        insn "\n" \
        "popl %%edi\n xorl %%esi, %%esi\n jmp 9f\n" \
        "8: popl %%edi\n movl $1, %%esi\n" \
        "9: movl 0(%%edi), %%edx\n movl %%edx, %%fs:0\n popl %%ebx\n popl %%ebp\n" \
        : "=a"(r_), "=S"(raised_), "+c"(p) : "0"(a), "D"(&(f)) : "edx", "memory", "cc"); \
    (out) = r_; raised_ff = raised_; } while (0)

static __thread int raised_ff;
static unsigned char *pages;   /* rw, no access, rw, read only, rw */
static void fault_tests(int round)
{
    struct frame f; unsigned r; DWORD old;
    unsigned char *na = pages + 0x1000, *ro = pages + 0x3000, *p;
    for (int back = 1; back < 4; back++) {
        /* a load that starts before the page it may not read */
        p = na - back; r = 0; memset(na - 16, 0x11, 16);
        TRY(f, 0x12345678u, p, "movl (%%ecx), %%eax", r);
        CHECK(raised_ff && f.code == 0xc0000005 && f.info0 == 0 && f.info1 >= (DWORD)(na - back) && f.info1 <= (DWORD)na + 3,
              "load-cross back=%d raised=%d code=%lx info=%lx,%lx", back, raised_ff, f.code, f.info0, f.info1);
        CHECK(!raised_ff || (f.eax == 0x12345678u && f.ebx == 0x0b0b0b0b && f.edx == 0x0d0d0d0d && f.esi == 0x05050505 && f.ecx == (DWORD)p && (f.flags & 1)),
              "load-cross regs eax=%lx ebx=%lx edx=%lx esi=%lx ecx=%lx fl=%lx", f.eax, f.ebx, f.edx, f.esi, f.ecx, f.flags);
        TRY(f, 0x12345678u, p, "movl %%eax, (%%ecx)", r);
        CHECK(raised_ff && f.code == 0xc0000005 && f.info0 == 1, "store-cross back=%d raised=%d code=%lx info=%lx,%lx", back, raised_ff, f.code, f.info0, f.info1);
        p = ro - back;
        TRY(f, 0x12345678u, p, "movl %%eax, (%%ecx)", r);
        CHECK(raised_ff && f.code == 0xc0000005 && f.info0 == 1 && f.info1 >= (DWORD)(ro - back) && f.info1 <= (DWORD)ro + 3,
              "store-ro back=%d raised=%d code=%lx info=%lx,%lx", back, raised_ff, f.code, f.info0, f.info1);
        TRY(f, 0x12345678u, p, "movq (%%ecx), %%mm0\n emms", r);
        CHECK(!raised_ff, "load from read only raised %lx", f.code);
    }
    /* nil, as in try..except around a nil object */
    p = NULL;
    TRY(f, 7u, p, "movl 1(%%ecx), %%eax", r);
    CHECK(raised_ff && f.code == 0xc0000005 && f.info0 == 0 && f.info1 <= 1 && f.eax == 7, "nil load raised=%d code=%lx info=%lx,%lx eax=%lx", raised_ff, f.code, f.info0, f.info1, f.eax);
    TRY(f, 7u, p, "movl %%eax, 0x30d(%%ecx)", r);
    CHECK(raised_ff && f.code == 0xc0000005 && f.info0 == 1 && f.info1 == 0x30d, "nil store code=%lx info=%lx,%lx", f.code, f.info0, f.info1);
    TRY(f, 7u, p, "call *%%ecx", r);
    CHECK(raised_ff && f.code == 0xc0000005 && f.info1 == 0, "nil call code=%lx info=%lx,%lx", f.code, f.info0, f.info1);
    /* a misaligned load that is fine, then nil, in one block; x87 and SSE values live across it */
    {
        static __attribute__((aligned(64))) unsigned char b[64]; static double d, out; static unsigned vout;
        for (int i = 0; i < 64; i++) b[i] = i + round;
        unsigned char *q = b + 14; d = 1000.5 + round; out = 0; vout = 0;
        TRY(f, (unsigned)&d, q, "fldl (%%eax)\n fld1\n faddp\n movl $0xabc123, %%eax\n movd %%eax, %%xmm2\n movl (%%ecx), %%esi\n xorl %%eax,%%eax\n movl (%%eax), %%eax", r);
        __asm__ volatile("fstpl %0\n movd %%xmm2, %1" : "=m"(out), "=m"(vout));
        CHECK(raised_ff && f.code == 0xc0000005, "block nil code=%lx", f.code);
        CHECK(f.esi == *(volatile unsigned *)(b + 14), "block esi=%lx", f.esi);
        CHECK(out == d + 1 && vout == 0xabc123, "block fpu=%f want %f xmm=%x", out, d + 1, vout);
    }
    /* guard page, as a stack probe */
    VirtualProtect(pages + 0x4000, 0x1000, PAGE_READWRITE | PAGE_GUARD, &old);
    p = pages + 0x4000 - 2;
    TRY(f, 0x55u, p, "movl (%%ecx), %%eax", r);
    CHECK(raised_ff && f.code == 0x80000001, "guard raised=%d code=%lx", raised_ff, f.code);
    TRY(f, 0x55u, p, "movl (%%ecx), %%eax", r);
    CHECK(!raised_ff, "guard second code=%lx", f.code);
}

/* window thunks: code and data side by side in one writable and executable page */
typedef unsigned (__cdecl *thunk_t)(void);
static unsigned char *thunks;
static DWORD WINAPI thunk_thread(void *arg)
{
    int me = (int)(INT_PTR)arg;
    for (int it = 0; it < 4000; it++) {
        /* 32 byte slots: mov eax,[data]; add eax, imm; ret — at every alignment of the immediate */
        unsigned char *s = thunks + 128 * (me * 4 + it % 4) + it % 16;
        unsigned imm = 0x01010101u * (it & 0x7f) + me, data = it * 3 + me;
        unsigned char *d = s + 48 + (it % 13);
        *(volatile unsigned *)d = data;
        s[0] = 0xa1; *(volatile DWORD *)(s + 1) = (DWORD)d; s[5] = 0x05; *(volatile unsigned *)(s + 6) = imm; s[10] = 0xc3;
        unsigned r = ((thunk_t)s)();
        CHECK(r == data + imm, "thunk t=%d it=%d got %x want %x", me, it, r, data + imm);
        /* data next to code is written, the code stays */
        *(volatile unsigned *)d = data + 1;
        *(volatile unsigned short *)(s + 11) = it;
        r = ((thunk_t)s)();
        CHECK(r == data + 1 + imm, "thunk data t=%d it=%d got %x want %x", me, it, r, data + 1 + imm);
        *(volatile unsigned *)(s + 6) = imm ^ 0x10;   /* patch the immediate only */
        r = ((thunk_t)s)();
        CHECK(r == data + 1 + (imm ^ 0x10), "thunk patch t=%d it=%d got %x want %x", me, it, r, data + 1 + (imm ^ 0x10));
    }
    return 0;
}
static DWORD WINAPI fault_thread(void *arg)
{
    for (int i = 0; i < 100; i++) fault_tests(i);
    return 0;
}
/* many threads meet the same new block with a misaligned access at once */
static HANDLE go;
static unsigned char *fresh;
static __attribute__((aligned(64))) unsigned char shared[64];
static volatile long slot_n;
static DWORD WINAPI race_thread(void *arg)
{
    for (int it = 0; it < 600; it++) {
        while (slot_n < it) Sleep(0);
        unsigned (__cdecl *fn)(void *) = (void *)(fresh + it * 32);
        unsigned r = fn(shared + 13), want = *(volatile unsigned short *)(shared + 13) | (unsigned)*(volatile unsigned short *)(shared + 15) << 16;
        CHECK(r == want, "race it=%d got %x want %x", it, r, want);
        if ((int)(INT_PTR)arg == 0) { Sleep(0); InterlockedIncrement(&slot_n); }
    }
    return 0;
}
int main(void)
{
    DWORD old; HANDLE t[8];
    pages = VirtualAlloc(NULL, 0x5000, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    VirtualProtect(pages + 0x1000, 0x1000, PAGE_NOACCESS, &old);
    VirtualProtect(pages + 0x3000, 0x1000, PAGE_READONLY, &old);
    printf("faults\n"); fflush(stdout);
    for (int i = 0; i < 20; i++) fault_tests(i);
    printf("faults, threads\n"); fflush(stdout);
    for (int i = 0; i < 1; i++) t[i] = CreateThread(NULL, 0, fault_thread, 0, 0, NULL);
    thunks = VirtualAlloc(NULL, 0x4000, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    for (int i = 1; i < 4; i++) t[i] = CreateThread(NULL, 0, thunk_thread, (void *)(INT_PTR)(i - 1), 0, NULL);
    WaitForMultipleObjects(4, t, TRUE, INFINITE);
    printf("race\n"); fflush(stdout);
    fresh = VirtualAlloc(NULL, 600 * 32, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    for (int i = 0; i < 600; i++) {
        static const unsigned char code[] = {0x8b,0x4c,0x24,0x04, 0x8b,0x01, 0xc3};  /* mov ecx,[esp+4]; mov eax,[ecx]; ret */
        memcpy(fresh + i * 32, code, sizeof(code));
    }
    for (int i = 0; i < 64; i++) shared[i] = i * 5;
    for (int i = 0; i < 4; i++) t[i] = CreateThread(NULL, 0, race_thread, (void *)(INT_PTR)i, 0, NULL);
    WaitForMultipleObjects(4, t, TRUE, INFINITE);
    /* the system writes into a page that holds translated code */
    printf("syscalls\n"); fflush(stdout);
    {
        unsigned char *c = VirtualAlloc(NULL, 0x1000, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
        c[0] = 0xc3; ((void (__cdecl *)(void))c)();
        LARGE_INTEGER *q = (void *)(c + 64);
        BOOL ok = QueryPerformanceCounter(q);
        CHECK(ok, "syscall QueryPerformanceCounter err=%lu", GetLastError());
        ((void (__cdecl *)(void))c)();
        char path[MAX_PATH]; GetTempPathA(sizeof(path), path); strcat(path, "exc.tmp");
        HANDLE h = CreateFileA(path, GENERIC_READ | GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, FILE_FLAG_DELETE_ON_CLOSE, NULL);
        DWORD n = 0; WriteFile(h, "0123456789abcdef", 16, &n, NULL); SetFilePointer(h, 0, NULL, FILE_BEGIN);
        ((void (__cdecl *)(void))c)();
        ok = ReadFile(h, c + 128, 16, &n, NULL);
        CHECK(ok && n == 16 && !memcmp(c + 128, "0123456789abcdef", 16), "syscall ReadFile ok=%d n=%lu err=%lu", ok, n, GetLastError());
        CloseHandle(h);
        ((void (__cdecl *)(void))c)();
        MEMORY_BASIC_INFORMATION *mbi = (void *)(c + 512);
        CHECK(VirtualQuery(c, mbi, sizeof(*mbi)) == sizeof(*mbi), "syscall VirtualQuery err=%lu", GetLastError());
        ((void (__cdecl *)(void))c)();
        ok = VirtualProtect(c, 0x1000, PAGE_EXECUTE_READWRITE, (DWORD *)(c + 600));
        CHECK(ok, "syscall VirtualProtect old-in-page err=%lu", GetLastError());
    }
    printf(fails ? "exc: FAIL %ld\n" : "exc: PASS %ld\n", fails);
    return fails != 0;
}
