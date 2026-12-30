#include "w2.h"
#include <shellapi.h>
/* Starting other programs: installers, "open the manual", launcher to game. Nothing here opens a window on
 * success: the only programs started are this one (with an argument) and batch files. */
static const char *self;
static void touch(const char *p, const char *s) { FILE *f = fopen(p, "w"); if (f) { fputs(s, f); fclose(f); } }
static void se(const char *label, const char *verb, const char *file, const char *params)
{
    SHELLEXECUTEINFOA i = { sizeof(i) }; BOOL r; DWORD code = 0xdead;
    INT_PTR h = (INT_PTR)ShellExecuteA(NULL, verb, file, params, NULL, SW_HIDE);
    i.fMask = SEE_MASK_NOCLOSEPROCESS | SEE_MASK_FLAG_NO_UI; i.lpVerb = verb; i.lpFile = file; i.lpParameters = params; i.nShow = SW_HIDE;
    SetLastError(0); r = ShellExecuteExA(&i);
    if (r && i.hProcess) { WaitForSingleObject(i.hProcess, 5000); GetExitCodeProcess(i.hProcess, &code); CloseHandle(i.hProcess); }
    P("%s: exec=%ld ex=%d err=%lu inst=%ld process=%d code=%lu", label, h > 32 ? 33 : (long)h, r, r ? 0 : GetLastError(), (long)((INT_PTR)i.hInstApp > 32 ? 33 : (INT_PTR)i.hInstApp), r && i.hProcess, code);
}
static void cp(const char *label, const char *app, char *cmd)
{
    STARTUPINFOA si = { sizeof(si) }; PROCESS_INFORMATION pi; BOOL r; DWORD code = 0xdead;
    SetLastError(0);
    r = CreateProcessA(app, cmd, NULL, NULL, FALSE, 0, NULL, NULL, &si, &pi);
    if (r) { WaitForSingleObject(pi.hProcess, 5000); GetExitCodeProcess(pi.hProcess, &code); CloseHandle(pi.hProcess); CloseHandle(pi.hThread); }
    P("%s: r=%d err=%lu code=%lu", label, r, r ? 0 : GetLastError(), code);
}

int main(int argc, char **argv)
{
    char full[MAX_PATH], cmd[600], out[MAX_PATH]; INT_PTR h;
    if (argc > 1 && !strncmp(argv[1], "child", 5))
    {
        FILE *f = fopen("w2se.out", "w"); int i; const char *c = GetCommandLineA(); const char *a = strstr(c, "child");
        fprintf(f, "argc=%d", argc); for (i = 1; i < argc; i++) fprintf(f, " [%s]", argv[i]); fprintf(f, " tail=%s", a ? a : "?"); fclose(f);
        return 7;
    }
    GetModuleFileNameA(NULL, full, sizeof(full)); self = full;
    if (strstr(full, "my child")) return 9;   /* started without arguments: do not run the tests again */
#define ARGS(label, a) do { remove("w2se.out"); sprintf(cmd, "\"%s\" %s", self, a); cp(label, NULL, cmd); { FILE *f = fopen("w2se.out", "r"); char l[600] = ""; if (f) { fgets(l, sizeof(l), f); fclose(f); } P(" %s", l); } } while (0)
    ARGS("args plain", "child a b  c");
    ARGS("args quotes", "child \"a b\" \"\" c\"d e\"f");
    ARGS("args backslash", "child a\\\\b \"c\\\\\" d\\\"e \"f\\\\\\\"g\"");
    ARGS("args doublequote", "child \"a\"\"b\" \"c\"\" d");
    ARGS("args sjis", "child \x95\\ \"\x95\\\" x");
    CreateDirectoryA("w2 se", NULL); CopyFileA(self, "w2 se\\my child.exe", FALSE);
    sprintf(cmd, "w2 se\\my child.exe child unquoted"); cp("unquoted path with spaces", NULL, cmd);
    cp("app and no cmd", "w2 se\\my child.exe", NULL);
    sprintf(cmd, "nothing.exe"); cp("missing", NULL, cmd);
    sprintf(cmd, "x"); cp("app without extension", "w2 se\\my child", cmd);
    touch("w2 se\\t.txt", "x"); sprintf(cmd, "\"w2 se\\t.txt\""); cp("not an exe", NULL, cmd);
    touch("w2 se\\bad.exe", "not a program"); sprintf(cmd, "\"w2 se\\bad.exe\""); cp("garbage exe", NULL, cmd);
    touch("w2 se\\r.bat", "@exit /b 5\r\n"); sprintf(cmd, "\"w2 se\\r.bat\""); cp("batch", NULL, cmd);
    se("run exe", NULL, "w2 se\\my child.exe", "child x");
    se("run exe open", "open", self, "child");
    se("run bat", NULL, "w2 se\\r.bat", NULL);
    se("missing file", "open", "w2 se\\none.exe", NULL);
    se("missing dir", "open", "w2 none\\none.exe", NULL);
    se("missing doc", NULL, "w2 none.txt", NULL);
    touch("w2 se\\t.zzz9", "x"); se("unknown ext", "open", "w2 se\\t.zzz9", NULL);
    se("unknown verb", "w2verb", self, "child");
    se("garbage exe", NULL, "w2 se\\bad.exe", NULL);
    h = WinExec("w2nothing.exe", SW_HIDE); P("winexec missing=%ld", (long)h);
    h = WinExec("\"w2 se\\bad.exe\"", SW_HIDE); P("winexec garbage=%ld", (long)h);
    sprintf(cmd, "\"%s\" child", self); h = WinExec(cmd, SW_HIDE); P("winexec ok=%d", h > 31); Sleep(1000);
    h = (INT_PTR)FindExecutableA("t.txt", "w2 se", out); P("findexecutable txt=%d name=%s", h > 32, h > 32 ? (strrchr(out, '\\') ? strrchr(out, '\\') + 1 : out) : "-");
    h = (INT_PTR)FindExecutableA("t.zzz9", "w2 se", out); P("findexecutable unknown=%ld", (long)h);
    h = (INT_PTR)FindExecutableA("none.txt", "w2 se", out); P("findexecutable missing=%ld", (long)h);
    { int n = 0, i; LPWSTR *a = CommandLineToArgvW(L"\"c:\\a b\\x.exe\" a\\\\\"b c\" d\"\"e \"\"\"f\"", &n); P("argvw n=%d", n); for (i = 0; i < n; i++) { char t[100]; WideCharToMultiByte(CP_ACP, 0, a[i], -1, t, 100, NULL, NULL); P(" [%s]", t); } }
    remove("w2se.out"); remove("w2 se\\t.txt"); remove("w2 se\\t.zzz9"); remove("w2 se\\bad.exe"); remove("w2 se\\r.bat"); DeleteFileA("w2 se\\my child.exe"); RemoveDirectoryA("w2 se");
    return 0;
}
