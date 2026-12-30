#include "w2.h"
#include <tlhelp32.h>
/* Single-instance checks, named objects, window lookup, WM_COPYDATA and version queries. */
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_COPYDATA) { COPYDATASTRUCT *c = (void *)lp; logf_(" copydata %lu %lu %s", (long)c->dwData, c->cbData, (char *)c->lpData); return 123; }
    return DefWindowProcA(h, m, wp, lp);
}
static DWORD WINAPI th(void *p) { Sleep((DWORD)(INT_PTR)p); return 9; }

int main(void)
{
    HANDLE a, b; OSVERSIONINFOEXA v = { sizeof(v) }; SYSTEM_INFO si; WNDCLASSA wc = {0}; HWND h; COPYDATASTRUCT c = { 5, 4, "abc" }; char t[64]; DWORD code; BOOL wow = 0;
#define NAMED(label, expr) do { SetLastError(0); b = expr; P(label "=%d err=%lu", b != NULL, GetLastError()); if (b) CloseHandle(b); } while (0)
    a = CreateMutexA(NULL, FALSE, "w2mutex"); P("mutex err=%lu", GetLastError());
    NAMED("mutex again", CreateMutexA(NULL, FALSE, "w2mutex")); NAMED("mutex other case", CreateMutexA(NULL, FALSE, "W2MUTEX")); NAMED("mutex global", CreateMutexA(NULL, FALSE, "Global\\w2mutex"));
    NAMED("event same name", CreateEventA(NULL, FALSE, FALSE, "w2mutex")); NAMED("open mutex", OpenMutexA(SYNCHRONIZE, FALSE, "w2mutex")); NAMED("open missing", OpenMutexA(SYNCHRONIZE, FALSE, "w2none"));
    NAMED("backslash name", CreateMutexA(NULL, FALSE, "w2\\mutex")); NAMED("local name", CreateMutexA(NULL, FALSE, "Local\\w2mutex")); NAMED("sjis name", CreateMutexA(NULL, FALSE, "\x95\\\x8e\xa6"));
    CloseHandle(a);
    wc.lpfnWndProc = proc; wc.lpszClassName = "w2Proc\x83""A"; RegisterClassA(&wc);
    { int r; SetLastError(0); r = RegisterClassA(&wc); P("register twice=%d err=%lu", r, GetLastError()); }
    h = CreateWindowA(wc.lpszClassName, "\x83""Q\x81[\x83\x80 v1.0", WS_OVERLAPPEDWINDOW, 0, 0, 100, 100, 0, 0, 0, 0);
    P("find class=%d title=%d both=%d case=%d wrong=%d", FindWindowA("w2Proc\x83""A", NULL) == h, FindWindowA(NULL, "\x83""Q\x81[\x83\x80 v1.0") == h, FindWindowA("w2Proc\x83""A", "\x83""Q\x81[\x83\x80 v1.0") == h, FindWindowA("W2PROC\x83""A", NULL) == h, FindWindowA("w2Proc\x83""A", "x") != NULL);
    P("title len=%d get=%d unicode=%d", GetWindowTextLengthA(h), GetWindowTextA(h, t, 8), IsWindowUnicode(h)); printf("title8:"); for (int i = 0; t[i]; i++) printf(" %02x", (BYTE)t[i]); printf("\n");
    P("copydata ret=%ld", SendMessageA(h, WM_COPYDATA, 0, (LPARAM)&c)); flushlog("got");
    P("unregister while alive=%d", UnregisterClassA(wc.lpszClassName, GetModuleHandleA(NULL)));
    GetVersionExA((OSVERSIONINFOA *)&v); P("version=%lu.%lu build=%lu platform=%lu sp=%u product=%u csd=%s", v.dwMajorVersion, v.dwMinorVersion, v.dwBuildNumber, v.dwPlatformId, v.wServicePackMajor, v.wProductType, v.szCSDVersion);
    P("getversion=%08lx", GetVersion());
    GetSystemInfo(&si); P("arch=%u page=%lu gran=%lu min=%p max=%p type=%lu level=%u", si.wProcessorArchitecture, si.dwPageSize, si.dwAllocationGranularity, si.lpMinimumApplicationAddress, si.lpMaximumApplicationAddress, si.dwProcessorType, si.wProcessorLevel);
    { BOOL (WINAPI *f)(HANDLE, BOOL *) = (void *)GetProcAddress(GetModuleHandleA("kernel32"), "IsWow64Process"); if (f) f(GetCurrentProcess(), &wow); P("wow64=%d", wow); }
    P("sse2=%d sse3=%d mmx=%d nx=%d compare128=%d", IsProcessorFeaturePresent(PF_XMMI64_INSTRUCTIONS_AVAILABLE), IsProcessorFeaturePresent(13), IsProcessorFeaturePresent(PF_MMX_INSTRUCTIONS_AVAILABLE), IsProcessorFeaturePresent(12), IsProcessorFeaturePresent(14));
    a = CreateThread(NULL, 0, th, (void *)200, 0, NULL); GetExitCodeThread(a, &code); P("running code=%lu", code); P("wait0=%lu", WaitForSingleObject(a, 0)); WaitForSingleObject(a, 5000); GetExitCodeThread(a, &code); P("done code=%lu resume=%ld", code, (long)ResumeThread(a)); CloseHandle(a);
    a = CreateThread(NULL, 0, th, (void *)0, CREATE_SUSPENDED, NULL); P("suspend=%lu", SuspendThread(a)); P("resume=%lu", ResumeThread(a)); P("resume=%lu", ResumeThread(a)); WaitForSingleObject(a, 5000); CloseHandle(a);
    P("priority class=%lx set high=%d thread=%d", GetPriorityClass(GetCurrentProcess()), SetPriorityClass(GetCurrentProcess(), HIGH_PRIORITY_CLASS), SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_TIME_CRITICAL)); P("thread prio=%d", GetThreadPriority(GetCurrentThread()));
    { DWORD_PTR pm, sm; GetProcessAffinityMask(GetCurrentProcess(), &pm, &sm); P("affinity equal=%d set1=%d bad=%d", pm == sm, SetThreadAffinityMask(GetCurrentThread(), 1) != 0, SetThreadAffinityMask(GetCurrentThread(), 0) != 0); }
    {
        HANDLE s = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS | TH32CS_SNAPMODULE, 0); PROCESSENTRY32 pe = { sizeof(pe) }; MODULEENTRY32 me = { sizeof(me) }; int found = 0, k32 = 0; BOOL r;
        for (r = Process32First(s, &pe); r; r = Process32Next(s, &pe)) if (pe.th32ProcessID == GetCurrentProcessId()) { found = 1; P("self exe=%s threads>0=%d", pe.szExeFile, pe.cntThreads > 0); }
        for (r = Module32First(s, &me); r; r = Module32Next(s, &me)) if (!_stricmp(me.szModule, "kernel32.dll")) k32 = 1;
        P("snapshot self=%d kernel32=%d", found, k32);
    }
    SetLastError(0); LoadLibraryA("w2none.dll"); P("loadlib missing err=%lu", GetLastError());
    SetLastError(0); GetProcAddress(GetModuleHandleA("kernel32"), "w2none"); P("getproc missing err=%lu", GetLastError());
    P("loadlib noext=%d trailingdot=%d", LoadLibraryA("user32") != NULL, LoadLibraryA("user32.") != NULL);
    SetLastError(0); LoadLibraryA("C:\\w2none\\user32.dll"); P("loadlib fullmissing err=%lu", GetLastError());
    P("modhandle case=%d", GetModuleHandleA("KERNEL32") == GetModuleHandleA("kernel32.dll"));
    return 0;
}
