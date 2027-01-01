#include "common.h"
#include <cstdio>
#include <cstdarg>
#include <cstring>
#include <objbase.h>
#include <mmsystem.h>

#define PROBE_VERSION "4"
#ifdef _WIN64
#define PROBE_ARCH "x86_64"
#define LOG_NAME "vnprobe64-log.txt"
#else
#define PROBE_ARCH "i386"
#define LOG_NAME "vnprobe-log.txt"
#endif

const Clip CLIPS[] = {
    {"wmv2_wma.wmv",        "WMV8 + WMA2 (ASF) 640x360",          true,  true,  3, true},
    {"mpeg1_mp2.mpg",       "MPEG-1 + MP2 640x360",               true,  true,  3, false},
    {"mpeg2_mp2.mpg",       "MPEG-2 PS + MP2 640x360",            true,  true,  3, false},
    {"h264_aac.mp4",        "H.264 High + AAC (MP4) 1280x720",    true,  true,  3, true},
    {"xvid_mp3.avi",        "MPEG-4 ASP (XVID) + MP3 (AVI)",      true,  true,  3, false},
    {"mjpeg_pcm.avi",       "MJPEG + PCM (AVI)",                  true,  true,  3, false},
    {"cinepak_pcm.avi",     "Cinepak + PCM (AVI) 320x240",        true,  true,  3, false},
    {"msvideo1_adpcm.avi",  "MS Video 1 + IMA ADPCM (AVI) 320x240", true, true, 3, false},
    {"theora_vorbis.ogv",   "Theora + Vorbis (OGG)",              true,  true,  3, false},
    {"h264_1080p.mp4",      "H.264 High 1920x1080 30fps (no audio)", true, false, 3, true},
    {"wmv2_1080p.wmv",      "WMV8 1920x1080 30fps (no audio)",    true,  false, 3, true},
    {"tone.mp3",            "MP3 128k",                           false, true,  3, true},
    {"tone.wma",            "WMA2 (ASF)",                         false, true,  3, true},
    {"tone.ogg",            "Ogg Vorbis",                         false, true,  3, false},
    {"tone_pcm.wav",        "WAV PCM",                            false, true,  3, true},
    {"tone_msadpcm.wav",    "WAV MS ADPCM",                       false, true,  3, true},
    {"tone_imaadpcm.wav",   "WAV IMA ADPCM",                      false, true,  3, true},
};
const int NCLIPS = sizeof(CLIPS) / sizeof(CLIPS[0]);

const Clip& clip(const char* file) {
    for (int i = 0; i < NCLIPS; i++) if (!strcmp(CLIPS[i].file, file)) return CLIPS[i];
    return CLIPS[0];
}

static FILE* g_log;
static CRITICAL_SECTION g_cs;
static std::string g_logPath;

static std::string vfmt(const char* f, va_list ap) {
    char buf[8192];
    vsnprintf(buf, sizeof buf, f, ap);
    return buf;
}
std::string fmt(const char* f, ...) { va_list ap; va_start(ap, f); std::string s = vfmt(f, ap); va_end(ap); return s; }
Result res(Status st, const char* f, ...) { va_list ap; va_start(ap, f); Result r{st, vfmt(f, ap)}; va_end(ap); return r; }
void logf(const char* f, ...) {
    va_list ap; va_start(ap, f); std::string s = vfmt(f, ap); va_end(ap);
    EnterCriticalSection(&g_cs);
    if (g_log) { fputs(s.c_str(), g_log); fputc('\n', g_log); fflush(g_log); }
    fputs(s.c_str(), stdout); fputc('\n', stdout); fflush(stdout);
    LeaveCriticalSection(&g_cs);
}
std::string hrs(long hr) { return fmt("0x%08lx", (unsigned long)hr); }
std::string utf8(const wchar_t* w) {
    if (!w) return "";
    int n = WideCharToMultiByte(CP_UTF8, 0, w, -1, NULL, 0, NULL, NULL);
    std::string s(n > 0 ? n - 1 : 0, '\0');
    if (n > 1) WideCharToMultiByte(CP_UTF8, 0, w, -1, &s[0], n, NULL, NULL);
    return s;
}
std::string utf8(const std::wstring& w) { return utf8(w.c_str()); }

