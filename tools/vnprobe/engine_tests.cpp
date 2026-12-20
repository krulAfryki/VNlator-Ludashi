// Engine-specific movie call patterns (non-KiriKiri engines). Each test replays the exact API
// sequence of an engine family, as documented in tools/vnprobe/engines/*.md:
//   engine.hsp.*        HSP3 `mmplay` (OpenHSP mmman.cpp): MCI strings, "window handle", "put
//                       destination", "play from 0 wait|notify", replay on MM_MCINOTIFY
//   engine.yuris.*      YU-RIS (yu-ris.exe 0.495): mciSendCommand MCI_OPEN "MPEGVideo" with a parent
//                       window + child style, MCI_PUT destination, MCI_PLAY | MCI_NOTIFY
//   engine.mci.*        generic MCI idioms: replay from the notify handler, seek to a position
//   engine.ds.texrenderer*  the DirectX SDK "Texture3D9" pattern (own CBaseVideoRenderer that
//                       accepts only RGB24 / RGB32, AddSourceFilter + FindPin("Output") + Render);
//                       AdvHD/Willplus (If My Heart Had Wings) and many D3D engines
//   engine.ds.notifywindow / click_skip / position_loop  RenderFile + IVideoWindow owner, message
//                       drain, SetNotifyWindow (WM_GRAPHNOTIFY), skip on click, loop via IMediaPosition
//   engine.vfw.*        DrawDib / MCIWnd paths of old engines
#include "common.h"
#include <dshow.h>
#include <mmsystem.h>
#include <digitalv.h>
#include <vfw.h>
#include <cstring>
#include <cmath>

// ---------------------------------------------------------------------------------------------
// A plain window that records the messages engines wait for.
struct MsgLog {
    int notifies[16] = {};          // MM_MCINOTIFY count by wParam (MCI_NOTIFY_*)
    int graphNotify = 0;            // WM_GRAPHNOTIFY
    int mciwndMode = 0;             // MCIWNDM_NOTIFYMODE count
    long lastMode = -1;
    bool sawPlayingMode = false;
    UINT drained[8] = {};           // messages that reached the drain window, see drainIds
    LONG_PTR lastNotifyDevice = 0;
};
static const UINT WM_GRAPHNOTIFY_ = WM_APP + 0x21;
static const UINT drainIds[8] = {WM_KEYDOWN, WM_KEYUP, WM_CHAR, WM_SYSKEYDOWN, WM_SYSKEYUP, WM_LBUTTONDOWN, WM_RBUTTONDOWN, WM_MOUSEMOVE};
static const char* drainNames[8] = {"KEYDOWN", "KEYUP", "CHAR", "SYSKEYDOWN", "SYSKEYUP", "LBUTTONDOWN", "RBUTTONDOWN", "MOUSEMOVE"};

static LRESULT CALLBACK engWndProc(HWND h, UINT msg, WPARAM w, LPARAM l) {
    MsgLog* lg = (MsgLog*)GetWindowLongPtrW(h, GWLP_USERDATA);
    if (lg) {
        if (msg == MM_MCINOTIFY) { if (w < 16) lg->notifies[w]++; lg->lastNotifyDevice = l; return 0; }
        if (msg == WM_GRAPHNOTIFY_) { lg->graphNotify++; return 0; }
        if (msg == MCIWNDM_NOTIFYMODE) {
            lg->mciwndMode++; lg->lastMode = (long)l;
            if (l == MCI_MODE_PLAY) lg->sawPlayingMode = true;
            return 0;
        }
        for (int i = 0; i < 8; i++) if (msg == drainIds[i]) lg->drained[i]++;
    }
    if (msg == WM_CLOSE) return 0;
    if (msg == WM_SYSKEYDOWN || msg == WM_SYSKEYUP || msg == WM_SYSCHAR) return 0;   // no menu loop on Alt
    return DefWindowProcW(h, msg, w, l);
}
static HWND engWindow(const char* title, int w, int h, MsgLog* lg) {
    static bool reg = false;
    if (!reg) {
        WNDCLASSW wc = {};
        wc.lpfnWndProc = engWndProc; wc.hInstance = GetModuleHandleW(NULL);
        wc.hCursor = LoadCursor(NULL, IDC_ARROW); wc.hbrBackground = (HBRUSH)GetStockObject(BLACK_BRUSH);
        wc.lpszClassName = L"VNprobeEngineWnd";
        RegisterClassW(&wc);
        reg = true;
    }
    RECT rc = {0, 0, w, h};
    DWORD style = WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_CLIPCHILDREN;
    AdjustWindowRect(&rc, style, FALSE);
    HWND hwnd = CreateWindowA("VNprobeEngineWnd", title, style, 30, 30, rc.right - rc.left, rc.bottom - rc.top, NULL, NULL, GetModuleHandleW(NULL), NULL);
    SetWindowLongPtrW(hwnd, GWLP_USERDATA, (LONG_PTR)lg);
    ShowWindow(hwnd, SW_SHOW); UpdateWindow(hwnd); SetForegroundWindow(hwnd);
    pump(60);
    return hwnd;
}
static void freeMT_(AM_MEDIA_TYPE& mt) {
    if (mt.cbFormat) CoTaskMemFree(mt.pbFormat);
    if (mt.pUnk) mt.pUnk->Release();
    mt.cbFormat = 0; mt.pbFormat = NULL; mt.pUnk = NULL;
}
static std::string mciErrS(MCIERROR e) {
    if (!e) return "ok";
    wchar_t b[256] = L""; mciGetErrorStringW(e, b, 256);
    return fmt("%lu '%s'", e, utf8(b).c_str());
}
static std::string lowerExt(const char* f) { const char* d = strrchr(f, '.'); std::string s = d ? d : ""; for (auto& c : s) c = (char)tolower(c); return s; }

// ---------------------------------------------------------------------------------------------
// HSP3 mmplay (src/hsp3/win32gui/mmman.cpp): opt 1 = loop (play ... notify, replay on MM_MCINOTIFY
// with stop/close/open), opt 2 = wait (play ... wait blocks until the end).
struct HspMci {
    HWND hwnd; std::wstring path; const Clip& c; std::string log;
    MCIERROR send(const std::wstring& s, std::wstring* out = NULL) {
        wchar_t res[256] = L"";
        MCIERROR e = mciSendStringW(s.c_str(), res, 256, hwnd);
        if (out) *out = res;
        if (e && log.size() < 400) log += fmt("[%s: %s] ", utf8(s.substr(0, s.find(L' '))).c_str(), mciErrS(e).c_str());
        return e;
    }
    MCIERROR open(int x, int y) {
        wchar_t sp[MAX_PATH] = L"";
        if (!GetShortPathNameW(path.c_str(), sp, MAX_PATH)) lstrcpynW(sp, path.c_str(), MAX_PATH);
        bool mpg = lowerExt(c.file) == ".mpg";
        MCIERROR e = send(std::wstring(L"open ") + sp + (mpg ? L" type MPEGVIDEO" : L"") + L" alias myid");
        if (e) return e;
        std::wstring wh;
        if (send(L"where myid source", &wh) == 0) {   // "0 0 w h" -> HSP keeps "w h"
            int a, b, w, h;
            if (swscanf(wh.c_str(), L"%d %d %d %d", &a, &b, &w, &h) == 4) srcW = w, srcH = h;
        }
        send(L"window myid handle " + std::to_wstring((unsigned long long)(ULONG_PTR)hwnd));
        send(L"put myid destination at " + std::to_wstring(x) + L" " + std::to_wstring(y) + L" " + std::to_wstring(srcW) + L" " + std::to_wstring(srcH));
        return 0;
    }
    void close() { send(L"stop myid"); send(L"close myid"); }
    int srcW = 0, srcH = 0;
};

static HWND videoChild(HWND parent, bool visibleOnly = true) {
    // The renderer's window (quartz "ActiveMovie Window") or the MCI driver window, as a child of `parent`.
    HWND best = NULL; int bestArea = 0;
    for (HWND c = GetWindow(parent, GW_CHILD); c; c = GetWindow(c, GW_HWNDNEXT)) {
        RECT r; GetWindowRect(c, &r);
        int a = (r.right - r.left) * (r.bottom - r.top);
        if ((!visibleOnly || IsWindowVisible(c)) && a > bestArea) { best = c; bestArea = a; }
        for (HWND g = GetWindow(c, GW_CHILD); g; g = GetWindow(g, GW_HWNDNEXT)) {
            GetWindowRect(g, &r); a = (r.right - r.left) * (r.bottom - r.top);
            if ((!visibleOnly || IsWindowVisible(g)) && a > bestArea) { best = g; bestArea = a; }
        }
    }
    if (!best && visibleOnly) return videoChild(parent, false);
    return best;
}
static std::string childRectInfo(HWND parent) {
    HWND v = videoChild(parent);
    if (!v) return "video window: none ";
    RECT r; GetWindowRect(v, &r);
    POINT p = {r.left, r.top}; ScreenToClient(parent, &p);
    return fmt("video window at %ld,%ld %ldx%ld%s ", p.x, p.y, r.right - r.left, r.bottom - r.top, IsWindowVisible(v) ? "" : " (hidden)");
}
// Colour of the clip's centre box where the movie should be: x,y,w,h in `parent` client coordinates.
static std::string centrePixel(HWND parent, int x, int y, int w, int h, bool* ok) {
    HDC dc = GetDC(parent);
    COLORREF px = GetPixel(dc, x + w / 2, y + h / 2);
    ReleaseDC(parent, dc);
    int r = px == CLR_INVALID ? -1 : GetRValue(px), g = px == CLR_INVALID ? -1 : GetGValue(px), b = px == CLR_INVALID ? -1 : GetBValue(px);
    const char* j = judgeColor(r, g, b);
    *ok = !strcmp(j, "ok");
    return fmt("centre pixel=%s(%s) ", rgbStr(r, g, b).c_str(), j);
}

