// System behaviour VN engines depend on: timers, locale/Shift-JIS, file names, registry,
// address space, DLL availability, fonts and text rendering, dialogs, plain GDI.
#include "common.h"
#include <mmsystem.h>
#include <cpuid.h>
#include <cstring>
#include <map>
#include <cmath>

static Result cpuInfo() {
    unsigned a, b, c, d;
    std::string f;
    if (__get_cpuid(1, &a, &b, &c, &d)) {
        if (d & bit_SSE2) f += "sse2 ";
        if (c & bit_SSE3) f += "sse3 ";
        if (c & bit_SSSE3) f += "ssse3 ";
        if (c & bit_SSE4_1) f += "sse4.1 ";
        if (c & bit_SSE4_2) f += "sse4.2 ";
        if (c & bit_AVX) f += "avx ";
    }
    if (__get_cpuid_count(7, 0, &a, &b, &c, &d) && (b & bit_AVX2)) f += "avx2 ";
    char brand[49] = {};
    unsigned* br = (unsigned*)brand;
    for (unsigned i = 0; i < 3; i++) __get_cpuid(0x80000002 + i, &br[i * 4], &br[i * 4 + 1], &br[i * 4 + 2], &br[i * 4 + 3]);
    return res(ST_INFO, "cpu='%s' features: %s", brand, f.c_str());
}

static Result timers() {
    TIMECAPS tc; timeGetDevCaps(&tc, sizeof tc);
    auto avgSleep = [](DWORD ms, int n) { double t = nowMs(); for (int i = 0; i < n; i++) Sleep(ms); return (nowMs() - t) / n; };
    double s1 = avgSleep(1, 40);
    double s0 = avgSleep(0, 2000) * 1000;   // microseconds
    // timeGetTime granularity
    DWORD last = timeGetTime(), steps = 0; double sum = 0; double t = nowMs();
    while (steps < 20 && nowMs() - t < 500) { DWORD v = timeGetTime(); if (v != last) { sum += v - last; last = v; steps++; } }
    double tgt = steps ? sum / steps : -1;
    // GetTickCount vs QPC over 300 ms (clock drift / broken QPC makes engines run fast or slow)
    DWORD tick0 = GetTickCount(); double q0 = nowMs(); Sleep(300); double qd = nowMs() - q0; DWORD td = GetTickCount() - tick0;
    LARGE_INTEGER f; QueryPerformanceFrequency(&f);
    Status st = (s1 > 3.0 || tgt > 2.5 || fabs(qd - td) > 40) ? ST_WARN : ST_PASS;
    return res(st, "Sleep(1)=%.2fms Sleep(0)=%.1fus timeGetTime step=%.2fms periodMin=%u qpcFreq=%lld tick/qpc over 300ms=%lu/%.0f%s",
               s1, s0, tgt, tc.wPeriodMin, (long long)f.QuadPart, td, qd,
               st == ST_WARN ? "  (coarse timers: text speed / frame pacing may stutter)" : "");
}

static Result locale() {
    char name[64] = "";
    GetLocaleInfoA(LOCALE_USER_DEFAULT, LOCALE_SNAME, name, sizeof name);
    UINT acp = GetACP();
    std::string info = fmt("ACP=%u OEMCP=%u user=%04lx(%s) system=%04lx uiLang=%04x sysUiLang=%04x", acp, GetOEMCP(),
                           (unsigned long)GetUserDefaultLCID(), name, (unsigned long)GetSystemDefaultLCID(),
                           GetUserDefaultUILanguage(), GetSystemDefaultUILanguage());
    if (acp == 932) return res(ST_PASS, "%s (Japanese code page)", info.c_str());
    return res(ST_WARN, "%s: not Japanese. Untranslated/older JP VNs need code page 932 (container locale ja_JP.UTF-8) or show garbled text / fail to find files", info.c_str());
}

