// Timing primitives games pace their frames with: Sleep, waits, timers, clocks, vblank waits
// and Present/SwapBuffers with and without vsync. A game that is slow while its threads are
// idle waits too long in one of these. Each test logs avg/p50/p95/max in ms and judges it
// against what Windows gives (the process runs with timeBeginPeriod(1), like most games).
#include "common.h"
#include <mmsystem.h>
#include <dwmapi.h>
#include <d3d9.h>
#include <d3d11.h>
#include <GL/gl.h>
#include <algorithm>
#include <climits>
#include <cmath>
#include <memory>

namespace {

struct Stats {
    std::vector<double> v;
    void add(double x) { v.push_back(x); }
    size_t n() const { return v.size(); }
    double avg() const { double s = 0; for (double x : v) s += x; return v.empty() ? 0 : s / v.size(); }
    double pct(double p) const {
        if (v.empty()) return 0;
        std::vector<double> s(v); std::sort(s.begin(), s.end());
        size_t i = (size_t)(p * (s.size() - 1) + 0.5);
        return s[std::min(i, s.size() - 1)];
    }
    double min() const { return v.empty() ? 0 : *std::min_element(v.begin(), v.end()); }
    double max() const { return v.empty() ? 0 : *std::max_element(v.begin(), v.end()); }
    size_t above(double x) const { size_t c = 0; for (double y : v) if (y > x) c++; return c; }
    // "avg=1.07 p50=1.05 p95=1.21 max=1.90 ms (n=100)"
    std::string str(int prec = 2) const {
        return fmt("avg=%.*f p50=%.*f p95=%.*f max=%.*f ms (n=%zu)", prec, avg(), prec, pct(.5), prec, pct(.95), prec, max(), n());
    }
};

Status worse(Status a, Status b) {
    auto rank = [](Status s) { return s == ST_FAIL ? 3 : s == ST_WARN ? 2 : s == ST_PASS ? 1 : 0; };
    return rank(b) > rank(a) ? b : a;
}
const char* stWord(Status s) { return s == ST_FAIL ? "FAIL" : s == ST_WARN ? "WARN" : s == ST_PASS ? "ok" : "info"; }

// PASS when avg and p95 are within the Windows range, WARN up to the second pair, else FAIL.
Status judge(const Stats& s, double passAvg, double passP95, double warnAvg, double warnP95) {
    if (!s.n()) return ST_FAIL;
    if (s.avg() <= passAvg && s.pct(.95) <= passP95) return ST_PASS;
    if (s.avg() <= warnAvg && s.pct(.95) <= warnP95) return ST_WARN;
    return ST_FAIL;
}

// Runs fn on its own thread; false when it did not finish in time (the thread and its data are
// leaked on purpose: a blocked vblank wait must not stop the test from reporting).
struct Box { std::function<void()> fn; };
DWORD WINAPI boxThread(LPVOID p) { ((Box*)p)->fn(); return 0; }
bool runTimed(std::function<void()> fn, DWORD ms) {
    Box* box = new Box{std::move(fn)};
    HANDLE th = CreateThread(NULL, 0, boxThread, box, 0, NULL);
    if (!th) { delete box; return false; }
    bool done = WaitForSingleObject(th, ms) == WAIT_OBJECT_0;
    CloseHandle(th);
    if (done) delete box;
    return done;
}

// Refresh rate Wine reports for the current mode (60 when it reports none).
double refreshHz(std::string* how = nullptr) {
    DEVMODEW dm = {}; dm.dmSize = sizeof dm;
    if (EnumDisplaySettingsW(NULL, ENUM_CURRENT_SETTINGS, &dm) && dm.dmDisplayFrequency > 1) {
        if (how) *how = "EnumDisplaySettings";
        return dm.dmDisplayFrequency;
    }
    HDC dc = GetDC(NULL); int v = GetDeviceCaps(dc, VREFRESH); ReleaseDC(NULL, dc);
    if (v > 1) { if (how) *how = "VREFRESH"; return v; }
    if (how) *how = "unknown, assumed";
    return 60;
}

// ---- sleeps ----
Stats timeSleeps(DWORD ms, int n, bool ex = false) {
    Stats s;
    for (int i = 0; i < n; i++) {
        double t = nowMs();
        if (ex) SleepEx(ms, TRUE); else Sleep(ms);
        s.add(nowMs() - t);
    }
    return s;
}

Result sleep0() {
    double t = nowMs(); int n = 0;
    while (nowMs() - t < 150) { for (int i = 0; i < 100; i++) Sleep(0); n += 100; }
    double sleepUs = (nowMs() - t) * 1000 / n;
    t = nowMs(); int m = 0;
    while (nowMs() - t < 150) { for (int i = 0; i < 100; i++) SwitchToThread(); m += 100; }
    double switchUs = (nowMs() - t) * 1000 / m;
    Stats one = timeSleeps(0, 2000);
    double worst = one.max();
    Status st = worse(sleepUs < 50 ? ST_PASS : sleepUs < 500 ? ST_WARN : ST_FAIL, switchUs < 50 ? ST_PASS : switchUs < 500 ? ST_WARN : ST_FAIL);
    return res(st, "Sleep(0)=%.1fus/call (worst %.2f ms of 2000) SwitchToThread=%.1fus/call  (Windows: a few us; busy-wait loops that yield run slow if this is high)",
               sleepUs, worst, switchUs);
}

Result sleep1() {
    Stats s = timeSleeps(1, 120), e = timeSleeps(1, 60, true);
    Status st = worse(judge(s, 2.2, 3, 5, 8), judge(e, 2.2, 3, 5, 8));
    return res(st, "Sleep(1): %s min=%.2f | SleepEx(1,TRUE): %s  (Windows with timeBeginPeriod(1): 1.0-2.0 ms)",
               s.str().c_str(), s.min(), e.str().c_str());
}

Result sleep1NoPeriod() {
    // The probe calls timeBeginPeriod(1) at start (like most games); drop it for this test.
    MMRESULT r = timeEndPeriod(1);
    Stats s = timeSleeps(1, 50);
    Stats l = timeSleeps(16, 20);
    if (r == TIMERR_NOERROR) timeBeginPeriod(1);
    Status st = worse(judge(s, 17, 17, 32, 34), judge(l, 32, 33, 40, 50));
    return res(st, "without timeBeginPeriod: Sleep(1): %s | Sleep(16): %s  (Windows: Sleep(1) up to 15.6 ms, Sleep(16) 16-31 ms; Wine is usually finer, which is fine)",
               s.str().c_str(), l.str().c_str());
}

Result sleep16() {
    Stats s = timeSleeps(16, 45), e = timeSleeps(16, 15, true), t = timeSleeps(10, 20);
    Status st = worse(worse(judge(s, 18, 20, 24, 34), judge(e, 18, 20, 24, 34)), judge(t, 12, 14, 18, 26));
    return res(st, "Sleep(16): %s | SleepEx(16,TRUE): %s | Sleep(10): %s  (Windows: 16-17 / 10-11 ms; much longer = games pacing frames with Sleep drop to 30 fps or less)",
               s.str().c_str(), e.str().c_str(), t.str().c_str());
}

// Frame limiters as games write them: wait for the next 1/60 s deadline.
Result limiter() {
    auto run = [](int kind) {
        const double period = 1000.0 / 60;
        double start = nowMs(), next = start + period; int frames = 0;
        DWORD tgtNext = timeGetTime();
        double tgtAcc = 0;
        while (nowMs() - start < 750) {
            if (kind == 0) { while (nowMs() < next) Sleep(1); }
            else if (kind == 1) { tgtAcc += period; DWORD due = tgtNext + (DWORD)tgtAcc; while ((LONG)(timeGetTime() - due) < 0) Sleep(1); }
            else { double left = next - nowMs(); if (left > 0) Sleep((DWORD)left); }
            frames++;
            next += period;
            if (nowMs() > next + period) next = nowMs() + period;   // fell behind: no catch-up burst
        }
        return frames * 1000.0 / (nowMs() - start);
    };
    double a = run(0), b = run(1), c = run(2);
    auto one = [](double f) { return f >= 57 && f <= 61.5 ? ST_PASS : f >= 45 ? ST_WARN : ST_FAIL; };
    Status st = worse(worse(one(a), one(b)), one(c));
    return res(st, "60 fps limiter achieved: QPC+Sleep(1) poll=%.1f fps, timeGetTime+Sleep(1) poll=%.1f fps, Sleep(remaining)=%.1f fps  (Windows: ~60, Sleep(remaining) 58-60)",
               a, b, c);
}

// ---- clocks ----
Result qpc() {
    LARGE_INTEGER f; QueryPerformanceFrequency(&f);
    LARGE_INTEGER prev, cur; QueryPerformanceCounter(&prev);
    long long backwards = 0, minDelta = LLONG_MAX, same = 0, calls = 0;
    double t0 = nowMs();
    while (nowMs() - t0 < 100) {
        for (int i = 0; i < 1000; i++) {
            QueryPerformanceCounter(&cur);
            long long d = cur.QuadPart - prev.QuadPart;
            if (d < 0) backwards++;
            else if (d == 0) same++;
            else if (d < minDelta) minDelta = d;
            prev = cur;
        }
        calls += 1000;
    }
    double callNs = (nowMs() - t0) * 1e6 / calls;
    double resNs = minDelta == LLONG_MAX ? -1 : minDelta * 1e9 / f.QuadPart;
    // Drift against the other clocks over ~800 ms: a mismatch makes games run fast or slow.
    typedef void (WINAPI *PPrecise)(LPFILETIME);
    PPrecise precise = (PPrecise)GetProcAddress(GetModuleHandleA("kernel32.dll"), "GetSystemTimePreciseAsFileTime");
    FILETIME ft0 = {}, ft1 = {};
    LARGE_INTEGER q0, q1; DWORD tg0 = timeGetTime(); ULONGLONG tc0 = GetTickCount64();
    QueryPerformanceCounter(&q0); if (precise) precise(&ft0);
    Sleep(800);
    QueryPerformanceCounter(&q1); if (precise) precise(&ft1);
    DWORD tg1 = timeGetTime(); ULONGLONG tc1 = GetTickCount64();
    double qd = (q1.QuadPart - q0.QuadPart) * 1000.0 / f.QuadPart;
    auto ft = [](FILETIME x) { return ((ULONGLONG)x.dwHighDateTime << 32 | x.dwLowDateTime) / 10000.0; };
    double pd = precise ? ft(ft1) - ft(ft0) : -1;
    double drift = std::max(fabs(qd - (tg1 - tg0)), precise ? fabs(qd - pd) : 0.0) / qd;
    Status st = f.QuadPart <= 0 || backwards ? ST_FAIL : (resNs < 0 || resNs > 1e6 || drift > 0.02) ? ST_FAIL : (resNs > 1000 || callNs > 2000) ? ST_WARN : ST_PASS;
    return res(st, "freq=%lld Hz, %lld backwards steps, resolution=%.0f ns, %.0f ns/call, %.0f%% of reads unchanged | over %.0f ms QPC: timeGetTime=%lu GetTickCount64=%llu precise-filetime=%.1f ms  (Windows: 10 MHz, monotonic, <100 ns, ~20-40 ns/call)",
               (long long)f.QuadPart, backwards, resNs, callNs, calls ? 100.0 * same / calls : 0, qd, (unsigned long)(tg1 - tg0),
               (unsigned long long)(tc1 - tc0), pd);
}

// Step sizes (ms) of a clock: spins until it changed `steps` times or `budgetMs` passed.
Stats clockSteps(const std::function<double()>& read, int steps, double budgetMs) {
    Stats s; double last = read(), t = nowMs();
    while ((int)s.n() < steps && nowMs() - t < budgetMs) {
        double v = read();
        if (v != last) { s.add(v - last); last = v; }
    }
    return s;
}

Result clocks() {
    typedef void (WINAPI *PPrecise)(LPFILETIME);
    PPrecise precise = (PPrecise)GetProcAddress(GetModuleHandleA("kernel32.dll"), "GetSystemTimePreciseAsFileTime");
    auto ftMs = [](FILETIME x) { return ((ULONGLONG)x.dwHighDateTime << 32 | x.dwLowDateTime) / 10000.0; };
    Stats tgt = clockSteps([] { return (double)timeGetTime(); }, 30, 400);
    Stats gtc = clockSteps([] { return (double)GetTickCount(); }, 20, 500);
    Stats sft = clockSteps([&] { FILETIME f; GetSystemTimeAsFileTime(&f); return ftMs(f); }, 20, 500);
    Stats pft; if (precise) pft = clockSteps([&] { FILETIME f; precise(&f); return ftMs(f); }, 200, 100);
    typedef LONG (NTAPI *PRes)(PULONG, PULONG, PULONG);
    PRes ntRes = (PRes)GetProcAddress(GetModuleHandleA("ntdll.dll"), "NtQueryTimerResolution");
    ULONG mn = 0, mx = 0, cur = 0; if (ntRes) ntRes(&mn, &mx, &cur);
    TIMECAPS tc = {}; timeGetDevCaps(&tc, sizeof tc);
    Status st = judge(tgt, 1.5, 2, 16.5, 17);
    st = worse(st, judge(gtc, 16.5, 17, 33, 34));
    if (precise) st = worse(st, judge(pft, 0.1, 0.1, 1, 1.5));
    return res(st, "timeGetTime step %s | GetTickCount step %s | GetSystemTimeAsFileTime step %s | GetSystemTimePreciseAsFileTime step %s | NtQueryTimerResolution min=%.2f max=%.2f cur=%.2f ms, timeGetDevCaps min=%u  (Windows with period 1: timeGetTime 1 ms, GetTickCount 15.6 ms, precise <0.001 ms)",
               tgt.str().c_str(), gtc.str().c_str(), sft.str().c_str(), precise ? pft.str(4).c_str() : "missing",
               mn / 1e4, mx / 1e4, cur / 1e4, tc.wPeriodMin);
}

// ---- waits ----
Result waits() {
    HANDLE ev = CreateEventW(NULL, FALSE, FALSE, NULL);
    Stats w16, w1, mw16, mw0;
    for (int i = 0; i < 40; i++) { double t = nowMs(); WaitForSingleObject(ev, 16); w16.add(nowMs() - t); }
    for (int i = 0; i < 60; i++) { double t = nowMs(); WaitForSingleObject(ev, 1); w1.add(nowMs() - t); }
    // Game message loops wait with MsgWaitForMultipleObjects while their window gets X events.
    HWND h = makeWindow("VNprobe timing wait", 320, 240);
    int early = 0;
    for (int i = 0; i < 40; i++) {
        MSG m; while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&m);
        double t = nowMs();
        DWORD r = MsgWaitForMultipleObjects(1, &ev, FALSE, 16, QS_ALLINPUT);
        double d = nowMs() - t;
        if (r == WAIT_OBJECT_0 + 1) early++; else mw16.add(d);
    }
    for (int i = 0; i < 20; i++) {
        MSG m; while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&m);
        double t = nowMs();
        if (MsgWaitForMultipleObjects(0, NULL, FALSE, 16, QS_ALLINPUT) == WAIT_TIMEOUT) mw0.add(nowMs() - t);
    }
    closeWindow(h);
    CloseHandle(ev);
    Status st = worse(worse(judge(w16, 18, 20, 24, 34), judge(w1, 2.2, 3, 5, 8)), worse(judge(mw16, 18, 20, 24, 34), mw0.n() ? judge(mw0, 18, 20, 24, 34) : ST_INFO));
    return res(st, "WaitForSingleObject(ev,16): %s | (ev,1): %s | MsgWaitForMultipleObjects(1 ev,16,QS_ALLINPUT) timeouts: %s, %d of 40 woken by messages | MsgWait(0 handles,16): %s  (Windows: 16-17 ms / 1-2 ms)",
               w16.str().c_str(), w1.str().c_str(), mw16.str().c_str(), early, mw0.str().c_str());
}

