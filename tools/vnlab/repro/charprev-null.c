/* Windows returns NULL for CharPrevA(NULL, NULL) and CharPrevExA; Wine 11.9 page-faulted (bug 59926).
 * i686-w64-mingw32-gcc -O1 -o charprev-null.exe charprev-null.c -luser32 */
#include <windows.h>
#include <stdio.h>
int main(void)
{
    printf("CharPrevA %p\n", CharPrevA(NULL, NULL));
    fflush(stdout);
    printf("CharPrevExA %p\n", CharPrevExA(932, NULL, NULL, 0));
    return 0;
}
