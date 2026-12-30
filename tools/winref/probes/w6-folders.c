#include "w2.h"
#include <shlobj.h>
/* SHGetFolderPath (where saves go) and GetPrivateProfile with encodings, quotes and missing files. */
static void u(const char *label, const WCHAR *s, int n)
{
    int i; printf("%s:", label); for (i = 0; i < n; i++) if (s[i] >= 32 && s[i] < 127) putchar(s[i]); else printf("<%04x>", s[i]); P("");
}
static void a(const char *label, const char *s, int n)
{
    int i; printf("%s:", label); for (i = 0; i < n; i++) if ((BYTE)s[i] >= 32 && (BYTE)s[i] < 127) putchar(s[i]); else printf("<%02x>", (BYTE)s[i]); P("");
}
static WCHAR ini[MAX_PATH];
static void put(const WCHAR *name, const void *d, DWORD n)
{
    HANDLE f; DWORD w; GetFullPathNameW(name, MAX_PATH, ini, NULL); f = CreateFileW(ini, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL); WriteFile(f, d, n, &w, NULL); CloseHandle(f);
    WritePrivateProfileStringW(NULL, NULL, NULL, ini);
}
static void raw(const char *label)
{
    HANDLE f; char b[512]; DWORD n = 0; WritePrivateProfileStringW(NULL, NULL, NULL, ini);
    f = CreateFileW(ini, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) { P("%s: no file", label); return; }
    ReadFile(f, b, sizeof(b), &n, NULL); CloseHandle(f); a(label, b, n);
}
static void get(const char *label, const WCHAR *sec, const WCHAR *key)
{
    WCHAR w[128]; char s[128], sa[64], ka[64]; DWORD r;
    SetLastError(0xdead); r = GetPrivateProfileStringW(sec, key, L"def", w, 128, ini); printf("%s W r=%lu err=%lu ", label, r, GetLastError()); u("", w, r);
    WideCharToMultiByte(932, 0, sec, -1, sa, 64, 0, 0); WideCharToMultiByte(932, 0, key, -1, ka, 64, 0, 0);
    {
        char path[MAX_PATH]; WideCharToMultiByte(CP_ACP, 0, ini, -1, path, MAX_PATH, 0, 0);
        r = GetPrivateProfileStringA(sa, ka, "def", s, 128, path); printf("%s A r=%lu ", label, r); a("", s, r);
    }
}
int main(void)
{
    static const int csidl[] = { CSIDL_PERSONAL, CSIDL_APPDATA, CSIDL_LOCAL_APPDATA, CSIDL_COMMON_APPDATA, CSIDL_PROGRAM_FILES, CSIDL_PROGRAM_FILESX86, CSIDL_WINDOWS, CSIDL_SYSTEM, CSIDL_DESKTOPDIRECTORY, CSIDL_MYPICTURES, CSIDL_STARTMENU, CSIDL_PROGRAMS, CSIDL_FONTS, CSIDL_PROFILE, CSIDL_COMMON_DOCUMENTS, CSIDL_MYDOCUMENTS, CSIDL_MYVIDEO, CSIDL_SENDTO, 0x38 /* resources */, 0x3b /* cdburn */ };
    WCHAR p[MAX_PATH], user[64]; DWORD n = 64; int i; HRESULT hr;
    GetUserNameW(user, &n);
    for (i = 0; i < 20; i++)
    {
        WCHAR *at; p[0] = 0; hr = SHGetFolderPathW(NULL, csidl[i], NULL, 0, p);
        if ((at = wcsstr(p, user)) && at > p) { memmove(at + 6, at + wcslen(user), (wcslen(at + wcslen(user)) + 1) * 2); memcpy(at, L"<user>", 12); }
        printf("folder %02x hr=%lx", csidl[i], (long)hr); u("", p, wcslen(p));
    }
    hr = SHGetFolderPathW(NULL, 0x7f, NULL, 0, p); P("bad csidl hr=%lx", (long)hr);
    hr = SHGetFolderPathAndSubDirW(NULL, CSIDL_APPDATA | CSIDL_FLAG_CREATE, NULL, 0, L"w6 \x30b2\\sub", p); P("subdir create hr=%lx exists=%d", (long)hr, GetFileAttributesW(p) != INVALID_FILE_ATTRIBUTES);
    hr = SHGetFolderPathAndSubDirW(NULL, CSIDL_APPDATA, NULL, 0, L"w6none", p); P("subdir missing hr=%lx len=%d", (long)hr, (int)wcslen(p));
    RemoveDirectoryW(p);
    { static const char sjis[] = "[\x90\xdd\x92\xe8]\r\n\x96\xbc\x91O=\x95\\\x8e\xa6\r\nq=\"a b\"\r\n";
      put(L"w6s.ini", sjis, sizeof(sjis) - 1); get("sjis", L"\x8a2d\x5b9a", L"\x540d\x524d"); get("sjis quoted", L"\x8a2d\x5b9a", L"q"); }
    { static const WCHAR w[] = L"\xfeff[\x8a2d\x5b9a]\r\n\x540d\x524d=\x8868\x793a\r\nq='x y'\r\n"; put(L"w6u.ini", w, sizeof(w) - 2); get("utf16", L"\x8a2d\x5b9a", L"\x540d\x524d"); get("utf16 quoted", L"\x8a2d\x5b9a", L"q");
      WritePrivateProfileStringW(L"\x8a2d\x5b9a", L"new", L"\x8868", ini); raw("utf16 after write"); }
    { static const WCHAR w[] = L"[s]\r\nk=\x8868\r\n"; put(L"w6n.ini", w, sizeof(w) - 2); get("utf16 without bom", L"s", L"k"); }
    { static const char s[] = "\xef\xbb\xbf[s]\r\nk=\xe8\xa1\xa8\r\n[t]\r\nk=2\r\n"; put(L"w6b.ini", s, sizeof(s) - 1); get("utf8 bom first section", L"s", L"k"); get("utf8 bom second section", L"t", L"k"); }
    DeleteFileW(L"w6m.ini"); GetFullPathNameW(L"w6m.ini", MAX_PATH, ini, NULL); get("missing file", L"s", L"k");
    SetLastError(0xdead); n = GetPrivateProfileIntW(L"s", L"k", -7, ini); P("missing int=%d err=%lu", (int)n, GetLastError());
    i = WritePrivateProfileStringW(L"s", L"k", L"\x8868 value", ini); P("write new file=%d", i); raw("new file");
    DeleteFileW(ini); WritePrivateProfileStringW(L"s", L"k", L"\"quoted\"", ini); raw("write quoted"); get("read quoted", L"s", L"k");
    WritePrivateProfileStringW(L"s", L"k", L"  spaced  ", ini); raw("write spaced");
    WritePrivateProfileStringW(L"s", L"k", NULL, ini); raw("delete key");
    WritePrivateProfileStringW(L"s", NULL, NULL, ini); raw("delete section");
    SetLastError(0xdead); i = WritePrivateProfileStringW(L"s", L"k", L"v", L"Z:\\w6none\\x.ini"); P("write bad path=%d err=%lu", i, GetLastError());
    { char b[64]; SetCurrentDirectoryA("."); SetLastError(0xdead); n = GetPrivateProfileStringA("windows", "w6nothing", "d", b, 64, "w6plain.ini"); P("no directory: r=%lu", n);
      i = WritePrivateProfileStringA("s", "k", "v", "w6plain.ini"); P("plain name write=%d in cwd=%d", i, GetFileAttributesA("w6plain.ini") != INVALID_FILE_ATTRIBUTES); }
    return 0;
}
