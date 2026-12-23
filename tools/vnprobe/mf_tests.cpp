// Media Foundation: source reader decode, media session + EVR (KiriKiri Z krmovie MP4,
// Senren＊Banka), MFPlay.
#include "common.h"
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <mferror.h>
#include <mfplay.h>
#include <evr.h>
#include <amvideo.h>
#include <cstring>

extern "C" HRESULT WINAPI MFCreateVideoRendererActivate(HWND, IMFActivate**);
static const GUID kQualProp = {0x1bd0ecb0, 0xf8e2, 0x11ce, {0xaa, 0xc6, 0x00, 0x20, 0xaf, 0x0b, 0x99, 0xa3}}; // IQualProp

struct MFScope {
    HRESULT hr;
    MFScope() { hr = MFStartup(MF_VERSION, MFSTARTUP_FULL); }
    ~MFScope() { if (SUCCEEDED(hr)) MFShutdown(); }
};

static std::string fourcc(const GUID& g) {
    DWORD d = g.Data1;
    if (d > 0xffff) { char s[5]; memcpy(s, &d, 4); s[4] = 0; return s; }
    return fmt("0x%lx", d);
}

static Result mfDecode(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MFScope mf;
    if (FAILED(mf.hr)) return res(ST_FAIL, "MFStartup %s", hrs(mf.hr).c_str());
    Status soft = c.mfNative ? ST_FAIL : ST_INFO;   // stock Windows MF cannot open some containers either
    CP<IMFAttributes> a; MFCreateAttributes(&a, 1);
    a->SetUINT32(MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING, TRUE);
    CP<IMFSourceReader> rd;
    HRESULT hr = MFCreateSourceReaderFromURL(path.c_str(), a, &rd);
    if (FAILED(hr)) return res(soft, "MFCreateSourceReaderFromURL %s%s", hrs(hr).c_str(), c.mfNative ? "" : " (Windows also needs extra codecs)");
    rd->SetStreamSelection(MF_SOURCE_READER_ALL_STREAMS, FALSE);
    std::string info;
    UINT32 w = 0, h = 0; LONG stride = 0;
    bool vSel = false, aSel = false;
    HRESULT vhr = S_OK, ahr = S_OK;
    if (c.video) {
        CP<IMFMediaType> nt;
        if (SUCCEEDED(rd->GetNativeMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, &nt))) { GUID s; nt->GetGUID(MF_MT_SUBTYPE, &s); info += "video=" + fourcc(s) + " "; }
        CP<IMFMediaType> t; MFCreateMediaType(&t);
        t->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video); t->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_RGB32);
        vhr = rd->SetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, NULL, t);
        if (SUCCEEDED(vhr)) {
            vSel = true; rd->SetStreamSelection(MF_SOURCE_READER_FIRST_VIDEO_STREAM, TRUE);
            CP<IMFMediaType> cur; rd->GetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, &cur);
            MFGetAttributeSize(cur, MF_MT_FRAME_SIZE, &w, &h);
            stride = (LONG)MFGetAttributeUINT32(cur, MF_MT_DEFAULT_STRIDE, w * 4);
        }
    }
    if (c.audio) {
        CP<IMFMediaType> nt;
        if (SUCCEEDED(rd->GetNativeMediaType(MF_SOURCE_READER_FIRST_AUDIO_STREAM, 0, &nt))) { GUID s; nt->GetGUID(MF_MT_SUBTYPE, &s); info += "audio=" + fourcc(s) + " "; }
        CP<IMFMediaType> t; MFCreateMediaType(&t);
        t->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Audio); t->SetGUID(MF_MT_SUBTYPE, MFAudioFormat_PCM);
        ahr = rd->SetCurrentMediaType(MF_SOURCE_READER_FIRST_AUDIO_STREAM, NULL, t);
        if (SUCCEEDED(ahr)) { aSel = true; rd->SetStreamSelection(MF_SOURCE_READER_FIRST_AUDIO_STREAM, TRUE); }
    }
    if (c.video && !vSel) return res(soft, "%sno RGB32 video output %s", info.c_str(), hrs(vhr).c_str());
    DWORD vIndex = (DWORD)-1;
    if (vSel) { // stream index of the first video stream
        for (DWORD i = 0; i < 8; i++) { CP<IMFMediaType> t; if (FAILED(rd->GetCurrentMediaType(i, &t))) break; GUID m; t->GetGUID(MF_MT_MAJOR_TYPE, &m); if (m == MFMediaType_Video) { vIndex = i; break; } }
    }
    int frames = 0, want = (int)(c.seconds * 15); long long abytes = 0;
    std::string diag;
    GUID outSub = GUID_NULL;
    if (vSel) { CP<IMFMediaType> cur; if (SUCCEEDED(rd->GetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, &cur))) cur->GetGUID(MF_MT_SUBTYPE, &outSub); }
    int r = -1, g = -1, b = -1, eos = 0, need = (vSel ? 1 : 0) + (aSel ? 1 : 0);
    double t0 = nowMs();
    hr = S_OK;
    while (eos < need && nowMs() - t0 < 40000) {
        DWORD idx = 0, flags = 0; LONGLONG ts = 0; CP<IMFSample> s;
        hr = rd->ReadSample(MF_SOURCE_READER_ANY_STREAM, 0, &idx, &flags, &ts, &s);
        if (FAILED(hr)) break;
        if (flags & MF_SOURCE_READERF_ENDOFSTREAM) eos++;
        if (flags & MF_SOURCE_READERF_ERROR) { hr = E_FAIL; break; }
        if (!s) continue;
        if (idx == vIndex) {
            frames++;
            if (frames == want) {
                CP<IMFMediaBuffer> buf;
                BYTE* p; DWORD len;
                if (SUCCEEDED(s->ConvertToContiguousBuffer(&buf)) && SUCCEEDED(buf->Lock(&p, NULL, &len))) {
                    LONG st = stride ? stride : (LONG)w * 4;
                    size_t row = st > 0 ? h / 2 : h - 1 - h / 2;
                    size_t off = row * (size_t)labs(st) + (w / 2) * 4;
                    if (off + 4 <= len) { b = p[off]; g = p[off + 1]; r = p[off + 2]; }
                    // Raw bytes at the centre and at two other spots, for diagnosing conversions.
                    diag = fmt("len=%lu stride=%ld bytes@centre=%02x%02x%02x%02x", len, (long)st, off + 4 <= len ? p[off] : 0,
                               off + 4 <= len ? p[off + 1] : 0, off + 4 <= len ? p[off + 2] : 0, off + 4 <= len ? p[off + 3] : 0);
                    for (size_t q : {len / 4, len / 2 + 64 * 4}) if (q + 4 <= len) diag += fmt(" @%zu=%02x%02x%02x%02x", q, p[q], p[q + 1], p[q + 2], p[q + 3]);
                    buf->Unlock();
                }
            }
        } else {
            DWORD len = 0; s->GetTotalLength(&len); abytes += len;
        }
    }
    double el = nowMs() - t0;
    const char* j = c.video ? judgeColor(r, g, b) : "ok";
    if (c.video) info += "out=" + fourcc(outSub) + " ";
    if (c.video && !colorOk(r, g, b)) info += diag + " ";
    std::string msg = fmt("%s%ux%u frames=%d decode=%.0f fps audio=%s colour=%s(%s)", info.c_str(), w, h, frames, frames * 1000.0 / el,
                          c.audio ? (aSel ? fmt("%lldKB", abytes / 1024).c_str() : ("NO PCM OUTPUT " + hrs(ahr)).c_str()) : "n/a",
                          rgbStr(r, g, b).c_str(), j);
    if (FAILED(hr)) return res(soft, "ReadSample %s; %s", hrs(hr).c_str(), msg.c_str());
    if (eos < need) return res(soft, "never reached end of stream; %s", msg.c_str());
    if ((c.video && (frames == 0 || strcmp(j, "ok"))) || (c.audio && (!aSel || abytes == 0))) return res(soft, "%s", msg.c_str());
    bool slow = c.video && frames * 1000.0 / el < 45;
    return res(slow ? ST_WARN : ST_PASS, "%s%s", slow ? "SLOW DECODE " : "", msg.c_str());
}

