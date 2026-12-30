#include "w2.h"
/* CreateFile: sharing, dispositions and odd names. */
static void touch(const char *p) { HANDLE h = CreateFileA(p, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL); DWORD w; if (h != INVALID_HANDLE_VALUE) { WriteFile(h, "data", 4, &w, NULL); CloseHandle(h); } }
static void try(const char *label, const char *p, DWORD access, DWORD share, DWORD disp, DWORD flags)
{
    HANDLE h; DWORD e, sz = 0;
    SetLastError(0);
    h = CreateFileA(p, access, share, NULL, disp, flags, NULL); e = GetLastError();
    if (h != INVALID_HANDLE_VALUE) { sz = GetFileSize(h, NULL); CloseHandle(h); }
    P("%s: ok=%d err=%lu size=%ld", label, h != INVALID_HANDLE_VALUE, e, h != INVALID_HANDLE_VALUE ? (long)sz : -1);
}

int main(void)
{
    static const DWORD acc[] = { 0, GENERIC_READ, GENERIC_WRITE, GENERIC_READ | GENERIC_WRITE, DELETE }, sh[] = { 0, 1, 2, 3, 7 };
    static const char *odd[] = { "w2f\\a.bin.", "w2f\\a.bin ", "w2f\\a.bin. .", "w2f/a.bin", "w2f\\\\a.bin", "w2f\\.\\a.bin", "w2f\\nodir\\..\\a.bin", "w2f\\a.bin\\", "w2f\\a.bin::$DATA", "W2F\\A.BIN", "w2f\\a*.bin", "w2f\\a?.bin", "w2f\\a|.bin", "w2f\\a<.bin", "w2f\\a\".bin", "w2f", "w2f\\", "w2f\\nothere", "w2f\\nodir\\a.bin", "w2f\\a.bin\\x", "NUL", "nul.txt", "w2f\\NUL", "w2f\\nul.bin", "CON", "w2f\\aux.c", "com9", "lpt1", "\\\\.\\NUL", "\\\\.\\PhysicalDrive9", "\\\\.\\nothing", "Z:\\nothing\\x", "Q:\\x", "1:\\x", "\\\\nohost\\share\\x", "" };
    int i, j, k, m; char p[300]; DWORD w, e; HANDLE h, h2;
    CreateDirectoryA("w2f", NULL); touch("w2f\\a.bin");
    for (i = 0; i < 5; i++) for (j = 0; j < 5; j++)
    {
        h = CreateFileA("w2f\\a.bin", acc[i], sh[j], NULL, OPEN_EXISTING, 0, NULL);
        printf("first a=%lx s=%lu:", acc[i], sh[j]);
        for (k = 0; k < 5; k++) for (m = 0; m < 5; m++)
        {
            h2 = CreateFileA("w2f\\a.bin", acc[k], sh[m], NULL, OPEN_EXISTING, 0, NULL);
            putchar(h2 != INVALID_HANDLE_VALUE ? '1' : GetLastError() == 32 ? '.' : 'E');
            if (h2 != INVALID_HANDLE_VALUE) CloseHandle(h2);
        }
        printf("\n"); CloseHandle(h);
    }
    for (i = 0; i < (int)(sizeof(odd) / sizeof(odd[0])); i++) { sprintf(p, "odd %d %s", i, odd[i]); try(p, odd[i], GENERIC_READ, 1, OPEN_EXISTING, 0); }
    try("create trailing dot", "w2f\\new.", GENERIC_WRITE, 0, CREATE_ALWAYS, 0); P(" exists new=%d", GetFileAttributesA("w2f\\new") != INVALID_FILE_ATTRIBUTES);
    try("create reserved nul.sav", "w2f\\nul.sav", GENERIC_WRITE, 0, CREATE_ALWAYS, 0); P(" attr=%lx", GetFileAttributesA("w2f\\nul.sav"));
    try("create wildcard", "w2f\\q*.sav", GENERIC_WRITE, 0, CREATE_ALWAYS, 0);
    for (i = 1; i <= 5; i++) { sprintf(p, "disp %d existing", i); try(p, "w2f\\a.bin", GENERIC_WRITE, 0, i, 0); touch("w2f\\a.bin"); sprintf(p, "disp %d new", i); try(p, "w2f\\b.bin", GENERIC_WRITE, 0, i, 0); DeleteFileA("w2f\\b.bin"); }
    try("truncate readonly access", "w2f\\a.bin", GENERIC_READ, 0, TRUNCATE_EXISTING, 0); touch("w2f\\a.bin");
    try("dir without backup flag", "w2f", GENERIC_READ, 7, OPEN_EXISTING, 0);
    try("dir with backup flag", "w2f", GENERIC_READ, 7, OPEN_EXISTING, FILE_FLAG_BACKUP_SEMANTICS);
    SetFileAttributesA("w2f\\a.bin", FILE_ATTRIBUTE_READONLY);
    try("write readonly", "w2f\\a.bin", GENERIC_WRITE, 3, OPEN_EXISTING, 0);
    try("create_always readonly", "w2f\\a.bin", GENERIC_WRITE, 3, CREATE_ALWAYS, 0);
    SetLastError(0); i = DeleteFileA("w2f\\a.bin"); P("delete readonly=%d err=%lu", i, GetLastError());
    SetFileAttributesA("w2f\\a.bin", FILE_ATTRIBUTE_HIDDEN); try("create_always over hidden", "w2f\\a.bin", GENERIC_WRITE, 3, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL);
    SetFileAttributesA("w2f\\a.bin", FILE_ATTRIBUTE_NORMAL); touch("w2f\\a.bin");
    h = CreateFileA("w2f\\a.bin", GENERIC_READ, 3, NULL, OPEN_EXISTING, 0, NULL);
    SetLastError(0); i = DeleteFileA("w2f\\a.bin"); P("delete open (no share delete)=%d err=%lu", i, GetLastError());
    SetLastError(0); i = MoveFileA("w2f\\a.bin", "w2f\\c.bin"); P("move open=%d err=%lu", i, GetLastError());
    SetLastError(0); i = MoveFileA("w2f", "w2g"); e = GetLastError(); P("rename dir with open file=%d err=%lu", i, e); if (i) MoveFileA("w2g", "w2f");
    CloseHandle(h);
    h = CreateFileA("w2f\\a.bin", GENERIC_READ, 7, NULL, OPEN_EXISTING, 0, NULL);
    SetLastError(0); i = DeleteFileA("w2f\\a.bin"); P("delete open (share delete)=%d err=%lu", i, GetLastError());
    SetLastError(0); i = GetFileAttributesA("w2f\\a.bin") != INVALID_FILE_ATTRIBUTES; P(" attr while pending=%d err=%lu", i, GetLastError());
    try("recreate while pending", "w2f\\a.bin", GENERIC_WRITE, 7, CREATE_ALWAYS, 0);
    CloseHandle(h); touch("w2f\\a.bin");
    touch("w2f\\b.bin");
    SetLastError(0); i = MoveFileA("w2f\\a.bin", "w2f\\b.bin"); P("move onto existing=%d err=%lu", i, GetLastError());
    i = MoveFileA("w2f\\a.bin", "w2f\\A.BIN"); P("case rename=%d", i);
    SetLastError(0); i = CopyFileA("w2f\\a.bin", "w2f\\a.bin", FALSE); P("copy onto itself=%d err=%lu", i, GetLastError());
    SetLastError(0); i = CreateDirectoryA("w2f", NULL); P("mkdir existing=%d err=%lu", i, GetLastError());
    SetLastError(0); i = CreateDirectoryA("w2f\\x\\y", NULL); P("mkdir deep=%d err=%lu", i, GetLastError());
    SetLastError(0); i = RemoveDirectoryA("w2f"); P("rmdir nonempty=%d err=%lu", i, GetLastError());
    h = CreateFileA("w2f\\a.bin", GENERIC_READ | GENERIC_WRITE, 0, NULL, OPEN_EXISTING, 0, NULL);
    P("seek past end=%lu", SetFilePointer(h, 100, NULL, FILE_BEGIN)); i = ReadFile(h, p, 10, &w, NULL); P("read past end=%d n=%lu", i, w);
    SetLastError(0); P("seek negative=%ld err=%lu", (long)SetFilePointer(h, -5, NULL, FILE_BEGIN), GetLastError());
    CloseHandle(h);
    SetLastError(0); i = ReadFile(INVALID_HANDLE_VALUE, p, 1, &w, NULL); P("read invalid=%d err=%lu", i, GetLastError());
    DeleteFileA("w2f\\a.bin"); DeleteFileA("w2f\\b.bin"); DeleteFileA("w2f\\new"); DeleteFileA("\\\\?\\w2f\\nul.sav"); DeleteFileA("w2f\\nul.sav"); RemoveDirectoryA("w2f");
    return 0;
}