Result waitableTimers() {
    HANDLE hr = CreateWaitableTimerExW(NULL, NULL, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION, TIMER_ALL_ACCESS);
    DWORD hrErr = hr ? 0 : GetLastError();
    HANDLE norm = CreateWaitableTimerW(NULL, FALSE, NULL);
    if (!norm) return res(ST_FAIL, "CreateWaitableTimer failed (%lu)", GetLastError());
    auto oneShot = [](HANDLE t, double ms, int n) {
        Stats s;
        for (int i = 0; i < n; i++) {
            LARGE_INTEGER due; due.QuadPart = -(LONGLONG)(ms * 10000);
            double t0 = nowMs();
            if (!SetWaitableTimer(t, &due, 0, NULL, NULL, FALSE)) break;
            if (WaitForSingleObject(t, 1000) != WAIT_OBJECT_0) { s.add(1000); break; }
            s.add(nowMs() - t0);
        }
        return s;
    };
    Stats hr1 = oneShot(hr ? hr : norm, 1, 60), n16 = oneShot(norm, 16, 15), hr16 = hr ? oneShot(hr, 16, 15) : Stats();
    Stats per;
    LARGE_INTEGER due; due.QuadPart = -160000;
    if (SetWaitableTimer(norm, &due, 16, NULL, NULL, FALSE)) {
        WaitForSingleObject(norm, 1000);
        double last = nowMs();
        for (int i = 0; i < 45; i++) {
            if (WaitForSingleObject(norm, 1000) != WAIT_OBJECT_0) { per.add(1000); break; }
            double t = nowMs(); per.add(t - last); last = t;
        }
        CancelWaitableTimer(norm);
    }
    if (hr) CloseHandle(hr);
    CloseHandle(norm);
    Status st = worse(worse(judge(hr1, 2.2, 3, 5, 8), judge(n16, 18, 20, 24, 34)), judge(per, 17, 19, 24, 34));
    if (hr) st = worse(st, judge(hr16, 17.5, 18, 24, 34));
    std::string hrInfo = hr ? fmt("high-res 1 ms: %s | high-res 16 ms: %s", hr1.str().c_str(), hr16.str().c_str())
                            : fmt("CREATE_WAITABLE_TIMER_HIGH_RESOLUTION failed (err %lu); normal timer 1 ms: %s", hrErr, hr1.str().c_str());
    return res(st, "%s | one-shot 16 ms: %s | periodic 16 ms intervals: %s  (Windows: 1.0-1.5 / 16-17 / 16 ms avg)",
               hrInfo.c_str(), n16.str().c_str(), per.str().c_str());
}

