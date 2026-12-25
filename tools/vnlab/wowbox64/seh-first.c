// A guest read fault handled by a hand-made SEH frame, three times. A good run prints three handler lines and
// three round lines. Build: i686-w64-mingw32-gcc -O1 seh-first.c -o seh-first.exe
#include <windows.h>
#include <stdio.h>
static EXCEPTION_DISPOSITION __cdecl h(EXCEPTION_RECORD *r, void *f, CONTEXT *c, void *d)
{ printf(" handler code=%08lx eax=%08lx ebx=%08lx esi=%08lx edi=%08lx\n", r->ExceptionCode, c->Eax, c->Ebx, c->Esi, c->Edi); c->Eip += 3; return ExceptionContinueExecution; }
int main(void)
{
    unsigned a, b, head, chk;
    setvbuf(stdout, 0, _IONBF, 0);
    for (int i = 0; i < 3; i++)
    {
        __asm__ volatile("pushl %2\n\t" "pushl %%fs:0\n\t" "movl %%esp, %%fs:0\n\t" "movl %%fs:0, %0\n\t" "movl %%esp, %1\n\t"
            "movl $5, %%edx\n\t" ".byte 0x0f,0xb6,0x02\n\t"   /* movzbl (%%edx),%%eax: 3 bytes */
            "popl %%fs:0\n\t" "addl $4, %%esp\n\t" : "=&r"(head), "=&r"(chk) : "r"(h) : "eax", "edx", "memory");
        printf("round %d fs0=%08x esp=%08x\n", i, head, chk);
    }
    return 0;
}