double nowMs() {
    static LARGE_INTEGER f = [] { LARGE_INTEGER x; QueryPerformanceFrequency(&x); return x; }();
    LARGE_INTEGER c; QueryPerformanceCounter(&c);
    return c.QuadPart * 1000.0 / f.QuadPart;
}
void pump(DWORD ms) {
    double end = nowMs() + ms;
    for (;;) {
        MSG m;
        while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageW(&m); }
        double left = end - nowMs();
        if (left <= 0) break;
        MsgWaitForMultipleObjects(0, NULL, FALSE, left > 10 ? 10 : (DWORD)left + 1, QS_ALLINPUT);
    }
}
bool pumpUntil(const std::function<bool()>& cond, DWORD timeoutMs) {
    double end = nowMs() + timeoutMs;
    while (!cond()) {
        if (nowMs() >= end) return false;
        pump(5);
    }
    return true;
}

static LRESULT CALLBACK wndProc(HWND h, UINT msg, WPARAM w, LPARAM l) {
    if (msg == WM_CLOSE) return 0;   // tests close their own windows
    return DefWindowProcW(h, msg, w, l);
}
static void registerClass() {
    WNDCLASSW wc = {};
    wc.lpfnWndProc = wndProc;
    wc.hInstance = GetModuleHandleW(NULL);
    wc.hCursor = LoadCursor(NULL, IDC_ARROW);
    wc.hbrBackground = (HBRUSH)GetStockObject(DKGRAY_BRUSH);
    wc.lpszClassName = L"VNprobeWnd";
    RegisterClassW(&wc);
}
HWND makeWindow(const char* title, int w, int h) {
    RECT rc = {0, 0, w, h};
    DWORD style = WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_CLIPCHILDREN;
    AdjustWindowRect(&rc, style, FALSE);
    HWND hwnd = CreateWindowA("VNprobeWnd", title, style, 20, 20, rc.right - rc.left, rc.bottom - rc.top,
                              NULL, NULL, GetModuleHandleW(NULL), NULL);
    ShowWindow(hwnd, SW_SHOW);
    UpdateWindow(hwnd);
    SetForegroundWindow(hwnd);
    pump(60);
    return hwnd;
}
void closeWindow(HWND h) { if (h) { DestroyWindow(h); pump(10); } }

