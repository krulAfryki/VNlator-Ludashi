/* Runs virtual_set_large_address_space() of a runtime ntdll.so (original or byte-patched) under qemu.
 * The LOAD segments are mapped as they are; only getenv's GOT slot is filled and free_reserved_memory
 * is replaced by a stub that records its argument.
 *   $NDK/bin/aarch64-linux-android28-clang -static -O1 laa-ntdll-test.c -o laa-test
 *   qemu-aarch64-static ./laa-test ntdll.so        (prints one line per case)
 * Offsets are those of the wine-11.9-arm64ec runtime. */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <elf.h>
#include <sys/mman.h>

enum { FUNC = 0xaf020, FREE_RESERVED = 0xaf0c8, GOT_GETENV = 0xc11d8, WOW_PEB = 0xc4d68,
       MAIN_IMAGE = 0xd6a08, AS_START = 0xc3420, WS_LIMIT = 0xc3428, USER_LIMIT = 0xc3440,
       AS_LIMIT = 0xc3448, WOW_LIMIT = 0xff7d8 };

int main( int argc, char **argv )
{
    static unsigned char file[0x200000];
    FILE *f = fopen( argv[1], "rb" );
    if (!f || !fread( file, 1, sizeof(file), f )) return 2;
    Elf64_Ehdr *eh = (Elf64_Ehdr *)file;
    Elf64_Phdr *ph = (Elf64_Phdr *)(file + eh->e_phoff);
    size_t end = 0;
    for (int i = 0; i < eh->e_phnum; i++)
        if (ph[i].p_type == PT_LOAD && ph[i].p_vaddr + ph[i].p_memsz > end) end = ph[i].p_vaddr + ph[i].p_memsz;
    char *base = mmap( NULL, end + 0x1000, PROT_READ | PROT_WRITE | PROT_EXEC, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0 );
    for (int i = 0; i < eh->e_phnum; i++)
        if (ph[i].p_type == PT_LOAD) memcpy( base + ph[i].p_vaddr, file + ph[i].p_offset, ph[i].p_filesz );
#define Q(off) (*(uint64_t *)(base + (off)))
    Q(GOT_GETENV) = (uint64_t)getenv;
    /* stub: str x1, [literal]; ret */
    uint32_t stub[4] = { 0x58000082 /* ldr x2, #16 */, 0xf9000041 /* str x1, [x2] */, 0xd65f03c0, 0xd503201f };
    static uint64_t freed;
    memcpy( base + FREE_RESERVED, stub, sizeof(stub) );
    *(uint64_t *)(base + FREE_RESERVED + 16) = (uint64_t)&freed;
    __builtin___clear_cache( base, base + end );
    void (*func)(void) = (void (*)(void))(base + FUNC);

    static const char *envs[] = { NULL, "1", "0" };
    for (int wow = 0; wow < 2; wow++)
    for (int e = 0; e < (wow ? 3 : 1); e++)
    for (int bits = 0; bits < 4; bits++)
    {
        unsigned short image = (bits & 1) ? 0x20 : 0x0102, dll = (bits & 2) ? 0x60 : 0x40;
        if (!wow && (bits & 1)) continue;
        if (wow && (bits & 2)) continue;
        if (envs[e]) setenv( "WINE_LARGE_ADDRESS_AWARE", envs[e], 1 ); else unsetenv( "WINE_LARGE_ADDRESS_AWARE" );
        Q(WOW_PEB) = wow; Q(AS_LIMIT) = 0x7fffffff0000; Q(AS_START) = 1; Q(WOW_LIMIT) = 0;
        Q(USER_LIMIT) = Q(WS_LIMIT) = 2; freed = 1;
        *(uint16_t *)(base + MAIN_IMAGE + 0x2c) = image;
        *(uint16_t *)(base + MAIN_IMAGE + 0x2e) = dll;
        func();
        printf( "wow=%d laa=%d highentropy=%d env=%s: wow_limit=%llx start=%llx user=%llx ws=%llx freed=%llx\n",
                wow, image == 0x20, dll == 0x60, envs[e] ? envs[e] : "-", (unsigned long long)Q(WOW_LIMIT),
                (unsigned long long)Q(AS_START), (unsigned long long)Q(USER_LIMIT),
                (unsigned long long)Q(WS_LIMIT), (unsigned long long)freed );
    }
    return 0;
}
