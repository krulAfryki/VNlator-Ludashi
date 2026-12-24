/* Drives the parser of an Android winegstreamer.so (the unix side) directly, without Wine: loads the
 * runtime's ntdll.so and the given library with the real bionic linker and prints the first buffer
 * times of every stream. Used to compare a rebuilt library with the shipped one under qemu.
 *   $NDK/.../aarch64-linux-android28-clang -I$WINE/include -I$WINE/dlls/winegstreamer -D__WINESRC__
 *       -DWINE_UNIX_LIB wg-unix-harness.c -o wgh -ldl
 *   qemu-aarch64-static -L <android api 28 root> ./wgh ntdll.so winegstreamer.so movie.mp4 [buffers]
 * ImageFS libraries and plugins come from LD_LIBRARY_PATH and GST_PLUGIN_PATH; API 28 lacks statx,
 * reallocarray and memfd_create, preload a shim for them. */
#include <stdarg.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <dlfcn.h>
#include <pthread.h>
#include <unistd.h>
#include <signal.h>
#include <ucontext.h>

#include "ntstatus.h"
#define WIN32_NO_STATUS
#include "winternl.h"
#include "unixlib.h"

typedef NTSTATUS (*unix_entry)( void *args );
static unix_entry *funcs;
static wg_parser_t parser;
static unsigned char *file;
static size_t file_size;
static volatile int done;
static char *pushbuf;
#define PUSHBUF 0x400000

static void segv( int sig, siginfo_t *info, void *ctx )
{
    Dl_info d = {0};
    void *pc = (void *)((ucontext_t *)ctx)->uc_mcontext.pc, *lr = (void *)((ucontext_t *)ctx)->uc_mcontext.regs[30];
    dladdr( pc, &d );
    printf( "crash at %s %s+%#lx", d.dli_fname, d.dli_sname ? d.dli_sname : "?", (char *)pc - (char *)d.dli_fbase );
    dladdr( lr, &d );
    printf( " from %s %s+%#lx\n", d.dli_fname, d.dli_sname ? d.dli_sname : "?", (char *)lr - (char *)d.dli_fbase );
    _exit( 3 );
}

#define CALL(name, params) funcs[unix_##name]( params )

static void *read_thread( void *arg )
{
    while (!done)
    {
        struct wg_parser_get_next_read_offset_params next = { .parser = parser };
        struct wg_parser_push_data_params push = { .parser = parser, .data = pushbuf };
        UINT32 size;
        if (CALL( wg_parser_get_next_read_offset, &next )) { usleep( 1000 ); continue; }
        if (next.offset >= file_size) size = 0;
        else size = next.size < file_size - next.offset ? next.size : file_size - next.offset;
        if (size > PUSHBUF) size = PUSHBUF;
        if (size) memcpy( pushbuf, file + next.offset, size );
        push.size = size;
        CALL( wg_parser_push_data, &push );
    }
    return NULL;
}

int main( int argc, char **argv )
{
    struct wg_parser_create_params create = {0};
    struct wg_parser_connect_params connect = {0};
    struct wg_parser_get_stream_count_params count = {0};
    int count_max = argc > 4 ? atoi( argv[4] ) : 6;
    pthread_t thread;
    NTSTATUS status;
    void *lib;
    FILE *f;

    setvbuf( stdout, NULL, _IONBF, 0 );
    pushbuf = malloc( PUSHBUF );
    sigaction( SIGSEGV, &(struct sigaction){ .sa_sigaction = segv, .sa_flags = SA_SIGINFO }, NULL );
    if (!dlopen( argv[1], RTLD_NOW | RTLD_GLOBAL ) || !(lib = dlopen( argv[2], RTLD_NOW )))
    {
        printf( "dlopen: %s\n", dlerror() );
        return 1;
    }
    funcs = dlsym( lib, "__wine_unix_call_funcs" );
    puts( "loaded" );
    if (!(f = fopen( argv[3], "rb" ))) return 1;
    file = malloc( 64 << 20 );
    file_size = fread( file, 1, 64 << 20, f );
    fclose( f );

    {
        struct wg_init_gstreamer_params init = { .warn_on = 1, .err_on = 1 };
        if ((status = CALL( wg_init_gstreamer, &init ))) { printf( "init %#x\n", (int)status ); return 1; }
    }
    if ((status = CALL( wg_parser_create, &create ))) { printf( "create %#x\n", (int)status ); return 1; }
    parser = create.parser;
    puts( "parser created" );
    pthread_create( &thread, NULL, read_thread, NULL );
    connect.parser = parser;
    connect.file_size = file_size;
    if ((status = CALL( wg_parser_connect, &connect ))) { printf( "connect %#x\n", (int)status ); return 1; }
    count.parser = parser;
    CALL( wg_parser_get_stream_count, &count );
    printf( "streams %u\n", count.count );

    for (unsigned int i = 0; i < count.count; i++)
    {
        struct wg_parser_get_stream_params stream = { .parser = parser, .index = i };
        struct wg_format format;
        struct wg_parser_stream_get_current_format_params get = { .format = &format };
        struct wg_parser_stream_enable_params enable = { .format = &format };
        CALL( wg_parser_get_stream, &stream );
        get.stream = enable.stream = stream.stream;
        CALL( wg_parser_stream_get_current_format, &get );
        printf( "stream %u major %d\n", i, format.major_type );
        CALL( wg_parser_stream_enable, &enable );
    }
    for (int n = 0; n < count_max * (int)count.count; n++)
    {
        struct wg_parser_buffer buffer;
        struct wg_parser_stream_get_buffer_params get = { .parser = parser, .buffer = &buffer };
        struct wg_parser_get_stream_params stream = { .parser = parser };
        if (CALL( wg_parser_stream_get_buffer, &get )) break;
        printf( "stream %u pts %lld duration %lld size %u\n", buffer.stream,
                buffer.has_pts ? (long long)buffer.pts : -1ll,
                buffer.has_duration ? (long long)buffer.duration : -1ll, buffer.size );
        stream.index = buffer.stream;
        CALL( wg_parser_get_stream, &stream );
        CALL( wg_parser_stream_release_buffer, &stream.stream );
    }
    done = 1;
    return 0;
}
