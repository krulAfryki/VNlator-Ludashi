/* Runs find_file_in_dir() (opening a file) and init_cached_dir_data() (searching one) of a runtime ntdll.so (original or byte-patched) under qemu against a faked shared storage: below
 * ROOT/fuse names ignore case and stat says FUSE, ROOT/ext4 is a normal disk, ROOT/fold a disk folder that ignores case.
 *   aarch64-linux-gnu-gcc -static -O1 fuse-lookup-ntdll-test.c -o fuse-test
 *   qemu-aarch64-static ./fuse-test ntdll.so ROOT      one line per lookup: status, resulting path; then the number of calls
 * The lines of both files must be equal, only the calls differ. Offsets are those of the wine-11.9-arm64ec runtime. */
#define _GNU_SOURCE
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <strings.h>
#include <errno.h>
#include <elf.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/statfs.h>

enum { TRACE_FILE = 0xc27d8, FIND = 0x524a8, SEARCH = 0x4e2b0, UCTABLE = 0xc4d70, LCTABLE = 0x0c4d78 };
static char root[256], last_open[1024], cwd[512];
static int calls;

static int kind( const char *path )
{
    size_t n = strlen( root );
    if (strncmp( path, root, n )) return 0;
    return !strncmp( path + n, "/fuse", 5 ) ? 1 : !strncmp( path + n, "/fold", 5 ) ? 2 : 0;
}

/* the last part of path in whatever case it exists */
static int real_path( const char *path, char *out )
{
    strcpy( out, path );
    if (!kind( path )) return 0;
    char *slash = strrchr( out, '/' );
    if (!slash || strlen( out ) <= strlen( root ) + 5) return 0;
    *slash = 0;
    char dir[1024]; real_path( out, dir );
    DIR *d = opendir( dir );
    struct dirent *de;
    while (d && (de = readdir( d ))) if (!strcasecmp( de->d_name, slash + 1 )) { sprintf( out, "%s/%s", dir, de->d_name ); closedir( d ); return 0; }
    if (d) closedir( d );
    errno = ENOENT;
    return -1;
}

static const char *full( const char *path )
{
    static char buf[1024];
    if (path[0] == '/') return path;
    if (!strcmp( path, "." )) return strcpy( buf, cwd );
    sprintf( buf, "%s/%s", cwd, path );
    return buf;
}

static int my_fstatat( int fd, const char *path, struct stat *st, int flags )
{
    char p[1024];
    path = full( path );
    calls++;
    if (real_path( path, p ) || stat( p, st )) return -1;
    st->st_dev = kind( path ) == 1 ? 0x5d : 0xfe03;
    return 0;
}
static int my_openat( int fd, const char *path, int flags )
{
    char p[1024];
    path = full( path );
    calls++;
    strcpy( last_open, path );
    return real_path( path, p ) ? -1 : open( p, flags );
}
static int my_ioctl( int fd, unsigned int req, int *arg )
{
    calls++;
    if (req == 0x80086601 && kind( last_open ) == 2) { *arg = 0x40000000; return 0; }
    errno = EACCES;
    return -1;
}
static int my_fstatfs( int fd, struct statfs *s ) { calls++; s->f_type = kind( last_open ) == 1 ? 0x65735546 : 0xf2f52010; return 0; }
static struct dirent *my_readdir( DIR *d ) { calls++; return readdir( d ); }
static int my_stat( const char *path, struct stat *st ) { return my_fstatat( AT_FDCWD, path, st, 0 ); }
static DIR *my_opendir( const char *path ) { calls++; return opendir( path ); }
static void missing(void) { puts( "call of a function the test does not know" ); exit( 3 ); }

