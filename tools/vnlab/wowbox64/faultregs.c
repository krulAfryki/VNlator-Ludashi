// Registers and flags an exception hands to the program when one instruction faults: x86 leaves them as they were
// before the instruction (string moves: at the failing element). Prints one line per case, then the number of cases
// that differ from x86.
//   faultregs.exe [leave]     "leave" adds LEAVE with a bad EBP, which loops for ever under the DynaRec
// Build: i686-w64-mingw32-gcc -O1 -march=i686 -static faultregs.c -o faultregs.exe
#include <windows.h>
#include <stdio.h>
#include <string.h>

static DWORD save_esp __attribute__((used)), resume __attribute__((used));
static DWORD base_esp __attribute__((used));    // ESP before what a case puts on the stack
static CONTEXT got;
static EXCEPTION_RECORD rec;

static LONG CALLBACK veh(EXCEPTION_POINTERS *e)
{
    got = *e->ContextRecord;
    rec = *e->ExceptionRecord;
    e->ContextRecord->Esp = save_esp;
    e->ContextRecord->Eip = resume;
    e->ContextRecord->EFlags &= ~0x400;
    return EXCEPTION_CONTINUE_EXECUTION;
}
unsigned char *ro, *none __attribute__((used));
static DWORD buf[4] = { 1, 2, 3, 4 };

static int failed;
/* every case starts with eax=0x11, ecx=3; only LODSD changes a register before the fault */
static void show(const char *name, DWORD code, unsigned flags, DWORD eax, long esi)
{
    int ok = rec.ExceptionCode == code && got.Esp == save_esp && got.Eax == eax && got.Ecx == 3
        && got.Esi - (DWORD)buf == (DWORD)esi && got.Edi == (DWORD)ro && (got.EFlags & 0x8d5) == flags;
    failed += !ok;
    printf("%-18s code=%08lx esp%+ld eax=%lx ecx=%lx esi=%+ld edi=%+ld flags=%03lx %s\n", name, rec.ExceptionCode,
           (long)(got.Esp - save_esp), got.Eax, got.Ecx, (long)(got.Esi - (DWORD)buf), (long)(got.Edi - (DWORD)ro),
           got.EFlags & 0x8d5, ok ? "" : "WRONG");
    fflush(stdout);
}
/* a=eax, c=ecx, d=edx (address operand); esi = buf, edi = ro + off */
#define CASE4(name, code, flags, eax, esi, off, setup, insn) do { DWORD a = 0x11, c = 3, d = (DWORD)ro, S = (DWORD)buf, D = (DWORD)ro + off; \
    asm volatile("pushl %%ebp\n" "movl %%esp,%[base]\n" "movl $1f,%[res]\n" setup "movl %%esp,%[sp]\n" "cmpl %%eax,%%eax\n" insn "\n1:\n" \
        "movl %[base],%%esp\n" "popl %%ebp" : "+a"(a), "+c"(c), "+d"(d), "+S"(S), "+D"(D), [sp]"=m"(save_esp), [res]"=m"(resume), [base]"=m"(base_esp) \
        :: "memory", "cc", "ebx"); show(name, code, flags, eax, esi); } while (0)
#define AV(name, setup, insn) CASE4(name, 0xc0000005, 0x044, 0x11, 0, 0, setup, insn)
#define FL(name, code, flags, insn) CASE4(name, code, flags, 0x11, 0, 0, "", insn)

int main(int argc, char **argv)
{
    ro = VirtualAlloc(NULL, 8192, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    DWORD old;
    VirtualProtect(ro, 8192, PAGE_READONLY, &old);
    none = VirtualAlloc(NULL, 4096, MEM_COMMIT | MEM_RESERVE, PAGE_NOACCESS);
    AddVectoredExceptionHandler(1, veh);
    AV("pop [ro]", "pushl $5\n", "popl (%%edx)");
    AV("pop [ro+eax*4]", "pushl $5\n", "popl (%%edx,%%eax,4)");
    AV("push [noaccess]", "movl _none,%%edx\n", "pushl (%%edx)");
    AV("call [noaccess]", "movl _none,%%edx\n", "call *(%%edx)");
    AV("add [ro],eax", "", "addl %%eax,(%%edx)");
    AV("xchg [ro],eax", "", "xchgl %%eax,(%%edx)");
    AV("movsd to ro", "", "movsl");
    AV("rep movsd to ro", "", "rep movsl");
    AV("stosd to ro", "", "stosl");
    CASE4("lodsd ok,store ro", 0xc0000005, 0x044, 1, 4, 0, "", "lodsl\n movl %%eax,(%%edx)");
    /* flags as the faulting instruction finds them (privileged instructions, as some programs use on purpose) */
    FL("cmp 0-1; hlt", 0xc0000096, 0x095, "movl $0,%%ebx\n cmpl $1,%%ebx\n hlt");
    FL("add ovf; cli", 0xc0000096, 0x894, "movl $0x7fffffff,%%ebx\n addl $1,%%ebx\n cli");
    FL("shr 3; in al,dx", 0xc0000096, 0x001, "movl $3,%%ebx\n shrl $1,%%ebx\n inb %%dx,%%al");
    FL("stc; inc; hlt", 0xc0000096, 0x001, "stc\n incl %%ebx\n hlt");
    FL("sub; jmp; hlt", 0xc0000096, 0x095, "movl $5,%%ebx\n subl $9,%%ebx\n jmp 2f\n2: hlt");
    FL("neg; ud2", 0xc000001d, 0x095, "movl $1,%%ebx\n negl %%ebx\n ud2");
    FL("cmp 0-1; int3", 0x80000003, 0x095, "movl $0,%%ebx\n cmpl $1,%%ebx\n int3");
    FL("cmp 0-1; int $3", 0x80000003, 0x095, "movl $0,%%ebx\n cmpl $1,%%ebx\n .byte 0xcd,3");
    FL("cmp 0-1; int $21", 0xc0000005, 0x095, "movl $0,%%ebx\n cmpl $1,%%ebx\n int $0x21");
    FL("cmp 0-1; icebp", 0x80000004, 0x095, "movl $0,%%ebx\n cmpl $1,%%ebx\n .byte 0xf1");
    FL("cmp 0-1; div 0", 0xc0000094, 0x095, "movl $0,%%ebx\n cmpl $1,%%ebx\n divl %%ebx");
    if (argc > 1 && !strcmp(argv[1], "leave")) AV("leave bad ebp", "movl _none,%%ebp\n", "leave");
    printf("faultregs: %d failed\n", failed);
    return failed != 0;
}

