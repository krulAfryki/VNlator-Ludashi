#include "w2.h"
/* System keys that launchers and installers look at to decide what is installed. */
static void show(const char *path, const char *val)
{
    HKEY k; BYTE b[260] = {0}; DWORD n = sizeof(b) - 1, t = 0; LONG r;
    r = RegOpenKeyExA(HKEY_LOCAL_MACHINE, path, 0, KEY_READ, &k);
    if (r) { P("%s [%s]: nokey %ld", path, val, r); return; }
    r = RegQueryValueExA(k, val, NULL, &t, b, &n);
    if (r) P("%s [%s]: novalue %ld", path, val, r);
    else if (t == REG_DWORD) P("%s [%s]: dword %lu", path, val, *(DWORD *)b);
    else P("%s [%s]: type %lu %s", path, val, t, b);
    RegCloseKey(k);
}

int main(void)
{
    static const char *v[][2] = {
        { "SOFTWARE\\Microsoft\\DirectX", "Version" }, { "SOFTWARE\\Microsoft\\DirectX", "InstalledVersion" },
        { "SOFTWARE\\Microsoft\\Windows\\CurrentVersion", "ProgramFilesDir" }, { "SOFTWARE\\Microsoft\\Windows\\CurrentVersion", "CommonFilesDir" }, { "SOFTWARE\\Microsoft\\Windows\\CurrentVersion", "ProgramFilesDir (x86)" }, { "SOFTWARE\\Microsoft\\Windows\\CurrentVersion", "DevicePath" }, { "SOFTWARE\\Microsoft\\Windows\\CurrentVersion", "MediaPath" },
        { "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "CurrentVersion" }, { "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "CSDVersion" }, { "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "CurrentBuildNumber" }, { "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "SystemRoot" },
        { "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall", "" }, { "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\wmplayer.exe", "" },
        { "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\FontSubstitutes", "MS Shell Dlg" }, { "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\FontSubstitutes", "MS Shell Dlg 2" },
        { "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\Fonts", "MS Gothic & MS UI Gothic & MS PGothic (TrueType)" },
        { "SOFTWARE\\Microsoft\\Internet Explorer", "Version" }, { "SOFTWARE\\Microsoft\\Internet Explorer", "svcVersion" },
        { "SOFTWARE\\Microsoft\\MediaPlayer\\PlayerUpgrade", "PlayerVersion" },
        { "SOFTWARE\\Microsoft\\.NETFramework", "InstallRoot" }, { "SOFTWARE\\Microsoft\\NET Framework Setup\\NDP\\v4\\Full", "Release" }, { "SOFTWARE\\Microsoft\\NET Framework Setup\\NDP\\v3.5", "Install" }, { "SOFTWARE\\Microsoft\\NET Framework Setup\\NDP\\v2.0.50727", "Install" },
        { "SYSTEM\\CurrentControlSet\\Control\\Nls\\CodePage", "ACP" }, { "SYSTEM\\CurrentControlSet\\Control\\Nls\\CodePage", "OEMCP" }, { "SYSTEM\\CurrentControlSet\\Control\\Nls\\Language", "InstallLanguage" },
        { "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "~MHz" }, { "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "VendorIdentifier" },
        { "SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Environment", "ComSpec" },
    };
    static const char *clsid[] = { "{e436ebb3-524f-11ce-9f53-0020af0ba770}", "{6BF52A52-394A-11d3-B153-00C04F79FAA6}", "{D7B70EE0-4340-11CF-B063-0020AFC2CD35}", "{47d4d946-62e8-11cf-93bc-444553540000}" };
    static const char *ext[] = { ".txt", ".mpg", ".wmv", ".avi", ".mp3", ".url", ".htm", ".pdf", ".ini", ".bat" };
    char p[200]; int i;
    for (i = 0; i < (int)(sizeof(v) / sizeof(v[0])); i++) show(v[i][0], v[i][1]);
    for (i = 0; i < 4; i++) { HKEY k; sprintf(p, "CLSID\\%s\\InprocServer32", clsid[i]); P("clsid %d present=%d", i, !RegOpenKeyExA(HKEY_CLASSES_ROOT, p, 0, KEY_READ, &k)); }
    for (i = 0; i < 10; i++) { char b[128] = ""; LONG n = sizeof(b); LONG r = RegQueryValueA(HKEY_CLASSES_ROOT, ext[i], b, &n); P("ext %s r=%ld progid=%s", ext[i], r, r ? "" : b); }
    return 0;
}
