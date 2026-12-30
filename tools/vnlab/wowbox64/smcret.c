/* A function changes the page its caller is in, then returns into it: the caller's translated code is stale by then.
 * With BOX64_DYNAREC_CALLRET the return jumps straight into that code. Passes under x86 Wine. Build: see build-exes.sh */
#include <windows.h>
#include <stdio.h>
#include <string.h>

static unsigned char *page;

int main(int argc, char **argv)
{
    int rounds = argc > 1 ? atoi(argv[1]) : 2000, bad = 0;
    page = VirtualAlloc(NULL, 0x3000, MEM_COMMIT, PAGE_EXECUTE_READWRITE);
    /* page 0:  call [cb]; mov eax, <imm>; ret        the immediate is what the callee rewrites */
    static void *cb;
    unsigned char *f = page;
    f[0] = 0xff; f[1] = 0x15; { void *p = &cb; memcpy(f + 2, &p, 4); }
    f[6] = 0xb8; memset(f + 7, 0, 4);
    f[11] = 0xc3;
    /* page 1:  mov eax, [esp+4]; mov [page0+7], eax ; ret      rewrites the instruction after the call */
    unsigned char *g = page + 0x1000;
    unsigned char *target = f + 7;
    g[0] = 0xa1; static unsigned value; { void *p = &value; memcpy(g + 1, &p, 4); }
    g[5] = 0xa3; memcpy(g + 6, &target, 4);
    g[10] = 0xc3;
    /* page 2:  mov byte [page0+100], 1; ret                    writes data next to the code */
    unsigned char *h = page + 0x2000;
    unsigned char *data = f + 100;
    h[0] = 0xc6; h[1] = 0x05; memcpy(h + 2, &data, 4); h[6] = 1; h[7] = 0xc3;
    for (int i = 1; i <= rounds; i++) {
        value = i;
        cb = g;
        unsigned r = ((unsigned (*)(void))f)();
        if (r != (unsigned)i) { if (++bad < 4) printf("BAD rewrite: round %d got %u\n", i, r); }
        cb = h;                                 /* the code stays, only its page is written */
        r = ((unsigned (*)(void))f)();
        if (r != (unsigned)i) { if (++bad < 4) printf("BAD data write: round %d got %u\n", i, r); }
    }
    printf(bad ? "smcret: FAIL %d\n" : "smcret: PASS %d\n", bad);
    return bad != 0;
}