static Result hspMmplay(const Clip& c, int opt) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe HSP mmplay %s", c.file).c_str(), 640, 360, &lg);
    HspMci m{hwnd, path, c, ""};
    MCIERROR e = m.open(0, 0);
    if (e) { closeWindow(hwnd); return res(ST_FAIL, "open %s", m.log.c_str()); }
    std::string geo = fmt("source %dx%d ", m.srcW, m.srcH) + childRectInfo(hwnd);
    m.send(L"setaudio myid volume to 800");   // HSP mmvol -200
    std::string msg;
    Status st = ST_PASS;
    double dur = c.seconds * 1000;
    if (opt == 2) {
        double t0 = nowMs();
        e = m.send(L"play myid from 0 wait");
        double el = nowMs() - t0;
        std::wstring mode; m.send(L"status myid mode", &mode);
        m.close();
        msg = fmt("play wait returned after %.2fs (clip %.1fs) mode=%s %s%s", el / 1000, c.seconds, utf8(mode).c_str(), geo.c_str(), m.log.c_str());
        if (e) st = ST_FAIL;
        else if (el < dur * 0.8) { st = ST_FAIL; msg = "\"wait\" ignored: play returned before the movie ended (the script runs on and closes the movie); " + msg; }
        else if (el > dur + 2500) st = ST_WARN;
    } else {
        // Loop: on MM_MCINOTIFY(SUCCESSFUL) HSP does stop + close and plays again (re-open).
        double t0 = nowMs(), tLoop = 0;
        e = m.send(L"play myid from 0 notify");
        int loops = 0;
        std::string loopTimes;
        int seen = 0;
        while (!e && nowMs() - t0 < dur * 2 + 12000 && loops < 2) {
            pump(10);
            if (lg.notifies[MCI_NOTIFY_SUCCESSFUL] > seen) {
                seen = lg.notifies[MCI_NOTIFY_SUCCESSFUL];
                double now = nowMs();
                loopTimes += fmt("%.2fs ", (now - (loops ? tLoop : t0)) / 1000);
                tLoop = now; loops++;
                if (loops < 2) { m.close(); if (!m.open(0, 0)) e = m.send(L"play myid from 0 notify"); }
            }
        }
        m.close();
        msg = fmt("loops=%d/2 loop times %s notifies ok=%d superseded=%d aborted=%d failure=%d %s%s", loops, loopTimes.c_str(),
                  lg.notifies[MCI_NOTIFY_SUCCESSFUL], lg.notifies[MCI_NOTIFY_SUPERSEDED], lg.notifies[MCI_NOTIFY_ABORTED],
                  lg.notifies[MCI_NOTIFY_FAILURE], geo.c_str(), m.log.c_str());
        if (e || loops < 2) { st = ST_FAIL; msg = (loops ? "loop stopped: no MM_MCINOTIFY after the replay; " : "no MM_MCINOTIFY at the end (HSP loop never restarts); ") + msg; }
    }
    closeWindow(hwnd);
    return res(st, "%s", msg.c_str());
}