static Result sjis() {
    const char sj[] = "\x93\xfa\x96\x7b\x8c\xea\x83\x65\x83\x58\x83\x67";   // 日本語テスト
    wchar_t w[32] = {};
    int n = MultiByteToWideChar(932, MB_ERR_INVALID_CHARS, sj, -1, w, 32);
    if (n <= 0 || wcscmp(w, L"日本語テスト")) return res(ST_FAIL, "code page 932 conversion broken (n=%d)", n);
    char back[32] = {};
    WideCharToMultiByte(932, 0, w, -1, back, sizeof back, NULL, NULL);
    if (strcmp(back, sj)) return res(ST_FAIL, "Unicode -> Shift-JIS conversion broken");
    // Half-width katakana and the yen/backslash byte.
    const char hw[] = "\xb6\xc5\x5c";
    n = MultiByteToWideChar(932, 0, hw, -1, w, 32);
    return res(ST_PASS, "Shift-JIS <-> Unicode ok; half-width kana -> U+%04x U+%04x, 0x5c -> U+%04x", w[0], w[1], w[2]);
}

static Result japaneseFiles() {
    wchar_t tmp[MAX_PATH]; GetTempPathW(MAX_PATH, tmp);
    std::wstring dir = std::wstring(tmp) + L"vnprobe_日本";
    CreateDirectoryW(dir.c_str(), NULL);
    std::wstring file = dir + L"\\セーブ.dat";   // セーブ.dat
    HANDLE f = CreateFileW(file.c_str(), GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return res(ST_FAIL, "cannot create a file with a Japanese name (err %lu)", GetLastError());
    DWORD wr; WriteFile(f, "x", 1, &wr, NULL); CloseHandle(f);
    // ANSI API view, as non-Unicode engines see it.
    char pattern[MAX_PATH * 2];
    WideCharToMultiByte(CP_ACP, 0, (dir + L"\\*.dat").c_str(), -1, pattern, sizeof pattern, NULL, NULL);
    WIN32_FIND_DATAA fd; HANDLE h = FindFirstFileA(pattern, &fd);
    std::string ansiName = h != INVALID_HANDLE_VALUE ? fd.cFileName : "(not found)";
    if (h != INVALID_HANDLE_VALUE) FindClose(h);
    bool ansiOk = ansiName.find('?') == std::string::npos && h != INVALID_HANDLE_VALUE;
    char ansiPath[MAX_PATH * 2];
    BOOL lossy = FALSE;
    WideCharToMultiByte(CP_ACP, 0, file.c_str(), -1, ansiPath, sizeof ansiPath, NULL, &lossy);
    HANDLE g = CreateFileA(ansiPath, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
    bool ansiOpen = g != INVALID_HANDLE_VALUE;
    if (ansiOpen) CloseHandle(g);
    // Case-insensitive lookup (engines open archive names in a different case than on disk).
    std::wstring mixed = dir + L"\\CaseTest.DAT";
    f = CreateFileW(mixed.c_str(), GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL); CloseHandle(f);
    g = CreateFileW((dir + L"\\casetest.dat").c_str(), GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
    bool caseOk = g != INVALID_HANDLE_VALUE;
    if (caseOk) CloseHandle(g);
    DeleteFileW(file.c_str()); DeleteFileW(mixed.c_str()); RemoveDirectoryW(dir.c_str());
    // Can the game write next to its exe (save files)?
    std::wstring probe = exeDir() + L"\\vnprobe_write.tmp";
    f = CreateFileW(probe.c_str(), GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    bool exeWritable = f != INVALID_HANDLE_VALUE;
    if (exeWritable) { CloseHandle(f); DeleteFileW(probe.c_str()); }
    Status st = !caseOk ? ST_FAIL : (!ansiOk || !ansiOpen || !exeWritable) ? ST_WARN : ST_PASS;
    return res(st, "unicode name ok; ANSI listing='%s'%s; ANSI open=%s; case-insensitive=%s; exe dir writable=%s",
               ansiName.c_str(), ansiOk ? "" : " (lossy: needs ACP 932)", ansiOpen ? "ok" : "fails",
               caseOk ? "yes" : "NO", exeWritable ? "yes" : "no");
}

static Result registry() {
    HKEY k;
    if (RegCreateKeyExW(HKEY_CURRENT_USER, L"Software\\VNprobe\\設定", 0, NULL, 0, KEY_ALL_ACCESS, NULL, &k, NULL))
        return res(ST_FAIL, "cannot create registry key");
    const wchar_t val[] = L"音量=80";
    RegSetValueExW(k, L"名前", 0, REG_SZ, (const BYTE*)val, sizeof val);
    DWORD dw = 1234; RegSetValueExA(k, "Volume", 0, REG_DWORD, (const BYTE*)&dw, 4);
    wchar_t out[64] = {}; DWORD size = sizeof out, type;
    LONG r1 = RegQueryValueExW(k, L"名前", NULL, &type, (BYTE*)out, &size);
    DWORD got = 0; size = 4; LONG r2 = RegQueryValueExA(k, "Volume", NULL, &type, (BYTE*)&got, &size);
    RegCloseKey(k);
    RegDeleteKeyW(HKEY_CURRENT_USER, L"Software\\VNprobe\\設定");
    RegDeleteKeyW(HKEY_CURRENT_USER, L"Software\\VNprobe");
    if (r1 || r2 || wcscmp(out, val) || got != 1234) return res(ST_FAIL, "registry read-back mismatch");
    return res(ST_PASS, "HKCU read/write with Japanese names ok");
}

static Result addressSpace() {
    MEMORYSTATUSEX ms = {sizeof ms}; GlobalMemoryStatusEx(&ms);
    std::vector<void*> blocks; SIZE_T total = 0, largest = 0;
    for (SIZE_T size = (SIZE_T)1 << 30; size >= (16u << 20);) {
        if (sizeof(void*) == 8 && total >= ((SIZE_T)8 << 30)) break;   // 64-bit: plenty, stop at 8 GB
        void* p = VirtualAlloc(NULL, size, MEM_RESERVE, PAGE_NOACCESS);
        if (p) { blocks.push_back(p); total += size; if (size > largest) largest = size; }
        else size /= 2;
    }
    for (void* p : blocks) VirtualFree(p, 0, MEM_RELEASE);
    // Committed allocation that big VNs make for CG caches.
    void* big = VirtualAlloc(NULL, 256u << 20, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    bool bigOk = big != NULL;
    if (big) { memset(big, 1, 256u << 20); VirtualFree(big, 0, MEM_RELEASE); }
    Status st = total < (1200u << 20) || !bigOk ? ST_WARN : ST_PASS;
    return res(st, "%d-bit address space: virtual=%lluMB, reservable now=%uMB, largest block=%uMB, 256MB commit+touch=%s",
               (int)sizeof(void*) * 8, ms.ullTotalVirtual >> 20, (unsigned)(total >> 20), (unsigned)(largest >> 20), bigOk ? "ok" : "FAILED");
}

static Result dlls() {
    // DLLs that VN executables import directly. A missing one = the game does not start.
    static const char* list[] = {
        "d3d9.dll", "d3d8.dll", "ddraw.dll", "d3d11.dll", "dxgi.dll", "opengl32.dll", "d3dx9_43.dll", "d3dx9_42.dll",
        "d3dx9_41.dll", "d3dx9_40.dll", "d3dx9_39.dll", "d3dx9_36.dll", "d3dx9_30.dll", "d3dx9_24.dll", "d3dcompiler_43.dll",
        "d3dcompiler_47.dll", "d3drm.dll", "dinput.dll", "dinput8.dll", "xinput1_3.dll", "xinput9_1_0.dll",
        "dsound.dll", "xaudio2_7.dll", "xaudio2_8.dll", "xaudio2_9.dll", "dmusic.dll", "dmime.dll", "dswave.dll",
        "winmm.dll", "msacm32.dll", "quartz.dll", "qasf.dll", "qedit.dll", "qcap.dll", "devenum.dll", "amstream.dll",
        "wmvcore.dll", "wmp.dll", "mf.dll", "mfplat.dll", "mfreadwrite.dll", "mfplay.dll", "evr.dll", "msdmo.dll",
        "avifil32.dll", "msvfw32.dll", "iccvid.dll", "msvidc32.dll", "ir50_32.dll", "msrle32.dll", "l3codeca.acm",
        "imaadp32.acm", "msadp32.acm", "msgsm32.acm", "atl.dll", "atl100.dll", "gdiplus.dll", "msimg32.dll",
        "usp10.dll", "imm32.dll", "comctl32.dll", "riched20.dll", "msxml3.dll", "msxml6.dll", "jscript.dll",
        "vbscript.dll", "scrrun.dll", "wininet.dll", "winhttp.dll", "msvcr71.dll", "msvcp71.dll", "msvcr80.dll",
        "msvcr90.dll", "msvcp90.dll", "msvcr100.dll", "msvcp100.dll", "msvcr110.dll", "msvcr120.dll", "msvcp120.dll",
        "msvcp140.dll", "vcruntime140.dll", "ucrtbase.dll", "mfc42.dll", "mfc42u.dll", "mfc140u.dll",
        "msvbvm60.dll", "vb6jp.dll", "d3dx10_43.dll", "d3dx11_43.dll", "dwrite.dll", "d2d1.dll", "windowscodecs.dll",
        "bink2w32.dll", "binkw32.dll", "steam_api.dll", NULL};
    std::string missing;
    int ok = 0, n = 0;
    UINT old = SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOOPENFILEERRORBOX);
    for (const char** d = list; *d; d++) {
        n++;
        HMODULE h = LoadLibraryExA(*d, NULL, 0);
        if (h) { ok++; FreeLibrary(h); } else missing += fmt("%s(%lu) ", *d, GetLastError());
    }
    SetErrorMode(old);
    // bink/steam_api ship with games; msvbvm60/vb6jp/mfc are redistributables Wine does not always provide.
    return res(missing.empty() ? ST_PASS : ST_INFO, "%d/%d load. missing: %s", ok, n, missing.empty() ? "none" : missing.c_str());
}

// ---- fonts ----
static int CALLBACK famProc(const LOGFONTW* lf, const TEXTMETRICW*, DWORD, LPARAM p) {
    auto* m = (std::map<std::wstring, int>*)p;
    (*m)[lf->lfFaceName]++;
    return 1;
}

static Result fontsJapanese() {
    HDC dc = CreateCompatibleDC(NULL);
    LOGFONTW lf = {}; lf.lfCharSet = SHIFTJIS_CHARSET;
    std::map<std::wstring, int> fams;
    EnumFontFamiliesExW(dc, &lf, famProc, (LPARAM)&fams, 0);
    std::string names;
    int shown = 0;
    for (auto& f : fams) { if (f.first[0] == L'@') continue; if (shown++ < 30) names += utf8(f.first) + ", "; }
    DeleteDC(dc);
    if (fams.empty()) return res(ST_FAIL, "no font reports SHIFTJIS_CHARSET: Japanese text will be boxes or invisible");
    return res(ST_PASS, "%d Japanese-charset families: %s%s", (int)fams.size(), names.c_str(), shown > 30 ? "..." : "");
}

static Result fontsFaces() {
    // Faces VNs ask for by name. Engines lay text out on a fixed grid assuming MS Gothic's
    // metrics (monospaced, half-width = half of full-width).
    static const wchar_t* faces[] = {L"MS Gothic", L"ＭＳ ゴシック", L"MS PGothic",
        L"ＭＳ Ｐゴシック", L"MS Mincho", L"ＭＳ 明朝", L"MS PMincho",
        L"MS UI Gothic", L"Meiryo", L"メイリオ", L"Yu Gothic", L"Arial", L"Tahoma", L"MS Shell Dlg", NULL};
    HDC dc = CreateCompatibleDC(NULL);
    std::string out; bool anyMissing = false, gothicBad = false;
    for (const wchar_t** f = faces; *f; f++) {
        HFONT font = CreateFontW(-16, 0, 0, 0, FW_NORMAL, 0, 0, 0, DEFAULT_CHARSET, 0, 0, 0, 0, *f);
        HGDIOBJ old = SelectObject(dc, font);
        wchar_t got[LF_FACESIZE] = {}; GetTextFaceW(dc, LF_FACESIZE, got);
        TEXTMETRICW tm; GetTextMetricsW(dc, &tm);
        SIZE a, j; GetTextExtentPoint32W(dc, L"A", 1, &a); GetTextExtentPoint32W(dc, L"あ", 1, &j);
        WORD idx[2]; GetGlyphIndicesW(dc, L"あ漢", 2, idx, GGI_MARK_NONEXISTING_GLYPHS);
        bool glyphs = idx[0] != 0xffff && idx[1] != 0xffff;
        anyMissing |= !glyphs;
        if (!wcscmp(*f, L"MS Gothic") && (a.cx * 2 != j.cx)) gothicBad = true;
        out += fmt("\n        %-12s -> '%s' h=%ld asc=%ld avgW=%ld A=%ld あ=%ld jp=%s", utf8(*f).c_str(), utf8(got).c_str(),
                   tm.tmHeight, tm.tmAscent, tm.tmAveCharWidth, a.cx, j.cx, glyphs ? "yes" : "NO");
        SelectObject(dc, old); DeleteObject(font);
    }
    DeleteDC(dc);
    Status st = gothicBad || anyMissing ? ST_WARN : ST_PASS;
    return res(st, "%s%s%s", gothicBad ? "MS Gothic substitute is not 1:2 monospaced (fixed-grid text may overlap). " : "",
               anyMissing ? "Some faces lack Japanese glyphs. " : "", out.c_str());
}

static int countInk(const BYTE* bits, int n, int* levels) {
    int ink = 0; bool seen[256] = {};
    for (int i = 0; i < n; i++) { int v = bits[i * 4 + 1]; if (v > 16) ink++; seen[v] = true; }
    *levels = 0; for (bool s : seen) *levels += s;
    return ink;
}

static Result textRender() {
    // GetGlyphOutline (most engines render their own text from GDI glyph bitmaps) and TextOut.
    HDC dc = CreateCompatibleDC(NULL);
    HFONT font = CreateFontW(-24, 0, 0, 0, FW_NORMAL, 0, 0, 0, SHIFTJIS_CHARSET, 0, 0, ANTIALIASED_QUALITY, FIXED_PITCH, L"MS Gothic");
    SelectObject(dc, font);
    MAT2 m = {{0, 1}, {0, 0}, {0, 0}, {0, 1}};
    GLYPHMETRICS gm;
    std::string glyphs;
    bool ok = true;
    for (wchar_t ch : {L'A', L'あ', L'漢', L'「'}) {
        DWORD size = GetGlyphOutlineW(dc, ch, GGO_GRAY8_BITMAP, &gm, 0, NULL, &m);
        int ink = 0;
        if (size != GDI_ERROR && size > 0) {
            std::vector<BYTE> buf(size);
            GetGlyphOutlineW(dc, ch, GGO_GRAY8_BITMAP, &gm, size, buf.data(), &m);
            for (BYTE b : buf) if (b) ink++;
        }
        if (size == GDI_ERROR || ink == 0) ok = false;
        glyphs += fmt("U+%04x:%s(%ux%u ink=%d) ", ch, size == GDI_ERROR ? "ERR" : "ok", gm.gmBlackBoxX, gm.gmBlackBoxY, ink);
    }
    // TextOut into a 32-bpp DIB, anti-aliased.
    BITMAPINFO bi = {}; bi.bmiHeader.biSize = sizeof bi.bmiHeader; bi.bmiHeader.biWidth = 96; bi.bmiHeader.biHeight = -32;
    bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    void* bits; HBITMAP bmp = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, &bits, NULL, 0);
    SelectObject(dc, bmp);
    memset(bits, 0, 96 * 32 * 4);
    SetTextColor(dc, RGB(255, 255, 255)); SetBkMode(dc, TRANSPARENT);
    TextOutW(dc, 2, 2, L"あ漢A", 3);
    GdiFlush();
    int levels; int ink = countInk((BYTE*)bits, 96 * 32, &levels);
    DeleteDC(dc); DeleteObject(bmp); DeleteObject(font);
    Status st = !ok || ink == 0 ? ST_FAIL : levels < 4 ? ST_WARN : ST_PASS;
    return res(st, "GetGlyphOutline %s| TextOut ink=%d px, %d grey levels%s", glyphs.c_str(), ink, levels,
               levels < 4 ? " (no anti-aliasing)" : "");
}

static Result privateFonts() {
    // Engines ship fonts inside their archives and load them with AddFontMemResourceEx/AddFontResourceEx.
    wchar_t win[MAX_PATH]; GetWindowsDirectoryW(win, MAX_PATH);
    std::wstring dir = std::wstring(win) + L"\\Fonts\\";
    WIN32_FIND_DATAW fd; HANDLE h = FindFirstFileW((dir + L"*.tt*").c_str(), &fd);
    if (h == INVALID_HANDLE_VALUE) return res(ST_INFO, "no TTF in %s to test with", utf8(dir).c_str());
    std::wstring src = dir + fd.cFileName; FindClose(h);
    std::vector<BYTE> data;
    if (!readFile(src, data)) return res(ST_INFO, "cannot read %s", utf8(src).c_str());
    DWORD count = 0;
    HANDLE mem = AddFontMemResourceEx(data.data(), (DWORD)data.size(), NULL, &count);
    wchar_t tmp[MAX_PATH]; GetTempPathW(MAX_PATH, tmp);
    std::wstring copy = std::wstring(tmp) + L"vnprobe_font.ttf";
    CopyFileW(src.c_str(), copy.c_str(), FALSE);
    int added = AddFontResourceExW(copy.c_str(), FR_PRIVATE, NULL);
    if (added) RemoveFontResourceExW(copy.c_str(), FR_PRIVATE, NULL);
    if (mem) RemoveFontMemResourceEx(mem);
    DeleteFileW(copy.c_str());
    Status st = mem && added ? ST_PASS : ST_FAIL;
    return res(st, "with %s: AddFontMemResourceEx=%s(%lu faces) AddFontResourceEx(FR_PRIVATE)=%d", utf8(fd.cFileName).c_str(),
               mem ? "ok" : "FAILED", count, added);
}

// ---- dialog ----
static INT_PTR CALLBACK dlgProc(HWND, UINT, WPARAM, LPARAM) { return FALSE; }

static void put(std::vector<BYTE>& v, const void* p, size_t n) { v.insert(v.end(), (const BYTE*)p, (const BYTE*)p + n); }
static void putW(std::vector<BYTE>& v, WORD w) { put(v, &w, 2); }
static void putS(std::vector<BYTE>& v, const wchar_t* s) { put(v, s, (wcslen(s) + 1) * 2); }
static void align4(std::vector<BYTE>& v) { while (v.size() % 4) v.push_back(0); }

static std::string dialogWith(const wchar_t* face, WORD points) {
    std::vector<BYTE> t;
    DLGTEMPLATE d = {}; d.style = DS_SETFONT | WS_POPUP | WS_CAPTION; d.cdit = 1; d.cx = 200; d.cy = 100;
    put(t, &d, sizeof d); putW(t, 0); putW(t, 0); putS(t, L"probe"); putW(t, points); putS(t, face);
    align4(t);
    DLGITEMTEMPLATE it = {}; it.style = WS_CHILD | WS_VISIBLE; it.cx = 100; it.cy = 20; it.id = 1;
    put(t, &it, sizeof it); putW(t, 0xffff); putW(t, 0x0082); putS(t, L"設定 Settings"); putW(t, 0);
    HWND dlg = CreateDialogIndirectParamW(GetModuleHandleW(NULL), (LPCDLGTEMPLATEW)t.data(), NULL, dlgProc, 0);
    if (!dlg) return fmt("%s %u: CreateDialog failed (%lu)", utf8(face).c_str(), points, GetLastError());
    RECT r = {0, 0, 100, 100}; MapDialogRect(dlg, &r);
    HFONT f = (HFONT)SendMessageW(dlg, WM_GETFONT, 0, 0);
    LOGFONTW lf = {}; if (f) GetObjectW(f, sizeof lf, &lf);
    DestroyWindow(dlg);
    return fmt("'%s' %upt -> font '%s' h=%ld, 100x100 DLU = %ldx%ld px", utf8(face).c_str(), points, utf8(lf.lfFaceName).c_str(),
               lf.lfHeight, r.right, r.bottom);
}

static Result dialogs() {
    LONG base = GetDialogBaseUnits();
    std::string a = dialogWith(L"MS Shell Dlg", 8), b = dialogWith(L"MS UI Gothic", 9), c = dialogWith(L"ＭＳ ゴシック", 9);
    // Windows at 96 dpi: MS Shell Dlg 8 -> ~150x163 px, MS UI Gothic 9 -> ~150x150 px.
    int x = 0, y = 0;
    size_t at = a.find("DLU = ");
    if (at != std::string::npos) sscanf(a.c_str() + at + 6, "%dx%d", &x, &y);
    Status st = (x > 185 || y > 200) ? ST_WARN : ST_PASS;
    return res(st, "base units %dx%d%s\n        %s\n        %s\n        %s", LOWORD(base), HIWORD(base),
               st == ST_WARN ? "  (dialogs bigger than on Windows: settings pages get cut off)" : "", a.c_str(), b.c_str(), c.c_str());
}

// ---- GDI on a window ----
static Result gdiWindow() {
    HWND h = makeWindow("VNprobe GDI", 320, 240);
    HDC dc = GetDC(h);
    HBRUSH br = CreateSolidBrush(RGB(EXP_R, EXP_G, EXP_B));
    RECT rc = {0, 0, 320, 240}; FillRect(dc, &rc, br); DeleteObject(br);
    COLORREF c = GetPixel(dc, 160, 120);
    ReleaseDC(h, dc);
    GdiFlush(); pump(150);
    int r = GetRValue(c), g = GetGValue(c), b = GetBValue(c);
    std::string scr = screenInfo(h);
    int sr, sg, sb; screenPixel(h, sr, sg, sb);
    closeWindow(h);
    if (!colorOk(r, g, b)) return res(ST_FAIL, "window DC read %s after FillRect", rgbStr(r, g, b).c_str());
    // If the screen readback does not match here, later "screen=" values are not meaningful.
    return res(colorOk(sr, sg, sb) ? ST_PASS : ST_INFO, "window DC ok; %s%s", scr.c_str(),
               colorOk(sr, sg, sb) ? "" : " (screen readback does not see windows: ignore screen= values below)");
}

static Result gdiBlend() {
    HDC dc = CreateCompatibleDC(NULL);
    BITMAPINFO bi = {}; bi.bmiHeader.biSize = sizeof bi.bmiHeader; bi.bmiHeader.biWidth = 8; bi.bmiHeader.biHeight = 8;
    bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    DWORD *dst, *src;
    HBITMAP bd = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, (void**)&dst, NULL, 0);
    HBITMAP bs = CreateDIBSection(dc, &bi, DIB_RGB_COLORS, (void**)&src, NULL, 0);
    for (int i = 0; i < 64; i++) { dst[i] = (EXP_R << 16) | (EXP_G << 8) | EXP_B; src[i] = 0x80808080; }   // white, alpha 128, premultiplied
    HDC sdc = CreateCompatibleDC(NULL);
    SelectObject(dc, bd); SelectObject(sdc, bs);
    BLENDFUNCTION bf = {AC_SRC_OVER, 0, 255, AC_SRC_ALPHA};
    BOOL ok = AlphaBlend(dc, 0, 0, 8, 8, sdc, 0, 0, 8, 8, bf);
    GdiFlush();
    int r = (dst[27] >> 16) & 255, g = (dst[27] >> 8) & 255, b = dst[27] & 255;
    // StretchBlt HALFTONE (window scaling in many engines)
    SetStretchBltMode(dc, HALFTONE);
    BOOL ok2 = StretchBlt(dc, 0, 0, 8, 8, sdc, 0, 0, 4, 4, SRCCOPY);
    DeleteDC(dc); DeleteDC(sdc); DeleteObject(bd); DeleteObject(bs);
    int er = 128 + EXP_R * 127 / 255, eg = 128 + EXP_G * 127 / 255, eb = 128 + EXP_B * 127 / 255;
    bool good = ok && abs(r - er) < 6 && abs(g - eg) < 6 && abs(b - eb) < 6;
    return res(good && ok2 ? ST_PASS : ST_FAIL, "AlphaBlend=%d -> %s (expect %s), StretchBlt HALFTONE=%d", ok, rgbStr(r, g, b).c_str(),
               rgbStr(er, eg, eb).c_str(), ok2);
}

static Result layered() {
    // Splash screens, launchers and some engines' text windows use layered windows.
    HWND h = CreateWindowExA(WS_EX_LAYERED | WS_EX_TOPMOST, "VNprobeWnd", "layered", WS_POPUP, 40, 40, 200, 150, NULL, NULL, GetModuleHandleW(NULL), NULL);
    BOOL a = SetLayeredWindowAttributes(h, 0, 160, LWA_ALPHA);
    ShowWindow(h, SW_SHOWNOACTIVATE); pump(100);
    HWND u = CreateWindowExA(WS_EX_LAYERED | WS_EX_TOPMOST, "VNprobeWnd", "ulw", WS_POPUP, 60, 60, 200, 150, NULL, NULL, GetModuleHandleW(NULL), NULL);
    HDC sdc = GetDC(NULL), mdc = CreateCompatibleDC(sdc);
    BITMAPINFO bi = {}; bi.bmiHeader.biSize = sizeof bi.bmiHeader; bi.bmiHeader.biWidth = 200; bi.bmiHeader.biHeight = 150;
    bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32;
    DWORD* px; HBITMAP bmp = CreateDIBSection(mdc, &bi, DIB_RGB_COLORS, (void**)&px, NULL, 0);
    for (int i = 0; i < 200 * 150; i++) px[i] = 0xff000000 | (EXP_R << 16) | (EXP_G << 8) | EXP_B;
    SelectObject(mdc, bmp);
    POINT ps = {60, 60}, src = {0, 0}; SIZE sz = {200, 150};
    BLENDFUNCTION bf = {AC_SRC_OVER, 0, 255, AC_SRC_ALPHA};
    BOOL b = UpdateLayeredWindow(u, sdc, &ps, &sz, mdc, &src, 0, &bf, ULW_ALPHA);
    ShowWindow(u, SW_SHOWNOACTIVATE); pump(150);
    std::string scr = screenInfo(u);
    DeleteDC(mdc); ReleaseDC(NULL, sdc); DeleteObject(bmp);
    DestroyWindow(h); DestroyWindow(u); pump(20);
    return res(a && b ? ST_PASS : ST_FAIL, "SetLayeredWindowAttributes=%d UpdateLayeredWindow=%d %s", a, b, scr.c_str());
}

void registerSystemTests() {
    addTest("sys.cpu", NULL, 5000, cpuInfo);
    addTest("sys.timers", "text speed, frame pacing, animation timing", 10000, timers);
    addTest("sys.locale", "every non-Unicode Japanese VN", 5000, locale);
    addTest("sys.shiftjis", "Shift-JIS scripts/archives", 5000, sjis);
    addTest("sys.files", "save files, archive names", 10000, japaneseFiles);
    addTest("sys.registry", "settings stored in HKCU", 5000, registry);
    addTest("sys.memory", "large CG caches", 15000, addressSpace);
    addTest("sys.dlls", "game imports", 30000, dlls);
    addTest("fonts.japanese", "all Japanese text", 10000, fontsJapanese);
    addTest("fonts.faces", "fixed-grid text layout", 10000, fontsFaces);
    addTest("fonts.text_render", "engines rendering glyphs via GDI", 10000, textRender);
    addTest("fonts.private", "fonts loaded from game archives", 10000, privateFonts);
    addTest("dialog.units", "config/settings dialogs (Grisaia)", 10000, dialogs);
    addTest("gdi.window", "GDI engines (CatSystem2, older engines)", 10000, gdiWindow);
    addTest("gdi.blend", "GDI compositing", 5000, gdiBlend);
    addTest("gdi.layered", "launchers, splash screens", 10000, layered);
}
