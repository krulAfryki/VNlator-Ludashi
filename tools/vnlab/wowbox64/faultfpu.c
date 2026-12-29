/* FPU values held across a fault that a handler steps over: the two values pushed before it must still be there
 * (patch 0029; idiv0, div0, div8 and int3op lost them). Output is "after first", "second". */
#include <windows.h>
#include <stdio.h>
static unsigned skip_to;
static LONG WINAPI h(EXCEPTION_POINTERS *e) { if ((e->ExceptionRecord->ExceptionCode >> 28) != 0xc) return 0; e->ContextRecord->Eip = skip_to; return -1; }
static double in = 1234.5, two = 2.0, out1, out2;
#define T(name, ins) do { out1 = out2 = 0; \
  __asm__ volatile("fninit\n movl $2f,%0\n fldl %1\n fldl %2\n " ins "\n 2: fstpl %3\n fstpl %4" : "=m"(skip_to) : "m"(in), "m"(two), "m"(out1), "m"(out2) : "eax","ecx","edx","cc","memory"); \
  printf("%-8s %g %g\n", name, out1, out2); } while (0)
int main(void) {
  AddVectoredExceptionHandler(1, h);
  for (int i = 0; i < 2; i++) {
    T("idiv0", "xorl %%ecx,%%ecx\n cltd\n idivl %%ecx");
    T("div0", "xorl %%ecx,%%ecx\n xorl %%edx,%%edx\n divl %%ecx");
    T("div8", "xorl %%ecx,%%ecx\n divb %%cl");
    T("load", "movl 0x10,%%eax");
    T("store", "movl %%eax,0x10");
    T("rmw", "addl %%eax,0x10");
    T("ud2", "ud2");
    T("int3op", "xorl %%ecx,%%ecx\n faddl %2\n divl %%ecx\n");
    T("x87load", "faddl 0x10");
    T("x87store", "fstl 0x10");
  }
  return 0; }
