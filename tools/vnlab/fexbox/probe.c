/* probe.exe: what the emulator really does, to see whether a setting arrived (32-bit).
 *   hypervisor  CPUID 1, ECX bit 31                                 FEX_HIDEHYPERVISORBIT
 *   x87         80 = (1 + 2^-63) - 1 is not 0, 64 = it is           FEX_X87REDUCEDPRECISION, BOX64_DYNAREC_X87DOUBLE
 *   smc-call    a function patched after it ran, then called again  "stale" without any self-modification check
 *   smc-next    an instruction that patches the one right after it  "stale" unless checked per instruction (full)
 * Prints one line: probe hypervisor=N x87=80|64 smc-call=ok|stale smc-next=ok|stale */
#include <windows.h>
#include <stdio.h>
#include <string.h>

static unsigned hypervisor(void) {
    unsigned a = 1, b, c, d;
    __asm__ volatile("cpuid" : "+a"(a), "=b"(b), "=c"(c), "=d"(d));
    return c >> 31;
}

static int x87_bits(void) {
    static const unsigned char tiny[10] = {0, 0, 0, 0, 0, 0, 0, 0x80, 0xc0, 0x3f};  /* 2^-63 as a tbyte */
    unsigned short cw_old, cw = 0x37f;                                                 /* 64-bit precision */
    double r;
    __asm__ volatile("fnstcw %1; fldcw %2; fld1; fldt %3; faddp; fld1; fsubrp; fstpl %0; fldcw %1"
                     : "=m"(r), "=m"(cw_old) : "m"(cw), "m"(tiny));
    return r != 0 ? 80 : 64;
}

typedef int (*fn)(void);

int main(void) {
    unsigned char *m = VirtualAlloc(0, 0x2000, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    DWORD old;
    /* mov eax, 1; ret */
    static const unsigned char f[] = {0xb8, 1, 0, 0, 0, 0xc3};
    memcpy(m, f, sizeof f);
    fn call = (fn)m;
    FlushInstructionCache(GetCurrentProcess(), m, sizeof f);
    int first = 0;
    for (int i = 0; i < 100; i++) first = call();
    *(volatile unsigned char *)(m + 1) = 2;                 /* no FlushInstructionCache: x86 needs none */
    int second = call();
    const char *smc_call = first == 1 && second == 2 ? "ok" : "stale";
    /* mov byte ptr [next+1], 2 ; next: mov eax, 1 ; ret */
    unsigned char *n = m + 0x1000;
    unsigned char g[] = {0xc6, 0x05, 0, 0, 0, 0, 2, 0xb8, 1, 0, 0, 0, 0xc3};
    unsigned at = (unsigned)(size_t)(n + 8);
    memcpy(g + 2, &at, 4);
    memcpy(n, g, sizeof g);
    FlushInstructionCache(GetCurrentProcess(), n, sizeof g);
    int got = ((fn)n)();
    n[8] = 1;
    got = ((fn)n)();                                        /* again, now translated */
    VirtualProtect(m, 0x2000, PAGE_EXECUTE_READWRITE, &old);
    printf("probe hypervisor=%u x87=%d smc-call=%s smc-next=%s\n", hypervisor(), x87_bits(), smc_call, got == 2 ? "ok" : "stale");
    return 0;
}