struct Ticks { CRITICAL_SECTION cs; std::vector<double> t; Ticks() { InitializeCriticalSection(&cs); } };
void CALLBACK mmTick(UINT, UINT, DWORD_PTR user, DWORD_PTR, DWORD_PTR) {
    Ticks* k = (Ticks*)user; EnterCriticalSection(&k->cs); k->t.push_back(nowMs()); LeaveCriticalSection(&k->cs);
}
void CALLBACK tqTick(PVOID user, BOOLEAN) { mmTick(0, 0, (DWORD_PTR)user, 0, 0); }
Stats intervals(Ticks* k) {
    Stats s; EnterCriticalSection(&k->cs);
    for (size_t i = 1; i < k->t.size(); i++) s.add(k->t[i] - k->t[i - 1]);
    LeaveCriticalSection(&k->cs);
    return s;
}

Result timeSetEventTest() {
    Ticks* k = new Ticks;   // leaked: a late callback must not touch freed memory
    MMRESULT id = timeSetEvent(16, 1, mmTick, (DWORD_PTR)k, TIME_PERIODIC | TIME_CALLBACK_FUNCTION);
    if (!id) return res(ST_FAIL, "timeSetEvent failed");
    Sleep(1000);
    timeKillEvent(id);
    Stats s = intervals(k);
    Ticks* k1 = new Ticks;
    MMRESULT id1 = timeSetEvent(1, 1, mmTick, (DWORD_PTR)k1, TIME_PERIODIC | TIME_CALLBACK_FUNCTION);
    Sleep(300);
    if (id1) timeKillEvent(id1);
    Stats s1 = intervals(k1);
    Status st = worse(judge(s, 17, 19, 24, 34), judge(s1, 1.5, 2.5, 5, 8));
    return res(st, "periodic 16 ms: %s | periodic 1 ms: %s  (Windows: 16.0 / 1.0 ms avg; engines that tick their game loop from timeSetEvent run at this cadence)",
               s.str().c_str(), s1.str().c_str());
}

