/* suspend.exe [seconds] [mode ...]: may a program stop its own threads, as the garbage collectors of Unity (Mono) do?
 * Build: i686-w64-mingw32-gcc -O1 -march=i686 -static suspend.c -o suspend.exe
 * Each mode runs in a child process. The parent only watches: the child that stops counting is a DEADLOCK (the parent has
 * its own copy of the emulator, so a stuck lock of the child cannot stop it). Exit code 0 = every mode passed.
 *   gc    a collector stops all threads that keep having new code translated, reads their registers and runs new code
 *   nest  threads that stop the collector while it stops others, two that stop each other, one that suspends itself
 *   ctx   GetThreadContext of a thread stopped (or not) in translated code, in a helper call, while its code is rewritten
 *   fault a jump to unmapped memory, caught by the program; another thread must still be able to translate
 *   term  TerminateThread on threads that are translating, and threads that end while they are being stopped
 *   wake  the program's own waits (WaitOnAddress, a condition variable) while their code and new code are translated:
 *         a wake-up that the emulator takes for itself leaves the program waiting for ever */
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef struct {
    volatile LONG beat;                 /* the child is alive */
    volatile LONG cycles, rounds, checks, missed, wrong;
} shared_t;
static shared_t *sh;
static volatile LONG stop;

