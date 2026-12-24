/* The two ntdll.so functions winegstreamer.so imports, for wg-unix-harness.c (the real one crashes
 * outside a Wine process). Build with -shared -fPIC -Wl,-soname,ntdll.so -o ntdll.so. */
#include <stddef.h>
int NtQueryInformationProcess( void *process, int class, void *info, unsigned int size, unsigned int *ret )
{
    return 0xc0000001;
}
int ntdll_wcstoumbs( const unsigned short *src, unsigned int srclen, char *dst, unsigned int dstlen, int strict )
{
    unsigned int i;
    for (i = 0; i < srclen && i < dstlen; i++) dst[i] = src[i];
    return i;
}
