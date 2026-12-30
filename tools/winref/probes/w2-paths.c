#include "w2.h"
#include <shlwapi.h>
/* Path functions. The current directory is printed as <cwd>, its drive as <drv>. */
static char cwd[MAX_PATH];
static void norm(const char *s)
{
    size_t n = strlen(cwd);
    if (!_strnicmp(s, cwd, n)) printf("<cwd>%s", s + n);
    else if (s[0] && s[1] == ':' && (s[0] | 32) == (cwd[0] | 32)) printf("<drv>%s", s + 1);
    else printf("%s", s);
}
#define F(n) n = (void *)GetProcAddress(m, #n)

int main(void)
{
    static const char *t[] = { "a.txt", ".\\a.txt", "..\\a", "a\\..\\..\\b", "C:", "C:foo", "C:\\", "C:\\a\\..\\..\\..\\b", "\\root", "/fwd/x", "a//b\\\\c", "a.", "a ", "a...", "a . .\\b ", "dir\\", "dir\\.", "dir\\..", "...\\x", "NUL", "c:\\x\\con.txt", "\\\\srv\\sh\\..\\x", "\\\\?\\C:\\a\\..\\b", "\x95\\\x8e\xa6\\..\\\x95\\", "a\x81\\b", "  lead" };
    BOOL (WINAPI *PathFileExistsA)(const char *), (WINAPI *PathRemoveFileSpecA)(char *), (WINAPI *PathIsRelativeA)(const char *), (WINAPI *PathCanonicalizeA)(char *, const char *), (WINAPI *PathMatchSpecA)(const char *, const char *), (WINAPI *PathIsDirectoryA)(const char *), (WINAPI *PathIsRootA)(const char *);
    char *(WINAPI *PathFindFileNameA)(const char *), *(WINAPI *PathFindExtensionA)(const char *), *(WINAPI *PathAddBackslashA)(char *), *(WINAPI *PathCombineA)(char *, const char *, const char *);
    void (WINAPI *PathStripPathA)(char *), (WINAPI *PathRemoveExtensionA)(char *), (WINAPI *PathUnquoteSpacesA)(char *), (WINAPI *PathQuoteSpacesA)(char *);
    HMODULE m = LoadLibraryA("shlwapi.dll"); char out[MAX_PATH], *file, tmp[MAX_PATH]; DWORD r; int i;
    F(PathFileExistsA); F(PathRemoveFileSpecA); F(PathIsRelativeA); F(PathCanonicalizeA); F(PathMatchSpecA); F(PathIsDirectoryA); F(PathIsRootA);
    F(PathFindFileNameA); F(PathFindExtensionA); F(PathAddBackslashA); F(PathCombineA); F(PathStripPathA); F(PathRemoveExtensionA); F(PathUnquoteSpacesA); F(PathQuoteSpacesA);
    GetCurrentDirectoryA(MAX_PATH, cwd);
    P("cwd len ok=%d trailing slash=%d", strlen(cwd) > 2, cwd[strlen(cwd) - 1] == '\\');
    for (i = 0; i < (int)(sizeof(t) / sizeof(t[0])); i++)
    {
        file = NULL; out[0] = 0;
        r = GetFullPathNameA(t[i], sizeof(out), out, &file);
        printf("full [%s] r%s -> [", t[i], r == strlen(out) ? "=len" : "!=len"); norm(out); printf("] file=%s\n", file ? file : "(null)");
        strcpy(tmp, t[i]); PathRemoveFileSpecA(tmp);
        printf("  spec=[%s] name=[%s] ext=[%s] rel=%d root=%d", tmp, PathFindFileNameA(t[i]), PathFindExtensionA(t[i]), PathIsRelativeA(t[i]), PathIsRootA(t[i]));
        out[0] = 0; PathCanonicalizeA(out, t[i]); printf(" canon=[%s]\n", out);
    }
    r = GetFullPathNameA("abcdef", 3, out, NULL); P("full small r%s", r == strlen(cwd) + 8 ? "=need" : "?");
    SetLastError(0); r = GetFullPathNameA("", sizeof(out), out, NULL); P("full empty r=%lu err=%lu", r, GetLastError());
    PathCombineA(out, "C:\\game", "data\\x.xp3"); P("combine %s", out); PathCombineA(out, "C:\\game\\", "\\x"); P("combine %s", out); PathCombineA(out, "C:\\game", "D:\\y"); P("combine %s", out); PathCombineA(out, "C:\\game\\sub", "..\\z"); P("combine %s", out);
    strcpy(out, "x\x95\\"); PathAddBackslashA(out); P("addbs sjis len=%d", (int)strlen(out));
    strcpy(out, "\"C:\\a b\""); PathUnquoteSpacesA(out); P("unquote %s", out); PathQuoteSpacesA(out); P("quote %s", out);
    strcpy(out, "a.b\\c.d.e"); PathRemoveExtensionA(out); P("noext %s", out); PathStripPathA(out); P("strip %s", out);
    P("match %d %d %d %d", PathMatchSpecA("Data.XP3", "*.xp3"), PathMatchSpecA("a.ks", "*.ks;*.tjs"), PathMatchSpecA("abc", "a?c"), PathMatchSpecA("noext", "*."));
    CreateDirectoryA("w2 long directory name", NULL); CloseHandle(CreateFileA("w2 long directory name\\file name long.dat", GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL));
    P("exists %d %d %d dir=%lx", PathFileExistsA("w2 long directory name"), PathFileExistsA("w2 long directory name\\file name long.dat"), PathFileExistsA("w2nothing"), (long)(PathIsDirectoryA("w2 long directory name") != 0));
    r = GetShortPathNameA("w2 long directory name\\file name long.dat", out, sizeof(out)); P("short r=%d spaces=%d", r > 0, strchr(out, ' ') != NULL);
    tmp[0] = 0; r = GetLongPathNameA(out, tmp, sizeof(tmp)); P("long of short r=%d [%s]", r > 0, tmp);
    r = GetLongPathNameA("W2 LONG DIRECTORY NAME\\FILE NAME LONG.DAT", tmp, sizeof(tmp)); P("long case [%s]", tmp);
    SetLastError(0); r = GetShortPathNameA("w2nothing\\x", out, sizeof(out)); P("short missing r=%lu err=%lu", r, GetLastError());
    r = GetTempPathA(sizeof(out), out); P("temppath ends bs=%d", r && out[r - 1] == '\\');
    r = GetTempFileNameA(".", "vnabcd", 0x1a, tmp); P("tempfile r=%lu name=%s", r, tmp);
    SetLastError(0); r = GetTempFileNameA("w2nothing", "vn", 0, tmp); P("tempfile missing dir r=%lu err=%lu", r, GetLastError());
    r = GetTempFileNameA(".", "vn", 0, tmp); P("tempfile unique created=%d", r && PathFileExistsA(tmp)); DeleteFileA(tmp);
    r = SearchPathA(NULL, "notepad", ".exe", sizeof(out), out, &file); P("search notepad=%d file=%s", r > 0, r ? file : "-");
    r = SearchPathA(".", "file name long", ".dat", sizeof(out), out, &file); P("search missing=%lu err=%lu", r, GetLastError());
    SetLastError(0); r = SetCurrentDirectoryA("w2nothing"); P("chdir missing=%lu err=%lu", r, GetLastError());
    SetLastError(0); r = SetCurrentDirectoryA("w2 long directory name\\file name long.dat"); P("chdir file=%lu err=%lu", r, GetLastError());
    SetLastError(0); r = SetCurrentDirectoryA("w2 long directory name\\"); GetCurrentDirectoryA(MAX_PATH, out); P("chdir ok=%lu ends=%s", r, PathFindFileNameA(out));
    SetCurrentDirectoryA(cwd);
    r = GetModuleFileNameA(NULL, out, sizeof(out)); P("module name=%s", PathFindFileNameA(out));
    r = GetModuleFileNameA(NULL, out, 5); P("module small r=%lu err=%lu last=%02x", r, GetLastError(), (BYTE)out[4]);
    P("drivetype c=%u q=%u cwd=%d", GetDriveTypeA("C:\\"), GetDriveTypeA("Q:\\"), GetDriveTypeA(NULL) > 1);
    { char vol[64] = "", fs[32] = ""; DWORD serial, len, flags; r = GetVolumeInformationA("C:\\", vol, sizeof(vol), &serial, &len, &flags, fs, sizeof(fs)); P("volume r=%lu maxlen=%lu fs=%s casepreserved=%lu", r, len, fs, flags & 2); }
    { ULARGE_INTEGER a, b, c; DWORD s, bs, fc, tc; r = GetDiskFreeSpaceExA(".", &a, &b, &c); P("freeex=%lu", r); r = GetDiskFreeSpaceA("C:\\", &s, &bs, &fc, &tc); P("free=%lu sector=%lu freebytes32 overflow=%d", r, bs, (ULONGLONG)s * bs * fc > 0x7fffffffu); }
    DeleteFileA("w2 long directory name\\file name long.dat"); RemoveDirectoryA("w2 long directory name");
    return 0;
}
