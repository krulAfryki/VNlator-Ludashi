#include "w2.h"
/* Exceptions through window procedures, TLS, critical sections, library search and module names. */
static int seen;
static LONG CALLBACK veh(EXCEPTION_POINTERS *p) { if (p->ExceptionRecord->ExceptionCode == 0xe0001234) { seen++; return EXCEPTION_CONTINUE_EXECUTION; } return EXCEPTION_CONTINUE_SEARCH; }
static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_USER) { RaiseException(0xe0001234, 0, 0, NULL); return 77; }
    return DefWindowProcA(h, m, wp, lp);
}
static __thread int tv = 5;
static DWORD slot;
static CRITICAL_SECTION cs; static int counter;
static DWORD WINAPI thread(void *p)
{
    int i; TlsSetValue(slot, p); tv += (int)(INT_PTR)p;
    for (i = 0; i < 2000; i++) { EnterCriticalSection(&cs); counter++; LeaveCriticalSection(&cs); }
    return tv * 1000 + (TlsGetValue(slot) == p);
}
int main(void)
{
    WNDCLASSA wc = {0}; HWND w; HANDLE t[4]; DWORD c, i; HMODULE m, m2; char a[MAX_PATH], b[MAX_PATH], cwd[MAX_PATH];
    AddVectoredExceptionHandler(1, veh);
    wc.lpfnWndProc = proc; wc.lpszClassName = "w4rt"; RegisterClassA(&wc); w = CreateWindowA("w4rt", "", 0, 0, 0, 1, 1, 0, 0, 0, 0);
    { long r = SendMessageA(w, WM_USER, 0, 0); P("raise in wndproc: ret=%ld seen=%d", r, seen); }
    OutputDebugStringA("w4"); P("debugstring ok");
    slot = TlsAlloc(); InitializeCriticalSection(&cs); TlsSetValue(slot, (void *)1);
    for (i = 0; i < 4; i++) t[i] = CreateThread(NULL, 0, thread, (void *)(INT_PTR)(i + 1), 0, NULL);
    WaitForMultipleObjects(4, t, TRUE, 10000);
    for (i = 0; i < 4; i++) { GetExitCodeThread(t[i], &c); P("thread %lu: %lu", i, c); }
    P("main tls=%d tv=%d counter=%d", (int)(INT_PTR)TlsGetValue(slot), tv, counter);
    EnterCriticalSection(&cs); EnterCriticalSection(&cs); P("recursion=%ld owner=%d try=%d", cs.RecursionCount, cs.OwningThread == (HANDLE)(ULONG_PTR)GetCurrentThreadId(), TryEnterCriticalSection(&cs)); LeaveCriticalSection(&cs); LeaveCriticalSection(&cs); LeaveCriticalSection(&cs);
    SetLastError(0); TlsGetValue(slot); P("tlsget clears error=%lu", GetLastError());
    GetCurrentDirectoryA(MAX_PATH, cwd); GetModuleFileNameA(NULL, a, MAX_PATH);   /* a copy of this program: a copy of a system DLL would stand for the system one */
    CreateDirectoryA("w4dll", NULL); CreateDirectoryA("w4dll\\sub", NULL);
    CopyFileA(a, "w4dll\\w4lib.dll", FALSE); CopyFileA(a, "w4dll\\sub\\w4dep.dll", FALSE);
    SetLastError(0); m = LoadLibraryA("w4lib.dll"); P("by name not on path=%d err=%lu", m != 0, m ? 0 : GetLastError());
    SetDllDirectoryA("w4dll"); m = LoadLibraryA("w4lib"); P("dll directory=%d", m != 0); SetDllDirectoryA(NULL); if (m) FreeLibrary(m);
    SetCurrentDirectoryA("w4dll"); m = LoadLibraryA("w4lib.dll"); P("current directory=%d", m != 0);
    if (m) { m2 = GetModuleHandleA("W4LIB"); P("handle by base name=%d", m2 == m); m2 = LoadLibraryA("sub\\w4lib.dll"); P("same name other path=%d", m2 == m); GetModuleFileNameA(m, b, MAX_PATH); P("filename tail=%s absolute=%d", strrchr(b, '\\') + 1, b[1] == ':'); FreeLibrary(m); }
    SetCurrentDirectoryA(cwd);
    snprintf(b, MAX_PATH, "%s\\w4dll\\sub\\w4dep.dll", cwd); m = LoadLibraryExA(b, NULL, LOAD_WITH_ALTERED_SEARCH_PATH); P("altered path=%d", m != 0); if (m) FreeLibrary(m);
    m = LoadLibraryExA(b, NULL, LOAD_LIBRARY_AS_DATAFILE); P("datafile low bit=%d", ((ULONG_PTR)m & 3) != 0); if (m) FreeLibrary(m);
    SetLastError(0); m = LoadLibraryA("w4nothing.dll"); P("missing err=%lu", GetLastError());
    { FILE *f = fopen("w4dll\\bad.dll", "wb"); fputs("junk", f); fclose(f); SetLastError(0); m = LoadLibraryA("w4dll\\bad.dll"); P("junk err=%lu", GetLastError()); }
    SetLastError(0); P("getproc missing=%d err=%lu", GetProcAddress(GetModuleHandleA("kernel32"), "w4nothing") != 0, GetLastError());
    GetModuleFileNameA(NULL, b, MAX_PATH); P("exe tail=%s", strrchr(b, '\\') + 1);
    P("handle null=%d self by exe name=%d", GetModuleHandleA(NULL) != 0, GetModuleHandleA("w4-runtime.exe") == GetModuleHandleA(NULL));
    { DWORD h = 0, n = GetFileVersionInfoSizeA("kernel32.dll", &h); SetLastError(0); c = GetFileVersionInfoSizeA(b, &h); P("version kernel32=%d own=%lu err=%lu", n > 0, c, GetLastError()); }
    DeleteFileA("w4dll\\w4lib.dll"); DeleteFileA("w4dll\\sub\\w4dep.dll"); DeleteFileA("w4dll\\bad.dll"); RemoveDirectoryA("w4dll\\sub"); RemoveDirectoryA("w4dll");
    return 0;
}