std::wstring exeDir() {
    wchar_t p[MAX_PATH]; GetModuleFileNameW(NULL, p, MAX_PATH);
    std::wstring s = p;
    return s.substr(0, s.find_last_of(L"\\/"));
}
std::wstring mediaPath(const char* name) {
    std::wstring n; for (const char* c = name; *c; c++) n += (wchar_t)*c;
    return exeDir() + L"\\media\\" + n;
}
bool fileExists(const std::wstring& p) { return GetFileAttributesW(p.c_str()) != INVALID_FILE_ATTRIBUTES; }
bool readFile(const std::wstring& p, std::vector<BYTE>& out) {
    HANDLE f = CreateFileW(p.c_str(), GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
    if (f == INVALID_HANDLE_VALUE) return false;
    DWORD size = GetFileSize(f, NULL), got = 0;
    out.resize(size);
    BOOL ok = ReadFile(f, out.data(), size, &got, NULL);
    CloseHandle(f);
    return ok && got == size;
}

bool colorOk(int r, int g, int b) { return abs(r - EXP_R) <= 45 && abs(g - EXP_G) <= 45 && abs(b - EXP_B) <= 45; }
const char* judgeColor(int r, int g, int b) {
    if (r < 0) return "unread";
    if (colorOk(r, g, b)) return "ok";
    if (r < 24 && g < 24 && b < 24) return "black";
    if (r > 230 && g > 230 && b > 230) return "white";
    if (colorOk(b, g, r)) return "R/B swapped";
    return "wrong";
}
std::string rgbStr(int r, int g, int b) { return r < 0 ? std::string("none") : fmt("%02x%02x%02x", r & 255, g & 255, b & 255); }
bool screenPixel(HWND h, int& r, int& g, int& b) {
    RECT rc; GetClientRect(h, &rc);
    POINT pt = {rc.right / 2, rc.bottom / 2};
    ClientToScreen(h, &pt);
    HDC dc = GetDC(NULL);
    COLORREF c = GetPixel(dc, pt.x, pt.y);
    ReleaseDC(NULL, dc);
    if (c == CLR_INVALID) { r = g = b = -1; return false; }
    r = GetRValue(c); g = GetGValue(c); b = GetBValue(c);
    return true;
}
std::string screenInfo(HWND) {
    // Wine's screen DC reads its own desktop surface, not what the X server shows (run 2:
    // constant wallpaper colour), so tests no longer report it.
    return "";
}
const BYTE* dibBits(const BITMAPINFOHEADER* bih) {
    size_t off = bih->biSize;
    if (bih->biCompression == BI_BITFIELDS && bih->biSize == sizeof(BITMAPINFOHEADER)) off += 12;
    if (bih->biBitCount <= 8) off += (bih->biClrUsed ? bih->biClrUsed : (1u << bih->biBitCount)) * 4;
    else off += bih->biClrUsed * 4;
    return (const BYTE*)bih + off;
}
bool dibCenter(const BITMAPINFOHEADER* bih, const BYTE* bits, int& r, int& g, int& b) {
    r = g = b = -1;
    int w = bih->biWidth, h = abs(bih->biHeight), bpp = bih->biBitCount;
    if (w <= 0 || h <= 0 || (bpp != 32 && bpp != 24 && bpp != 16)) return false;
    int stride = ((w * bpp + 31) / 32) * 4;
    const BYTE* p = bits + (size_t)(h / 2) * stride + (size_t)(w / 2) * (bpp / 8);
    if (bpp >= 24) { b = p[0]; g = p[1]; r = p[2]; return true; }
    WORD v = p[0] | (p[1] << 8);
    bool is565 = false;
    if (bih->biCompression == BI_BITFIELDS) { const DWORD* m = (const DWORD*)((const BYTE*)bih + bih->biSize); is565 = m[1] == 0x07e0; }
    if (is565) { r = ((v >> 11) & 31) * 255 / 31; g = ((v >> 5) & 63) * 255 / 63; b = (v & 31) * 255 / 31; }
    else { r = ((v >> 10) & 31) * 255 / 31; g = ((v >> 5) & 31) * 255 / 31; b = (v & 31) * 255 / 31; }
    return true;
}

// ---- test runner ----
struct Test { std::string id, usedBy; DWORD timeout; std::function<Result()> fn; };
static std::vector<Test>& tests() { static std::vector<Test> t; return t; }
void addTest(const char* id, const char* usedBy, DWORD timeoutMs, std::function<Result()> fn) {
    tests().push_back({id, usedBy ? usedBy : "", timeoutMs, std::move(fn)});
}

static volatile DWORD g_testTid;
static char g_crash[600];
static LONG WINAPI crashFilter(EXCEPTION_POINTERS* e) {
    if (GetCurrentThreadId() == g_testTid) {
        HMODULE m = NULL; char mod[MAX_PATH] = "?";
        void* addr = e->ExceptionRecord->ExceptionAddress;
        if (GetModuleHandleExA(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT, (LPCSTR)addr, &m))
            GetModuleFileNameA(m, mod, MAX_PATH);
        const char* base = strrchr(mod, '\\'); base = base ? base + 1 : mod;
        snprintf(g_crash, sizeof g_crash, "exception 0x%08lx at %p (%s+0x%lx)", e->ExceptionRecord->ExceptionCode,
                 addr, base, m ? (unsigned long)((char*)addr - (char*)m) : 0ul);
        ExitThread(0xDEAD);
    }
    return EXCEPTION_CONTINUE_SEARCH;
}

struct RunCtx { const Test* t; Result r; volatile LONG done; };
static DWORD WINAPI testThread(LPVOID p) {
    RunCtx* c = (RunCtx*)p;
    g_testTid = GetCurrentThreadId();
    CoInitializeEx(NULL, COINIT_APARTMENTTHREADED);
    c->r = c->t->fn();
    InterlockedExchange(&c->done, 1);
    CoUninitialize();
    return 0;
}

static HWND g_status;
static const char* stName(Status s) {
    switch (s) { case ST_PASS: return "PASS"; case ST_WARN: return "WARN"; case ST_FAIL: return "FAIL"; case ST_INFO: return "INFO"; default: return "SKIP"; }
}

static void openLog() {
    const char* candidates[] = {"D:\\" LOG_NAME, NULL};
    if (GetDriveTypeA("D:\\") > DRIVE_NO_ROOT_DIR) { g_log = fopen(candidates[0], "w"); if (g_log) g_logPath = candidates[0]; }
    if (!g_log) {
        std::string p = utf8(exeDir()) + "\\" LOG_NAME;
        std::wstring wp = exeDir() + L"\\" + std::wstring(L"" LOG_NAME);
        g_log = _wfopen(wp.c_str(), L"w");
        g_logPath = p;
    }
}

static void logHeader() {
    SYSTEMTIME st; GetLocalTime(&st);
    logf("=== VNprobe v%s (%s)  %04d-%02d-%02d %02d:%02d ===", PROBE_VERSION, PROBE_ARCH, st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute);
    logf("Paste this whole file to the developer or AI agent. Lines: [PASS]/[WARN]/[FAIL]/[INFO] test-id (ms) details.");
    logf("Expected video colour in the middle of every test clip: %s.", rgbStr(EXP_R, EXP_G, EXP_B).c_str());
    HMODULE nt = GetModuleHandleA("ntdll.dll");
    typedef const char* (CDECL *PStr)(void);
    typedef void (CDECL *PHost)(const char**, const char**);
    PStr ver = (PStr)GetProcAddress(nt, "wine_get_version");
    PStr build = (PStr)GetProcAddress(nt, "wine_get_build_id");
    PHost host = (PHost)GetProcAddress(nt, "wine_get_host_version");
    const char *sys = "", *rel = "";
    if (host) host(&sys, &rel);
    logf("wine=%s build=%s host=%s %s", ver ? ver() : "(not wine)", build ? build() : "", sys ? sys : "", rel ? rel : "");
    OSVERSIONINFOA ov = {sizeof ov}; GetVersionExA(&ov);
    SYSTEM_INFO si; GetNativeSystemInfo(&si);
    MEMORYSTATUSEX ms = {sizeof ms}; GlobalMemoryStatusEx(&ms);
    logf("windows=%lu.%lu.%lu cpus=%lu ram=%lluMB acp=%u oemcp=%u lcid=%04lx ui=%04x", ov.dwMajorVersion, ov.dwMinorVersion,
         ov.dwBuildNumber, si.dwNumberOfProcessors, ms.ullTotalPhys >> 20, GetACP(), GetOEMCP(),
         (unsigned long)GetUserDefaultLCID(), GetUserDefaultUILanguage());
    HDC dc = GetDC(NULL);
    logf("screen=%dx%d bpp=%d dpi=%d refresh=%dHz", GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN),
         GetDeviceCaps(dc, BITSPIXEL), GetDeviceCaps(dc, LOGPIXELSX), GetDeviceCaps(dc, VREFRESH));
    ReleaseDC(NULL, dc);
    logf("exe=%s", utf8(exeDir()).c_str());
    // Configuration that changes behaviour (no personal data: only these prefixes).
    const char* prefixes[] = {"WINE", "BOX64_", "FEX", "DXVK_", "VKD3D", "MESA_", "GALLIUM", "ZINK", "TU_", "GST_", "LC_ALL", "LANG", "WINEDLLOVERRIDES", NULL};
    wchar_t* env = GetEnvironmentStringsW();
    std::string line;
    for (wchar_t* e = env; e && *e; e += wcslen(e) + 1) {
        std::string s = utf8(e);
        for (const char** p = prefixes; *p; p++)
            if (!strncmp(s.c_str(), *p, strlen(*p)) && s.find("PREFIX=") == std::string::npos) { line += s + " "; break; }
    }
    FreeEnvironmentStringsW(env);
    logf("env: %s", line.empty() ? "(none)" : line.c_str());
}