int main( int argc, char **argv )
{
    static unsigned char file[0x200000];
    FILE *f = fopen( argv[1], "rb" );
    if (argc < 3 || !f || !fread( file, 1, sizeof(file), f )) return 2;
    strcpy( root, argv[2] );
    Elf64_Ehdr *eh = (Elf64_Ehdr *)file;
    Elf64_Phdr *ph = (Elf64_Phdr *)(file + eh->e_phoff);
    size_t end = 0;
    for (int i = 0; i < eh->e_phnum; i++)
        if (ph[i].p_type == PT_LOAD && ph[i].p_vaddr + ph[i].p_memsz > end) end = ph[i].p_vaddr + ph[i].p_memsz;
    char *base = mmap( NULL, end, PROT_READ | PROT_WRITE | PROT_EXEC, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0 );
    for (int i = 0; i < eh->e_phnum; i++)
        if (ph[i].p_type == PT_LOAD) memcpy( base + ph[i].p_vaddr, file + ph[i].p_offset, ph[i].p_filesz );
    static const struct { const char *name; void *func; } imports[] = {
        { "fstatat", my_fstatat }, { "openat", my_openat }, { "ioctl", my_ioctl }, { "fstatfs", my_fstatfs }, { "close", close },
        { "readdir", my_readdir }, { "fdopendir", fdopendir }, { "closedir", closedir }, { "strlen", strlen },
        { "strcpy", strcpy }, { "stat", my_stat }, { "opendir", my_opendir }, { "calloc", calloc }, { "malloc", malloc },
        { "realloc", realloc }, { "free", free }, { "qsort", qsort }, { "fstat", fstat }, { "strcmp", strcmp }, { "lseek", lseek }, { "__errno", __errno_location }, { "memcpy", memcpy }, { "memset", memset } };
    Elf64_Shdr *sh = (Elf64_Shdr *)(file + eh->e_shoff);
    for (int i = 0; i < eh->e_shnum; i++)
    {
        if (sh[i].sh_type != SHT_RELA) continue;
        Elf64_Rela *r = (Elf64_Rela *)(file + sh[i].sh_offset);
        Elf64_Sym *sym = (Elf64_Sym *)(file + sh[sh[i].sh_link].sh_offset);
        const char *str = (const char *)file + sh[sh[sh[i].sh_link].sh_link].sh_offset;
        for (size_t n = 0; n < sh[i].sh_size / sizeof(*r); n++)
        {
            uint64_t *where = (uint64_t *)(base + r[n].r_offset);
            if (ELF64_R_TYPE( r[n].r_info ) == R_AARCH64_RELATIVE) { *where = (uint64_t)base + r[n].r_addend; continue; }
            Elf64_Sym *s = sym + ELF64_R_SYM( r[n].r_info );
            *where = s->st_shndx ? (uint64_t)base + s->st_value : (uint64_t)missing;
            for (size_t k = 0; k < sizeof(imports) / sizeof(imports[0]); k++)
                if (!s->st_shndx && !strcmp( str + s->st_name, imports[k].name )) *where = (uint64_t)imports[k].func;
        }
    }
    /* upper case table: only a-z change */
    static uint16_t up[256 + 32 + 48];
    for (int i = 0; i < 256; i++) up[i] = i ? 272 : 256;
    for (int i = 0; i < 16; i++) { up[256 + i] = i == 6 ? 304 : i == 7 ? 320 : 288; up[272 + i] = 288; }
    for (int i = 1; i < 16; i++) up[304 + i] = -32;
    for (int i = 0; i < 11; i++) up[320 + i] = -32;
    *(uint16_t **)(base + UCTABLE) = up;
    *(uint16_t **)(base + LCTABLE) = up; /* only the hash in short names uses it; any stable table will do */
    base[TRACE_FILE] = 0; /* +file is off */
    __builtin___clear_cache( base, base + end );
    unsigned int (*find)( int, char *, int, const uint16_t *, int, unsigned char ) = (void *)(base + FIND);

    static const char *dirs[] = { "/fuse", "/fuse/Game", "/ext4", "/ext4/Game", "/fold/Game" };
    static const char *names[] = { "Game", "game", "BSA", "Graphic", "GRAPHIC", "data01000.arc", "DATA01000.ARC", "data01001.arc", "save", "Save.dat",
                                   "BSA?", "Graphic?", "point?", "?", "~", "a.b", "LongName With Space.txt", "longname with space.txt", "long~???.txt", "Long~ABC.TXT", "Long~ZPA.txt" };
    char path[1024];
    for (int round = 0; round < 2; round++) for (size_t d = 0; d < 5; d++)
    {
        int before = calls;
        for (size_t n = 0; n < sizeof(names) / sizeof(names[0]); n++) for (int check = 0; check < 2; check++)
        {
            uint16_t wide[64]; int len = strlen( names[n] );
            for (int i = 0; i < len; i++) wide[i] = names[n][i];
            memset( path, 'x', sizeof(path) );
            sprintf( path, "%s%s", root, dirs[d] );
            unsigned int status = find( AT_FDCWD, path, strlen( path ), wide, len, check );
            printf( "%s %s check=%d: %08x %s\n", dirs[d], names[n], check, status, path + strlen( root ) );
        }
        fprintf( stderr, "%s round %d: %d calls\n", dirs[d], round, calls - before );
    }
    /* a search: the names found, as the game sees them */
    struct ustr { uint16_t len, max; uint16_t *buf; };
    struct entry { uint16_t *long_name, *short_name; const char *unix_name; };
    struct data { unsigned int size, count, pos; uint64_t id[2]; struct entry *names; } *data;
    unsigned int (*search)( struct data **, int, const struct ustr * ) = (void *)(base + SEARCH);
    for (size_t d = 0; d < 5; d++)
    {
        int before = calls;
        for (size_t n = 0; n < sizeof(names) / sizeof(names[0]); n++)
        {
            uint16_t wide[64]; int len = strlen( names[n] );
            for (int i = 0; i < len; i++) wide[i] = names[n][i];
            struct ustr mask = { len * 2, len * 2, wide };
            sprintf( cwd, "%s%s", root, dirs[d] );
            int fd = open( cwd, O_RDONLY );
            if (chdir( cwd )) return 2;
            data = NULL;
            unsigned int status = search( &data, fd, &mask );
            printf( "search %s %s: %08x", dirs[d], names[n], status );
            for (unsigned int i = 0; data && i < data->count; i++) printf( " %s", data->names[i].unix_name );
            puts( "" );
            close( fd );
        }
        fprintf( stderr, "search %s: %d calls\n", dirs[d], calls - before );
    }
    return 0;
}
