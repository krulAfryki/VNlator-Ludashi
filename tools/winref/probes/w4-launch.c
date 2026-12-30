#define COBJMACROS
#include "w2.h"
#include <shlobj.h>
#include <shellapi.h>
/* What launchers do: ShellExecute(Ex) of programs and documents in a Japanese folder, then wait. */
static void put(FILE *f, const WCHAR *s) { for (; *s; s++) fprintf(f, *s < 127 ? "%c" : "<%04x>", *s); }
/* The child writes where it was started and its arguments into the test directory. */
static void note(void)
{
    WCHAR file[MAX_PATH], cwd[MAX_PATH]; const WCHAR *a = wcsstr(GetCommandLineW(), L" child"), *tail; FILE *f;
    GetEnvironmentVariableW(L"W4DIR", file, MAX_PATH); wcscat(file, L"\\w4-child.txt");
    GetCurrentDirectoryW(MAX_PATH, cwd); tail = wcsrchr(cwd, '\\');
    if (!(f = _wfopen(file, L"wb"))) return;
    fputs("cwd-last=", f); put(f, tail ? tail + 1 : cwd); fputs(" args=", f); put(f, a ? a : L""); fclose(f);
}
static void show(const char *label, BOOL ok, SHELLEXECUTEINFOW *s)
{
    DWORD code = 999, err = GetLastError(), w = 999; char line[400] = ""; FILE *f;
    if (s->hProcess) { w = WaitForSingleObject(s->hProcess, 5000); if (w) TerminateProcess(s->hProcess, 1); GetExitCodeProcess(s->hProcess, &code); CloseHandle(s->hProcess); }
    else if (ok) Sleep(1500);
    if ((f = fopen("w4-child.txt", "rb"))) { fgets(line, sizeof(line), f); fclose(f); remove("w4-child.txt"); }
    P("%s: ok=%d err=%lu inst=%ld process=%d wait=%lu code=%lu %s", label, ok, ok ? 0 : err, (long)(INT_PTR)s->hInstApp, s->hProcess != 0, w, code, line);
}
static void run(const char *label, const WCHAR *verb, const WCHAR *file, const WCHAR *args, const WCHAR *dir, ULONG mask)
{
    SHELLEXECUTEINFOW s = {sizeof(s)}; BOOL ok;
    s.fMask = mask | SEE_MASK_FLAG_NO_UI; s.lpVerb = verb; s.lpFile = file; s.lpParameters = args; s.lpDirectory = dir; s.nShow = SW_SHOWNORMAL;
    SetLastError(0); ok = ShellExecuteExW(&s); show(label, ok, &s);
}
int wmain(int argc, WCHAR **argv)
{
    WCHAR self[MAX_PATH], cwd[MAX_PATH], exe[MAX_PATH], path[MAX_PATH], out[MAX_PATH]; FILE *f; HINSTANCE r; IShellLinkW *l; IPersistFile *pf;
    if (argc > 1 && !wcscmp(argv[1], L"child")) { note(); return 7; }
    CoInitialize(NULL);
    GetModuleFileNameW(NULL, self, MAX_PATH); GetCurrentDirectoryW(MAX_PATH, cwd); SetEnvironmentVariableW(L"W4DIR", cwd);
    CreateDirectoryW(L"w4 \u30b2\u30fc\u30e0\u8868", NULL); CreateDirectoryW(L"w4 \u30b2\u30fc\u30e0\u8868\\data", NULL);
    swprintf(exe, MAX_PATH, L"%ls\\w4 \u30b2\u30fc\u30e0\u8868\\\u8d77\u52d5.exe", cwd); CopyFileW(self, exe, FALSE);
    swprintf(path, MAX_PATH, L"%ls\\w4 \u30b2\u30fc\u30e0\u8868\\data", cwd);
    run("exe japanese path", NULL, exe, L"child \u8868 \"a b\"", path, SEE_MASK_NOCLOSEPROCESS);
    run("exe no directory", L"open", exe, L"child", NULL, SEE_MASK_NOCLOSEPROCESS);
    run("exe relative with directory", NULL, L"\u8d77\u52d5.exe", L"child", L"w4 \u30b2\u30fc\u30e0\u8868", SEE_MASK_NOCLOSEPROCESS);
    run("exe verb OPEN", L"OPEN", exe, L"child", NULL, SEE_MASK_NOCLOSEPROCESS);
    run("exe no close flag", NULL, exe, L"child", NULL, 0);
    r = ShellExecuteW(NULL, L"open", exe, L"child", path, SW_SHOWNORMAL); P("ShellExecute exe: >32=%d", (INT_PTR)r > 32); Sleep(1500); remove("w4-child.txt");
    swprintf(out, MAX_PATH, L"%ls\\w4 \u30b2\u30fc\u30e0\u8868\\run.bat", cwd);
    f = _wfopen(out, L"wb"); fputs("@exit 5\r\n", f); fclose(f);
    run("bat", NULL, out, NULL, NULL, SEE_MASK_NOCLOSEPROCESS);
    swprintf(out, MAX_PATH, L"%ls\\w4 \u30b2\u30fc\u30e0\u8868\\\u8d77\u52d5.lnk", cwd);
    CoCreateInstance(&CLSID_ShellLink, NULL, CLSCTX_INPROC_SERVER, &IID_IShellLinkW, (void **)&l);
    IShellLinkW_SetPath(l, exe); IShellLinkW_SetArguments(l, L"child from-link"); IShellLinkW_SetWorkingDirectory(l, path); IShellLinkW_SetShowCmd(l, SW_SHOWMAXIMIZED);
    IShellLinkW_QueryInterface(l, &IID_IPersistFile, (void **)&pf); IPersistFile_Save(pf, out, TRUE);
    run("lnk", NULL, out, NULL, NULL, SEE_MASK_NOCLOSEPROCESS);
    swprintf(out, MAX_PATH, L"%ls\\w4 \u30b2\u30fc\u30e0\u8868\\read\u8868.txt", cwd);
    f = _wfopen(out, L"wb"); fputs("x", f); fclose(f);
    r = FindExecutableW(out, NULL, path); P("findexecutable txt: >32=%d notepad=%d", (INT_PTR)r > 32, (INT_PTR)r > 32 && wcsstr(path, L"otepad") != NULL);
    run("txt", L"open", out, NULL, NULL, SEE_MASK_NOCLOSEPROCESS);
    f = _wfopen(L"w4plain.txt", L"wb"); fputs("x", f); fclose(f);
    swprintf(path, MAX_PATH, L"%ls\\w4plain.txt", cwd);
    r = FindExecutableW(path, NULL, self); P("findexecutable plain txt: inst=%ld", (long)(INT_PTR)r);
    run("plain txt", NULL, path, NULL, NULL, SEE_MASK_NOCLOSEPROCESS); DeleteFileW(path);
    { HKEY k; char v[260] = ""; DWORD n = sizeof(v); if (!RegOpenKeyA(HKEY_CLASSES_ROOT, ".txt", &k)) { RegQueryValueExA(k, NULL, 0, 0, (BYTE *)v, &n); RegCloseKey(k); } P("class of .txt: %s", v); }
    swprintf(path, MAX_PATH, L"%ls\\w4 \u30b2\u30fc\u30e0\u8868\\none.exe", cwd);
    run("missing", NULL, path, NULL, NULL, SEE_MASK_NOCLOSEPROCESS);
    run("verb runme", L"runme", exe, L"child", NULL, SEE_MASK_NOCLOSEPROCESS);
    run("verb explore folder missing", L"explore", L"w4nothing", NULL, NULL, 0);
    DeleteFileW(exe); DeleteFileW(out);
    return 0;
}
