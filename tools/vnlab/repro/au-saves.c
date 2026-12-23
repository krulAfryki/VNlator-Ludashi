// Where Windows programs put saves, and whether writing there works (ANSI + wide, Japanese names,
// long paths, read-only folders, Program Files, Windows dir ini, registry).  au-saves [check]
// Build: i686-w64-mingw32-gcc -O2 -municode au-saves.c -o au-saves.exe -lshell32 -lole32 -luuid -ladvapi32
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <shlobj.h>
#include <initguid.h>
#include <knownfolders.h>
#include <stdio.h>
static void out(const wchar_t *k, const wchar_t *v) { char b[2048]; WideCharToMultiByte(CP_UTF8, 0, v, -1, b, sizeof b, 0, 0); char kk[256]; WideCharToMultiByte(CP_UTF8, 0, k, -1, kk, sizeof kk, 0, 0); printf("%-28s %s\n", kk, b); }
static int check;
static void wfile(const wchar_t *label, const wchar_t *dir, const wchar_t *name) {
    wchar_t p[1200]; swprintf(p, 1200, L"%ls\\%ls", dir, name);
    if (!check) { SHCreateDirectoryExW(0, dir, 0); HANDLE h = CreateFileW(p, GENERIC_WRITE, 0, 0, CREATE_ALWAYS, 0, 0);
        DWORD n; if (h == INVALID_HANDLE_VALUE || !WriteFile(h, "save", 4, &n, 0)) printf("  FAIL write %d ", (int)GetLastError()), out(label, p); else printf("  ok write "), out(label, p); CloseHandle(h); }
    else { DWORD a = GetFileAttributesW(p); printf(a == INVALID_FILE_ATTRIBUTES ? "  MISSING " : "  present "), out(label, p); }
}
int wmain(int argc, wchar_t **argv) {
    setvbuf(stdout, 0, _IONBF, 0); check = argc > 1;
    wchar_t p[MAX_PATH], u[64]; DWORD n = 64; GetUserNameW(u, &n); out(L"user", u);
    printf("ACP %u, LANG %04x\n", GetACP(), GetSystemDefaultLangID());
    struct { const wchar_t *n; int id; } c[] = {{L"PERSONAL", CSIDL_PERSONAL}, {L"APPDATA", CSIDL_APPDATA}, {L"LOCAL_APPDATA", CSIDL_LOCAL_APPDATA},
        {L"COMMON_APPDATA", CSIDL_COMMON_APPDATA}, {L"COMMON_DOCUMENTS", CSIDL_COMMON_DOCUMENTS}, {L"PROFILE", CSIDL_PROFILE}, {L"WINDOWS", CSIDL_WINDOWS}, {L"PROGRAM_FILES", CSIDL_PROGRAM_FILES}};
    for (int i = 0; i < 8; i++) {
        HRESULT hr = SHGetFolderPathW(0, c[i].id, 0, 0, p);   // no CSIDL_FLAG_CREATE, as many engines do
        if (FAILED(hr)) { printf("FAIL %08lx ", hr); out(c[i].n, L""); continue; }
        out(c[i].n, p); DWORD a = GetFileAttributesW(p); if (a == INVALID_FILE_ATTRIBUTES) puts("  folder does not exist");
        if (c[i].id != CSIDL_PROFILE) wfile(c[i].n, p, L"au-test.sav");
    }
    const GUID *k[] = {&FOLDERID_SavedGames, &FOLDERID_LocalAppDataLow, &FOLDERID_Documents, &FOLDERID_Downloads};
    for (int i = 0; i < 4; i++) { wchar_t *q; if (SUCCEEDED(SHGetKnownFolderPath(k[i], 0, 0, &q))) { out(L"known", q); wfile(L"known", q, L"au-test2.sav"); CoTaskMemFree(q); } else puts("FAIL known folder"); }
    // environment variables engines use
    const wchar_t *ev[] = {L"USERPROFILE", L"APPDATA", L"LOCALAPPDATA", L"ALLUSERSPROFILE", L"PUBLIC", L"HOMEDRIVE", L"HOMEPATH", L"TEMP", L"ProgramData", L"PROGRAMFILES(X86)"};
    for (int i = 0; i < 10; i++) { wchar_t v[512] = L"(unset)"; GetEnvironmentVariableW(ev[i], v, 512); out(ev[i], v); }
    // Japanese brand/title folder under My Documents, wide and ANSI (code page of the process)
    SHGetFolderPathW(0, CSIDL_PERSONAL, 0, 0, p);
    wchar_t jp[MAX_PATH]; swprintf(jp, MAX_PATH, L"%ls\\ぱれっと\\ましろ色シンフォニー～表ソ", p); wfile(L"jp-wide", jp, L"セーブ01.dat");
    { char a[MAX_PATH], full[MAX_PATH]; SHGetFolderPathA(0, CSIDL_PERSONAL, 0, 0, a);
      // Shift-JIS bytes of "表示\ソフト" (0x5C as trail byte): what a Japanese ANSI engine passes
      snprintf(full, MAX_PATH, "%s\\\x95\\\x8e\xa6", a); int d1 = SHCreateDirectoryExA(0, full, 0);
      char f[MAX_PATH]; snprintf(f, MAX_PATH, "%s\\\x83\\\x81[\x83u.dat", full);
      if (!check) { HANDLE h = CreateFileA(f, GENERIC_WRITE, 0, 0, CREATE_ALWAYS, 0, 0); printf("  ansi-sjis mkdir=%d create=%s err=%d\n", d1, h == INVALID_HANDLE_VALUE ? "FAIL" : "ok", h == INVALID_HANDLE_VALUE ? (int)GetLastError() : 0); CloseHandle(h); }
      else printf("  ansi-sjis file %s\n", GetFileAttributesA(f) == INVALID_FILE_ATTRIBUTES ? "MISSING" : "present"); }
    // long path: 3 x 60 characters below Documents (> 260 total), with and without \\?\ prefix
    { wchar_t l[1100], seg[64]; for (int i = 0; i < 60; i++) seg[i] = L'長'; seg[60] = 0;
      swprintf(l, 1100, L"%ls\\%ls\\%ls\\%ls\\%ls", p, seg, seg, seg, seg);
      int r = check ? 0 : SHCreateDirectoryExW(0, l, 0); if (!check) printf("long dir (%d chars) SHCreateDirectoryEx=%d\n", (int)wcslen(l), r);
      wfile(L"long", l, L"long.sav"); }
    // read-only attribute on the save folder (copies from CD keep it) must not block new files
    { wchar_t ro[MAX_PATH]; swprintf(ro, MAX_PATH, L"%ls\\au-ro", p); if (!check) { CreateDirectoryW(ro, 0); SetFileAttributesW(ro, FILE_ATTRIBUTE_READONLY); }
      wfile(L"readonly-attr-dir", ro, L"in-ro.sav"); }
    // Program Files game writing next to its exe (no UAC virtualisation in Wine)
    wfile(L"program-files-game", L"C:\\Program Files (x86)\\Brand\\Game\\savedata", L"s.dat");
    // old engines: ini in the Windows folder, registry
    if (!check) { WritePrivateProfileStringA("Game", "slot", "1", "au-game.ini"); HKEY h; DWORD v = 7;
        RegCreateKeyExW(HKEY_CURRENT_USER, L"Software\\Brand\\Game", 0, 0, 0, KEY_ALL_ACCESS, 0, &h, 0); RegSetValueExW(h, L"slot", 0, REG_DWORD, (BYTE *)&v, 4); RegCloseKey(h);
        LONG r = RegCreateKeyExW(HKEY_LOCAL_MACHINE, L"Software\\Brand\\Game", 0, 0, 0, KEY_ALL_ACCESS, 0, &h, 0); printf("HKLM write=%ld\n", r); if (!r) { RegSetValueExW(h, L"slot", 0, REG_DWORD, (BYTE *)&v, 4); RegCloseKey(h); } }
    { char b[16] = ""; GetPrivateProfileStringA("Game", "slot", "none", b, 16, "au-game.ini"); HKEY h; DWORD v = 0, sz = 4;
      if (!RegOpenKeyExW(HKEY_CURRENT_USER, L"Software\\Brand\\Game", 0, KEY_READ, &h)) { RegQueryValueExW(h, L"slot", 0, 0, (BYTE *)&v, &sz); RegCloseKey(h); }
      DWORD v2 = 0; sz = 4; if (!RegOpenKeyExW(HKEY_LOCAL_MACHINE, L"Software\\Brand\\Game", 0, KEY_READ, &h)) { RegQueryValueExW(h, L"slot", 0, 0, (BYTE *)&v2, &sz); RegCloseKey(h); }
      printf("windows-dir ini=%s HKCU=%lu HKLM=%lu\n", b, v, v2); }
    return 0;
}