/* ---- code that was never run before: n small functions "mov eax, imm; ret", each its own block */
#define STUBS 24
static void fill(BYTE *p, DWORD seed) {
    for (int i = 0; i < STUBS; i++, p += 16) {
        DWORD v = seed + i;
        p[0] = 0xB8;
        memcpy(p + 1, &v, 4);
        p[5] = 0xC3;
    }
}
static void run(BYTE *p, DWORD seed) {
    for (int i = 0; i < STUBS; i++)
        if (((DWORD (*)(void))(p + i * 16))() != seed + i) InterlockedIncrement(&sh->wrong);
}
static BYTE *code_alloc(void) {
    BYTE *p = VirtualAlloc(NULL, 4096, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    if (!p) { puts("out of memory"); ExitProcess(9); }
    return p;
}
/* Everything that takes a lock in the emulator: new code, rewritten code, flushes, memory calls. The process heap is
 * left to the threads that are never stopped or killed: a stopped thread may hold its lock, on Windows too. */
static void churn(BYTE **buf, DWORD seed, int round) {
    fill(*buf, seed);
    if (round & 1) FlushInstructionCache(GetCurrentProcess(), *buf, 4096);
    run(*buf, seed);
    if (!(round % 7)) {
        DWORD old;
        VirtualProtect(*buf, 4096, PAGE_EXECUTE_READ, &old);
        run(*buf, seed);
        VirtualProtect(*buf, 4096, PAGE_EXECUTE_READWRITE, &old);
    }
    if (!(round % 13)) { VirtualFree(*buf, 0, MEM_RELEASE); *buf = code_alloc(); }
}

/* ---- gc: threads hold values in deep stack frames while they translate */
typedef struct {
    HANDLE h;
    volatile LONG deep;                 /* set while the values below are live */
    volatile DWORD *volatile roots;
} worker_t;
#define WORKERS 4
static worker_t workers[WORKERS];

static __attribute__((noinline)) void deep(worker_t *w, BYTE **buf, DWORD *seed, int level) {
    volatile DWORD pad[32];
    pad[0] = level;
    if (level) {
        deep(w, buf, seed, level - 1);
        pad[1] = pad[0];
        return;
    }
    volatile DWORD root[4] = {0xfeedf00d, 0xfeedf00d, 0xfeedf00d, 0xfeedf00d};
    w->roots = root;
    w->deep = 1;
    for (int i = 0; i < 12; i++) {      /* no system calls in here */
        DWORD s = ++*seed;
        fill(*buf, s);
        run(*buf, s);
        InterlockedIncrement(&sh->rounds);
    }
    w->deep = 0;
    pad[1] = root[0];
}
static DWORD WINAPI gc_worker(void *arg) {
    worker_t *w = arg;
    BYTE *buf = code_alloc();
    DWORD seed = (DWORD)(w - workers + 1) << 24;
    for (int round = 1; !stop; round++) {
        churn(&buf, ++seed, round);     /* system calls at a shallow depth, so a stale Esp is above the values */
        deep(w, &buf, &seed, 6);
    }
    return 0;
}
/* A build with hang-diag.patch puts into Dr0-Dr3 where the stopped thread was and where its registers came from. */
static volatile LONG told;
static void say_stale(int k, const CONTEXT *c, const volatile DWORD *roots) {
    static const char *const from[] = {"CPU area", "ARM registers", "emu", "unclear", "reload ahead"};
    static const char *const where[] = {"-", "translated block", "block exit", "checksum", "fault handler",
                                        "Box64 C code", "outside Box64 (ntdll, syscall)"};
    if (InterlockedIncrement(&told) > 8) return;
    printf("  stale: worker %d Esp %lx roots %p Eip %lx Eax %lx", k, c->Esp, (void *)roots, c->Eip, c->Eax);
    if ((c->Dr0 & 0xffff0000) == 0xd1a60000)
        printf(" | from %s, stopped %lu, look %lu, host pc in %s, in_box %lu in_fault %lu sleeping %lu lock %lu, pc %lx lr %lx",
               from[(c->Dr0 & 15) % 5], (c->Dr0 >> 4) & 1, c->Dr0 >> 8 & 255, where[(c->Dr1 >> 8 & 15) % 7], c->Dr1 & 1,
               c->Dr1 >> 1 & 1, c->Dr1 >> 2 & 1, c->Dr1 >> 3 & 1, c->Dr2, c->Dr3);
    puts("");
    fflush(stdout);
}
/* Stops the workers, checks what a conservative collector would see, allocates and runs new code, resumes them. */
static void collect(BYTE **buf, DWORD seed, int round) {
    for (int i = 0; i < WORKERS; i++)
        if (SuspendThread(workers[i].h) == (DWORD)-1) InterlockedIncrement(&sh->wrong);
    for (int i = 0; i < WORKERS; i++) {
        CONTEXT c;
        c.ContextFlags = CONTEXT_CONTROL | CONTEXT_INTEGER | CONTEXT_DEBUG_REGISTERS;
        c.Dr0 = c.Dr1 = c.Dr2 = c.Dr3 = 0;
        if (!GetThreadContext(workers[i].h, &c)) InterlockedIncrement(&sh->wrong);
        else if (workers[i].deep) {
            InterlockedIncrement(&sh->checks);
            if (c.Esp > (DWORD)(UINT_PTR)workers[i].roots) {
                InterlockedIncrement(&sh->missed);
                say_stale(i, &c, workers[i].roots);
            }
        }
    }
    churn(buf, seed, round);
    for (int i = 0; i < WORKERS; i++) ResumeThread(workers[i].h);
}
static DWORD WINAPI collector(void *arg) {
    BYTE *buf = code_alloc();
    DWORD seed = 0x50000000 + (DWORD)(UINT_PTR)arg * 0x1000000;
    for (int round = 1; !stop; round++) {
        collect(&buf, ++seed, round);
        InterlockedIncrement(&sh->cycles);
        InterlockedIncrement(&sh->beat);
        Sleep(1);
    }
    return 0;
}
static void start_workers(void) {
    for (int i = 0; i < WORKERS; i++) workers[i].h = CreateThread(0, 0, gc_worker, &workers[i], 0, 0);
}
static void mode_gc(DWORD ms) {
    start_workers();
    HANDLE c = CreateThread(0, 0, collector, 0, 0, 0);
    Sleep(ms);
    stop = 1;
    WaitForSingleObject(c, INFINITE);
    for (int i = 0; i < WORKERS; i++) WaitForSingleObject(workers[i].h, INFINITE);
}

static volatile LONG self_parked;
static DWORD WINAPI self_suspender(void *arg) {
    BYTE *buf = code_alloc();
    (void)arg;
    for (int round = 1; !stop; round++) {
        churn(&buf, 0x70000000 + round, round);
        self_parked = 1;
        SuspendThread(GetCurrentThread());
        self_parked = 0;
    }
    return 0;
}
/* two threads that stop each other; the main thread resumes both, as two such calls can meet */
static HANDLE rivals[2];
static DWORD WINAPI rival(void *arg) {
    int me = (int)(UINT_PTR)arg;
    BYTE *buf = code_alloc();
    for (int round = 1; !stop; round++) {
        churn(&buf, 0x28000000 + me * 0x1000000 + round, round);
        SuspendThread(rivals[!me]);
        CONTEXT c;
        c.ContextFlags = CONTEXT_CONTROL;
        GetThreadContext(rivals[!me], &c);
        churn(&buf, 0x2a000000 + me * 0x1000000 + round, round);
        ResumeThread(rivals[!me]);
        InterlockedIncrement(&sh->rounds);
    }
    return 0;
}
static void mode_nest(DWORD ms) {
    start_workers();
    for (int i = 0; i < 2; i++) rivals[i] = CreateThread(0, 0, rival, (void *)(UINT_PTR)i, CREATE_SUSPENDED, 0);
    for (int i = 0; i < 2; i++) ResumeThread(rivals[i]);
    HANDLE c = CreateThread(0, 0, collector, 0, 0, 0);
    HANDLE s = CreateThread(0, 0, self_suspender, 0, 0, 0);
    BYTE *buf = code_alloc();
    DWORD start = GetTickCount();
    for (int round = 1; GetTickCount() - start < ms; round++) {
        /* stops the collector, which may be in the middle of stopping or resuming the workers */
        SuspendThread(c);
        CONTEXT x;
        x.ContextFlags = CONTEXT_CONTROL;
        GetThreadContext(c, &x);
        churn(&buf, 0x60000000 + round, round);
        SuspendThread(workers[round % WORKERS].h);
        churn(&buf, 0x61000000 + round, round);
        ResumeThread(workers[round % WORKERS].h);
        ResumeThread(c);
        if (self_parked) ResumeThread(s);
        for (int i = 0; i < 2; i++) ResumeThread(rivals[i]);
        InterlockedIncrement(&sh->beat);
        Sleep(2);
    }
    stop = 1;
    WaitForSingleObject(c, INFINITE);
    for (int i = 0; i < WORKERS; i++) WaitForSingleObject(workers[i].h, INFINITE);
    while (WaitForSingleObject(s, 10) == WAIT_TIMEOUT) ResumeThread(s);
    for (int i = 0; i < 2; i++)
        while (WaitForSingleObject(rivals[i], 10) == WAIT_TIMEOUT) ResumeThread(rivals[i]);
}

/* ---- ctx: what GetThreadContext says about a thread that is stopped while it runs */
volatile DWORD g_esp, g_ready, g_stop;
BYTE *g_stub;
void spin_plain(void);      /* loops in one translated block */
void spin_helper(void);     /* loops over an x87 instruction that leaves the translated code (fsin) */
void spin_rewrite(void);    /* rewrites the code it calls: write faults, new translations, block linking */
#define ENTER                                                                                       \
    "push %ebp\n push %ebx\n push %esi\n push %edi\n sub $0x3000, %esp\n mov %esp, _g_esp\n"       \
    "mov $0x11111111, %eax\n mov $0x22222222, %ebx\n mov $0x33333333, %ecx\n mov $0x44444444, %edx\n" \
    "mov $0x55555555, %esi\n mov $0x66666666, %edi\n mov $0x77777777, %ebp\n movl $1, _g_ready\n"
#define LEAVE "add $0x3000, %esp\n pop %edi\n pop %esi\n pop %ebx\n pop %ebp\n ret\n"
__asm__(".text\n"
        ".globl _spin_plain\n_spin_plain:\n" ENTER
        "1: cmpl $0, _g_stop\n je 1b\n" LEAVE
        ".globl _spin_helper\n_spin_helper:\n" ENTER
        "1: fld1\n fsin\n fstp %st(0)\n cmpl $0, _g_stop\n je 1b\n" LEAVE
        ".globl _spin_rewrite\n_spin_rewrite:\n" ENTER
        "1: mov _g_stub, %ecx\n incl 1(%ecx)\n call *%ecx\n mov $0x11111111, %eax\n mov $0x33333333, %ecx\n"
        " cmpl $0, _g_stop\n je 1b\n" LEAVE);

static DWORD WINAPI spinner(void *f) {
    Sleep(1);               /* a system call here, with other registers and a shallow stack */
    ((void (*)(void))f)();
    return 0;
}
static void mode_ctx(DWORD ms) {
    static const struct { const char *name; void (*f)(void); int all; } t[] = {
        {"plain", spin_plain, 1}, {"helper", spin_helper, 1}, {"rewrite", spin_rewrite, 0}};
    g_stub = code_alloc();
    fill(g_stub, 0);
    for (int i = 0; i < 3; i++) {
        g_ready = g_stop = 0;
        HANDLE h = CreateThread(0, 0, spinner, (void *)t[i].f, 0, 0);
        while (!g_ready) Sleep(1);
        LONG checks = 0, bad_esp = 0, bad_regs = 0;
        CONTEXT last = {0};
        DWORD start = GetTickCount();
        while (GetTickCount() - start < ms / 3) {
            Sleep(1);
            CONTEXT c;
            c.ContextFlags = CONTEXT_CONTROL | CONTEXT_INTEGER;
            if (checks & 1) SuspendThread(h);    /* also a thread that runs: Wine stops it to read it */
            int ok = GetThreadContext(h, &c);
            if (checks & 1) ResumeThread(h);
            if (!ok) { InterlockedIncrement(&sh->wrong); continue; }
            checks++;
            InterlockedIncrement(&sh->beat);
            int regs = c.Ebx == 0x22222222 && c.Esi == 0x55555555 && c.Edi == 0x66666666 && c.Ebp == 0x77777777;
            if (t[i].all) regs = regs && c.Eax == 0x11111111 && c.Ecx == 0x33333333 && c.Edx == 0x44444444;
            /* inside the called code Esp is 4 lower */
            int esp = c.Esp == g_esp || (!t[i].all && c.Esp == g_esp - 4);
            if (!regs) bad_regs++;
            if (!esp) bad_esp++;
            if (!regs || !esp) last = c;
        }
        printf("  ctx %s: %ld looks, wrong Esp %ld, wrong registers %ld", t[i].name, checks, bad_esp, bad_regs);
        if (bad_esp || bad_regs)
            printf(" (e.g. eax=%lx ebx=%lx ecx=%lx edx=%lx esi=%lx edi=%lx ebp=%lx esp=%lx, want esp=%lx)", last.Eax, last.Ebx,
                   last.Ecx, last.Edx, last.Esi, last.Edi, last.Ebp, last.Esp, g_esp);
        puts("");
        fflush(stdout);
        sh->checks += checks;
        /* a look can fall into the handling of a write fault, where the registers cannot be read: rare */
        sh->missed += t[i].all ? bad_esp + bad_regs : (bad_esp + bad_regs) * 20 > checks ? bad_esp + bad_regs : 0;
        g_stop = 1;
        WaitForSingleObject(h, INFINITE);
    }
}

/* ---- fault: a jump into nowhere, which the program handles */
static DWORD fault_tid;
static LONG CALLBACK skip_call(EXCEPTION_POINTERS *e) {
    CONTEXT *c = e->ContextRecord;
    if (GetCurrentThreadId() != fault_tid || e->ExceptionRecord->ExceptionCode != EXCEPTION_ACCESS_VIOLATION)
        return EXCEPTION_CONTINUE_SEARCH;
    c->Eip = *(DWORD *)(UINT_PTR)c->Esp;    /* return to the caller */
    c->Esp += 4;
    c->Eax = 0;
    return EXCEPTION_CONTINUE_EXECUTION;
}
static DWORD WINAPI translate_some(void *arg) {
    BYTE *buf = code_alloc();
    for (int round = 1; round <= 20; round++) churn(&buf, (DWORD)(UINT_PTR)arg + round, round);
    return 0;
}
static void mode_fault(DWORD ms) {
    fault_tid = GetCurrentThreadId();
    AddVectoredExceptionHandler(1, skip_call);
    DWORD start = GetTickCount();
    for (int i = 1; i <= 20 && GetTickCount() - start < ms; i++) {
        void (*volatile nowhere)(void) = (void (*)(void))(UINT_PTR)(0x1000 + i * 16);
        nowhere();
        InterlockedIncrement(&sh->checks);
        HANDLE h = CreateThread(0, 0, translate_some, (void *)(UINT_PTR)(i * 0x10000), 0, 0);
        WaitForSingleObject(h, INFINITE);       /* hangs if this thread kept a lock */
        CloseHandle(h);
        InterlockedIncrement(&sh->cycles);
        InterlockedIncrement(&sh->beat);
    }
}

/* ---- term: threads killed while they translate */
static volatile LONG started;
static BYTE *term_buf[3];       /* kept by the parent thread: a killed thread frees nothing */
static DWORD WINAPI translate_forever(void *arg) {
    int k = (int)(UINT_PTR)arg & 3;
    InterlockedIncrement(&started);     /* past the loader's lock */
    /* round 91n + 1: never protects or frees the buffer, which the next thread uses again */
    for (int round = 1; round < 0x1000000; round++) churn(&term_buf[k], (DWORD)(UINT_PTR)arg + round, round * 91 + 1);
    return 0;
}
static DWORD WINAPI translate_and_end(void *arg) {
    BYTE *buf = code_alloc();
    for (int round = 1; round <= (int)((UINT_PTR)arg & 3); round++) churn(&buf, (DWORD)(UINT_PTR)arg + round, round);
    VirtualFree(buf, 0, MEM_RELEASE);
    return 0;
}
static void stop_ending_threads(int round) {
    HANDLE h = CreateThread(0, 0x10000, translate_and_end, (void *)(UINT_PTR)(round << 16 | round), STACK_SIZE_PARAM_IS_A_RESERVATION, 0);
    if (!h) { InterlockedIncrement(&sh->wrong); return; }
    while (WaitForSingleObject(h, 0) == WAIT_TIMEOUT) {
        if (SuspendThread(h) == (DWORD)-1) break;     /* it has ended */
        CONTEXT c;
        c.ContextFlags = CONTEXT_CONTROL | CONTEXT_INTEGER;
        GetThreadContext(h, &c);
        ResumeThread(h);
    }
    WaitForSingleObject(h, INFINITE);
    CloseHandle(h);
}
static void mode_term(DWORD ms) {
    BYTE *buf = code_alloc();
    for (int k = 0; k < 3; k++) term_buf[k] = code_alloc();
    DWORD start = GetTickCount();
    /* a killed thread leaves its stack behind, so the number of rounds is limited */
    for (int i = 1; i <= 200 && GetTickCount() - start < ms; i++) {
        HANDLE h[3];
        started = 0;
        for (int k = 0; k < 3; k++) {
            h[k] = CreateThread(0, 0x10000, translate_forever, (void *)(UINT_PTR)((i * 4 + k) << 16 | k),
                                STACK_SIZE_PARAM_IS_A_RESERVATION, 0);
            if (!h[k]) { InterlockedIncrement(&sh->wrong); return; }
        }
        while (started < 3) Sleep(1);
        Sleep(i % 11);
        for (int k = 0; k < 3; k++) {
            TerminateThread(h[k], 0);
            WaitForSingleObject(h[k], INFINITE);
            CloseHandle(h[k]);
        }
        churn(&buf, 0x40000000 + i, i);
        stop_ending_threads(i);
        InterlockedIncrement(&sh->cycles);
        InterlockedIncrement(&sh->beat);
    }
}

/* ---- wake: pairs of threads that take turns, each waking the other and then waiting without a time limit. Others keep
 * translating, and throw away the translation of the waiting code, so that it is looked at again, under a lock, between
 * the moment a thread has said that it waits and the moment it does. */
typedef struct {
    volatile LONG turn, count;
    SRWLOCK lock;
    CONDITION_VARIABLE cv;
} pair_t;
#define PAIRS 4                             /* even ones wait on an address, odd ones on a condition variable */
static pair_t pairs[PAIRS];
static LONG (WINAPI *wait_address)(volatile void *, void *, SIZE_T, const LARGE_INTEGER *);
static void (WINAPI *wake_address)(volatile void *);
static BYTE *wait_code[3];

static DWORD WINAPI take_turns(void *arg) {
    int n = (int)(UINT_PTR)arg;
    pair_t *p = &pairs[n / 2];
    LONG me = n & 1, other = !me;
    for (;;) {
        if ((n / 2) & 1) {
            AcquireSRWLockExclusive(&p->lock);
            while (p->turn != me) SleepConditionVariableSRW(&p->cv, &p->lock, INFINITE, 0);
            p->turn = other;
            ReleaseSRWLockExclusive(&p->lock);
            WakeConditionVariable(&p->cv);
        } else {
            while (p->turn != me) wait_address(&p->turn, &other, sizeof other, 0);
            InterlockedExchange(&p->turn, other);
            wake_address(&p->turn);
        }
        InterlockedIncrement(&p->count);
        InterlockedIncrement(&sh->rounds);
    }
    return 0;   /* never: the process ends with them */
}
static DWORD WINAPI disturb(void *arg) {
    BYTE *buf = code_alloc();
    for (int round = 1; !stop; round++) {
        churn(&buf, (DWORD)(UINT_PTR)arg + round, round);
        for (int i = 0; i < 3; i++) FlushInstructionCache(GetCurrentProcess(), wait_code[i], 256);
    }
    return 0;
}
static void mode_wake(DWORD ms) {
    HMODULE ntdll = GetModuleHandleA("ntdll.dll");
    wait_address = (void *)GetProcAddress(ntdll, "RtlWaitOnAddress");
    wake_address = (void *)GetProcAddress(ntdll, "RtlWakeAddressSingle");
    wait_code[0] = (BYTE *)GetProcAddress(ntdll, "RtlWaitOnAddress");
    wait_code[1] = (BYTE *)GetProcAddress(ntdll, "NtWaitForAlertByThreadId");
    wait_code[2] = (BYTE *)GetProcAddress(ntdll, "RtlSleepConditionVariableSRW");
    if (!wait_address || !wake_address || !wait_code[1] || !wait_code[2]) { InterlockedIncrement(&sh->wrong); return; }
    for (int i = 0; i < PAIRS * 2; i++) CreateThread(0, 0, take_turns, (void *)(UINT_PTR)i, 0, 0);
    for (int i = 0; i < 2; i++) CreateThread(0, 0, disturb, (void *)(UINT_PTR)((i + 1) << 28), 0, 0);
    LONG seen[PAIRS] = {0};
    DWORD since[PAIRS], start = GetTickCount();
    for (int i = 0; i < PAIRS; i++) since[i] = start;
    while (GetTickCount() - start < ms) {
        Sleep(100);
        for (int i = 0; i < PAIRS; i++) {
            if (pairs[i].count != seen[i]) { seen[i] = pairs[i].count; since[i] = GetTickCount(); }
            else if (GetTickCount() - since[i] > 6000) {
                printf("  wake: a %s pair waits for ever after %ld turns\n", i & 1 ? "condition variable" : "WaitOnAddress", seen[i]);
                fflush(stdout);
                InterlockedIncrement(&sh->wrong);
                return;     /* the process takes the threads with it */
            }
        }
        InterlockedIncrement(&sh->cycles);
        InterlockedIncrement(&sh->beat);
    }
    stop = 1;
}

static const struct { const char *name; void (*f)(DWORD); } modes[] = {
    {"gc", mode_gc}, {"nest", mode_nest}, {"ctx", mode_ctx}, {"fault", mode_fault}, {"term", mode_term},
    {"wake", mode_wake}};
#define MODES (int)(sizeof(modes) / sizeof(modes[0]))

static int watch(const char *mode, int seconds) {
    char name[64], cmd[MAX_PATH + 96], exe[MAX_PATH];
    snprintf(name, sizeof name, "vnsuspend-%lu-%s", GetCurrentProcessId(), mode);
    HANDLE map = CreateFileMappingA(INVALID_HANDLE_VALUE, 0, PAGE_READWRITE, 0, sizeof(shared_t), name);
    sh = MapViewOfFile(map, FILE_MAP_ALL_ACCESS, 0, 0, sizeof(shared_t));
    GetModuleFileNameA(0, exe, sizeof exe);
    snprintf(cmd, sizeof cmd, "\"%s\" child %s %d %s", exe, mode, seconds, name);
    STARTUPINFOA si = {sizeof si};
    PROCESS_INFORMATION pi;
    if (!CreateProcessA(exe, cmd, 0, 0, TRUE, 0, 0, 0, &si, &pi)) { printf("FAIL %s: cannot start, error %lu\n", mode, GetLastError()); return 1; }
    LONG beat = 0;
    DWORD since = GetTickCount(), code = 0;
    const char *hang = 0;
    while (WaitForSingleObject(pi.hProcess, 200) == WAIT_TIMEOUT) {
        if (sh->beat != beat) { beat = sh->beat; since = GetTickCount(); }
        else if (GetTickCount() - since > (beat ? 20000u : 60000u)) { hang = "DEADLOCK"; break; }
        if (GetTickCount() - since > 90000u) { hang = "DEADLOCK"; break; }
    }
    if (hang) TerminateProcess(pi.hProcess, 3);
    else GetExitCodeProcess(pi.hProcess, &code);
    const char *verdict = hang ? hang : code ? "CRASH" : sh->wrong ? "FAIL (wrong result)" : sh->missed ? "FAIL (stale context)" : "PASS";
    printf("%s %s: collections %ld, rounds %ld, context checks %ld, stale %ld, wrong %ld, exit %lu\n", verdict, mode,
           sh->cycles, sh->rounds, sh->checks, sh->missed, sh->wrong, hang ? 3 : code);
    fflush(stdout);
    int failed = strcmp(verdict, "PASS") != 0;
    CloseHandle(pi.hProcess);
    CloseHandle(pi.hThread);
    UnmapViewOfFile(sh);
    CloseHandle(map);
    return failed;
}

int main(int argc, char **argv) {
    if (argc > 4 && !strcmp(argv[1], "child")) {
        HANDLE map = OpenFileMappingA(FILE_MAP_ALL_ACCESS, FALSE, argv[4]);
        sh = map ? MapViewOfFile(map, FILE_MAP_ALL_ACCESS, 0, 0, sizeof(shared_t)) : 0;
        if (!sh) return 8;
        for (int i = 0; i < MODES; i++)
            if (!strcmp(argv[2], modes[i].name)) modes[i].f(atoi(argv[3]) * 1000);
        fflush(stdout);
        ExitProcess(0);
    }
    int seconds = argc > 1 ? atoi(argv[1]) : 10, failed = 0;
    if (argc > 2)
        for (int i = 2; i < argc; i++) failed += watch(argv[i], seconds);
    else
        for (int i = 0; i < MODES; i++) failed += watch(modes[i].name, seconds);
    return failed != 0;
}
