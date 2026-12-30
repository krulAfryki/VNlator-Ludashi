#include "w2.h"
/* FindFirstFile patterns: save slot lists, archive scans, patch installers. */
static int cmp(const void *a, const void *b) { return strcmp(a, b); }
static void find(const char *pat)
{
    WIN32_FIND_DATAA fd; HANDLE h; char names[64][80]; int n = 0, i; char full[260];
    sprintf(full, "w2find\\%s", pat);
    SetLastError(0);
    h = FindFirstFileA(full, &fd);
    if (h == INVALID_HANDLE_VALUE) { printf("%-12s err=%lu\n", pat, GetLastError()); return; }
    do { if (n < 64) sprintf(names[n++], "%s%s", fd.cFileName, fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY ? "/" : ""); } while (FindNextFileA(h, &fd));
    i = GetLastError(); FindClose(h);
    qsort(names, n, sizeof(names[0]), cmp);
    printf("%-12s end=%d:", pat, i);
    for (i = 0; i < n; i++) { printf(" "); for (const unsigned char *p = (void *)names[i]; *p; p++) if (*p < 127) putchar(*p); else printf("<%02x>", *p); }
    printf("\n");
}

int main(void)
{
    static const char *files[] = { "a.txt", "ab.txt", "abc.txt", "noext", "x.dat", "x.data", "xy.dat", "save01.sav", "save1.sav", "UPPER.TXT", "two.part.arc", ".hidden", "long file name.txt", "\x83""f\x81[\x83^.xp3", "\x95\\\x8e\xa6.txt", "[x].txt", "a+b.txt" };
    static const char *pats[] = { "*", "*.*", "*.", "*.txt", "*.TXT", "a*.txt", "a?.txt", "??.txt", "a??.txt", "?.dat", "*.dat", "*.da?", "x.dat?", "save??.sav", "save*", "*sav", "*.part.*", "*t.arc", "noext.", "noext", "a.txt.", "a.txt ", ".*", "*name*", "*.xp3", "\x83""f*", "\x95\\*", "\x95*", "[x]*", "a+*", "sub", "sub\\", "sub\\*", "sub\\*.*", "nothere*", "nodir\\*", "<.txt", "a\".txt", "x.>at", "a.txt\\*", "a.txt\\" };
    char p[260]; int i; HANDLE h; WIN32_FIND_DATAA fd;
    CreateDirectoryA("w2find", NULL); CreateDirectoryA("w2find\\sub", NULL);
    for (i = 0; i < (int)(sizeof(files) / sizeof(files[0])); i++) { sprintf(p, "w2find\\%s", files[i]); CloseHandle(CreateFileA(p, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL)); }
    for (i = 0; i < (int)(sizeof(pats) / sizeof(pats[0])); i++) find(pats[i]);
    h = FindFirstFileA("w2find", &fd); P("dir itself: %s dir=%d", h != INVALID_HANDLE_VALUE ? fd.cFileName : "-", h != INVALID_HANDLE_VALUE && (fd.dwFileAttributes & 16) != 0); if (h != INVALID_HANDLE_VALUE) FindClose(h);
    h = FindFirstFileA("w2find\\upper.txt", &fd); P("case returned: %s", h != INVALID_HANDLE_VALUE ? fd.cFileName : "-"); if (h != INVALID_HANDLE_VALUE) FindClose(h);
    SetLastError(0); h = FindFirstFileA("C:\\", &fd); P("root: %d err=%lu", h != INVALID_HANDLE_VALUE, GetLastError());
    SetLastError(0); h = FindFirstFileA("", &fd); P("empty: %d err=%lu", h != INVALID_HANDLE_VALUE, GetLastError());
    h = FindFirstFileExA("w2find\\*", FindExInfoBasic, &fd, FindExSearchLimitToDirectories, NULL, 0); P("ex dirs first=%s alt=[%s]", h != INVALID_HANDLE_VALUE ? fd.cFileName : "-", fd.cAlternateFileName); if (h != INVALID_HANDLE_VALUE) FindClose(h);
    for (i = 0; i < (int)(sizeof(files) / sizeof(files[0])); i++) { sprintf(p, "w2find\\%s", files[i]); DeleteFileA(p); }
    RemoveDirectoryA("w2find\\sub"); RemoveDirectoryA("w2find");
    return 0;
}