// HSP with a movie position (mmplay after `pos x,y`): put destination at x y w h, then "where
// destination". MCI rects are x, y, width, height (mciavi32 treats them so).
static Result hspPosition(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe HSP put destination %s", c.file).c_str(), 800, 480, &lg);
    HspMci m{hwnd, path, c, ""};
    if (m.open(80, 40)) { closeWindow(hwnd); return res(ST_FAIL, "open %s", m.log.c_str()); }
    std::wstring where; m.send(L"where myid destination", &where);
    std::string geo = childRectInfo(hwnd);
    m.send(L"play myid from 0");
    pump(1000);
    std::string geo2 = childRectInfo(hwnd);
    bool pixOk = false;
    std::string pix = centrePixel(hwnd, 80, 40, m.srcW, m.srcH, &pixOk);
    m.close();
    closeWindow(hwnd);
    int x = 0, y = 0, w = 0, h = 0;
    swscanf(where.c_str(), L"%d %d %d %d", &x, &y, &w, &h);
    std::string msg = fmt("put destination at 80 40 %d %d -> where destination '%s'; before play: %s; playing: %s%s%s", m.srcW, m.srcH,
                          utf8(where).c_str(), geo.c_str(), geo2.c_str(), pix.c_str(), m.log.c_str());
    // The driver either moves a video window (mciqtz32) or paints into the parent itself (mciavi32):
    // pass when the video window has the requested rect, or nothing covers it and the movie's
    // centre box is drawn at the requested centre.
    char want[64]; snprintf(want, sizeof want, "at 80,40 %dx%d", m.srcW, m.srcH);
    bool winOk = (geo2.find(want) != std::string::npos && geo2.find("(hidden)") == std::string::npos) ||
                 (geo2.find("none") != std::string::npos && pixOk);
    if (!winOk) return res(ST_FAIL, "video not shown at x=80 y=40 with the source size (MCI rects are x y width height); %s", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// Generic: replay from the MM_MCINOTIFY handler without closing ("play x from 0 notify" again):
// the common MCI loop idiom for BGM and background movies.
static Result mciNotifyReplay(const Clip& c, const wchar_t* type) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe MCI notify replay %s", c.file).c_str(), 640, 360, &lg);
    std::wstring open = L"open \"" + path + L"\"" + (type ? std::wstring(L" type ") + type : L"") + L" alias vnloop";
    if (c.video) open += L" style child parent " + std::to_wstring((unsigned long long)(ULONG_PTR)hwnd);
    MCIERROR e = mciSendStringW(open.c_str(), NULL, 0, NULL);
    if (e) { closeWindow(hwnd); return res(ST_FAIL, "open %s", mciErrS(e).c_str()); }
    double t0 = nowMs(), tl = t0;
    e = mciSendStringW(L"play vnloop from 0 notify", NULL, 0, hwnd);
    int loops = 0, seen = 0; std::string times;
    while (!e && loops < 3 && nowMs() - t0 < c.seconds * 3000 + 12000) {
        pump(10);
        if (lg.notifies[MCI_NOTIFY_SUCCESSFUL] > seen) {
            seen = lg.notifies[MCI_NOTIFY_SUCCESSFUL];
            times += fmt("%.2fs ", (nowMs() - tl) / 1000); tl = nowMs(); loops++;
            if (loops < 3) e = mciSendStringW(L"play vnloop from 0 notify", NULL, 0, hwnd);
        }
    }
    wchar_t mode[64] = L""; mciSendStringW(L"status vnloop mode", mode, 64, NULL);
    mciSendStringW(L"close vnloop", NULL, 0, NULL);
    closeWindow(hwnd);
    std::string msg = fmt("loops=%d/3 times %s mode=%s notifies ok=%d superseded=%d aborted=%d %s", loops, times.c_str(), utf8(mode).c_str(),
                          lg.notifies[MCI_NOTIFY_SUCCESSFUL], lg.notifies[MCI_NOTIFY_SUPERSEDED], lg.notifies[MCI_NOTIFY_ABORTED], e ? mciErrS(e).c_str() : "");
    if (loops < 3) return res(ST_FAIL, "%s%s", loops ? "no MM_MCINOTIFY after replaying from the notify handler (loop stops); " : "no MM_MCINOTIFY; ", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// Generic: rewind/seek idioms ("seek x to 0", "seek x to <ms>", "seek x to end", "seek x to start").
static Result mciSeek(const Clip& c, const wchar_t* type) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    std::wstring open = L"open \"" + path + L"\"" + (type ? std::wstring(L" type ") + type : L"") + L" alias vnseek";
    MCIERROR e = mciSendStringW(open.c_str(), NULL, 0, NULL);
    if (e) return res(ST_FAIL, "open %s", mciErrS(e).c_str());
    mciSendStringW(L"set vnseek time format milliseconds", NULL, 0, NULL);
    struct { const wchar_t* cmd; const char* name; long expect; } seeks[] = {
        {L"seek vnseek to 1000", "to 1000", 1000}, {L"seek vnseek to start", "to start", 0},
        {L"seek vnseek to 0", "to 0", 0}, {L"seek vnseek to end", "to end", -1}};
    wchar_t out[64];
    mciSendStringW(L"status vnseek length", out, 64, NULL);
    long len = _wtol(out);
    std::string msg = fmt("length=%ldms ", len);
    int bad = 0;
    for (auto& s : seeks) {
        e = mciSendStringW(s.cmd, NULL, 0, NULL);
        out[0] = 0; mciSendStringW(L"status vnseek position", out, 64, NULL);
        long pos = _wtol(out), want = s.expect < 0 ? len : s.expect;
        bool ok = !e && labs(pos - want) <= 150;
        if (!ok) bad++;
        msg += fmt("[%s: %s pos=%ld%s] ", s.name, mciErrS(e).c_str(), pos, ok ? "" : " WRONG");
    }
    // Play a segment: "play from 1000 to 2000" must stop at 2000 (looping a part of a movie).
    double t0 = nowMs();
    e = mciSendStringW(L"play vnseek from 1000 to 2000 wait", NULL, 0, NULL);
    double el = nowMs() - t0;
    out[0] = 0; mciSendStringW(L"status vnseek position", out, 64, NULL);
    msg += fmt("[play from 1000 to 2000 wait: %s took %.2fs pos=%s]", mciErrS(e).c_str(), el / 1000, utf8(out).c_str());
    mciSendStringW(L"close vnseek", NULL, 0, NULL);
    if (bad || e) return res(ST_FAIL, "%s", msg.c_str());
    return res(el < 700 ? ST_WARN : ST_PASS, "%s%s", el < 700 ? "segment play did not wait " : "", msg.c_str());
}

// YU-RIS: mciSendCommandA(MCI_OPEN, TYPE|ELEMENT|ALIAS|DGV_OPEN_PARENT|DGV_OPEN_WS, "MPEGVideo",
// style WS_CHILD|WS_VISIBLE|WS_CLIPSIBLINGS|WS_CLIPCHILDREN), MCI_PUT DESTINATION|RECT with
// rc = {x, y, x+w, y+h}, MCI_PLAY | MCI_NOTIFY to the game window; stop/close via strings.
static Result yurisMci(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe YU-RIS MCI %s", c.file).c_str(), 640, 360, &lg);
    char pathA[MAX_PATH * 3] = "", devType[] = "MPEGVideo", alias[] = "ysmcimovie";
    WideCharToMultiByte(CP_ACP, 0, path.c_str(), -1, pathA, sizeof pathA, NULL, NULL);
    MCI_DGV_OPEN_PARMSA op = {};
    op.dwCallback = (DWORD_PTR)hwnd;
    op.lpstrDeviceType = devType;
    op.lpstrElementName = pathA;
    op.lpstrAlias = alias;
    op.dwStyle = WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS | WS_CLIPCHILDREN;
    op.hWndParent = hwnd;
    MCIERROR e = mciSendCommandA(0, MCI_OPEN, MCI_OPEN_TYPE | MCI_OPEN_ELEMENT | MCI_OPEN_ALIAS | MCI_DGV_OPEN_PARENT | MCI_DGV_OPEN_WS, (DWORD_PTR)&op);
    if (e) { closeWindow(hwnd); return res(ST_FAIL, "MCI_OPEN MPEGVideo: %s", mciErrS(e).c_str()); }
    MCI_DGV_PUT_PARMS put = {};
    SetRect(&put.rc, 0, 0, 640, 360);
    MCIERROR ePut = mciSendCommandA(op.wDeviceID, MCI_PUT, MCI_DGV_PUT_DESTINATION | MCI_DGV_RECT, (DWORD_PTR)&put);
    std::string geo = childRectInfo(hwnd);
    MCI_PLAY_PARMS pp = {}; pp.dwCallback = (DWORD_PTR)hwnd;
    double t0 = nowMs();
    e = mciSendCommandA(op.wDeviceID, MCI_PLAY, MCI_NOTIFY, (DWORD_PTR)&pp);
    bool done = false;
    while (!e && nowMs() - t0 < c.seconds * 1000 + 10000) {
        pump(10);
        if (lg.notifies[MCI_NOTIFY_SUCCESSFUL]) { done = true; break; }
    }
    double el = nowMs() - t0;
    char out[64] = "";
    mciSendStringA("status ysmcimovie mode", out, 64, NULL);
    mciSendStringA("stop ysmcimovie", NULL, 0, NULL);
    mciSendStringA("close ysmcimovie", NULL, 0, NULL);
    closeWindow(hwnd);
    std::string msg = fmt("put=%s %s play=%s notify after %.2fs mode=%s (notify from device %ld, opened %u)", mciErrS(ePut).c_str(), geo.c_str(),
                          mciErrS(e).c_str(), el / 1000, out, (long)lg.lastNotifyDevice, op.wDeviceID);
    if (e || !done) return res(ST_FAIL, "%s%s", done ? "" : "no MM_MCINOTIFY at the end (engine waits forever) ", msg.c_str());
    return res(el > c.seconds * 1000 + 1500 ? ST_WARN : ST_PASS, "%s", msg.c_str());
}

// ---------------------------------------------------------------------------------------------
// The DirectX SDK Texture3D9 sample's CTextureRenderer (CBaseVideoRenderer that accepts one RGB
// format) re-implemented without the base classes. Engines copied it to put movies into D3D textures.
static const GUID kCLSID_VNTexRenderer = {0x71771540, 0x2017, 0x11cf, {0xae, 0x26, 0x00, 0x20, 0xaf, 0xd7, 0x97, 0x67}};

struct TexRenderer;
struct TRPin : IPin, IMemInputPin {
    TexRenderer* f;
    // IUnknown (shares the filter's ref count)
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override;
    STDMETHODIMP_(ULONG) AddRef() override;
    STDMETHODIMP_(ULONG) Release() override;
    // IPin
    STDMETHODIMP Connect(IPin*, const AM_MEDIA_TYPE*) override { return E_UNEXPECTED; }
    STDMETHODIMP ReceiveConnection(IPin* pin, const AM_MEDIA_TYPE* mt) override;
    STDMETHODIMP Disconnect() override;
    STDMETHODIMP ConnectedTo(IPin** p) override;
    STDMETHODIMP ConnectionMediaType(AM_MEDIA_TYPE* mt) override;
    STDMETHODIMP QueryPinInfo(PIN_INFO* pi) override;
    STDMETHODIMP QueryDirection(PIN_DIRECTION* d) override { *d = PINDIR_INPUT; return S_OK; }
    STDMETHODIMP QueryId(LPWSTR* id) override { *id = (LPWSTR)CoTaskMemAlloc(8); memcpy(*id, L"In", 6); return S_OK; }
    STDMETHODIMP QueryAccept(const AM_MEDIA_TYPE* mt) override;
    STDMETHODIMP EnumMediaTypes(IEnumMediaTypes** e) override;
    STDMETHODIMP QueryInternalConnections(IPin**, ULONG*) override { return E_NOTIMPL; }
    STDMETHODIMP EndOfStream() override;
    STDMETHODIMP BeginFlush() override;
    STDMETHODIMP EndFlush() override;
    STDMETHODIMP NewSegment(REFERENCE_TIME, REFERENCE_TIME, double) override { return S_OK; }
    // IMemInputPin
    STDMETHODIMP GetAllocator(IMemAllocator**) override { return VFW_E_NO_ALLOCATOR; }
    STDMETHODIMP NotifyAllocator(IMemAllocator*, BOOL) override { return S_OK; }
    STDMETHODIMP GetAllocatorRequirements(ALLOCATOR_PROPERTIES*) override { return E_NOTIMPL; }
    STDMETHODIMP Receive(IMediaSample* s) override;
    STDMETHODIMP ReceiveMultiple(IMediaSample** s, long n, long* done) override {
        HRESULT hr = S_OK; *done = 0;
        for (long i = 0; i < n && hr == S_OK; i++) if ((hr = Receive(s[i])) == S_OK) (*done)++;
        return hr;
    }
    STDMETHODIMP ReceiveCanBlock() override { return S_OK; }
};

struct EmptyEnumMT : IEnumMediaTypes {
    LONG ref = 1;
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == IID_IEnumMediaTypes) { *ppv = this; AddRef(); return S_OK; }
        *ppv = NULL; return E_NOINTERFACE;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return InterlockedIncrement(&ref); }
    STDMETHODIMP_(ULONG) Release() override { LONG n = InterlockedDecrement(&ref); if (!n) delete this; return n; }
    STDMETHODIMP Next(ULONG, AM_MEDIA_TYPE**, ULONG* got) override { if (got) *got = 0; return S_FALSE; }
    STDMETHODIMP Skip(ULONG) override { return S_FALSE; }
    STDMETHODIMP Reset() override { return S_OK; }
    STDMETHODIMP Clone(IEnumMediaTypes** e) override { *e = new EmptyEnumMT(); return S_OK; }
    virtual ~EmptyEnumMT() {}
};