Result timerQueue() {
    Ticks* k = new Ticks;
    HANDLE t = NULL;
    if (!CreateTimerQueueTimer(&t, NULL, tqTick, k, 16, 16, WT_EXECUTEDEFAULT)) return res(ST_FAIL, "CreateTimerQueueTimer failed (%lu)", GetLastError());
    Sleep(1000);
    DeleteTimerQueueTimer(NULL, t, INVALID_HANDLE_VALUE);
    Stats s = intervals(k);
    return res(judge(s, 17.5, 20, 24, 34), "CreateTimerQueueTimer period 16: %s  (Windows with timeBeginPeriod(1): ~16 ms)", s.str().c_str());
}

Result wmTimer() {
    HWND h = makeWindow("VNprobe WM_TIMER", 320, 240);
    SetTimer(h, 7, 16, NULL);
    Stats s; double last = -1, start = nowMs();
    MSG m;
    while (nowMs() - start < 1100) {
        if (MsgWaitForMultipleObjects(0, NULL, FALSE, 50, QS_ALLINPUT) != WAIT_OBJECT_0) continue;
        while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) {
            if (m.message == WM_TIMER && m.hwnd == h && m.wParam == 7) { double t = nowMs(); if (last >= 0) s.add(t - last); last = t; }
            else DispatchMessageW(&m);
        }
    }
    KillTimer(h, 7);
    closeWindow(h);
    return res(judge(s, 17.5, 20, 34, 40), "SetTimer 16 ms WM_TIMER intervals: %s  (Windows: 15.6-16 ms; 31 ms would halve a game ticking on WM_TIMER)", s.str().c_str());
}

