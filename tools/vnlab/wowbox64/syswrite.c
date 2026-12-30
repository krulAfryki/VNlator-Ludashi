/* System calls that write their results into a page holding code that has run (packed programs with code and data in
 * one writable section). WoWBox64 write-protects such pages; the kernel side cannot fault into its handler.
 * The calls that change something check that they did so once. Passes under x86 Wine. Build: see build-exes.sh */
#include <windows.h>
#include <winternl.h>
#include <stdio.h>
#include <string.h>

static int fails;
static unsigned char *page;

/* put "mov eax, k; ret" at the start of each page, run it, so that the pages are translated and protected */
static void arm(unsigned k)
{
    for (int i = 0; i < 4; i++) {
        unsigned char *p = page + 0x1000 * i;
        p[0] = 0xb8; memcpy(p + 1, &k, 4); p[5] = 0xc3;
        if (((unsigned (*)(void))p)() != k) { fails++; printf("BAD code page %d runs old code\n", i); }
    }
}
static void still(unsigned k, const char *what)
{
    if (((unsigned (*)(void))page)() != k) { fails++; printf("BAD %s: code in the page changed\n", what); }
}
#define CALL(what, expr, cond) do { arm(k); memset(page + 256, 0, 0x1000 - 256); arm(++k); SetLastError(0); \
    if (!(expr)) { fails++; printf("BAD %s: failed, error %lu\n", what, GetLastError()); } \
    else if (!(cond)) { fails++; printf("BAD %s: nothing written\n", what); } \
    still(k, what); } while (0)

typedef LONG (NTAPI *query_process_t)(HANDLE, int, void *, ULONG, ULONG *);