static Result mfSession(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MFScope mf;
    const int W = 640, H = 360;
    HWND hwnd = makeWindow(fmt("VNprobe MF session %s", c.file).c_str(), W, H);
    CP<IMFMediaSession> s; CP<IMFSourceResolver> sr; CP<IUnknown> unk; CP<IMFMediaSource> src; CP<IMFPresentationDescriptor> pd; CP<IMFTopology> topo;
    MF_OBJECT_TYPE ot;
    std::string where;
    HRESULT hr = MFCreateMediaSession(NULL, &s);
    if (SUCCEEDED(hr)) hr = MFCreateSourceResolver(&sr);
    if (SUCCEEDED(hr)) { hr = sr->CreateObjectFromURL(path.c_str(), MF_RESOLUTION_MEDIASOURCE, NULL, &ot, &unk); where = "resolve"; }
    if (SUCCEEDED(hr)) hr = unk->QueryInterface(IID_IMFMediaSource, PPV(src));
    if (SUCCEEDED(hr)) { hr = src->CreatePresentationDescriptor(&pd); where = "descriptor"; }
    if (SUCCEEDED(hr)) hr = MFCreateTopology(&topo);
    std::string streams;
    DWORD n = 0;
    if (SUCCEEDED(hr)) pd->GetStreamDescriptorCount(&n);
    for (DWORD i = 0; SUCCEEDED(hr) && i < n; i++) {
        BOOL sel; CP<IMFStreamDescriptor> sd; pd->GetStreamDescriptorByIndex(i, &sel, &sd);
        if (!sel) continue;
        CP<IMFMediaTypeHandler> th; sd->GetMediaTypeHandler(&th);
        GUID major; th->GetMajorType(&major);
        CP<IMFActivate> act;
        if (major == MFMediaType_Video) { hr = MFCreateVideoRendererActivate(hwnd, &act); streams += "video "; }
        else if (major == MFMediaType_Audio) { hr = MFCreateAudioRendererActivate(&act); streams += "audio "; }
        else { pd->DeselectStream(i); continue; }
        where = "renderer activate";
        CP<IMFTopologyNode> sn, on;
        MFCreateTopologyNode(MF_TOPOLOGY_SOURCESTREAM_NODE, &sn);
        sn->SetUnknown(MF_TOPONODE_SOURCE, src); sn->SetUnknown(MF_TOPONODE_PRESENTATION_DESCRIPTOR, pd); sn->SetUnknown(MF_TOPONODE_STREAM_DESCRIPTOR, sd);
        topo->AddNode(sn);
        MFCreateTopologyNode(MF_TOPOLOGY_OUTPUT_NODE, &on);
        on->SetObject(act); on->SetUINT32(MF_TOPONODE_STREAMID, 0); on->SetUINT32(MF_TOPONODE_NOSHUTDOWN_ON_REMOVE, FALSE);
        topo->AddNode(on);
        sn->ConnectOutput(0, on, 0);
    }
    if (SUCCEEDED(hr)) { hr = s->SetTopology(0, topo); where = "SetTopology"; }
    bool started = false, ended = false;
    std::string events;
    double t0 = nowMs(), tStart = 0;
    CP<IMFVideoDisplayControl> dc;
    int ir = -1, ig = -1, ib = -1; HRESULT ihr = E_NOTIMPL; std::string imgInfo; bool sampled = false; std::string scr;
    while (SUCCEEDED(hr) && !ended && nowMs() - t0 < c.seconds * 1000 + 12000) {
        CP<IMFMediaEvent> e;
        HRESULT ehr = s->GetEvent(MF_EVENT_FLAG_NO_WAIT, &e);
        if (ehr == MF_E_NO_EVENTS_AVAILABLE || !e) {
            if (started && c.video && !sampled && nowMs() - tStart > c.seconds * 500) {
                sampled = true;
                if (dc) {
                    BITMAPINFOHEADER bih = {}; bih.biSize = sizeof bih; BYTE* dib = NULL; DWORD cb = 0; LONGLONG ts = 0;
                    ihr = dc->GetCurrentImage(&bih, &dib, &cb, &ts);
                    if (SUCCEEDED(ihr) && dib) {
                    dibCenter(&bih, dib, ir, ig, ib);
                    imgInfo = fmt("img %ldx%ld %ubpp comp=%lu size=%lu ", bih.biWidth, bih.biHeight, bih.biBitCount, bih.biCompression, cb);
                    CoTaskMemFree(dib);
                }
                }
                scr = screenInfo(hwnd);
            }
            pump(5);
            continue;
        }
        MediaEventType t = 0; e->GetType(&t);
        HRESULT st = S_OK; e->GetStatus(&st);
        if (FAILED(st)) { hr = st; where = fmt("event %lu", t); break; }
        if (t == MESessionTopologyStatus) {
            UINT32 ts = MFGetAttributeUINT32(e, MF_EVENT_TOPOLOGY_STATUS, 0);
            if (ts == MF_TOPOSTATUS_READY && !started) {
                if (c.video && SUCCEEDED(MFGetService(s, MR_VIDEO_RENDER_SERVICE, __uuidof(IMFVideoDisplayControl), PPV(dc)))) {
                    RECT rc = {0, 0, W, H}; dc->SetVideoPosition(NULL, &rc);
                }
                PROPVARIANT v; PropVariantInit(&v);
                hr = s->Start(&GUID_NULL, &v); where = "Start";
                tStart = nowMs();
            }
        } else if (t == MESessionStarted) started = true;
        else if (t == MESessionEnded) ended = true;
        else if (t == MEError) { hr = E_FAIL; where = "MEError"; }
        else if (events.size() < 120 && t != MESessionCapabilitiesChanged && t != MESessionNotifyPresentationTime && t != MEEndOfPresentation) events += fmt("%lu ", t);
    }
    double el = started ? nowMs() - tStart : 0;
    CP<IQualProp> stats;
    std::string frames;
    if (dc && SUCCEEDED(dc->QueryInterface(kQualProp, PPV(stats)))) {
        int drawn = 0, later = 0;
        stats->get_FramesDrawn(&drawn);
        frames = fmt("frames=%d ", drawn);
        if (SUCCEEDED(hr) && !ended) { // stuck, or only slow?
            pump(1500);
            stats->get_FramesDrawn(&later);
            frames += later > drawn ? fmt("(still drawing, +%d in 1.5s) ", later - drawn) : std::string("(no more frames) ");
        }
        stats.reset();
    }
    if (s) {
        s->Close();
        double tc = nowMs();
        while (nowMs() - tc < 3000) { CP<IMFMediaEvent> e; if (SUCCEEDED(s->GetEvent(MF_EVENT_FLAG_NO_WAIT, &e)) && e) { MediaEventType t; e->GetType(&t); if (t == MESessionClosed) break; } else pump(5); }
    }
    dc.reset();
    if (src) src->Shutdown();
    if (s) s->Shutdown();
    closeWindow(hwnd);
    Status soft = c.mfNative ? ST_FAIL : ST_INFO;
    std::string img = c.video ? (SUCCEEDED(ihr) ? fmt("image=%s(%s) ", rgbStr(ir, ig, ib).c_str(), judgeColor(ir, ig, ib)) : fmt("image=n/a(%s) ", hrs(ihr).c_str())) : "";
    if (!colorOk(ir, ig, ib)) img += imgInfo;
    std::string msg = fmt("streams: %splayed %.1fs of %.1fs %s%s%s%s", streams.c_str(), el / 1000, c.seconds, frames.c_str(), img.c_str(), scr.c_str(),
                          events.empty() ? "" : (" events: " + events).c_str());
    if (FAILED(hr)) return res(soft, "%s failed %s; %s", where.c_str(), hrs(hr).c_str(), msg.c_str());
    if (!ended) return res(soft, "never ended (stuck / white screen); %s", msg.c_str());
    if (c.video && SUCCEEDED(ihr) && strcmp(judgeColor(ir, ig, ib), "ok")) return res(ST_FAIL, "wrong picture; %s", msg.c_str());
    bool slow = el > c.seconds * 1000 + 1500;
    return res(slow ? ST_WARN : ST_PASS, "%s%s", slow ? "slow (stutter/late end) " : "", msg.c_str());
}