// ---- display / vblank ----
Result refresh() {
    std::string how; double hz = refreshHz(&how);
    DEVMODEW dm = {}; dm.dmSize = sizeof dm;
    EnumDisplaySettingsW(NULL, ENUM_CURRENT_SETTINGS, &dm);
    HDC dc = GetDC(NULL); int vr = GetDeviceCaps(dc, VREFRESH); ReleaseDC(NULL, dc);
    std::vector<DWORD> rates;
    DEVMODEW e = {}; e.dmSize = sizeof e;
    for (DWORD i = 0; EnumDisplaySettingsW(NULL, i, &e); i++)
        if (std::find(rates.begin(), rates.end(), e.dmDisplayFrequency) == rates.end()) rates.push_back(e.dmDisplayFrequency);
    std::string list; for (DWORD r : rates) list += fmt("%lu ", r);
    UINT d3dHz = 0;
    {
        CP<IDirect3D9> d3d(Direct3DCreate9(D3D_SDK_VERSION));
        D3DDISPLAYMODE mode = {};
        if (d3d && SUCCEEDED(d3d->GetAdapterDisplayMode(0, &mode))) d3dHz = mode.RefreshRate;
    }
    Status st = dm.dmDisplayFrequency > 1 ? ST_INFO : ST_WARN;
    return res(st, "current mode %lux%lu @ %lu Hz (EnumDisplaySettings), VREFRESH=%d, D3D9 adapter mode %u Hz, rates in mode list: %s-> using %.0f Hz (%s) for the present tests",
               dm.dmPelsWidth, dm.dmPelsHeight, dm.dmDisplayFrequency, vr, d3dHz, list.c_str(), hz, how.c_str());
}

Result dwm() {
    HMODULE m = LoadLibraryA("dwmapi.dll");
    if (!m) return res(ST_INFO, "dwmapi.dll missing");
    typedef HRESULT (WINAPI *PEnabled)(BOOL*);
    typedef HRESULT (WINAPI *PFlush)(void);
    typedef HRESULT (WINAPI *PTiming)(HWND, DWM_TIMING_INFO*);
    PEnabled enabled = (PEnabled)GetProcAddress(m, "DwmIsCompositionEnabled");
    PFlush flush = (PFlush)GetProcAddress(m, "DwmFlush");
    PTiming timing = (PTiming)GetProcAddress(m, "DwmGetCompositionTimingInfo");
    BOOL on = FALSE; HRESULT he = enabled ? enabled(&on) : E_NOTIMPL;
    DWM_TIMING_INFO ti = {}; ti.cbSize = sizeof ti;
    HRESULT ht = timing ? timing(NULL, &ti) : E_NOTIMPL;
    LARGE_INTEGER f; QueryPerformanceFrequency(&f);
    std::string tinfo = SUCCEEDED(ht) ? fmt("rateRefresh=%u/%u rateCompose=%u/%u qpcRefreshPeriod=%.2f ms cRefresh=%llu cFrame=%llu",
                                            ti.rateRefresh.uiNumerator, ti.rateRefresh.uiDenominator, ti.rateCompose.uiNumerator,
                                            ti.rateCompose.uiDenominator, ti.qpcRefreshPeriod * 1000.0 / f.QuadPart,
                                            (unsigned long long)ti.cRefresh, (unsigned long long)ti.cFrame)
                                      : hrs(ht);
    Stats s; HRESULT hf = E_NOTIMPL;
    if (flush) {
        bool ok = runTimed([&] { for (int i = 0; i < 30; i++) { double t = nowMs(); hf = flush(); s.add(nowMs() - t); } }, 3000);
        if (!ok) return res(ST_FAIL, "DwmFlush blocked for over 3 s | composition=%d (%s) | timing: %s", on, hrs(he).c_str(), tinfo.c_str());
    }
    double period = 1000.0 / refreshHz();
    Status st = !flush ? ST_INFO : s.avg() > period * 1.5 ? ST_WARN : ST_INFO;
    return res(st, "composition=%d (%s) | DwmGetCompositionTimingInfo: %s | DwmFlush=%s: %s  (Windows: DwmFlush waits for the next composition, ~%.1f ms; instant = stub, harmless)",
               on, hrs(he).c_str(), tinfo.c_str(), hrs(hf).c_str(), s.str().c_str(), period);
}

typedef UINT KMTHANDLE;
struct KMT_OPENADAPTERFROMHDC { HDC hDc; KMTHANDLE hAdapter; LUID AdapterLuid; UINT VidPnSourceId; };
struct KMT_WAITFORVBLANK { KMTHANDLE hAdapter; KMTHANDLE hDevice; UINT VidPnSourceId; };
struct KMT_GETSCANLINE { KMTHANDLE hAdapter; UINT VidPnSourceId; BOOLEAN InVerticalBlank; UINT ScanLine; };
struct KMT_CLOSEADAPTER { KMTHANDLE hAdapter; };

