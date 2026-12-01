// Other movie/audio paths: Windows Media Player control, MCI (mciSendString), Video for
// Windows (AVIFile), and an inventory of installed DirectShow filters / VfW codecs.
#include "common.h"
#include <dshow.h>
#include <wmp.h>
#include <vfw.h>
#include <mmsystem.h>
#include <cstring>

static Result wmp(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    HWND hwnd = makeWindow(fmt("VNprobe WMP %s", c.file).c_str(), 640, 360);
    CP<IWMPPlayer> p;
    bool hosted = false;
    // Engines embed the control in a window through ATL.
    HMODULE atl = LoadLibraryA("atl.dll");
    typedef BOOL (WINAPI *PInit)(void);
    typedef HRESULT (WINAPI *PGet)(HWND, IUnknown**);
    PInit init = atl ? (PInit)GetProcAddress(atl, "AtlAxWinInit") : NULL;
    PGet get = atl ? (PGet)GetProcAddress(atl, "AtlAxGetControl") : NULL;
    if (init && get && init()) {
        HWND ax = CreateWindowExA(0, "AtlAxWin", "WMPlayer.OCX", WS_CHILD | WS_VISIBLE, 0, 0, 640, 360, hwnd, NULL, GetModuleHandleW(NULL), NULL);
        CP<IUnknown> u;
        if (ax && SUCCEEDED(get(ax, &u)) && u) hosted = SUCCEEDED(u->QueryInterface(__uuidof(IWMPPlayer), PPV(p)));
    }
    HRESULT hr = S_OK;
    if (!p) hr = CoCreateInstance(__uuidof(WindowsMediaPlayer), NULL, CLSCTX_INPROC_SERVER, __uuidof(IWMPPlayer), PPV(p));
    if (!p) { closeWindow(hwnd); return res(ST_FAIL, "WindowsMediaPlayer not available %s", hrs(hr).c_str()); }
    BSTR url = SysAllocString(path.c_str());
    hr = p->put_URL(url);
    SysFreeString(url);
    CP<IWMPControls> ctl;
    if (SUCCEEDED(p->get_controls(&ctl)) && ctl) ctl->play();
    double t0 = nowMs(), tPlay = 0;
    bool sawPlaying = false, done = false;
    WMPPlayState st = wmppsUndefined;
    HRESULT stateHr = S_OK;
    std::string states;
    while (nowMs() - t0 < c.seconds * 1000 + 12000) {
        WMPPlayState s2 = wmppsUndefined;
        HRESULT sh = p->get_playState(&s2);
        if (FAILED(sh)) { stateHr = sh; break; }
        if (s2 != st) { st = s2; if (states.size() < 80) states += fmt("%d ", (int)st); }
        if (st == wmppsPlaying && !sawPlaying) { sawPlaying = true; tPlay = nowMs(); }
        if (sawPlaying && (st == wmppsMediaEnded || st == wmppsStopped)) { done = true; break; }
        pump(20);
    }
    double el = sawPlaying ? nowMs() - tPlay : 0;
    std::string scr = c.video ? screenInfo(hwnd) : "";
    if (ctl) ctl->stop();
    ctl.reset(); p->close(); p.reset();
    closeWindow(hwnd);
    std::string msg = fmt("%s put_URL=%s states: %s played %.1fs %s", hosted ? "hosted via ATL" : "not hosted (no ATL)", hrs(hr).c_str(), states.c_str(), el / 1000, scr.c_str());
    if (FAILED(stateHr)) return res(ST_FAIL, "get_playState %s: players polling the state never see the movie start or end; %s", hrs(stateHr).c_str(), msg.c_str());
    if (!done) return res(ST_FAIL, "%s; %s", sawPlaying ? "never finished" : "never started", msg.c_str());
    return res(el > c.seconds * 1000 + 1500 ? ST_WARN : ST_PASS, "%s", msg.c_str());
}

