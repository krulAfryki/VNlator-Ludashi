/* Address space lost per thread that ends: thrleak.exe [threads] [dll]. Modes: plain, group affinity (as VCOMP140 starts its threads), FreeLibraryAndExitThread-less ExitThread,
 * TerminateThread, handle kept open. With a vcomp DLL: threads that each run one parallel region. */
#define _WIN32_WINNT 0x0a00
#include <windows.h>
#include <stdio.h>
static void space(SIZE_T *used, SIZE_T *big, int *n) {
  MEMORY_BASIC_INFORMATION m; char *p = 0; *used = *big = 0; *n = 0;
  while (VirtualQuery(p, &m, sizeof(m))) { if (m.State == MEM_FREE) { if (m.RegionSize > *big) *big = m.RegionSize; } else { *used += m.RegionSize; (*n)++; }
    if ((UINT_PTR)m.BaseAddress + m.RegionSize < (UINT_PTR)p || !((UINT_PTR)m.BaseAddress + m.RegionSize)) break; p = (char *)m.BaseAddress + m.RegionSize; }
}
static volatile LONG ran;
static int mode;
static void (__cdecl *fork_)(BOOL, int, void *, ...);
static void __cdecl region(void) { InterlockedIncrement(&ran); }
static DWORD WINAPI t(void *a) { if (mode == 5) { fork_(TRUE, 0, region); return 0; } InterlockedIncrement(&ran); if (mode == 2) ExitThread(3); if (mode == 3) Sleep(INFINITE); return 0; }
static BOOL (WINAPI *upd)(void *, DWORD, DWORD_PTR, void *, SIZE_T, void *, SIZE_T *);
static BOOL WINAPI hook(void *l, DWORD f, DWORD_PTR a, void *v, SIZE_T n, void *p, SIZE_T *r) { static int shown; int i;
  if (shown++ < 4) { printf("  attribute %lx:", (unsigned long)a); for (i = 0; i < n; i++) printf(" %02x", ((BYTE *)v)[i]); puts(""); } return upd(l, f, a, v, n, p, r); }
static void show_attributes(void) { DWORD o; BYTE *k = (void *)GetProcAddress(GetModuleHandleA("kernel32"), "UpdateProcThreadAttribute");
  upd = (void *)GetProcAddress(GetModuleHandleA("kernelbase"), "UpdateProcThreadAttribute"); if (!k || !upd || !VirtualProtect(k, 5, PAGE_EXECUTE_READWRITE, &o)) return;
  k[0] = 0xe9; *(DWORD *)(k + 1) = (DWORD)hook - (DWORD)k - 5; }
int main(int argc, char **argv) {
  static const char *names[] = {"plain", "affinity", "exitthread", "terminate", "handles", "vcomp", "vcomp-main"};
  int count = argc > 1 ? atoi(argv[1]) : 400; HMODULE v = argc > 2 ? LoadLibraryA(argv[2]) : 0; SYSTEM_INFO si; GetSystemInfo(&si); if (argc > 4) show_attributes();
  if (v) { char p[260]; GetModuleFileNameA(v, p, 260); fork_ = (void *)GetProcAddress(v, "_vcomp_fork"); printf("%s %p cpus %lu\n", p, fork_, si.dwNumberOfProcessors); }
  for (mode = 0; mode < (fork_ ? 7 : 5); mode++) { if (argc > 3 && !strchr(argv[3], '0' + mode)) continue;
    SIZE_T u0, b0, u1, b1; int n0, n1, i, j, fails = 0; ran = 0; DWORD t0 = GetTickCount();
    HANDLE h[8]; space(&u0, &b0, &n0);
    if (mode == 6) for (i = 0; i < count; i++) fork_(TRUE, 0, region);
    else for (i = 0; i < count; i += 8) {
      for (j = 0; j < 8; j++) {
        if (mode == 1) { char buf[256]; SIZE_T sz = sizeof(buf); LPPROC_THREAD_ATTRIBUTE_LIST l = (void *)buf; GROUP_AFFINITY g = {(KAFFINITY)1 << j % si.dwNumberOfProcessors, 0};
          InitializeProcThreadAttributeList(l, 1, 0, &sz); UpdateProcThreadAttribute(l, 0, 0x30003, &g, sizeof(g), 0, 0);
          h[j] = CreateRemoteThreadEx(GetCurrentProcess(), 0, 0, t, 0, 0, l, 0); }
        else h[j] = CreateThread(0, 0, t, 0, 0, 0);
        if (!h[j]) { fails++; h[j] = CreateEventA(0, 1, 1, 0); } }
      if (mode == 3) { Sleep(20); for (j = 0; j < 8; j++) TerminateThread(h[j], 1); }
      WaitForMultipleObjects(8, h, TRUE, 20000); if (mode != 4) for (j = 0; j < 8; j++) CloseHandle(h[j]); }
    Sleep(300); space(&u1, &b1, &n1);
    printf("%-10s %d threads: used %+ld KB (%+.1f per thread), regions %+d, largest hole %lu -> %lu MB, ran %ld, fails %d, %lu ms\n", names[mode], count, (long)(u1 - u0) / 1024, (double)(long)(u1 - u0) / 1024 / count, n1 - n0,
      (unsigned long)(b0 >> 20), (unsigned long)(b1 >> 20), ran, fails, GetTickCount() - t0); fflush(stdout);
  }
  return 0; }
