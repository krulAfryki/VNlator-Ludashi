/* VC6-era programs that fscanf a missing file: Windows msvcrt returns EOF, Wine 11.9 crashes. */
#include <windows.h>
#include <stdio.h>
#include <errno.h>
int main(void)
{
    HMODULE m = LoadLibraryA("msvcrt.dll");
    int (__cdecl *p_fscanf)(FILE *, const char *, ...) = (void *)GetProcAddress(m, "fscanf");
    int (__cdecl *p_fwscanf)(FILE *, const wchar_t *, ...) = (void *)GetProcAddress(m, "fwscanf");
    int x = 1, r;
    setvbuf(stdout, NULL, _IONBF, 0);
    r = p_fscanf(NULL, "%d", &x);
    printf("fscanf(NULL) = %d x=%d\n", r, x);
    r = p_fwscanf(NULL, L"%d", &x);
    printf("fwscanf(NULL) = %d x=%d\n", r, x);
    return r == -1 ? 0 : 1;
}
