#include "w2.h"
#include <shlobj.h>
/* Where saves and installs go. The user name is printed as <user>. */
static char user[128];
static void norm(const char *s)
{
    const char *p = strstr(s, user);
    if (user[0] && p) printf("%.*s<user>%s", (int)(p - s), s, p + strlen(user)); else printf("%s", s);
}

int main(void)
{
    char b[MAX_PATH]; DWORD n = sizeof(user); int i; HRESULT hr; LPITEMIDLIST pidl;
    static const char *env[] = { "%APPDATA%", "%LOCALAPPDATA%", "%USERPROFILE%", "%ProgramFiles%", "%ProgramFiles(x86)%", "%ProgramW6432%", "%CommonProgramFiles%", "%ProgramData%", "%ALLUSERSPROFILE%", "%PUBLIC%", "%windir%", "%SystemRoot%", "%SystemDrive%", "%HOMEDRIVE%", "%HOMEPATH%", "%OS%", "%PROCESSOR_ARCHITECTURE%", "%NUMBER_OF_PROCESSORS%", "%ComSpec%", "%PATHEXT%", "%nothing%", "%appdata%x%" , "100% %" };
    GetUserNameA(user, &n);
    for (i = 0; i < 0x40; i++)
    {
        b[0] = 0; hr = SHGetFolderPathA(NULL, i, NULL, SHGFP_TYPE_CURRENT, b);
        printf("csidl %02x hr=%08lx ", i, hr); norm(b); printf("\n");
    }
    pidl = NULL; hr = SHGetSpecialFolderLocation(NULL, CSIDL_PERSONAL, &pidl); b[0] = 0; if (!hr) SHGetPathFromIDListA(pidl, b); printf("pidl personal hr=%08lx ", hr); norm(b); printf("\n");
    for (i = 0; i < (int)(sizeof(env) / sizeof(env[0])); i++) { b[0] = 0; n = ExpandEnvironmentStringsA(env[i], b, sizeof(b)); printf("env %s r%s ", env[i], n == strlen(b) + 1 ? "=len+1" : "!=len+1"); norm(b); printf("\n"); }
    n = ExpandEnvironmentStringsA("%windir%", b, 2); P("expand small r>2=%d", n > 2);
    n = GetWindowsDirectoryA(b, sizeof(b)); P("windir=%s r=len %d", b, n == strlen(b)); n = GetSystemDirectoryA(b, sizeof(b)); P("sysdir=%s", b); n = GetSystemWindowsDirectoryA(b, sizeof(b)); P("syswindir=%s", b);
    P("sys small r=%u", GetSystemDirectoryA(b, 3));
    i = SHCreateDirectoryExA(NULL, "w2sh\\a", NULL); P("createdir relative=%d", i);
    GetFullPathNameA("w2sh\\a\\b\\c", sizeof(b), b, NULL); i = SHCreateDirectoryExA(NULL, b, NULL); P("createdir deep=%d", i); i = SHCreateDirectoryExA(NULL, b, NULL); P("createdir existing=%d", i);
    RemoveDirectoryA("w2sh\\a\\b\\c"); RemoveDirectoryA("w2sh\\a\\b"); RemoveDirectoryA("w2sh\\a"); RemoveDirectoryA("w2sh");
    {
        SHFILEINFOA fi = {{0}}; DWORD_PTR r = SHGetFileInfoA("x.txt", FILE_ATTRIBUTE_NORMAL, &fi, sizeof(fi), SHGFI_USEFILEATTRIBUTES | SHGFI_DISPLAYNAME | SHGFI_TYPENAME); P("fileinfo r=%d name=%s type=%s", r != 0, fi.szDisplayName, fi.szTypeName);
    }
    return 0;
}