static bool selected(const Test& t, const std::vector<std::string>& filters) {
    if (filters.empty()) return true;
    for (auto& f : filters) if (t.id.compare(0, f.size(), f) == 0) return true;
    return false;
}

// Runs one test inside this process (thread + timeout + SEH crash capture).
static Result runInProcess(const Test& t) {
    RunCtx* ctx = new RunCtx{&t, {}, 0};
    g_crash[0] = 0;
    double start = nowMs();
    HANDLE th = CreateThread(NULL, 4 << 20, testThread, ctx, 0, NULL);
    for (;;) {
        double el = nowMs() - start;
        if (el >= t.timeout) break;
        DWORD w = MsgWaitForMultipleObjects(1, &th, FALSE, (DWORD)(t.timeout - el), QS_ALLINPUT);
        if (w == WAIT_OBJECT_0) break;
        MSG m; while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageW(&m); }
    }
    Result r;
    if (ctx->done) r = ctx->r;
    else if (WaitForSingleObject(th, 0) == WAIT_OBJECT_0) r = res(ST_FAIL, "CRASH: %s", g_crash[0] ? g_crash : "test thread died");
    else r = res(ST_FAIL, "HANG: no result after %lu s", t.timeout / 1000);
    g_testTid = 0;
    CloseHandle(th);
    if (ctx->done) delete ctx;   // leaks on hang on purpose: the thread may still use it
    return r;
}

