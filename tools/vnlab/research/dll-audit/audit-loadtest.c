/* audit-loadtest.exe: DLL audit probe for the VN lab.
 * usage: audit-loadtest.exe [dll ...]   (each name: LoadLibraryA + module path)
 * Also prints every VfW video codec (ICInfo) and every ACM driver (acmDriverEnum).
 * Build: i686-w64-mingw32-gcc -O1 -o audit-loadtest.exe audit-loadtest.c -lmsacm32 -lvfw32 */
#include <windows.h>
#include <vfw.h>
#include <mmreg.h>
#include <msacm.h>
#include <stdio.h>

static BOOL CALLBACK acm_cb(HACMDRIVERID id, DWORD_PTR inst, DWORD fdw) {
    ACMDRIVERDETAILSA d; ZeroMemory(&d, sizeof d); d.cbStruct = sizeof d;
    if (acmDriverDetailsA(id, &d, 0) == 0) printf("ACM %-40s %s\n", d.szShortName, d.szLongName);
    return TRUE;
}

int main(int argc, char **argv) {
    int i;
    for (i = 1; i < argc; i++) {
        char mod[MAX_PATH] = "";
        HMODULE h = LoadLibraryA(argv[i]);
        if (h) { GetModuleFileNameA(h, mod, sizeof mod); printf("LOAD OK   %-24s %s\n", argv[i], mod); }
        else printf("LOAD FAIL %-24s err=%lu\n", argv[i], GetLastError());
    }
    for (i = 0; ; i++) {
        ICINFO ic; ZeroMemory(&ic, sizeof ic); ic.dwSize = sizeof ic;
        if (!ICInfo(ICTYPE_VIDEO, i, &ic)) break;
        char fcc[5] = {0}, hf[5] = {0};
        memcpy(fcc, &ic.fccType, 4); memcpy(hf, &ic.fccHandler, 4);
        printf("VFW %s/%s %ls | %ls\n", fcc, hf, ic.szName, ic.szDescription);
    }
    acmDriverEnum(acm_cb, 0, 0);
    return 0;
}