Result vblank() {
    double period = 1000.0 / refreshHz();
    std::string out; Status st = ST_INFO;
    HMODULE gdi = GetModuleHandleA("gdi32.dll");
    typedef LONG (APIENTRY *POpen)(KMT_OPENADAPTERFROMHDC*);
    typedef LONG (APIENTRY *PWait)(const KMT_WAITFORVBLANK*);
    typedef LONG (APIENTRY *PScan)(KMT_GETSCANLINE*);
    typedef LONG (APIENTRY *PClose)(const KMT_CLOSEADAPTER*);
    POpen open = (POpen)GetProcAddress(gdi, "D3DKMTOpenAdapterFromHdc");
    PWait wait = (PWait)GetProcAddress(gdi, "D3DKMTWaitForVerticalBlankEvent");
    PScan scan = (PScan)GetProcAddress(gdi, "D3DKMTGetScanLine");
    PClose close = (PClose)GetProcAddress(gdi, "D3DKMTCloseAdapter");
    if (!open) out = "D3DKMTOpenAdapterFromHdc missing";
    else {
        KMT_OPENADAPTERFROMHDC oa = {}; oa.hDc = GetDC(NULL);
        LONG so = open(&oa);
        ReleaseDC(NULL, oa.hDc);
        out = fmt("D3DKMTOpenAdapterFromHdc=0x%08lx", so);
        if (so == 0) {
            if (wait) {
                auto ws = std::make_shared<Stats>(); auto wr = std::make_shared<LONG>(0);
                KMT_WAITFORVBLANK wv = {oa.hAdapter, 0, oa.VidPnSourceId};
                bool ok = runTimed([=] { for (int i = 0; i < 30; i++) { double t = nowMs(); *wr = wait(&wv); ws->add(nowMs() - t); if (*wr) break; } }, 3000);
                out += ok ? fmt(" | WaitForVerticalBlankEvent=0x%08lx: %s", *wr, ws->str().c_str()) : std::string(" | WaitForVerticalBlankEvent blocked > 3 s");
                if (!ok) st = ST_FAIL;
                else if (!*wr && ws->avg() > period * 1.5) st = worse(st, ST_WARN);
            } else out += " | WaitForVerticalBlankEvent missing";
            if (scan) {
                KMT_GETSCANLINE gs = {}; gs.hAdapter = oa.hAdapter; gs.VidPnSourceId = oa.VidPnSourceId;
                LONG sr = 0; int inVb = 0, n = 0; UINT lo = ~0u, hi = 0, changes = 0, last = ~0u;
                double t0 = nowMs();
                while (nowMs() - t0 < 60) {
                    if ((sr = scan(&gs))) break;
                    n++; if (gs.InVerticalBlank) inVb++;
                    lo = std::min(lo, gs.ScanLine); hi = std::max(hi, gs.ScanLine);
                    if (gs.ScanLine != last) { changes++; last = gs.ScanLine; }
                    Sleep(0);
                }
                out += sr ? fmt(" | GetScanLine=0x%08lx", sr) : fmt(" | GetScanLine: %d reads, scanline %u..%u, %u changes, in vblank %d", n, lo == ~0u ? 0 : lo, hi, changes, inVb);
            } else out += " | GetScanLine missing";
            if (close) { KMT_CLOSEADAPTER ca = {oa.hAdapter}; close(&ca); }
        }
    }
    // DXGI output vblank wait (DXGI frame-latency and some engines' own pacing).
    HMODULE dx = LoadLibraryA("dxgi.dll");
    typedef HRESULT (WINAPI *PFactory)(REFIID, void**);
    PFactory mk = dx ? (PFactory)GetProcAddress(dx, "CreateDXGIFactory1") : NULL;
    CP<IDXGIFactory1> fac; CP<IDXGIAdapter1> ad; CP<IDXGIOutput> outp;
    if (mk && SUCCEEDED(mk(__uuidof(IDXGIFactory1), PPV(fac))) && SUCCEEDED(fac->EnumAdapters1(0, &ad)) && SUCCEEDED(ad->EnumOutputs(0, &outp))) {
        auto ws = std::make_shared<Stats>(); auto wr = std::make_shared<HRESULT>(S_OK);
        IDXGIOutput* o = outp;
        bool ok = runTimed([=] { for (int i = 0; i < 30; i++) { double t = nowMs(); *wr = o->WaitForVBlank(); ws->add(nowMs() - t); if (FAILED(*wr)) break; } }, 3000);
        if (ok) {
            out += fmt(" | IDXGIOutput::WaitForVBlank=%s: %s", hrs(*wr).c_str(), ws->str().c_str());
            if (SUCCEEDED(*wr) && ws->avg() > period * 1.5) st = worse(st, ST_WARN);
        } else { out += " | IDXGIOutput::WaitForVBlank blocked > 3 s"; st = ST_FAIL; outp.p = NULL; }   // still in use: leak
    } else out += " | no DXGI output";
    return res(st, "%s  (Windows: vblank waits return every %.1f ms; much longer = vsync emulation halves the frame rate, instant = no pacing)",
               out.c_str(), period);
}

// ---- present pacing ----
struct Pacing { Stats frame, call, finish; int frames = 0; double secs = 0; };

std::string pacingStr(const Pacing& p) {
    std::string s = fmt("%.1f fps (%d frames in %.2f s) | frame interval %s | present call %s", p.frames / p.secs, p.frames, p.secs,
                        p.frame.str().c_str(), p.call.str().c_str());
    if (p.finish.n()) s += " | glFinish " + p.finish.str();
    return s;
}

// interval 0: uncapped expected; interval 1: about the refresh rate.
Result judgePacing(const Pacing& p, bool vsync, const std::string& prefix) {
    double hz = refreshHz(), fps = p.secs > 0 ? p.frames / p.secs : 0, period = 1000.0 / hz;
    Status st; const char* why;
    if (!vsync) {
        if (fps >= hz * 1.5) { st = ST_PASS; why = "uncapped as expected"; }
        else if (fps >= hz * 0.9) { st = ST_WARN; why = "capped at the refresh rate although vsync is off"; }
        else { st = ST_FAIL; why = "slower than the refresh rate even without vsync"; }
    } else {
        if (fps > hz * 1.15) { st = ST_WARN; why = "faster than the refresh rate: vsync not honoured"; }
        else if (fps >= hz * 0.85) { st = ST_PASS; why = "matches the refresh rate"; }
        else { st = ST_FAIL; why = "below the refresh rate: presents lose vblanks"; }
    }
    return res(st, "%s%s | refresh=%.0f Hz, %zu frames > 1.5 vblanks | %s  (Windows: %s)", prefix.c_str(), pacingStr(p).c_str(), hz,
               p.frame.above(period * 1.5), why, vsync ? "= refresh rate" : "well above refresh rate");
}

const double RUN_MS = 2000;