int main(void)
{
    page = VirtualAlloc(NULL, 0x4000, MEM_COMMIT, PAGE_EXECUTE_READWRITE);
    query_process_t query_process = (query_process_t)GetProcAddress(GetModuleHandleA("ntdll"), "NtQueryInformationProcess");
    char name[MAX_PATH];
    GetTempPathA(sizeof name, name);
    strcat(name, "syswrite.bin");
    HANDLE file = CreateFileA(name, GENERIC_READ | GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL | FILE_FLAG_DELETE_ON_CLOSE, NULL);
    static unsigned char data[0x3000];
    for (unsigned i = 0; i < sizeof data; i++) data[i] = (unsigned char)(i * 3 + 1);
    DWORD n;
    WriteFile(file, data, sizeof data, &n, NULL);
    HKEY key;
    RegCreateKeyExA(HKEY_CURRENT_USER, "Software\\syswrite", 0, NULL, REG_OPTION_VOLATILE, KEY_ALL_ACCESS, NULL, &key, NULL);
    RegSetValueExA(key, "v", 0, REG_BINARY, data, 300);
    HANDLE pipe_in, pipe_out;
    CreatePipe(&pipe_in, &pipe_out, NULL, 4096);
    WriteFile(pipe_out, data, 200, &n, NULL);
    HANDLE sem = CreateSemaphoreA(NULL, 0, 100, NULL);
    void *other = VirtualAlloc(NULL, 0x1000, MEM_COMMIT, PAGE_READWRITE);
    HDC dc = CreateCompatibleDC(NULL);
    HBITMAP bitmap = CreateBitmap(16, 16, 1, 32, data);
    unsigned k = 1;
    for (int round = 0; round < 3; round++) {
        LARGE_INTEGER *q = (LARGE_INTEGER *)(page + 512);
        CALL("QueryPerformanceCounter", QueryPerformanceCounter(q), q->QuadPart);
        CALL("QueryPerformanceFrequency", QueryPerformanceFrequency(q), q->QuadPart);
        FILETIME *ft = (FILETIME *)(page + 512);
        CALL("GetThreadTimes", GetThreadTimes(GetCurrentThread(), ft, ft + 1, ft + 2, ft + 3), ft[0].dwHighDateTime);
        PROCESS_BASIC_INFORMATION *pbi = (PROCESS_BASIC_INFORMATION *)(page + 512);
        CALL("NtQueryInformationProcess", !query_process(GetCurrentProcess(), 0, pbi, sizeof *pbi, NULL), pbi->UniqueProcessId);
        MEMORY_BASIC_INFORMATION *mbi = (MEMORY_BASIC_INFORMATION *)(page + 512);
        CALL("VirtualQuery", VirtualQuery(page, mbi, sizeof *mbi), mbi->BaseAddress == page);
        DWORD *d = (DWORD *)(page + 512);
        CALL("GetExitCodeThread", GetExitCodeThread(GetCurrentThread(), d), *d == STILL_ACTIVE);
        CALL("WriteFile count", WriteFile(file, data, 4, d, NULL), *d == 4);
        SIZE_T *got = (SIZE_T *)(page + 512);
        CALL("ReadProcessMemory", ReadProcessMemory(GetCurrentProcess(), data, page + 1024, 64, got),
             *got == 64 && !memcmp(page + 1024, data, 64));
        SetFilePointer(file, 0, NULL, FILE_BEGIN);
        CALL("ReadFile", ReadFile(file, page + 1024, 512, d, NULL), *d == 512 && !memcmp(page + 1024, data, 512));
        /* a buffer that starts in a data page and runs into code pages */
        SetFilePointer(file, 0, NULL, FILE_BEGIN);
        CALL("ReadProcessMemory across pages", ReadProcessMemory(GetCurrentProcess(), data + 1024, page + 0xff0, 0x1800, got),
             *got == 0x1800 && !memcmp(page + 0xff0, data + 1024, 0x1800));
        LARGE_INTEGER *size = (LARGE_INTEGER *)(page + 512);
        CALL("GetFileSizeEx", GetFileSizeEx(file, size), size->QuadPart);
        BY_HANDLE_FILE_INFORMATION *info = (BY_HANDLE_FILE_INFORMATION *)(page + 512);
        CALL("GetFileInformationByHandle", GetFileInformationByHandle(file, info), info->nFileSizeLow);
        DWORD len = 300;                                        /* answered by wineserver into the buffer */
        CALL("RegQueryValueEx", !RegQueryValueExA(key, "v", NULL, NULL, page + 1024, &len), len == 300 && !memcmp(page + 1024, data, 300));
        CALL("PeekNamedPipe", PeekNamedPipe(pipe_in, page + 1024, 200, (DWORD *)(page + 512), NULL, NULL), !memcmp(page + 1024, data, 200));
        /* calls that change something before they write: not done twice */
        LONG *before = (LONG *)(page + 512);
        CALL("ReleaseSemaphore", ReleaseSemaphore(sem, 1, before), *before == 0);
        if (WaitForSingleObject(sem, 0) != WAIT_OBJECT_0 || WaitForSingleObject(sem, 0) != WAIT_TIMEOUT) {
            fails++; printf("BAD ReleaseSemaphore: released more than once\n");
        }
        DWORD *was = (DWORD *)(page + 512), back;
        CALL("VirtualProtect", VirtualProtect(other, 0x1000, PAGE_READONLY, was), *was == PAGE_READWRITE);
        VirtualProtect(other, 0x1000, PAGE_READWRITE, &back);
        /* calls into win32u */
        CALL("GetKeyboardState", GetKeyboardState(page + 1024) == 1, 1);
        CALL("GetCursorPos", GetCursorPos((POINT *)(page + 512)) == 1, 1);
        CALL("GetBitmapBits", GetBitmapBits(bitmap, 1024, page + 1024) == 1024, !memcmp(page + 1024, data, 1024));
        BITMAPINFO bi = {{sizeof(BITMAPINFOHEADER), 16, -16, 1, 32}};
        memset(page + 1024, 0, 1024);
        CALL("GetDIBits", GetDIBits(dc, bitmap, 0, 16, page + 1024, &bi, DIB_RGB_COLORS) == 16, !memcmp(page + 1024, data, 3));
    }
    /* a page the program made read-only must still refuse */
    memset(page + 256, 0, 0x1000 - 256);
    arm(k);
    DWORD old;
    VirtualProtect(page, 0x1000, PAGE_EXECUTE_READ, &old);
    QueryPerformanceCounter((LARGE_INTEGER *)(page + 512));     /* Wine answers TRUE here even when it could not write */
    if (((LARGE_INTEGER *)(page + 512))->QuadPart) { fails++; printf("BAD wrote into a read-only page\n"); }
    still(k, "read-only");
    RegCloseKey(key);
    RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\syswrite");
    CloseHandle(file);
    printf(fails ? "syswrite: FAIL %d\n" : "syswrite: PASS %d\n", fails);
    return fails != 0;
}