struct MfpCallback : IMFPMediaPlayerCallback {
    bool set = false, playing = false, ended = false; HRESULT err = S_OK; std::string events;
    STDMETHODIMP QueryInterface(REFIID riid, void** ppv) override {
        if (riid == IID_IUnknown || riid == __uuidof(IMFPMediaPlayerCallback)) { *ppv = this; return S_OK; }
        *ppv = NULL; return E_NOINTERFACE;
    }
    STDMETHODIMP_(ULONG) AddRef() override { return 2; }
    STDMETHODIMP_(ULONG) Release() override { return 1; }
    void STDMETHODCALLTYPE OnMediaPlayerEvent(MFP_EVENT_HEADER* h) override {
        if (FAILED(h->hrEvent) && err == S_OK) { err = h->hrEvent; events += fmt("err(type %d %s) ", h->eEventType, hrs(h->hrEvent).c_str()); }
        if (h->eEventType == MFP_EVENT_TYPE_MEDIAITEM_SET) set = true;
        else if (h->eEventType == MFP_EVENT_TYPE_PLAY) playing = true;
        else if (h->eEventType == MFP_EVENT_TYPE_PLAYBACK_ENDED) ended = true;
    }
};

static Result mfPlay(const Clip& c) {
    std::wstring path = mediaPath(c.file);
    if (!fileExists(path)) return res(ST_SKIP, "media missing");
    MFScope mf;
    HWND hwnd = makeWindow(fmt("VNprobe MFPlay %s", c.file).c_str(), 640, 360);
    MfpCallback cb;
    CP<IMFPMediaPlayer> p;
    HRESULT hr = MFPCreateMediaPlayer(path.c_str(), FALSE, 0, &cb, hwnd, &p);
    if (FAILED(hr)) { closeWindow(hwnd); return res(ST_FAIL, "MFPCreateMediaPlayer %s", hrs(hr).c_str()); }
    pumpUntil([&] { return cb.set || FAILED(cb.err); }, 8000);
    double t0 = nowMs();
    if (cb.set) hr = p->Play();
    pumpUntil([&] { return cb.ended || FAILED(cb.err); }, (DWORD)(c.seconds * 1000) + 10000);
    double el = nowMs() - t0;
    std::string scr = screenInfo(hwnd);
    p->Shutdown(); p.reset();
    closeWindow(hwnd);
    std::string msg = fmt("item=%s play=%s ended=%s in %.1fs %s %s", cb.set ? "set" : "NOT SET", hrs(hr).c_str(), cb.ended ? "yes" : "no", el / 1000, scr.c_str(), cb.events.c_str());
    if (!cb.ended || FAILED(cb.err) || FAILED(hr)) return res(ST_FAIL, "%s", msg.c_str());
    return res(el > c.seconds * 1000 + 1500 ? ST_WARN : ST_PASS, "%s", msg.c_str());
}

void registerMFTests() {
    for (int i = 0; i < NCLIPS; i++) {
        const Clip& c = CLIPS[i];
        if (strstr(c.file, ".wav")) continue;
        addTest(("mf.decode." + std::string(c.file)).c_str(), "engines decoding via Media Foundation source reader", 50000, [&c] { return mfDecode(c); });
    }
    const char* session[] = {"h264_aac.mp4", "wmv2_wma.wmv", "h264_1080p.mp4", "mpeg1_mp2.mpg", "tone.mp3"};
    for (const char* f : session) {
        const Clip& c = clip(f);
        addTest(("mf.session." + std::string(f)).c_str(), "KiriKiri Z krmovie MP4 (Senren*Banka etc.), MF players", (DWORD)(c.seconds * 1000) + 25000, [&c] { return mfSession(c); });
    }
    const char* mfp[] = {"h264_aac.mp4", "wmv2_wma.wmv"};
    for (const char* f : mfp) {
        const Clip& c = clip(f);
        addTest(("mf.mfplay." + std::string(f)).c_str(), "MFPlay-based players", (DWORD)(c.seconds * 1000) + 25000, [&c] { return mfPlay(c); });
    }
}