template<class F> Pacing pace(F present, const std::function<void()>& draw, const std::function<void()>& after = nullptr, Stats* afterStats = nullptr) {
    Pacing p;
    for (int i = 0; i < 5; i++) { draw(); present(); }   // warm-up: swapchain creation, first frames
    double start = nowMs(), last = start;
    while (nowMs() - start < RUN_MS) {
        MSG m; while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&m);
        draw();
        double c = nowMs();
        if (!present()) break;
        double e = nowMs();
        p.call.add(e - c);
        if (after) { after(); double a = nowMs(); if (afterStats) afterStats->add(a - e); e = a; }
        p.frame.add(e - last); last = e; p.frames++;
    }
    p.secs = (nowMs() - start) / 1000;
    return p;
}

Result glSwap(int interval, bool finish) {
    const int W = 640, H = 480;
    HWND h = makeWindow("VNprobe GL pacing", W, H);
    HDC dc = GetDC(h);
    PIXELFORMATDESCRIPTOR pfd = {sizeof pfd, 1, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER, PFD_TYPE_RGBA, 32};
    pfd.cDepthBits = 24;
    int pf = ChoosePixelFormat(dc, &pfd);
    BOOL set = pf && SetPixelFormat(dc, pf, &pfd);
    HGLRC rc = set ? wglCreateContext(dc) : NULL;
    if (!rc || !wglMakeCurrent(dc, rc)) { ReleaseDC(h, dc); closeWindow(h); return res(ST_FAIL, "no GL context (pf=%d set=%d)", pf, set); }
    typedef BOOL (WINAPI *PSwap)(int);
    typedef int (WINAPI *PGetSwap)(void);
    PSwap setInterval = (PSwap)wglGetProcAddress("wglSwapIntervalEXT");
    PGetSwap getInterval = (PGetSwap)wglGetProcAddress("wglGetSwapIntervalEXT");
    BOOL ok = setInterval ? setInterval(interval) : FALSE;
    int got = getInterval ? getInterval() : -1;
    std::string info = fmt("'%s' wglSwapIntervalEXT(%d)=%s, get=%d | ", (const char*)glGetString(GL_RENDERER), interval,
                           setInterval ? (ok ? "ok" : "FAILED") : "missing", got);
    int frame = 0;
    auto draw = [&] {
        frame++;
        glViewport(0, 0, W, H);
        glClearColor((frame & 1) * 0.3f, 0.2f, 0.3f, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        float x = ((frame % 60) / 30.f) - 1;
        glBegin(GL_QUADS); glColor3f(EXP_R / 255.f, EXP_G / 255.f, EXP_B / 255.f);
        glVertex2f(x, -0.1f); glVertex2f(x + 0.2f, -0.1f); glVertex2f(x + 0.2f, 0.1f); glVertex2f(x, 0.1f); glEnd();
    };
    Stats fin;
    Pacing p = finish ? pace([&] { return SwapBuffers(dc) != FALSE; }, draw, [] { glFinish(); }, &fin)
                      : pace([&] { return SwapBuffers(dc) != FALSE; }, draw);
    p.finish = fin;
    wglMakeCurrent(NULL, NULL); wglDeleteContext(rc); ReleaseDC(h, dc);
    closeWindow(h);
    if (!setInterval) { Result r = judgePacing(p, interval != 0, info); r.st = worse(r.st, ST_WARN); return r; }
    return judgePacing(p, interval != 0, info);
}

Result d3d9Pacing(bool vsync) {
    const int W = 640, H = 480;
    HWND h = makeWindow("VNprobe D3D9 pacing", W, H);
    CP<IDirect3D9> d3d(Direct3DCreate9(D3D_SDK_VERSION));
    if (!d3d) { closeWindow(h); return res(ST_FAIL, "Direct3DCreate9 failed"); }
    D3DPRESENT_PARAMETERS pp = {};
    pp.Windowed = TRUE; pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.BackBufferWidth = W; pp.BackBufferHeight = H;
    pp.BackBufferFormat = D3DFMT_X8R8G8B8; pp.hDeviceWindow = h;
    pp.PresentationInterval = vsync ? D3DPRESENT_INTERVAL_ONE : D3DPRESENT_INTERVAL_IMMEDIATE;
    CP<IDirect3DDevice9> dev;
    HRESULT hr = d3d->CreateDevice(0, D3DDEVTYPE_HAL, h, D3DCREATE_HARDWARE_VERTEXPROCESSING, &pp, &dev);
    if (FAILED(hr)) hr = d3d->CreateDevice(0, D3DDEVTYPE_HAL, h, D3DCREATE_SOFTWARE_VERTEXPROCESSING, &pp, &dev);
    if (FAILED(hr)) { closeWindow(h); return res(ST_FAIL, "CreateDevice %s", hrs(hr).c_str()); }
    int frame = 0; HRESULT pr = S_OK;
    auto draw = [&] {
        frame++;
        dev->Clear(0, NULL, D3DCLEAR_TARGET, D3DCOLOR_XRGB((frame & 1) * 80, 50, 80), 1, 0);
        D3DRECT r = {(frame % 60) * 10, 220, (frame % 60) * 10 + 40, 260};
        dev->Clear(1, &r, D3DCLEAR_TARGET, D3DCOLOR_XRGB(EXP_R, EXP_G, EXP_B), 1, 0);
        dev->BeginScene(); dev->EndScene();
    };
    Pacing p = pace([&] { pr = dev->Present(NULL, NULL, NULL, NULL); return SUCCEEDED(pr); }, draw);
    // GetRasterStatus: some engines spin on InVBlank / the scanline for their own vsync.
    D3DRASTER_STATUS rs = {}; HRESULT hrs_ = S_OK; int n = 0, inVb = 0; UINT lo = ~0u, hi = 0, changes = 0, last = ~0u;
    double t0 = nowMs();
    while (nowMs() - t0 < 60) {
        if (FAILED(hrs_ = dev->GetRasterStatus(0, &rs))) break;
        n++; if (rs.InVBlank) inVb++;
        lo = std::min(lo, rs.ScanLine); hi = std::max(hi, rs.ScanLine);
        if (rs.ScanLine != last) { changes++; last = rs.ScanLine; }
        Sleep(0);
    }
    dev.reset();
    closeWindow(h);
    std::string pre = fmt("Present=%s | GetRasterStatus=%s: %d reads, scanline %u..%u, %u changes, in vblank %d | ", hrs(pr).c_str(),
                          hrs(hrs_).c_str(), n, lo == ~0u ? 0 : lo, hi, changes, inVb);
    return judgePacing(p, vsync, pre);
}

Result dxgiPacing(UINT sync) {
    const int W = 640, H = 480;
    HMODULE m = LoadLibraryA("d3d11.dll");
    auto create = m ? (PFN_D3D11_CREATE_DEVICE_AND_SWAP_CHAIN)GetProcAddress(m, "D3D11CreateDeviceAndSwapChain") : NULL;
    if (!create) return res(ST_SKIP, "d3d11.dll missing");
    HWND h = makeWindow("VNprobe DXGI pacing", W, H);
    DXGI_SWAP_CHAIN_DESC sd = {};
    sd.BufferDesc.Width = W; sd.BufferDesc.Height = H; sd.BufferDesc.Format = DXGI_FORMAT_R8G8B8A8_UNORM;
    sd.SampleDesc.Count = 1; sd.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT; sd.BufferCount = 2; sd.OutputWindow = h; sd.Windowed = TRUE;
    sd.SwapEffect = DXGI_SWAP_EFFECT_DISCARD;
    CP<IDXGISwapChain> sc; CP<ID3D11Device> dev; CP<ID3D11DeviceContext> ctx; D3D_FEATURE_LEVEL fl;
    HRESULT hr = create(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL, 0, NULL, 0, D3D11_SDK_VERSION, &sd, &sc, &dev, &fl, &ctx);
    if (FAILED(hr)) { closeWindow(h); return res(ST_FAIL, "D3D11CreateDeviceAndSwapChain %s", hrs(hr).c_str()); }
    // DISCARD swap chain: buffer 0 always is the current back buffer, one view is enough.
    CP<ID3D11Texture2D> bb; CP<ID3D11RenderTargetView> rtv;
    if (FAILED(hr = sc->GetBuffer(0, __uuidof(ID3D11Texture2D), PPV(bb))) || FAILED(hr = dev->CreateRenderTargetView(bb, NULL, &rtv))) {
        bb.reset(); ctx.reset(); sc.reset(); dev.reset(); closeWindow(h);
        return res(ST_FAIL, "back buffer view %s", hrs(hr).c_str());
    }
    int frame = 0; HRESULT pr = S_OK;
    auto draw = [&] {
        frame++;
        float col[4] = {(frame & 1) * 0.3f, 0.2f, 0.3f, 1};
        ctx->ClearRenderTargetView(rtv, col);
    };
    Pacing p = pace([&] { pr = sc->Present(sync, 0); return SUCCEEDED(pr); }, draw);
    ctx->ClearState(); rtv.reset(); bb.reset(); ctx.reset(); sc.reset(); dev.reset();
    closeWindow(h);
    return judgePacing(p, sync != 0, fmt("Present(%u)=%s | ", sync, hrs(pr).c_str()));
}

}   // namespace