// Child mode: vnprobe.exe --child <test id> <result file>. A native abort inside Wine's unix
// side (GStreamer etc.) kills the whole process, so the parent runs every test in a child.
static int childMain(const std::string& id, const std::wstring& resultPath) {
    for (auto& t : tests()) {
        if (t.id != id) continue;
        Result r = runInProcess(t);
        FILE* f = _wfopen(resultPath.c_str(), L"wb");
        if (f) { fprintf(f, "%d\n%s", (int)r.st, r.msg.c_str()); fclose(f); }
        ExitProcess(0);
    }
    ExitProcess(2);
}

static Result runInChild(const Test& t) {
    wchar_t exe[MAX_PATH], tmp[MAX_PATH];
    GetModuleFileNameW(NULL, exe, MAX_PATH);
    GetTempPathW(MAX_PATH, tmp);
    std::wstring result = std::wstring(tmp) + L"vnprobe_result_" + std::to_wstring(GetCurrentProcessId()) + L".txt";
    DeleteFileW(result.c_str());
    std::wstring id; for (char c : t.id) id += (wchar_t)c;
    std::wstring cmd = L"\"" + std::wstring(exe) + L"\" --child " + id + L" \"" + result + L"\"";
    STARTUPINFOW si = {sizeof si}; PROCESS_INFORMATION pi = {};
    if (!CreateProcessW(exe, &cmd[0], NULL, NULL, FALSE, 0, NULL, NULL, &si, &pi)) return runInProcess(t);
    CloseHandle(pi.hThread);
    double start = nowMs(), limit = t.timeout + 8000.0;   // the child applies the test timeout itself
    bool exited = false;
    for (;;) {
        double el = nowMs() - start;
        if (el >= limit) break;
        DWORD w = MsgWaitForMultipleObjects(1, &pi.hProcess, FALSE, (DWORD)(limit - el), QS_ALLINPUT);
        if (w == WAIT_OBJECT_0) { exited = true; break; }
        MSG m; while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) { TranslateMessage(&m); DispatchMessageW(&m); }
    }
    DWORD code = 0;
    if (!exited) { TerminateProcess(pi.hProcess, 1); WaitForSingleObject(pi.hProcess, 3000); }
    GetExitCodeProcess(pi.hProcess, &code);
    CloseHandle(pi.hProcess);
    std::vector<BYTE> data;
    if (exited && readFile(result, data) && !data.empty()) {
        std::string text(data.begin(), data.end());
        size_t nl = text.find('\n');
        int st = atoi(text.c_str());
        if (nl != std::string::npos && st >= ST_PASS && st <= ST_SKIP) return Result{(Status)st, text.substr(nl + 1)};
    }
    if (!exited) return res(ST_FAIL, "HANG: process killed after %.0f s", limit / 1000);
    return res(ST_FAIL, "CRASH: the process died (exit code 0x%08lx)%s", code,
               code == 3 || code == 0x80000003 || code == 0xc0000409 ? " - native abort, see the Wine log near this test" : "");
}