struct TexRenderer : IBaseFilter, IAMFilterMiscFlags {
    LONG ref = 1;
    TRPin pin;
    GUID subtype;
    int bpp;
    CRITICAL_SECTION cs;
    IFilterGraph* graph = NULL;          // not AddRef'd (the graph holds us)
    IReferenceClock* clock = NULL;
    FILTER_STATE state = State_Stopped;
    REFERENCE_TIME tStart = 0;
    IPin* peer = NULL;
    AM_MEDIA_TYPE mt = {};
    HANDLE wake;                         // set on Run/Stop/flush: wakes a waiting Receive
    volatile LONG flushing = 0;
    bool eosPending = false;
    // results
    volatile LONG frames = 0, late = 0;
    int w = 0, h = 0, stride = 0, r = -1, g = -1, b = -1, typeChanges = 0;
    LONG lastLen = -1, expectLen = 0;
    double firstTs = -1, lastTs = 0;
    bool eosSent = false, topDown = false;
    std::wstring name;
    TexRenderer(const GUID& sub, int bits) : subtype(sub), bpp(bits) {
        pin.f = this; InitializeCriticalSection(&cs); wake = CreateEventW(NULL, TRUE, FALSE, NULL);
    }
    virtual ~TexRenderer() { if (clock) clock->Release(); if (peer) peer->Release(); freeMT_(mt); CloseHandle(wake); DeleteCriticalSection(&cs); }
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == IID_IBaseFilter || riid == IID_IMediaFilter || riid == IID_IPersist) *ppv = static_cast<IBaseFilter*>(this);
        else if (riid == IID_IAMFilterMiscFlags) *ppv = static_cast<IAMFilterMiscFlags*>(this);
        else { *ppv = NULL; return E_NOINTERFACE; }
        AddRef(); return S_OK;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return InterlockedIncrement(&ref); }
    STDMETHODIMP_(ULONG) Release() override { LONG n = InterlockedDecrement(&ref); if (!n) delete this; return n; }
    STDMETHODIMP GetClassID(CLSID* id) override { *id = kCLSID_VNTexRenderer; return S_OK; }
    void sendEos() {
        if (eosSent || !graph) return;
        eosSent = true;
        IMediaEventSink* sink = NULL;
        if (SUCCEEDED(graph->QueryInterface(IID_IMediaEventSink, (void**)&sink))) {
            sink->Notify(EC_COMPLETE, S_OK, (LONG_PTR)static_cast<IBaseFilter*>(this));
            sink->Release();
        }
    }
    STDMETHODIMP Stop() override {
        EnterCriticalSection(&cs); state = State_Stopped; eosPending = false; eosSent = false; SetEvent(wake); LeaveCriticalSection(&cs);
        return S_OK;
    }
    STDMETHODIMP Pause() override { EnterCriticalSection(&cs); if (state == State_Stopped) eosSent = false; state = State_Paused; ResetEvent(wake); LeaveCriticalSection(&cs); return S_OK; }
    STDMETHODIMP Run(REFERENCE_TIME t) override {
        EnterCriticalSection(&cs);
        tStart = t; state = State_Running; SetEvent(wake);
        if (eosPending) { eosPending = false; sendEos(); }
        LeaveCriticalSection(&cs);
        return S_OK;
    }
    STDMETHODIMP GetState(DWORD, FILTER_STATE* s) override { *s = state; return S_OK; }
    STDMETHODIMP SetSyncSource(IReferenceClock* c) override { EnterCriticalSection(&cs); if (clock) clock->Release(); clock = c; if (c) c->AddRef(); LeaveCriticalSection(&cs); return S_OK; }
    STDMETHODIMP GetSyncSource(IReferenceClock** c) override { *c = clock; if (clock) clock->AddRef(); return S_OK; }
    STDMETHODIMP EnumPins(IEnumPins** e) override;
    STDMETHODIMP FindPin(LPCWSTR id, IPin** p) override { if (!wcscmp(id, L"In")) { *p = &pin; pin.AddRef(); return S_OK; } *p = NULL; return VFW_E_NOT_FOUND; }
    STDMETHODIMP QueryFilterInfo(FILTER_INFO* fi) override { lstrcpynW(fi->achName, name.c_str(), MAX_FILTER_NAME); fi->pGraph = graph; if (graph) graph->AddRef(); return S_OK; }
    STDMETHODIMP JoinFilterGraph(IFilterGraph* g, LPCWSTR n) override { graph = g; name = n ? n : L""; return S_OK; }
    STDMETHODIMP QueryVendorInfo(LPWSTR*) override { return E_NOTIMPL; }
    STDMETHODIMP_(ULONG) GetMiscFlags() override { return AM_FILTER_MISC_FLAGS_IS_RENDERER; }

    bool accept(const AM_MEDIA_TYPE* m) {
        // CTextureRenderer::CheckMediaType: VIDEOINFOHEADER + exactly one RGB subtype.
        return m && m->majortype == MEDIATYPE_Video && m->subtype == subtype && m->formattype == FORMAT_VideoInfo &&
               m->pbFormat && m->cbFormat >= sizeof(VIDEOINFOHEADER) && ((VIDEOINFOHEADER*)m->pbFormat)->bmiHeader.biBitCount == bpp;
    }
    void setType(const AM_MEDIA_TYPE* m) {
        freeMT_(mt); mt = *m;
        if (m->cbFormat) { mt.pbFormat = (BYTE*)CoTaskMemAlloc(m->cbFormat); memcpy(mt.pbFormat, m->pbFormat, m->cbFormat); }
        if (mt.pUnk) mt.pUnk->AddRef();
        auto* vih = (VIDEOINFOHEADER*)mt.pbFormat;
        w = vih->bmiHeader.biWidth; h = abs(vih->bmiHeader.biHeight); topDown = vih->bmiHeader.biHeight < 0;
        stride = ((w * bpp + 31) / 32) * 4;   // CTextureRenderer: m_lVidPitch = (m_lVidWidth * 3 + 3) & ~3
        expectLen = stride * h;
    }
};

struct OnePinEnum : IEnumPins {
    LONG ref = 1; IPin* p; ULONG pos = 0;
    explicit OnePinEnum(IPin* pin) : p(pin) { p->AddRef(); }
    virtual ~OnePinEnum() { p->Release(); }
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == IID_IEnumPins) { *ppv = this; AddRef(); return S_OK; }
        *ppv = NULL; return E_NOINTERFACE;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return InterlockedIncrement(&ref); }
    STDMETHODIMP_(ULONG) Release() override { LONG n = InterlockedDecrement(&ref); if (!n) delete this; return n; }
    STDMETHODIMP Next(ULONG n, IPin** out, ULONG* got) override {
        ULONG k = 0;
        if (n && pos == 0) { out[0] = p; p->AddRef(); pos = 1; k = 1; }
        if (got) *got = k;
        return k == n ? S_OK : S_FALSE;
    }
    STDMETHODIMP Skip(ULONG n) override { pos += n; return pos <= 1 ? S_OK : S_FALSE; }
    STDMETHODIMP Reset() override { pos = 0; return S_OK; }
    STDMETHODIMP Clone(IEnumPins** e) override { auto* c = new OnePinEnum(p); c->pos = pos; *e = c; return S_OK; }
};
STDMETHODIMP TexRenderer::EnumPins(IEnumPins** e) { *e = new OnePinEnum(&pin); return S_OK; }

STDMETHODIMP TRPin::QueryInterface(REFIID riid, void** ppv) {
    if (riid == IID_IUnknown || riid == IID_IPin) *ppv = static_cast<IPin*>(this);
    else if (riid == IID_IMemInputPin) *ppv = static_cast<IMemInputPin*>(this);
    else { *ppv = NULL; return E_NOINTERFACE; }
    AddRef(); return S_OK;
}
STDMETHODIMP_(ULONG) TRPin::AddRef() { return f->AddRef(); }
STDMETHODIMP_(ULONG) TRPin::Release() { return f->Release(); }
STDMETHODIMP TRPin::ReceiveConnection(IPin* p, const AM_MEDIA_TYPE* mt) {
    if (!p || !mt) return E_POINTER;
    EnterCriticalSection(&f->cs);
    HRESULT hr = S_OK;
    if (f->peer) hr = VFW_E_ALREADY_CONNECTED;
    else if (!f->accept(mt)) hr = VFW_E_TYPE_NOT_ACCEPTED;
    else { f->peer = p; p->AddRef(); f->setType(mt); }
    LeaveCriticalSection(&f->cs);
    return hr;
}
STDMETHODIMP TRPin::Disconnect() { EnterCriticalSection(&f->cs); HRESULT hr = f->peer ? S_OK : S_FALSE; if (f->peer) { f->peer->Release(); f->peer = NULL; } LeaveCriticalSection(&f->cs); return hr; }
STDMETHODIMP TRPin::ConnectedTo(IPin** p) { *p = f->peer; if (!f->peer) return VFW_E_NOT_CONNECTED; f->peer->AddRef(); return S_OK; }
STDMETHODIMP TRPin::ConnectionMediaType(AM_MEDIA_TYPE* mt) {
    if (!f->peer) { memset(mt, 0, sizeof *mt); return VFW_E_NOT_CONNECTED; }
    *mt = f->mt;
    if (f->mt.cbFormat) { mt->pbFormat = (BYTE*)CoTaskMemAlloc(f->mt.cbFormat); memcpy(mt->pbFormat, f->mt.pbFormat, f->mt.cbFormat); }
    if (mt->pUnk) mt->pUnk->AddRef();
    return S_OK;
}
STDMETHODIMP TRPin::QueryPinInfo(PIN_INFO* pi) { pi->pFilter = f; f->AddRef(); pi->dir = PINDIR_INPUT; memcpy(pi->achName, L"In", 6); return S_OK; }
STDMETHODIMP TRPin::QueryAccept(const AM_MEDIA_TYPE* mt) { return f->accept(mt) ? S_OK : S_FALSE; }
STDMETHODIMP TRPin::EnumMediaTypes(IEnumMediaTypes** e) { *e = new EmptyEnumMT(); return S_OK; }
STDMETHODIMP TRPin::EndOfStream() {
    EnterCriticalSection(&f->cs);
    if (f->state == State_Running) f->sendEos(); else if (f->state == State_Paused) f->eosPending = true;
    LeaveCriticalSection(&f->cs);
    return S_OK;
}
STDMETHODIMP TRPin::BeginFlush() { InterlockedExchange(&f->flushing, 1); SetEvent(f->wake); return S_OK; }
STDMETHODIMP TRPin::EndFlush() { InterlockedExchange(&f->flushing, 0); EnterCriticalSection(&f->cs); f->eosSent = false; if (f->state != State_Running && f->state != State_Stopped) ResetEvent(f->wake); LeaveCriticalSection(&f->cs); return S_OK; }
STDMETHODIMP TRPin::Receive(IMediaSample* s) {
    if (f->flushing) return S_FALSE;
    if (f->state == State_Stopped) return VFW_E_WRONG_STATE;
    AM_MEDIA_TYPE* nt = NULL;
    if (s->GetMediaType(&nt) == S_OK && nt) {   // dynamic format change (stride)
        EnterCriticalSection(&f->cs);
        if (f->accept(nt)) { f->setType(nt); f->typeChanges++; }
        LeaveCriticalSection(&f->cs);
        freeMT_(*nt); CoTaskMemFree(nt);
    }
    // Preroll: a paused renderer holds the sample until Run (CBaseRenderer).
    while (f->state == State_Paused && !f->flushing) WaitForSingleObject(f->wake, 50);
    if (f->flushing || f->state == State_Stopped) return S_FALSE;
    REFERENCE_TIME ts = 0, te = 0;
    bool timed = SUCCEEDED(s->GetTime(&ts, &te));
    // Schedule on the graph clock like CBaseRenderer.
    if (timed && f->clock) {
        for (;;) {
            REFERENCE_TIME now = 0; f->clock->GetTime(&now);
            LONGLONG due = f->tStart + ts - now;
            if (due <= 0) { if (due < -400000) InterlockedIncrement(&f->late); break; }
            if (f->flushing || f->state != State_Running) return S_FALSE;
            WaitForSingleObject(f->wake, (DWORD)(due / 10000) + 1);
            if (f->flushing || f->state != State_Running) return S_FALSE;
        }
    }
    BYTE* p = NULL; s->GetPointer(&p);
    LONG len = s->GetActualDataLength();
    LONG n = InterlockedIncrement(&f->frames);
    if (timed) { if (f->firstTs < 0) f->firstTs = ts / 1e7; f->lastTs = ts / 1e7; }
    if (n == 45 || (f->r < 0 && n > 45)) {   // mid-clip frame (1.5 s)
        f->lastLen = len;
        if (p && f->w > 0 && len >= f->stride * f->h) {
            const BYTE* q = p + (size_t)(f->h / 2) * f->stride + (size_t)(f->w / 2) * (f->bpp / 8);
            f->b = q[0]; f->g = q[1]; f->r = q[2];
        }
    }
    return S_OK;
}