void registerTimingTests() {
    const char* pacing = "frame pacing (games that run slow while idle)";
    addTest("timing.refresh", "vsync / frame pacing", 8000, refresh);
    addTest("timing.sleep0", "busy-wait loops yielding with Sleep(0)/SwitchToThread", 8000, sleep0);
    addTest("timing.sleep1", "frame limiters, text/animation timing", 8000, sleep1);
    addTest("timing.sleep1_noperiod", "games that never call timeBeginPeriod", 8000, sleep1NoPeriod);
    addTest("timing.sleep16", "games sleeping a frame per loop", 8000, sleep16);
    addTest("timing.limiter", "60 fps frame limiters", 10000, limiter);
    addTest("timing.qpc", "every game clock", 8000, qpc);
    addTest("timing.clocks", "timeGetTime/GetTickCount based engines", 8000, clocks);
    addTest("timing.wait", "game loops waiting on events/messages", 8000, waits);
    addTest("timing.waitable_timer", "high-resolution frame limiters (DXVK, modern engines)", 8000, waitableTimers);
    addTest("timing.timesetevent", "engines ticking from multimedia timers", 8000, timeSetEventTest);
    addTest("timing.timer_queue", "thread-pool timers", 8000, timerQueue);
    addTest("timing.wm_timer", "engines ticking from WM_TIMER", 8000, wmTimer);
    addTest("timing.dwm", "DwmFlush-paced games", 10000, dwm);
    addTest("timing.vblank", "vblank waits (D3DKMT, DXGI)", 12000, vblank);
    addTest("timing.gl_swap_interval0", pacing, 15000, [] { return glSwap(0, false); });
    addTest("timing.gl_swap_interval1", pacing, 15000, [] { return glSwap(1, false); });
    addTest("timing.gl_swap_interval1_finish", "OpenGL games calling glFinish after SwapBuffers", 15000, [] { return glSwap(1, true); });
    addTest("timing.d3d9_immediate", pacing, 15000, [] { return d3d9Pacing(false); });
    addTest("timing.d3d9_one", pacing, 15000, [] { return d3d9Pacing(true); });
    addTest("timing.dxgi_present0", pacing, 15000, [] { return dxgiPacing(0); });
    addTest("timing.dxgi_present1", pacing, 15000, [] { return dxgiPacing(1); });
}