static std::string mciErr(MCIERROR e) { wchar_t b[256] = L""; mciGetErrorStringW(e, b, 256); return fmt("%lu '%s'", e, utf8(b).c_str()); }

static Result mci(const Clip& c, const wchar_t* type) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    HWND hwnd = c.video ? makeWindow(fmt("VNprobe MCI %s", c.file).c_str(), 640, 360) : NULL;
    std::wstring cmd = L"open \"" + path + L"\"" + (type ? std::wstring(L" type ") + type : L"") + L" alias vnp";
    if (c.video) cmd += L" style child parent " + std::to_wstring((unsigned long long)(ULONG_PTR)hwnd);
    wchar_t out[128];
    MCIERROR e = mciSendStringW(cmd.c_str(), out, 128, NULL);
    std::string note;
    if (e && c.video) {   // not every MCI driver accepts a parent window
        note = "parent window refused (" + mciErr(e) + ") ";
        cmd = L"open \"" + path + L"\"" + (type ? std::wstring(L" type ") + type : L"") + L" alias vnp";
        e = mciSendStringW(cmd.c_str(), out, 128, NULL);
    }
    bool thirdPartyCodec = strstr(c.file, "mjpeg") || strstr(c.file, "xvid");
    if (e) { closeWindow(hwnd); return res(thirdPartyCodec ? ST_INFO : ST_FAIL, "open: %s%s", mciErr(e).c_str(), thirdPartyCodec ? " (no VfW codec for it; Windows also needs one installed)" : ""); }
    mciSendStringW(L"set vnp time format milliseconds", NULL, 0, NULL);
    if (c.video) mciSendStringW(L"put vnp window at 0 0 640 360", NULL, 0, NULL);
    mciSendStringW(L"status vnp length", out, 128, NULL);
    std::string length = utf8(out);
    double t0 = nowMs();
    e = mciSendStringW(L"play vnp from 0", NULL, 0, NULL);
    if (e) { mciSendStringW(L"close vnp", NULL, 0, NULL); closeWindow(hwnd); return res(ST_FAIL, "play: %s", mciErr(e).c_str()); }
    bool sawPlaying = false, done = false;
    std::string scr;
    while (nowMs() - t0 < c.seconds * 1000 + 10000) {
        mciSendStringW(L"status vnp mode", out, 128, NULL);
        if (!wcscmp(out, L"playing")) sawPlaying = true;
        else if (sawPlaying && (!wcscmp(out, L"stopped") || !wcscmp(out, L"not ready"))) { done = true; break; }
        if (c.video && scr.empty() && nowMs() - t0 > c.seconds * 500) scr = screenInfo(hwnd);
        pump(20);
    }
    double el = nowMs() - t0;
    mciSendStringW(L"close vnp", NULL, 0, NULL);
    closeWindow(hwnd);
    std::string msg = note + fmt("type=%s length=%sms mode=%s played %.1fs %s", type ? utf8(type).c_str() : "auto", length.c_str(), utf8(out).c_str(), el / 1000, scr.c_str());
    if (!done) return res(ST_FAIL, "%s; %s", sawPlaying ? "never finished" : "never reported playing", msg.c_str());
    return res(el > c.seconds * 1000 + 1500 ? ST_WARN : ST_PASS, "%s", msg.c_str());
}