static std::string pinNames(IBaseFilter* f) {
    std::string s;
    CP<IEnumPins> e;
    if (FAILED(f->EnumPins(&e))) return s;
    IPin* p;
    while (e->Next(1, &p, NULL) == S_OK) {
        PIN_INFO pi = {}; p->QueryPinInfo(&pi);
        if (pi.pFilter) pi.pFilter->Release();
        if (!s.empty()) s += ",";
        s += (pi.dir == PINDIR_OUTPUT ? "out:" : "in:") + utf8(pi.achName);
        p->Release();
    }
    return s;
}
static std::string graphChain(IGraphBuilder* g) {
    std::string s;
    CP<IEnumFilters> e;
    if (FAILED(g->EnumFilters(&e))) return s;
    IBaseFilter* f;
    while (e->Next(1, &f, NULL) == S_OK) {
        FILTER_INFO fi = {};
        if (SUCCEEDED(f->QueryFilterInfo(&fi))) { if (fi.pGraph) fi.pGraph->Release(); if (!s.empty()) s += ", "; s += utf8(fi.achName); }
        f->Release();
    }
    return s;
}

static Result texRenderer(const Clip& c, int bpp) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    CP<IGraphBuilder> g;
    HRESULT hr = CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, PPV(g));
    if (FAILED(hr)) return res(ST_FAIL, "FilterGraph %s", hrs(hr).c_str());
    auto* tr = new TexRenderer(bpp == 24 ? MEDIASUBTYPE_RGB24 : MEDIASUBTYPE_RGB32, bpp);
    hr = g->AddFilter(tr, L"TEXTURERENDERER");
    if (FAILED(hr)) { tr->Release(); return res(ST_FAIL, "AddFilter %s", hrs(hr).c_str()); }
    CP<IBaseFilter> src;
    hr = g->AddSourceFilter(path.c_str(), L"SOURCE", &src);
    if (FAILED(hr)) { tr->Release(); return res(ST_FAIL, "AddSourceFilter %s", hrs(hr).c_str()); }
    std::string pins = pinNames(src);
    CP<IPin> out;
    HRESULT findHr = src->FindPin(L"Output", &out);
    std::string how = fmt("FindPin(Output)=%s ", hrs(findHr).c_str());
    int rendered = 0;
    if (SUCCEEDED(findHr)) { hr = g->Render(out); if (SUCCEEDED(hr)) rendered++; }
    else {
        // Engines that handle WMV (ASF reader pins "Raw Video 0"/"Raw Audio 1") render every output pin.
        CP<IEnumPins> e; src->EnumPins(&e);
        IPin* p;
        while (e->Next(1, &p, NULL) == S_OK) {
            PIN_DIRECTION d; p->QueryDirection(&d);
            if (d == PINDIR_OUTPUT && SUCCEEDED(hr = g->Render(p))) rendered++;
            p->Release();
        }
    }
    std::string chain = graphChain(g);
    IPin* peer = NULL;
    bool connected = SUCCEEDED(tr->pin.ConnectedTo(&peer));
    if (peer) peer->Release();
    if (!rendered || !connected) {
        tr->Release();
        return res(ST_FAIL, "%sRender %s; game renderer (RGB%d only) %s; source pins %s; filters: %s", how.c_str(), hrs(hr).c_str(), bpp,
                   connected ? "connected" : "NOT connected (no decoder offered RGB)", pins.c_str(), chain.c_str());
    }
    CP<IMediaControl> mc; CP<IMediaEventEx> ev;
    g->QueryInterface(IID_IMediaControl, PPV(mc)); g->QueryInterface(IID_IMediaEventEx, PPV(ev));
    double t0 = nowMs();
    hr = mc->Run();
    bool complete = false; std::string evs;
    while (!complete && nowMs() - t0 < c.seconds * 1000 + 10000) {
        long code; LONG_PTR p1, p2;
        while (ev->GetEvent(&code, &p1, &p2, 0) == S_OK) {
            if (code == EC_COMPLETE) complete = true;
            else if ((code == EC_ERRORABORT || code == EC_ERRORABORTEX) && evs.size() < 100) evs += fmt("error %s ", hrs((long)p1).c_str());
            ev->FreeEventParams(code, p1, p2);
        }
        pump(5);
    }
    double el = nowMs() - t0;
    mc->Stop();
    LONG frames = tr->frames, late = tr->late;
    int r = tr->r, gg = tr->g, b = tr->b;
    std::string msg = fmt("%s%dx%d stride=%d%s frames=%ld/%d late=%ld first=%.3fs last=%.3fs sample=%ld/%ld bytes typechanges=%d colour=%s(%s) end=%s %.1fs %sfilters: %s",
                          how.c_str(), tr->w, tr->h, tr->stride, tr->topDown ? " top-down" : "", frames, (int)(c.seconds * 30), late, tr->firstTs, tr->lastTs,
                          tr->lastLen, tr->expectLen, tr->typeChanges, rgbStr(r, gg, b).c_str(), judgeColor(r, gg, b), complete ? "EC_COMPLETE" : "none", el / 1000,
                          evs.c_str(), chain.c_str());
    // Release the graph first: it holds the renderer.
    ev.reset(); mc.reset(); src.reset(); out.reset(); g.reset();
    tr->Release();
    if (FAILED(hr)) return res(ST_FAIL, "Run %s; %s", hrs(hr).c_str(), msg.c_str());
    if (!complete) return res(ST_FAIL, "no EC_COMPLETE (engine waits forever); %s", msg.c_str());
    if (!frames || strcmp(judgeColor(r, gg, b), "ok")) return res(ST_FAIL, "%s", msg.c_str());
    if (frames >= 45 && tr->lastLen >= 0 && tr->lastLen != tr->expectLen) return res(ST_FAIL, "sample size does not match the negotiated RGB%d format; %s", bpp, msg.c_str());
    bool few = frames < c.seconds * 30 * 0.8, slowStart = tr->firstTs > 0.1;
    return res(few || slowStart || el > c.seconds * 1000 + 1500 ? ST_WARN : ST_PASS, "%s%s%s", few ? "frames missing " : "",
               slowStart ? "first sample time not 0 (frozen first frame) " : "", msg.c_str());
}

// ---------------------------------------------------------------------------------------------
// RenderFile + owned video window + message drain + WM_GRAPHNOTIFY (most DirectShow VN engines:
// BGI, CIRCUS, Leaf, older Nitroplus/AliceSoft-era players): input that reaches the video window
// must be posted to the drain (the game's window), or click/key skip never works.
struct DsMovie {
    CP<IGraphBuilder> g; CP<IMediaControl> mc; CP<IMediaEventEx> ev; CP<IVideoWindow> vw; CP<IMediaPosition> mp; CP<IMediaSeeking> ms;
    HRESULT hr = S_OK; std::string setup;
    bool build(const std::wstring& path, HWND hwnd, int w, int h, bool drain) {
        if (FAILED(hr = CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, PPV(g)))) { setup = "FilterGraph " + hrs(hr); return false; }
        if (FAILED(hr = g->RenderFile(path.c_str(), NULL))) { setup = "RenderFile " + hrs(hr); return false; }
        g->QueryInterface(IID_IMediaControl, PPV(mc)); g->QueryInterface(IID_IMediaEventEx, PPV(ev));
        g->QueryInterface(IID_IMediaPosition, PPV(mp)); g->QueryInterface(IID_IMediaSeeking, PPV(ms));
        HRESULT n = ev->SetNotifyWindow((OAHWND)hwnd, WM_GRAPHNOTIFY_, 0);
        setup += fmt("SetNotifyWindow=%s ", hrs(n).c_str());
        if (SUCCEEDED(g->QueryInterface(IID_IVideoWindow, PPV(vw)))) {
            HRESULT a = vw->put_Owner((OAHWND)hwnd);
            HRESULT b = vw->put_WindowStyle(WS_CHILD | WS_CLIPSIBLINGS | WS_CLIPCHILDREN);
            HRESULT d = drain ? vw->put_MessageDrain((OAHWND)hwnd) : S_OK;
            HRESULT e = vw->SetWindowPosition(0, 0, w, h);
            HRESULT f = vw->HideCursor(OATRUE);
            LONG hidden = -5; HRESULT hc = vw->IsCursorHidden(&hidden);
            setup += fmt("owner=%s style=%s drain=%s pos=%s HideCursor=%s IsCursorHidden=%s(%ld) ", hrs(a).c_str(), hrs(b).c_str(), hrs(d).c_str(),
                         hrs(e).c_str(), hrs(f).c_str(), hrs(hc).c_str(), hidden);
            cursorHidden = hidden;
        }
        return true;
    }
    long cursorHidden = -5;
    bool drainEvents(bool& complete, std::string& txt) {
        long code; LONG_PTR p1, p2; bool any = false;
        while (ev && ev->GetEvent(&code, &p1, &p2, 0) == S_OK) {
            any = true;
            if (code == EC_COMPLETE) complete = true;
            else if ((code == EC_ERRORABORT || code == EC_USERABORT) && txt.size() < 100) txt += fmt("ev0x%lx(%s) ", code, hrs((long)p1).c_str());
            ev->FreeEventParams(code, p1, p2);
        }
        return any;
    }
    void teardown() {
        if (mc) mc->Stop();
        if (vw) { vw->put_Visible(OAFALSE); vw->put_MessageDrain((OAHWND)NULL); vw->put_Owner((OAHWND)NULL); }
        if (ev) ev->SetNotifyWindow((OAHWND)NULL, 0, 0);
        vw.reset(); mp.reset(); ms.reset(); ev.reset(); mc.reset(); g.reset();
    }
};

