/* What launchers and patch installers ask before they start: time zone, date, drives, memory,
 * display, adapter, CPU, user, printers, rights. Compare a Japanese Windows with the lab/phone. */
#define _WIN32_WINNT 0x0600
#include <stdio.h>
#include <time.h>
#include <windows.h>
#include <shlobj.h>
#include <d3d9.h>

#define P(...) do { printf(__VA_ARGS__); printf("\n"); fflush(stdout); } while (0)

static void w(const char *l, const WCHAR *s)
{
    char b[600] = ""; WideCharToMultiByte(CP_UTF8, 0, s, -1, b, sizeof(b), NULL, NULL); P("%s=%s", l, b);
}

int main(void)
{
    TIME_ZONE_INFORMATION tz; DYNAMIC_TIME_ZONE_INFORMATION dz; SYSTEMTIME st, ut; WCHAR s[300]; DWORD n, i, mode;
    TIME_ZONE_INFORMATION *z = &tz; struct tm *tm; time_t t;
    memset(&tz, 0, sizeof(tz));
    mode = GetTimeZoneInformation(z); P("tz mode=%lu bias=%ld", mode, z->Bias); w("tz std", z->StandardName); w("tz dlt", z->DaylightName);
    if (GetDynamicTimeZoneInformation(&dz) != TIME_ZONE_ID_INVALID) w("tz key", dz.TimeZoneKeyName);
    GetLocalTime(&st); GetSystemTime(&ut); P("local-utc hours=%d", (st.wHour - ut.wHour + 24) % 24);
    t = 0; tm = localtime(&t); P("crt localtime(0) hour=%d", tm ? tm->tm_hour : -1);
    st.wYear = 2004; st.wMonth = 2; st.wDay = 9; st.wHour = 13; st.wMinute = 5; st.wSecond = 0;
    GetDateFormatW(LOCALE_USER_DEFAULT, DATE_SHORTDATE, &st, NULL, s, 300); w("shortdate", s);
    GetDateFormatW(LOCALE_USER_DEFAULT, DATE_LONGDATE, &st, NULL, s, 300); w("longdate", s);
    GetTimeFormatW(LOCALE_USER_DEFAULT, 0, &st, NULL, s, 300); w("time", s);
    P("lcid user=%04lx system=%04lx ui=%04x acp=%u oem=%u", GetUserDefaultLCID(), GetSystemDefaultLCID(), GetUserDefaultUILanguage(), GetACP(), GetOEMCP());

    for (i = 0; i < 26; i++) {
        char root[4] = "A:\\"; UINT type; DWORD serial = 0, flags = 0, spc, bps, fc, tc; char name[100] = "", fs[20] = "";
        ULARGE_INTEGER fa = {0}, tot = {0}, fr = {0};
        root[0] += i; type = GetDriveTypeA(root); if (type == DRIVE_NO_ROOT_DIR) continue;
        GetVolumeInformationA(root, name, sizeof(name), &serial, NULL, &flags, fs, sizeof(fs));
        GetDiskFreeSpaceExA(root, &fa, &tot, &fr);
        spc = bps = fc = tc = 0; GetDiskFreeSpaceA(root, &spc, &bps, &fc, &tc);
        P("drive %c type=%u fs=%s serial=%s label=%s exfreeGB=%lu totalGB=%lu; old freeMB=%lu totalMB=%lu", 'A' + i, type, fs, serial ? "set" : "0",
          name, (unsigned long)(fa.QuadPart >> 30), (unsigned long)(tot.QuadPart >> 30),
          (unsigned long)(((ULONGLONG)spc * bps * fc) >> 20), (unsigned long)(((ULONGLONG)spc * bps * tc) >> 20));
    }
    { MEMORYSTATUS ms; MEMORYSTATUSEX mx; mx.dwLength = sizeof(mx); GlobalMemoryStatus(&ms); GlobalMemoryStatusEx(&mx);
      P("mem old totalMB=%lu availMB=%lu virtMB=%lu load=%lu; ex totalMB=%lu", (unsigned long)(ms.dwTotalPhys >> 20), (unsigned long)(ms.dwAvailPhys >> 20),
        (unsigned long)(ms.dwTotalVirtual >> 20), ms.dwMemoryLoad, (unsigned long)(mx.ullTotalPhys >> 20)); }
    { DEVMODEA dm; dm.dmSize = sizeof(dm); EnumDisplaySettingsA(NULL, ENUM_CURRENT_SETTINGS, &dm);
      P("display %lux%lu %lubpp %luHz", dm.dmPelsWidth, dm.dmPelsHeight, dm.dmBitsPerPel, dm.dmDisplayFrequency);
      for (n = 0, i = 0; EnumDisplaySettingsA(NULL, i, &dm); i++) if (dm.dmBitsPerPel == 16) n++; P("modes=%lu modes16=%lu", i, n);
      HDC dc = GetDC(0); P("devcaps bpp=%d vref=%d dpi=%d horzres=%d", GetDeviceCaps(dc, BITSPIXEL), GetDeviceCaps(dc, VREFRESH), GetDeviceCaps(dc, LOGPIXELSY), GetDeviceCaps(dc, HORZRES)); ReleaseDC(0, dc); }
    { DISPLAY_DEVICEA dd; dd.cb = sizeof(dd); if (EnumDisplayDevicesA(NULL, 0, &dd, 0)) P("adapter=%s", dd.DeviceString); }
    { IDirect3D9 *d = Direct3DCreate9(D3D_SDK_VERSION); D3DADAPTER_IDENTIFIER9 id; D3DCAPS9 c;
      if (d && !IDirect3D9_GetAdapterIdentifier(d, 0, 0, &id)) P("d3d9 vendor=%04lx device=%04lx desc=%s driver=%s", id.VendorId, id.DeviceId, id.Description, id.Driver);
      if (d && !IDirect3D9_GetDeviceCaps(d, 0, D3DDEVTYPE_HAL, &c)) P("d3d9 vs=%lx ps=%lx maxtex=%lu", c.VertexShaderVersion, c.PixelShaderVersion, c.MaxTextureWidth); }
    { static const int f[] = { 0, 2, 3, 6, 10, 12, 13, 17, 23, 28, 36, 39, 40 }; SYSTEM_INFO si; char line[200] = "";
      GetSystemInfo(&si); P("cpus=%lu arch=%u level=%u rev=%04x", si.dwNumberOfProcessors, si.wProcessorArchitecture, si.wProcessorLevel, si.wProcessorRevision);
      for (i = 0; i < sizeof(f) / sizeof(f[0]); i++) sprintf(line + strlen(line), " %d:%d", f[i], IsProcessorFeaturePresent(f[i]) != 0);
      P("features%s", line); }
    { HKEY k; static const char *v[] = { "ProcessorNameString", "VendorIdentifier", "Identifier" };
      if (!RegOpenKeyExA(HKEY_LOCAL_MACHINE, "HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", 0, KEY_READ, &k)) {
          for (i = 0; i < 3; i++) { char b[200] = ""; n = sizeof(b); RegQueryValueExA(k, v[i], 0, 0, (BYTE *)b, &n); P("cpureg %s=%s", v[i], b); }
          DWORD mhz = 0; n = 4; RegQueryValueExA(k, "~MHz", 0, 0, (BYTE *)&mhz, &n); P("cpureg mhz=%lu", mhz); RegCloseKey(k); }
      else P("cpureg nokey"); }
    { n = 300; GetUserNameW(s, &n); w("user", s); n = 300; GetComputerNameW(s, &n); w("computer", s);
      static const int c[] = { CSIDL_PERSONAL, CSIDL_APPDATA, CSIDL_LOCAL_APPDATA, CSIDL_COMMON_APPDATA, CSIDL_DESKTOPDIRECTORY, CSIDL_PROGRAMS, CSIDL_PROGRAM_FILES, CSIDL_MYPICTURES };
      for (i = 0; i < 8; i++) { s[0] = 0; if (SHGetFolderPathW(0, c[i], 0, 0, s) == S_OK) { char l[30]; sprintf(l, "folder %02x", c[i]); w(l, s); } }
      HANDLE h = CreateFileA("C:\\vn-probe.tmp", GENERIC_WRITE, 0, 0, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, 0); P("write C:\\ ok=%d", h != INVALID_HANDLE_VALUE);
      if (h != INVALID_HANDLE_VALUE) { CloseHandle(h); DeleteFileA("C:\\vn-probe.tmp"); }
      P("admin=%d", IsUserAnAdmin()); }
    { DWORD need = 0, ret = 0; char def[200] = ""; n = sizeof(def);
      HMODULE m = LoadLibraryA("winspool.drv");
      BOOL (WINAPI *ep)(DWORD, char *, DWORD, BYTE *, DWORD, DWORD *, DWORD *) = (void *)GetProcAddress(m, "EnumPrintersA");
      BOOL (WINAPI *gd)(char *, DWORD *) = (void *)GetProcAddress(m, "GetDefaultPrinterA");
      if (ep && gd) { ep(2 /* local */, NULL, 1, NULL, 0, &need, &ret); P("printers any=%d default=%d", need > 0, gd(def, &n)); } }
    { OSVERSIONINFOEXW v; BOOL (WINAPI *wow)(HANDLE, BOOL *) = (void *)GetProcAddress(GetModuleHandleA("kernel32"), "IsWow64Process"); BOOL is = 0;
      v.dwOSVersionInfoSize = sizeof(v); GetVersionExW((OSVERSIONINFOW *)&v); if (wow) wow(GetCurrentProcess(), &is);
      P("version %lu.%lu.%lu type=%u wow64=%d", v.dwMajorVersion, v.dwMinorVersion, v.dwBuildNumber, v.wProductType, is); }
    return 0;
}