int WINAPI wWinMain(HINSTANCE, HINSTANCE, LPWSTR, int) {
    InitializeCriticalSection(&g_cs);
    SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOGPFAULTERRORBOX | SEM_NOOPENFILEERRORBOX);
    SetUnhandledExceptionFilter(crashFilter);
    timeBeginPeriod(1);
    registerClass();

    registerSystemTests();
    registerCpuTests();
    registerGraphicsTests();
    registerD3D8Tests();
    registerTimingTests();
    registerAudioTests();
    registerOtherMediaTests();
    registerDirectShowTests();
    registerMFTests();
    registerEngineTests();
    registerKiriKiriTests();
    registerDisplayModeTests();

    int argc = 0; LPWSTR* argv = CommandLineToArgvW(GetCommandLineW(), &argc);
    if (argc >= 4 && !wcscmp(argv[1], L"--child")) return childMain(utf8(argv[2]), argv[3]);

    openLog();
    std::vector<std::string> filters; bool box = true, isolate = true;
    for (int i = 1; i < argc; i++) {
        std::string a = utf8(argv[i]);
        if (a == "nobox") box = false; else if (a == "inproc") isolate = false; else filters.push_back(a);
    }

    logHeader();
    if (!fileExists(mediaPath(CLIPS[0].file))) logf("WARNING: media folder missing next to the exe (%s\\media); media tests will be skipped", utf8(exeDir()).c_str());
    logf("mode: %s", isolate ? "one process per test" : "in-process (inproc)");

    g_status = CreateWindowA("VNprobeWnd", "VNprobe", WS_OVERLAPPED | WS_CAPTION | WS_VISIBLE, 700, 20, 560, 80, NULL, NULL, GetModuleHandleW(NULL), NULL);
    int counts[5] = {}; std::vector<std::string> problems;
    double t0 = nowMs();
    size_t total = 0, index = 0;
    for (auto& t : tests()) if (selected(t, filters)) total++;
    for (auto& t : tests()) {
        if (!selected(t, filters)) continue;
        index++;
        SetWindowTextA(g_status, fmt("VNprobe %zu/%zu: %s", index, total, t.id.c_str()).c_str());
        logf("... %s", t.id.c_str());   // shows which test was running if the probe itself dies
        double start = nowMs();
        Result r = isolate ? runInChild(t) : runInProcess(t);
        int ms = (int)(nowMs() - start);
        counts[r.st]++;
        logf("[%s] %-34s (%5d ms) %s", stName(r.st), t.id.c_str(), ms, r.msg.c_str());
        if (r.st == ST_FAIL || r.st == ST_WARN)
            problems.push_back(fmt("%s %s%s%s", stName(r.st), t.id.c_str(), t.usedBy.empty() ? "" : "  <- used by: ", t.usedBy.c_str()));
    }
    logf("=== summary: %d pass, %d warn, %d fail, %d info, %d skip, %.0f s ===", counts[ST_PASS], counts[ST_WARN],
         counts[ST_FAIL], counts[ST_INFO], counts[ST_SKIP], (nowMs() - t0) / 1000);
    for (auto& p : problems) logf("  %s", p.c_str());
    logf("=== end ===");
    if (g_log) fclose(g_log);
    g_log = NULL;
    DestroyWindow(g_status);
    if (box) {
        std::string msg = fmt("Done: %d pass, %d warn, %d fail.\n\nLog: %s%s", counts[ST_PASS], counts[ST_WARN], counts[ST_FAIL],
                              g_logPath.c_str(), g_logPath[0] == 'D' ? "\n(the Android Download folder)" : "");
        MessageBoxA(NULL, msg.c_str(), "VNprobe", MB_OK | MB_ICONINFORMATION);
    }
    ExitProcess(0);
}