static Result dsNotifyWindow(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe DS notify window %s", c.file).c_str(), 640, 360, &lg);
    DsMovie m;
    if (!m.build(path, hwnd, 640, 360, true)) { m.teardown(); closeWindow(hwnd); return res(ST_FAIL, "%s", m.setup.c_str()); }
    double t0 = nowMs();
    HRESULT hr = m.mc->Run();
    bool complete = false, posted = false; std::string txt;
    HWND video = NULL;
    while (SUCCEEDED(hr) && !complete && nowMs() - t0 < c.seconds * 1000 + 10000) {
        pump(5);
        // Engines read events only when WM_GRAPHNOTIFY arrives.
        if (lg.graphNotify) m.drainEvents(complete, txt);
        if (!posted && nowMs() - t0 > c.seconds * 400) {
            posted = true;
            video = videoChild(hwnd);
            if (video) {
                PostMessageW(video, WM_KEYDOWN, VK_RETURN, 0x001C0001); PostMessageW(video, WM_CHAR, '\r', 0x001C0001);
                PostMessageW(video, WM_KEYUP, VK_RETURN, 0xC01C0001);
                PostMessageW(video, WM_SYSKEYDOWN, VK_RETURN, 0x201C0001); PostMessageW(video, WM_SYSKEYUP, VK_RETURN, 0xE01C0001);
                PostMessageW(video, WM_MOUSEMOVE, 0, MAKELPARAM(100, 100));
                PostMessageW(video, WM_LBUTTONDOWN, MK_LBUTTON, MAKELPARAM(100, 100)); PostMessageW(video, WM_RBUTTONDOWN, MK_RBUTTON, MAKELPARAM(100, 100));
            }
        }
    }
    double el = nowMs() - t0;
    pump(50);
    m.teardown();
    closeWindow(hwnd);
    std::string missing, got;
    for (int i = 0; i < 8; i++) { if (lg.drained[i]) got += std::string(drainNames[i]) + " "; else missing += std::string(drainNames[i]) + " "; }
    std::string msg = fmt("%sWM_GRAPHNOTIFY=%d end=%s %.1fs video window=%s drained: %s%s%s", m.setup.c_str(), lg.graphNotify, complete ? "EC_COMPLETE" : "none",
                          el / 1000, video ? "found" : "NOT FOUND", got.c_str(), missing.empty() ? "" : ("| not forwarded: " + missing).c_str(), txt.c_str());
    if (FAILED(hr)) return res(ST_FAIL, "Run %s; %s", hrs(hr).c_str(), msg.c_str());
    if (!lg.graphNotify || !complete) return res(ST_FAIL, "%s; %s", lg.graphNotify ? "no EC_COMPLETE" : "no WM_GRAPHNOTIFY (engines reading events on the message never see the end)", msg.c_str());
    bool mouseOk = lg.drained[5] && lg.drained[6];
    bool keysOk = lg.drained[0] && lg.drained[1];
    if (!video || !mouseOk || !keysOk) return res(ST_FAIL, "clicks/keys on the movie do not reach the game window (no skip); %s", msg.c_str());
    if (!missing.empty() || m.cursorHidden != OATRUE) return res(ST_WARN, "%s%s", m.cursorHidden != OATRUE ? "HideCursor not kept " : "", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// Skip on click: Stop() mid-movie, then play it again from the start (title movie replayed later).
static Result dsClickSkip(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe DS click skip %s", c.file).c_str(), 640, 360, &lg);
    DsMovie m;
    if (!m.build(path, hwnd, 640, 360, true)) { m.teardown(); closeWindow(hwnd); return res(ST_FAIL, "%s", m.setup.c_str()); }
    HRESULT hr = m.mc->Run();
    bool complete = false; std::string txt;
    pump((DWORD)(c.seconds * 400));
    m.drainEvents(complete, txt);
    double t0 = nowMs();
    HRESULT hs = m.mc->Stop();
    double stopMs = nowMs() - t0;
    OAFilterState st = -1; HRESULT gs = m.mc->GetState(500, &st);
    REFTIME pos = -1; if (m.mp) m.mp->get_CurrentPosition(&pos);
    HRESULT hp = m.mp ? m.mp->put_CurrentPosition(0) : E_NOINTERFACE;
    t0 = nowMs();
    HRESULT hr2 = m.mc->Run();
    complete = false;
    while (SUCCEEDED(hr2) && !complete && nowMs() - t0 < c.seconds * 1000 + 10000) { pump(5); m.drainEvents(complete, txt); }
    double el = nowMs() - t0;
    m.teardown();
    closeWindow(hwnd);
    std::string msg = fmt("Run=%s Stop=%s in %.0fms state=%ld(%s) pos after stop=%.2fs rewind=%s replay=%s end=%s after %.1fs %s", hrs(hr).c_str(), hrs(hs).c_str(),
                          stopMs, (long)st, hrs(gs).c_str(), pos, hrs(hp).c_str(), hrs(hr2).c_str(), complete ? "EC_COMPLETE" : "none", el / 1000, txt.c_str());
    if (FAILED(hr) || FAILED(hs) || FAILED(hr2) || st != State_Stopped) return res(ST_FAIL, "%s", msg.c_str());
    if (!complete) return res(ST_FAIL, "replay after skip never finished; %s", msg.c_str());
    if (stopMs > 500 || el < c.seconds * 1000 * 0.8) return res(ST_WARN, "%s%s", stopMs > 500 ? "slow Stop " : "replay too short (did not restart from 0) ", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// Playback at IMediaSeeking::SetRate(2.0): the graph must finish the clip in about half the time
// (PASS); accepted but still at 1x is WARN, so an accepted-but-ignored rate stays visible.
static Result dsRatePlayback(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe DS rate playback %s", c.file).c_str(), 640, 360, &lg);
    DsMovie m;
    if (!m.build(path, hwnd, 640, 360, false) || !m.ms) { m.teardown(); closeWindow(hwnd); return res(ST_FAIL, "%s no IMediaSeeking", m.setup.c_str()); }
    HRESULT hs = m.ms->SetRate(2.0);
    double t0 = nowMs();
    HRESULT hr = m.mc->Run();
    bool complete = false; std::string txt;
    while (SUCCEEDED(hr) && !complete && nowMs() - t0 < c.seconds * 1000.0 * 3 + 15000) {
        pump(5);
        m.drainEvents(complete, txt);
    }
    double el = nowMs() - t0;
    m.teardown();
    closeWindow(hwnd);
    std::string msg = fmt("SetRate(2)=%s Run=%s %s %.2fs (clip %.2fs) ", hrs(hs).c_str(), hrs(hr).c_str(), complete ? "EC_COMPLETE" : "no EC_COMPLETE", el / 1000, c.seconds);
    if (FAILED(hr) || !complete) return res(ST_FAIL, "%s%s", msg.c_str(), txt.c_str());
    if (FAILED(hs)) return res(ST_FAIL, "%s", msg.c_str());
    if (el < c.seconds * 1000.0 * 0.75) return res(ST_PASS, "%s", msg.c_str());
    return res(ST_WARN, "rate accepted but playback not faster; %s", msg.c_str());
}

// IMediaSeeking range and rate (GetAvailable, SetRate forwarded to the graph's seeking filters,
// GetRate read back), plus the automation and frame-step interfaces. The latter two are not
// implemented in our Wine (WARN), so the gap stays visible in the results.
static Result dsSeekApi(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe DS seek API %s", c.file).c_str(), 640, 360, &lg);
    DsMovie m;
    if (!m.build(path, hwnd, 640, 360, false) || !m.ms) { m.teardown(); closeWindow(hwnd); return res(ST_FAIL, "%s no IMediaSeeking", m.setup.c_str()); }
    LONGLONG earliest = -1, latest = -1, dur = -1;
    HRESULT ha = m.ms->GetAvailable(&earliest, &latest);
    HRESULT hd = m.ms->GetDuration(&dur);
    HRESULT h2 = m.ms->SetRate(2.0);
    double r2 = 0; HRESULT g2 = m.ms->GetRate(&r2);
    HRESULT h1 = m.ms->SetRate(1.0);
    double r1 = 0; HRESULT g1 = m.ms->GetRate(&r1);
    HRESULT hneg = m.ms->SetRate(-1.0);
    m.ms->SetRate(1.0);
    IDispatch* disp = NULL;
    BSTR file = SysAllocString(path.c_str());
    HRESULT hda = m.mc->AddSourceFilter(file, &disp);
    SysFreeString(file);
    if (disp) disp->Release();
    IVideoFrameStep* fs = NULL;
    HRESULT hfs = m.g->QueryInterface(IID_IVideoFrameStep, (void**)&fs);
    HRESULT hcs = E_NOINTERFACE;
    if (SUCCEEDED(hfs)) { hcs = fs->CanStep(1, NULL); fs->Release(); }
    m.teardown();
    closeWindow(hwnd);

    bool fail = false, warn = false;
    std::string msg = fmt("GetAvailable=%s(%lld..%lld) GetDuration=%s(%lld) SetRate(2)=%s GetRate=%s(%.2f) SetRate(1)=%s GetRate=%s(%.2f) "
                          "SetRate(-1)=%s AddSourceFilter=%s IVideoFrameStep=%s CanStep=%s ",
                          hrs(ha).c_str(), (long long)earliest, (long long)latest, hrs(hd).c_str(), (long long)dur, hrs(h2).c_str(),
                          hrs(g2).c_str(), r2, hrs(h1).c_str(), hrs(g1).c_str(), r1, hrs(hneg).c_str(), hrs(hda).c_str(),
                          hrs(hfs).c_str(), hrs(hcs).c_str());
    if (ha == E_NOTIMPL) { warn = true; msg += "[GetAvailable not implemented] "; }
    else if (FAILED(ha)) { fail = true; msg += "[GetAvailable failed] "; }
    else if (earliest < 0 || latest < earliest) { fail = true; msg += "[GetAvailable range invalid] "; }
    if (FAILED(h2) || FAILED(g2) || fabs(r2 - 2.0) > 1e-9) { fail = true; msg += "[SetRate(2.0) on a file graph not applied] "; }
    if (FAILED(h1) || FAILED(g1) || fabs(r1 - 1.0) > 1e-9) { fail = true; msg += "[SetRate(1.0) not applied] "; }
    if (hda == E_NOTIMPL) { warn = true; msg += "[IMediaControl::AddSourceFilter not implemented] "; }
    else if (FAILED(hda)) { fail = true; msg += "[AddSourceFilter failed] "; }
    if (FAILED(hfs)) { warn = true; msg += "[no IVideoFrameStep] "; }
    else if (hcs == E_NOTIMPL) { warn = true; msg += "[IVideoFrameStep not implemented] "; }
    if (fail) return res(ST_FAIL, "%s", msg.c_str());
    return res(warn ? ST_WARN : ST_PASS, "%s", msg.c_str());
}

// IVideoWindow::GetRestorePosition of an owned (child) video window: the restored rectangle must
// be the one get_Left/get_Top/get_Width/get_Height report while the window is not min/maximized.
static Result dsRestorePosition(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe DS restore position %s", c.file).c_str(), 640, 360, &lg);
    DsMovie m;
    if (!m.build(path, hwnd, 640, 360, false) || !m.vw) { m.teardown(); closeWindow(hwnd); return res(ST_FAIL, "%s no IVideoWindow", m.setup.c_str()); }
    m.vw->SetWindowPosition(40, 30, 320, 240);
    pump(300);
    LONG l = -1, t = -1, w = -1, h = -1;
    HRESULT hl = m.vw->get_Left(&l), ht = m.vw->get_Top(&t), hw = m.vw->get_Width(&w), hh = m.vw->get_Height(&h);
    LONG rl = -2, rt = -2, rw = -2, rh = -2;
    HRESULT hr = m.vw->GetRestorePosition(&rl, &rt, &rw, &rh);
    HRESULT hnull = m.vw->GetRestorePosition(NULL, &rt, &rw, &rh);
    m.teardown();
    closeWindow(hwnd);
    std::string msg = fmt("get_*=%s%s%s%s %ld,%ld %ldx%ld restore=%s %ld,%ld %ldx%ld NULL=%s ",
                          hrs(hl).c_str(), hrs(ht).c_str(), hrs(hw).c_str(), hrs(hh).c_str(), l, t, w, h,
                          hrs(hr).c_str(), rl, rt, rw, rh, hrs(hnull).c_str());
    if (FAILED(hl) || FAILED(ht) || FAILED(hw) || FAILED(hh)) return res(ST_FAIL, "get_Left/Top/Width/Height failed; %s", msg.c_str());
    if (FAILED(hr)) return res(ST_FAIL, "GetRestorePosition %s; %s", hrs(hr).c_str(), msg.c_str());
    if (rl != l || rt != t || rw != w || rh != h) return res(ST_FAIL, "restore rectangle differs from the window; %s", msg.c_str());
    if (hnull != E_POINTER) return res(ST_FAIL, "NULL output pointer not rejected with E_POINTER; %s", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// Loop with IMediaPosition (ActiveMovie-era code): get_Duration, CanSeekBackward, and on
// EC_COMPLETE put_CurrentPosition(0) while running.
static Result dsPositionLoop(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe DS position loop %s", c.file).c_str(), 640, 360, &lg);
    DsMovie m;
    if (!m.build(path, hwnd, 640, 360, false) || !m.mp) { m.teardown(); closeWindow(hwnd); return res(ST_FAIL, "%s no IMediaPosition", m.setup.c_str()); }
    REFTIME dur = 0; HRESULT hd = m.mp->get_Duration(&dur);
    LONG fwd = -5, back = -5;
    HRESULT hf = m.mp->CanSeekForward(&fwd), hb = m.mp->CanSeekBackward(&back);
    REFTIME preroll = -1; HRESULT hpr = m.mp->get_PrerollTime(&preroll);
    double rate = 0; HRESULT hrt = m.mp->get_Rate(&rate);
    std::string info = fmt("duration=%.2fs(%s) CanSeekForward=%s(%ld) CanSeekBackward=%s(%ld) PrerollTime=%s rate=%.1f(%s) ", dur, hrs(hd).c_str(),
                           hrs(hf).c_str(), fwd, hrs(hb).c_str(), back, hrs(hpr).c_str(), rate, hrs(hrt).c_str());
    double t0 = nowMs(), tl = t0;
    HRESULT hr = m.mc->Run();
    int loops = 0; std::string times, txt;
    while (SUCCEEDED(hr) && loops < 3 && nowMs() - t0 < c.seconds * 3000 + 15000) {
        pump(5);
        bool complete = false;
        m.drainEvents(complete, txt);
        if (complete) {
            loops++;
            times += fmt("%.2fs ", (nowMs() - tl) / 1000); tl = nowMs();
            if (loops < 3) { m.mp->put_CurrentPosition(0); m.mc->Run(); }
        }
    }
    m.teardown();
    closeWindow(hwnd);
    std::string msg = info + fmt("loops=%d/3 times %s%s", loops, times.c_str(), txt.c_str());
    if (FAILED(hr) || loops < 3) return res(ST_FAIL, "%s", msg.c_str());
    // Engines check CanSeekBackward before rewinding; E_NOTIMPL / OAFALSE makes them rebuild or stop.
    if (FAILED(hb) || FAILED(hf) || back != OATRUE) return res(ST_FAIL, "IMediaPosition::CanSeekBackward/Forward unusable (engines that check it never loop); %s", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

// ---------------------------------------------------------------------------------------------
// Video for Windows: DrawDib (KiriKiri 2 / old engines draw AVI frames with DrawDibDraw; the
// compressed variant lets DrawDib run the decompressor itself).
static Result vfwDrawDib(const Clip& c, bool compressed) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    AVIFileInit();
    PAVISTREAM vs = NULL;
    HRESULT hr = AVIStreamOpenFromFileW(&vs, path.c_str(), streamtypeVIDEO, 0, OF_READ | OF_SHARE_DENY_NONE, NULL);
    if (FAILED(hr)) { AVIFileExit(); return res(ST_FAIL, "AVIStreamOpenFromFile %s", hrs(hr).c_str()); }
    HWND hwnd = makeWindow(fmt("VNprobe DrawDib %s", c.file).c_str(), 640, 480);
    HDRAWDIB hdd = DrawDibOpen();
    HDC dc = GetDC(hwnd);
    LONG start = AVIStreamStart(vs), len = AVIStreamLength(vs), mid = start + len / 2;
    std::vector<BYTE> fmtBuf; LONG fsz = 0;
    AVIStreamReadFormat(vs, start, NULL, &fsz);
    fmtBuf.resize(fsz > 0 ? fsz : 64);
    AVIStreamReadFormat(vs, start, fmtBuf.data(), &fsz);
    auto* fmtBih = (BITMAPINFOHEADER*)fmtBuf.data();
    char fcc[5] = {}; memcpy(fcc, &fmtBih->biCompression, 4);
    int drawn = 0, fails = 0;
    double t0 = nowMs();
    std::string how;
    if (compressed) {
        // DrawDibBegin with the compressed format, then every frame's bits (key frame first).
        how = "compressed bits";
        BOOL ok = DrawDibBegin(hdd, dc, 640, 480, fmtBih, fmtBih->biWidth, abs(fmtBih->biHeight), 0);
        if (!ok) fails++;
        std::vector<BYTE> buf(1 << 20);
        for (LONG i = start; i <= mid; i++) {
            LONG bytes = 0, samples = 0;
            if (FAILED(AVIStreamRead(vs, i, 1, buf.data(), (LONG)buf.size(), &bytes, &samples))) { fails++; continue; }
            fmtBih->biSizeImage = bytes;
            if (DrawDibDraw(hdd, dc, 0, 0, 640, 480, fmtBih, buf.data(), 0, 0, fmtBih->biWidth, abs(fmtBih->biHeight), bytes ? 0 : DDF_SAME_DRAW)) drawn++; else fails++;
        }
        DrawDibEnd(hdd);
    } else {
        how = "decoded frames (AVIStreamGetFrame)";
        PGETFRAME gf = AVIStreamGetFrameOpen(vs, NULL);
        if (!gf) fails++;
        for (LONG i = start; gf && i <= mid; i++) {
            auto* bi = (LPBITMAPINFOHEADER)AVIStreamGetFrame(gf, i);
            if (!bi) { fails++; continue; }
            if (DrawDibDraw(hdd, dc, 0, 0, 640, 480, bi, (LPVOID)dibBits(bi), 0, 0, bi->biWidth, abs(bi->biHeight), 0)) drawn++; else fails++;
        }
        if (gf) AVIStreamGetFrameClose(gf);
    }
    double el = nowMs() - t0;
    GdiFlush();
    COLORREF px = GetPixel(dc, 320, 240);
    ReleaseDC(hwnd, dc);
    DrawDibClose(hdd);
    AVIStreamRelease(vs); AVIFileExit();
    closeWindow(hwnd);
    int r = px == CLR_INVALID ? -1 : GetRValue(px), g = px == CLR_INVALID ? -1 : GetGValue(px), b = px == CLR_INVALID ? -1 : GetBValue(px);
    const char* j = judgeColor(r, g, b);
    std::string msg = fmt("%s fcc='%s' drawn=%d/%ld fails=%d %.0f fps window centre=%s(%s)", how.c_str(), fcc, drawn, mid - start + 1, fails,
                          drawn * 1000.0 / (el > 1 ? el : 1), rgbStr(r, g, b).c_str(), j);
    if (!drawn || strcmp(j, "ok")) return res(ST_FAIL, "%s", msg.c_str());
    return res(fails ? ST_WARN : ST_PASS, "%s", msg.c_str());
}

// MCIWnd (msvfw32): MCIWndCreate child window without a play bar, MCIWndPlay, wait for the
// MCIWNDM_NOTIFYMODE "stopped" after "playing".
static Result mciWnd(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MsgLog lg;
    HWND hwnd = engWindow(fmt("VNprobe MCIWnd %s", c.file).c_str(), 640, 360, &lg);
    HWND mw = MCIWndCreateW(hwnd, GetModuleHandleW(NULL), WS_CHILD | WS_VISIBLE | MCIWNDF_NOPLAYBAR | MCIWNDF_NOMENU | MCIWNDF_NOTIFYMODE | MCIWNDF_NOERRORDLG, path.c_str());
    if (!mw) { closeWindow(hwnd); return res(ST_FAIL, "MCIWndCreate failed (%lu)", GetLastError()); }
    LONG err = MCIWndGetError(mw, NULL, 0);
    RECT r = {0, 0, 640, 360};
    MCIWndPutDest(mw, &r);
    double t0 = nowMs();
    LONG pe = MCIWndPlay(mw);
    bool done = false;
    while (nowMs() - t0 < c.seconds * 1000 + 10000) {
        pump(10);
        if (lg.sawPlayingMode && lg.lastMode == MCI_MODE_STOP) { done = true; break; }
    }
    double el = nowMs() - t0;
    LONG mode = MCIWndGetMode(mw, NULL, 0);
    MCIWndDestroy(mw);
    closeWindow(hwnd);
    std::string msg = fmt("open err=%ld play=%ld notifymode msgs=%d sawPlaying=%d last=%ld mode=%ld after %.1fs", err, pe, lg.mciwndMode, lg.sawPlayingMode, lg.lastMode, mode, el / 1000);
    if (err || pe || !done) return res(ST_FAIL, "%s%s", done ? "" : "no MCIWNDM_NOTIFYMODE stop after play; ", msg.c_str());
    return res(el > c.seconds * 1000 + 1500 ? ST_WARN : ST_PASS, "%s", msg.c_str());
}

void registerEngineTests() {
    // HSP3 mmplay: opt 2 (wait) and 1 (loop via notify). .mpg -> "type MPEGVIDEO", .wmv/.avi auto type.
    for (const char* f : {"mpeg1_mp2.mpg", "wmv2_wma.wmv", "cinepak_pcm.avi"}) {
        const Clip& c = clip(f);
        DWORD t = (DWORD)(c.seconds * 1000);
        addTest(fmt("engine.hsp.mmplay_wait.%s", f).c_str(), "HSP3 games (mmplay mode 2: play ... wait)", t + 20000, [&c] { return hspMmplay(c, 2); });
        addTest(fmt("engine.hsp.mmplay_loop.%s", f).c_str(), "HSP3 games (mmplay mode 1: replay on MM_MCINOTIFY)", t * 2 + 25000, [&c] { return hspMmplay(c, 1); });
    }
    addTest("engine.hsp.put_destination.mpeg1_mp2.mpg", "HSP3 games with a movie position (put destination at x y w h)", 20000, [] { return hspPosition(clip("mpeg1_mp2.mpg")); });
    addTest("engine.hsp.put_destination.cinepak_pcm.avi", "HSP3 games with a movie position (put destination at x y w h)", 20000, [] { return hspPosition(clip("cinepak_pcm.avi")); });
    for (const char* f : {"mpeg1_mp2.mpg", "wmv2_wma.wmv"}) {
        const Clip& c = clip(f);
        addTest(fmt("engine.yuris.mci_notify.%s", f).c_str(), "YU-RIS (MCI_OPEN MPEGVideo child window, MCI_PLAY|MCI_NOTIFY)", (DWORD)(c.seconds * 1000) + 20000, [&c] { return yurisMci(c); });
    }
    struct { const char* f; const wchar_t* type; } loops[] = {{"mpeg1_mp2.mpg", L"mpegvideo"}, {"tone.mp3", L"mpegvideo"}, {"tone_pcm.wav", L"waveaudio"}, {"cinepak_pcm.avi", L"avivideo"}};
    for (auto& l : loops) {
        const Clip& c = clip(l.f); const wchar_t* t = l.type;
        addTest(fmt("engine.mci.notify_replay.%s", l.f).c_str(), "engines looping BGM/movies by replaying from MM_MCINOTIFY", (DWORD)(c.seconds * 3000) + 25000, [&c, t] { return mciNotifyReplay(c, t); });
    }
    struct { const char* f; const wchar_t* type; } seeks[] = {{"mpeg1_mp2.mpg", L"mpegvideo"}, {"tone.mp3", L"mpegvideo"}, {"cinepak_pcm.avi", L"avivideo"}};
    for (auto& s : seeks) {
        const Clip& c = clip(s.f); const wchar_t* t = s.type;
        addTest(fmt("engine.mci.seek.%s", s.f).c_str(), "engines rewinding/seeking MCI movies and BGM", 20000, [&c, t] { return mciSeek(c, t); });
    }
    for (const char* f : {"mpeg1_mp2.mpg", "wmv2_wma.wmv", "xvid_mp3.avi", "h264_aac.mp4"}) {
        const Clip& c = clip(f);
        addTest(fmt("engine.ds.texrenderer24.%s", f).c_str(), "own RGB24 renderer filter (DirectX SDK Texture3D9; AdvHD/Willplus, D3D engines)", (DWORD)(c.seconds * 1000) + 25000, [&c] { return texRenderer(c, 24); });
    }
    for (const char* f : {"mpeg1_mp2.mpg", "wmv2_wma.wmv", "xvid_mp3.avi"}) {
        const Clip& c = clip(f);
        addTest(fmt("engine.ds.texrenderer32.%s", f).c_str(), "own RGB32 renderer filter (D3D texture movie players)", (DWORD)(c.seconds * 1000) + 25000, [&c] { return texRenderer(c, 32); });
    }
    for (const char* f : {"mpeg1_mp2.mpg", "wmv2_wma.wmv"}) {
        const Clip& c = clip(f);
        DWORD t = (DWORD)(c.seconds * 1000);
        addTest(fmt("engine.ds.notifywindow.%s", f).c_str(), "DirectShow engines: owner window, message drain, WM_GRAPHNOTIFY", t + 25000, [&c] { return dsNotifyWindow(c); });
        addTest(fmt("engine.ds.click_skip.%s", f).c_str(), "skipping a movie (Stop) and replaying it", t * 2 + 25000, [&c] { return dsClickSkip(c); });
        addTest(fmt("engine.ds.position_loop.%s", f).c_str(), "looping background movies with IMediaPosition", t * 3 + 30000, [&c] { return dsPositionLoop(c); });
        addTest(fmt("engine.ds.rate_playback.%s", f).c_str(), "playback at SetRate(2.0) finishes in about half the time", t * 2 + 25000, [&c] { return dsRatePlayback(c); });
        addTest(fmt("engine.ds.seekapi.%s", f).c_str(), "seek range and rate (GetAvailable, SetRate/GetRate), AddSourceFilter, IVideoFrameStep", t * 2 + 25000, [&c] { return dsSeekApi(c); });
    }
    {
        const Clip& c = clip("mpeg1_mp2.mpg");
        addTest("engine.ds.restore_position.mpeg1_mp2.mpg", "owned video window: GetRestorePosition equals the window rectangle", 20000, [&c] { return dsRestorePosition(c); });
    }
    for (const char* f : {"cinepak_pcm.avi", "msvideo1_adpcm.avi"}) {
        const Clip& c = clip(f);
        addTest(fmt("engine.vfw.drawdib.%s", f).c_str(), "old engines drawing AVI frames with DrawDib", 20000, [&c] { return vfwDrawDib(c, false); });
        addTest(fmt("engine.vfw.drawdib_compressed.%s", f).c_str(), "old engines passing compressed AVI frames to DrawDib", 20000, [&c] { return vfwDrawDib(c, true); });
    }
    for (const char* f : {"cinepak_pcm.avi", "mpeg1_mp2.mpg"}) {
        const Clip& c = clip(f);
        addTest(fmt("engine.vfw.mciwnd.%s", f).c_str(), "old engines embedding an MCIWnd window", (DWORD)(c.seconds * 1000) + 20000, [&c] { return mciWnd(c); });
    }
}
