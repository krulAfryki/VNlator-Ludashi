#include "w2.h"
/* Launchers: single-instance objects, starting the game, waiting for it, exit codes. */
static void child(const char *mode)
{
    if (!strcmp(mode, "window"))
    {
        HWND w = mkwin("w3child", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 10, 10, 200, 100, NULL);
        HANDLE ev = OpenEventA(EVENT_MODIFY_STATE | SYNCHRONIZE, FALSE, "w3-go");
        DWORD end = GetTickCount() + 8000;
        while (w && GetTickCount() < end && WaitForSingleObject(ev, 10) != WAIT_OBJECT_0)
        {
            MSG m; while (PeekMessageA(&m, NULL, 0, 0, PM_REMOVE)) { if (m.message == WM_QUIT) ExitProcess(44); DispatchMessageA(&m); }
        }
        ExitProcess(5);
    }
    if (!strcmp(mode, "mutex")) { HANDLE m = CreateMutexA(NULL, TRUE, "w3-single"); ExitProcess(m ? GetLastError() : 999); }
    if (!strcmp(mode, "cwd")) { char d[MAX_PATH]; GetCurrentDirectoryA(MAX_PATH, d); ExitProcess(strstr(d, "w3sub") != NULL); }
    ExitProcess(259);
}
static PROCESS_INFORMATION run(const char *mode, const char *dir)
{
    char self[MAX_PATH], cmd[MAX_PATH + 32]; STARTUPINFOA si = {sizeof(si)}; PROCESS_INFORMATION pi = {0};
    GetModuleFileNameA(NULL, self, MAX_PATH); sprintf(cmd, "\"%s\" %s", self, mode);
    if (!CreateProcessA(NULL, cmd, NULL, NULL, FALSE, 0, NULL, dir, &si, &pi)) P("CreateProcess %s failed %lu", mode, GetLastError());
    return pi;
}
static DWORD code(PROCESS_INFORMATION pi) { DWORD c = 1234; WaitForSingleObject(pi.hProcess, 10000); GetExitCodeProcess(pi.hProcess, &c); CloseHandle(pi.hProcess); CloseHandle(pi.hThread); return c; }
int main(int argc, char **argv)
{
    HANDLE m, m2, ev; PROCESS_INFORMATION pi; DWORD r; HWND w;
    if (argc > 1) child(argv[1]);
    SetLastError(0); m = CreateMutexA(NULL, TRUE, "w3-single"); P("first mutex err=%lu", GetLastError());
    SetLastError(0); m2 = CreateMutexA(NULL, FALSE, "w3-single"); P("second mutex ok=%d err=%lu", m2 != 0, GetLastError());
    P("child sees mutex err=%lu", code(run("mutex", NULL)));
    SetLastError(0); m2 = CreateEventA(NULL, FALSE, FALSE, "w3-single"); P("event of same name ok=%d err=%lu", m2 != 0, GetLastError());
    SetLastError(0); m2 = OpenMutexA(SYNCHRONIZE, FALSE, "W3-SINGLE"); P("open other case ok=%d err=%lu", m2 != 0, GetLastError());
    SetLastError(0); m2 = CreateMutexA(NULL, FALSE, "Global\\w3-g"); P("global ok=%d err=%lu", m2 != 0, GetLastError());
    SetLastError(0); m2 = CreateMutexA(NULL, FALSE, "Local\\w3-single"); P("local ok=%d err=%lu", m2 != 0, GetLastError());
    ev = CreateEventA(NULL, TRUE, FALSE, "w3-go");
    pi = run("window", NULL);
    /* a console program: WaitForInputIdle has nothing to wait for */
    SetLastError(0); r = WaitForInputIdle(pi.hProcess, 5000); P("inputidle console child=%lx", r);
    for (int i = 0; i < 300 && !FindWindowA("w3child", NULL); i++) Sleep(10);
    P("window there=%d", FindWindowA("w3child", NULL) != NULL);
    P("wait running=%lx", WaitForSingleObject(pi.hProcess, 0));
    { DWORD c = 0; GetExitCodeProcess(pi.hProcess, &c); P("running code=%lu", c); }
    w = FindWindowA("W3CHILD", "w3child"); if (w) { DWORD pid = 0; GetWindowThreadProcessId(w, &pid); P("findwindow pid match=%d visible=%d", pid == pi.dwProcessId, IsWindowVisible(w)); P("setforeground=%d", SetForegroundWindow(w) != 0); PostMessageA(w, WM_CLOSE, 0, 0); }
    Sleep(300); SetEvent(ev); P("closed child code=%lu", code(pi));
    r = WaitForInputIdle(GetCurrentProcess(), 100); P("inputidle self=%lx err=%lu", r, GetLastError());
    CreateDirectoryA("w3sub", NULL);
    P("child cwd=%lu", code(run("cwd", "w3sub")));
    P("exit 259=%lu", code(run("still", NULL)));
    SetLastError(0); { STARTUPINFOA si = {sizeof(si)}; char cmd[] = "w3nothing.exe"; BOOL b = CreateProcessA(NULL, cmd, NULL, NULL, FALSE, 0, NULL, NULL, &si, &pi); P("missing ok=%d err=%lu", b, GetLastError()); }
    { STARTUPINFOA si = {sizeof(si)}; char self[MAX_PATH]; BOOL b; GetModuleFileNameA(NULL, self, MAX_PATH); SetLastError(0); b = CreateProcessA(self, NULL, NULL, NULL, FALSE, 0, NULL, "w3nodir", &si, &pi); P("bad dir ok=%d err=%lu", b, GetLastError()); }
    RemoveDirectoryA("w3sub");
    return 0;
}