static Result midiFile() {
    // A tiny MIDI file: one note. Older VNs play .mid BGM through the MCI sequencer.
    static const BYTE mid[] = {'M','T','h','d',0,0,0,6,0,0,0,1,0,96,'M','T','r','k',0,0,0,12,
                               0x00,0x90,0x3C,0x40, 0x60,0x80,0x3C,0x00, 0x00,0xFF,0x2F,0x00};
    wchar_t tmp[MAX_PATH]; GetTempPathW(MAX_PATH, tmp);
    std::wstring path = std::wstring(tmp) + L"vnprobe.mid";
    HANDLE f = CreateFileW(path.c_str(), GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    DWORD wr; WriteFile(f, mid, sizeof mid, &wr, NULL); CloseHandle(f);
    std::wstring cmd = L"open \"" + path + L"\" type sequencer alias vnmid";
    MCIERROR e = mciSendStringW(cmd.c_str(), NULL, 0, NULL);
    if (e) { DeleteFileW(path.c_str()); return res(ST_WARN, "open sequencer: %s (MIDI BGM silent)", mciErr(e).c_str()); }
    e = mciSendStringW(L"play vnmid", NULL, 0, NULL);
    wchar_t out[64] = L""; double t0 = nowMs(); bool done = false;
    while (!e && nowMs() - t0 < 5000) { mciSendStringW(L"status vnmid mode", out, 64, NULL); if (!wcscmp(out, L"stopped")) { done = true; break; } pump(20); }
    mciSendStringW(L"close vnmid", NULL, 0, NULL);
    DeleteFileW(path.c_str());
    return res(!e && done ? ST_PASS : ST_WARN, "play=%s finished=%s in %.1fs", e ? mciErr(e).c_str() : "ok", done ? "yes" : "no", (nowMs() - t0) / 1000);
}

static Result aviFile(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    AVIFileInit();
    PAVIFILE af = NULL;
    HRESULT hr = AVIFileOpenW(&af, path.c_str(), OF_READ | OF_SHARE_DENY_NONE, NULL);
    if (FAILED(hr)) { AVIFileExit(); return res(ST_FAIL, "AVIFileOpen %s", hrs(hr).c_str()); }
    PAVISTREAM vs = NULL;
    hr = AVIFileGetStream(af, &vs, streamtypeVIDEO, 0);
    if (FAILED(hr)) { AVIFileRelease(af); AVIFileExit(); return res(ST_FAIL, "no video stream %s", hrs(hr).c_str()); }
    AVISTREAMINFOW si = {}; AVIStreamInfoW(vs, &si, sizeof si);
    char fcc[5] = {}; memcpy(fcc, &si.fccHandler, 4);
    BITMAPINFOHEADER want = {}; want.biSize = sizeof want; want.biWidth = si.rcFrame.right - si.rcFrame.left; want.biHeight = si.rcFrame.bottom - si.rcFrame.top;
    want.biPlanes = 1; want.biBitCount = 32; want.biCompression = BI_RGB;
    PGETFRAME gf = AVIStreamGetFrameOpen(vs, &want);
    bool fallback = false;
    if (!gf) { gf = AVIStreamGetFrameOpen(vs, NULL); fallback = true; }
    // Windows ships VfW decoders for Cinepak and MS Video 1 only.
    bool builtin = !_stricmp(fcc, "cvid") || !_stricmp(fcc, "msvc") || !_stricmp(fcc, "cram") || !_stricmp(fcc, "CRAM");
    if (!gf) { AVIStreamRelease(vs); AVIFileRelease(af); AVIFileExit(); return res(builtin ? ST_FAIL : ST_INFO, "no VfW decompressor for '%s'%s", fcc, builtin ? "" : " (Windows also needs a codec)"); }
    LONG start = AVIStreamStart(vs), len = AVIStreamLength(vs), ok = 0;
    int r = -1, g = -1, b = -1;
    double t0 = nowMs();
    for (LONG i = start; i < start + len; i++) {
        auto* bi = (LPBITMAPINFOHEADER)AVIStreamGetFrame(gf, i);
        if (!bi) continue;
        ok++;
        if (i == start + len / 2) dibCenter(bi, dibBits(bi), r, g, b);
    }
    double el = nowMs() - t0;
    AVIStreamGetFrameClose(gf);
    PAVISTREAM as = NULL; std::string audio = "none";
    if (SUCCEEDED(AVIFileGetStream(af, &as, streamtypeAUDIO, 0))) {
        WAVEFORMATEX wf = {}; LONG sz = sizeof wf; AVIStreamReadFormat(as, AVIStreamStart(as), &wf, &sz);
        audio = fmt("tag 0x%04x %luHz", wf.wFormatTag, wf.nSamplesPerSec);
        AVIStreamRelease(as);
    }
    AVIStreamRelease(vs); AVIFileRelease(af); AVIFileExit();
    const char* j = judgeColor(r, g, b);
    std::string msg = fmt("fcc='%s'%s frames=%ld/%ld decode=%.0f fps colour=%s(%s) audio=%s", fcc, fallback ? " (default format)" : "", ok, len, ok * 1000.0 / el, rgbStr(r, g, b).c_str(), j, audio.c_str());
    if (ok < len || strcmp(j, "ok")) return res(builtin ? ST_FAIL : ST_INFO, "%s", msg.c_str());
    return res(ST_PASS, "%s", msg.c_str());
}

static Result dsFilters() {
    CP<ICreateDevEnum> de;
    HRESULT hr = CoCreateInstance(CLSID_SystemDeviceEnum, NULL, CLSCTX_INPROC_SERVER, IID_ICreateDevEnum, PPV(de));
    if (FAILED(hr)) return res(ST_FAIL, "SystemDeviceEnum %s", hrs(hr).c_str());
    std::string names; int n = 0;
    CP<IEnumMoniker> em;
    if (de->CreateClassEnumerator(CLSID_LegacyAmFilterCategory, &em, 0) == S_OK) {
        IMoniker* m;
        while (em->Next(1, &m, NULL) == S_OK) {
            CP<IPropertyBag> bag;
            if (SUCCEEDED(m->BindToStorage(NULL, NULL, IID_IPropertyBag, PPV(bag)))) {
                VARIANT v; VariantInit(&v);
                if (SUCCEEDED(bag->Read(L"FriendlyName", &v, NULL)) && v.vt == VT_BSTR) { names += utf8(v.bstrVal) + ", "; VariantClear(&v); }
            }
            m->Release(); n++;
        }
    }
    std::string vfw;
    ICINFO ii = {}; ii.dwSize = sizeof ii;
    for (int i = 0; ICInfo(ICTYPE_VIDEO, i, &ii); i++) { char f[5] = {}; memcpy(f, &ii.fccHandler, 4); vfw += std::string(f) + " "; }
    return res(ST_INFO, "%d DirectShow filters: %s\n        VfW codecs: %s", n, names.c_str(), vfw.c_str());
}

void registerOtherMediaTests() {
    addTest("media.inventory", NULL, 15000, dsFilters);
    for (const char* f : {"cinepak_pcm.avi", "msvideo1_adpcm.avi", "mjpeg_pcm.avi", "xvid_mp3.avi"}) {
        const Clip& c = clip(f);
        addTest(("vfw.decode." + std::string(f)).c_str(), "old engines using AVIFile/VfW", 30000, [&c] { return aviFile(c); });
    }
    struct { const char* file; const wchar_t* type; } mcis[] = {
        {"wmv2_wma.wmv", NULL}, {"mpeg1_mp2.mpg", NULL}, {"h264_aac.mp4", NULL}, {"cinepak_pcm.avi", L"avivideo"},
        {"mjpeg_pcm.avi", NULL}, {"tone.mp3", NULL}, {"tone_pcm.wav", L"waveaudio"}};
    for (auto& m : mcis) {
        const Clip& c = clip(m.file); const wchar_t* t = m.type;
        addTest(fmt("mci.play.%s%s", t ? (utf8(t) + ".").c_str() : "", m.file).c_str(), "engines using mciSendString for movies/BGM", (DWORD)(c.seconds * 1000) + 20000, [&c, t] { return mci(c, t); });
    }
    addTest("mci.midi", "older VNs with MIDI BGM", 15000, midiFile);
    for (const char* f : {"wmv2_wma.wmv", "h264_aac.mp4", "tone.mp3"}) {
        const Clip& c = clip(f);
        addTest(("wmp.play." + std::string(f)).c_str(), "engines embedding Windows Media Player", (DWORD)(c.seconds * 1000) + 25000, [&c] { return wmp(c); });
    }
}
