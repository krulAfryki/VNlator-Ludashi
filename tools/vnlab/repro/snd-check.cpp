// Sound cases of visual novels with known signals. One case per process; snd-check.sh records the
// sink, snd-check.py judges. "noise" signals are a fixed pseudo random sequence, so at 48 kHz the
// recording must contain the very same samples; "tone" signals are left 1000 Hz, right 1600 Hz.
// Build: i686-w64-mingw32-g++ -O2 -static snd-check.cpp -o snd-check.exe -ldsound -lwinmm -lmsacm32 -lole32 -luuid -ldxguid -lstrmiids
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <initguid.h>
#include <mmsystem.h>
#include <mmreg.h>
#include <msacm.h>
#include <dsound.h>
#include <xaudio2.h>
#include <dshow.h>
#include <cstdio>
#include <cmath>
#include <cstring>
#include <string>
#include <vector>

#define CK(x) do { HRESULT h_ = (x); if (FAILED(h_)) { printf("FAIL %s line %d %08lx\n", #x, __LINE__, h_); exit(1); } } while (0)
typedef std::vector<unsigned char> Bytes;
static double now() { static LARGE_INTEGER f; LARGE_INTEGER c; if (!f.QuadPart) QueryPerformanceFrequency(&f); QueryPerformanceCounter(&c); return c.QuadPart * 1000.0 / f.QuadPart; }
static void mark(const char *what) { // wall clock, compared with the recorder's
    FILETIME ft; GetSystemTimePreciseAsFileTime(&ft); ULARGE_INTEGER u; u.LowPart = ft.dwLowDateTime; u.HighPart = ft.dwHighDateTime;
    printf("MARK %s %.4f\n", what, u.QuadPart / 1e7 - 11644473600.0); }
struct Fmt { int rate, bits, ch; };
static WAVEFORMATEX wfx(Fmt f) {
    WAVEFORMATEX w = {}; w.wFormatTag = 1; w.nChannels = f.ch; w.nSamplesPerSec = f.rate; w.wBitsPerSample = f.bits;
    w.nBlockAlign = f.ch * f.bits / 8; w.nAvgBytesPerSec = f.rate * w.nBlockAlign; return w; }
static const Fmt F48 = { 48000, 16, 2 }, F44 = { 44100, 16, 2 };

static void put(unsigned char *&p, int bits, double v) {
    if (bits == 8) *p++ = (unsigned char)(128 + lrint(v * 127));
    else { short s = (short)lrint(v * 32767); memcpy(p, &s, 2); p += 2; } }
static Bytes tone(Fmt f, int frames, double amp = 0.25, double hzl = 1000, double hzr = 1600) {
    Bytes d(frames * f.ch * f.bits / 8); unsigned char *p = d.data();
    for (int i = 0; i < frames; i++) for (int c = 0; c < f.ch; c++) put(p, f.bits, amp * sin(2 * M_PI * (c ? hzr : hzl) * i / f.rate));
    return d; }
static Bytes noise(int frames) { // 16-bit stereo, |sample| <= 8191; the same generator is in snd-check.py
    Bytes d(frames * 4); short *s = (short *)d.data(); unsigned int x = 12345;
    for (int i = 0; i < frames * 2; i++) { x = x * 1103515245u + 12345u; s[i] = (short)((int)((x >> 16) & 0x3fff) - 8192); }
    return d; }

// ---- DirectSound
static IDirectSound8 *ds; static HWND hwnd;
static HWND mkwin(const char *t) { return CreateWindowA("static", t, WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 0, 100, 100, 0, 0, 0, 0); }
static void pump(int ms) { double t = now(); do { MSG m; while (PeekMessageA(&m, 0, 0, 0, PM_REMOVE)) DispatchMessageA(&m); Sleep(5); } while (now() - t < ms); }
static void dsinit(DWORD level = DSSCL_PRIORITY) { hwnd = mkwin("snd"); CK(DirectSoundCreate8(NULL, &ds, NULL)); CK(ds->SetCooperativeLevel(hwnd, level)); }
static const DWORD ALL = DSBCAPS_GETCURRENTPOSITION2 | DSBCAPS_CTRLVOLUME | DSBCAPS_CTRLPAN | DSBCAPS_CTRLFREQUENCY | DSBCAPS_CTRLPOSITIONNOTIFY;
static IDirectSoundBuffer *mkbuf(Fmt f, DWORD bytes, DWORD flags = ALL | DSBCAPS_GLOBALFOCUS) {
    WAVEFORMATEX w = wfx(f); DSBUFFERDESC d = {}; d.dwSize = sizeof d; d.dwBufferBytes = bytes; d.lpwfxFormat = &w; d.dwFlags = flags;
    IDirectSoundBuffer *b; CK(ds->CreateSoundBuffer(&d, &b, NULL)); return b; }
static void write(IDirectSoundBuffer *b, DWORD off, const unsigned char *src, DWORD len) {
    void *p1, *p2; DWORD n1, n2; CK(b->Lock(off, len, &p1, &n1, &p2, &n2, 0)); memcpy(p1, src, n1); if (p2) memcpy(p2, src + n1, n2); b->Unlock(p1, n1, p2, n2); }
static IDirectSoundBuffer *statbuf(Fmt f, const Bytes &d, DWORD flags = ALL | DSBCAPS_GLOBALFOCUS) { IDirectSoundBuffer *b = mkbuf(f, d.size(), flags); write(b, 0, d.data(), d.size()); return b; }
static DWORD status(IDirectSoundBuffer *b) { DWORD s = 0; b->GetStatus(&s); return s; }
static void waitstop(IDirectSoundBuffer *b, int limit) { double t = now(); while ((status(b) & DSBSTATUS_PLAYING) && now() - t < limit) Sleep(2); }
static void playwait(IDirectSoundBuffer *b, int ms) {
    double t = now(); mark("play"); CK(b->Play(0, 0, 0)); waitstop(b, ms + 2000); double el = now() - t; DWORD pc = 0; b->GetCurrentPosition(&pc, NULL);
    printf("INFO stopped_after_ms=%.0f length_ms=%d pos_after_end=%lu status=%lu\n", el, ms, pc, status(b)); Sleep(300); }

// Streaming: ring in `parts` parts, the part the play cursor left gets the next piece of the source, silence at the end.
static void stream(Fmt f, const Bytes &src, int ringMs, int parts, bool notify, int pollMs) {
    int ba = f.ch * f.bits / 8; DWORD part = (DWORD)(f.rate * ringMs / 1000 / parts) * ba, ring = part * parts;
    IDirectSoundBuffer *b = mkbuf(f, ring); size_t at = 0;
    auto feed = [&](int i) { Bytes p(part, f.bits == 8 ? 0x80 : 0); if (at < src.size()) memcpy(p.data(), src.data() + at, src.size() - at < part ? src.size() - at : part); at += part; write(b, i * part, p.data(), part); };
    for (int i = 0; i < parts; i++) feed(i);
    std::vector<HANDLE> ev;
    if (notify) { std::vector<DSBPOSITIONNOTIFY> pn; for (int i = 0; i < parts; i++) { ev.push_back(CreateEventA(0, 0, 0, 0)); pn.push_back({ i * part + part - 1, ev[i] }); }
        IDirectSoundNotify *nt; CK(b->QueryInterface(IID_IDirectSoundNotify, (void **)&nt)); CK(nt->SetNotificationPositions(parts, pn.data())); nt->Release(); }
    mark("play"); CK(b->Play(0, 0, DSBPLAY_LOOPING)); int next = 0; int notes = 0; double t = now();
    while (at < src.size() + ring && now() - t < 30000) {
        if (notify) { if (WaitForMultipleObjects(parts, ev.data(), FALSE, 50) < (DWORD)parts) notes++; } else Sleep(pollMs);
        DWORD pc; CK(b->GetCurrentPosition(&pc, NULL));
        while ((int)(pc / part) != next && at < src.size() + ring) { feed(next); next = (next + 1) % parts; } }
    b->Stop(); printf("INFO notes=%d\n", notes); Sleep(300); }

// ---- XAudio2
struct Voice28 { IXAudio2 *xa; IXAudio2MasteringVoice *mv; };
// 2.7 and older have other vtables: one table of the old engine, voices share the source voice layout up to GetState (no flags).
DEFINE_GUID(CL20, 0xfac23f48, 0x31f5, 0x45a8, 0xb4, 0x9b, 0x52, 0x25, 0xd6, 0x14, 0x01, 0xaa);
DEFINE_GUID(CL24, 0x03219e78, 0x5bc3, 0x44d1, 0xb9, 0x2e, 0xf6, 0x3d, 0x89, 0xcc, 0x65, 0x26);
DEFINE_GUID(CL27, 0x5a508685, 0xa254, 0x4fba, 0x9b, 0x82, 0x9a, 0x24, 0xb0, 0x03, 0x06, 0xaf);
static IXAudio2 *xa; static IXAudio2MasteringVoice *mv; static int xver;
static void xinit(int v) {
    xver = v; CoInitializeEx(0, COINIT_MULTITHREADED);
    if (v <= 27) {
        CLSID c = v == 20 ? CL20 : v == 24 ? CL24 : CL27; IUnknown *u;
        CK(CoCreateInstance(c, 0, CLSCTX_INPROC_SERVER, v == 27 ? __uuidof(IXAudio27) : IID_IUnknown, (void **)&u));
        if (v != 27) { printf("INFO created xaudio 2.%d\n", v - 20); exit(0); }
        CK(((IXAudio27 *)u)->Initialize(0, XAUDIO2_DEFAULT_PROCESSOR)); xa = (IXAudio2 *)u;
        CK(((IXAudio27 *)u)->CreateMasteringVoice(&mv));
    } else {
        typedef HRESULT (WINAPI *PC)(IXAudio2 **, UINT32, XAUDIO2_PROCESSOR);
        PC create = (PC)GetProcAddress(LoadLibraryA(v == 29 ? "xaudio2_9.dll" : "xaudio2_8.dll"), "XAudio2Create");
        CK(create(&xa, 0, XAUDIO2_DEFAULT_PROCESSOR)); CK(xa->CreateMasteringVoice(&mv)); } }
static IXAudio2SourceVoice *xsrc(const WAVEFORMATEX *w, const XAUDIO2_VOICE_SENDS *sends = NULL, IXAudio2VoiceCallback *cb = NULL) {
    IXAudio2SourceVoice *s;
    if (xver == 27) CK(((IXAudio27 *)xa)->CreateSourceVoice(&s, w, 0, 4.0f, cb, sends)); else CK(xa->CreateSourceVoice(&s, w, 0, 4.0f, cb, sends));
    return s; }
static XAUDIO2_VOICE_STATE xstate(IXAudio2SourceVoice *s) { XAUDIO2_VOICE_STATE st; if (xver == 27) ((IXAudio27SourceVoice *)s)->GetState(&st); else s->GetState(&st, 0); return st; }
static XAUDIO2_BUFFER xbuf(const Bytes &d, bool end = true) { XAUDIO2_BUFFER b = {}; b.Flags = end ? XAUDIO2_END_OF_STREAM : 0; b.AudioBytes = d.size(); b.pAudioData = d.data(); return b; }
static void xwait(IXAudio2SourceVoice *s, int limit) { double t = now(); while (xstate(s).BuffersQueued && now() - t < limit) Sleep(3); printf("INFO drained_after_ms=%.0f\n", now() - t); Sleep(300); }

static Bytes readfile(const char *p) { FILE *f = fopen(p, "rb"); if (!f) { printf("FAIL no file %s\n", p); exit(1); } fseek(f, 0, SEEK_END); Bytes d(ftell(f)); rewind(f); if (fread(d.data(), 1, d.size(), f) != d.size()) exit(1); fclose(f); return d; }
// fmt and data chunk of a wav file
static void wav(const char *path, Bytes &fmt, Bytes &data) {
    Bytes d = readfile(path); for (size_t o = 12; o + 8 <= d.size();) { DWORD n; memcpy(&n, &d[o + 4], 4); if (n > d.size() - o - 8) n = d.size() - o - 8;
        if (!memcmp(&d[o], "fmt ", 4)) fmt.assign(&d[o + 8], &d[o + 8] + n); if (!memcmp(&d[o], "data", 4)) data.assign(&d[o + 8], &d[o + 8] + n); o += 8 + n + (n & 1); }
    if (fmt.size() < 18) fmt.resize(18, 0); }
static void writewav(const char *p, Fmt f, const Bytes &d) { FILE *o = fopen(p, "wb"); WAVEFORMATEX w = wfx(f); DWORD dl = d.size(), rl = 36 + dl, fl = 16;
    fwrite("RIFF", 1, 4, o); fwrite(&rl, 4, 1, o); fwrite("WAVEfmt ", 1, 8, o); fwrite(&fl, 4, 1, o); fwrite(&w, 16, 1, o); fwrite("data", 1, 4, o); fwrite(&dl, 4, 1, o); fwrite(d.data(), 1, dl, o); fclose(o); }

// ---- ACM: decode a compressed wav the way an engine does, to a file
static void acmdecode(const char *in, const char *out, int chunkBlocks) {
    Bytes fmt, data; wav(in, fmt, data); WAVEFORMATEX *src = (WAVEFORMATEX *)fmt.data(); MPEGLAYER3WAVEFORMAT mp3 = {};
    size_t skip = 0;
    if (strstr(in, ".mp3")) { } // handled by caller
    WAVEFORMATEX dst = wfx({ (int)src->nSamplesPerSec, 16, src->nChannels }); HACMSTREAM s;
    MMRESULT r = acmStreamOpen(&s, NULL, src, &dst, NULL, 0, 0, ACM_STREAMOPENF_NONREALTIME); if (r) { printf("FAIL acmStreamOpen %u\n", r); exit(1); }
    DWORD chunk = src->nBlockAlign * chunkBlocks; if (chunk < 4096) chunk = (4096 / src->nBlockAlign + 1) * src->nBlockAlign; DWORD need = 0; acmStreamSize(s, chunk, &need, ACM_STREAMSIZEF_SOURCE);
    Bytes ib(chunk), ob(need * 2 + 65536); ACMSTREAMHEADER h = {}; h.cbStruct = sizeof h; h.pbSrc = ib.data(); h.cbSrcLength = chunk; h.pbDst = ob.data(); h.cbDstLength = ob.size(); CK(acmStreamPrepareHeader(s, &h, 0));
    Bytes all; size_t at = skip; int calls = 0; DWORD flags = ACM_STREAMCONVERTF_START;
    while (at < data.size() && calls < 100000) { DWORD n = data.size() - at < chunk ? data.size() - at : chunk; memcpy(ib.data(), &data[at], n); h.cbSrcLength = n; h.cbSrcLengthUsed = h.cbDstLengthUsed = 0;
        r = acmStreamConvert(s, &h, flags | ACM_STREAMCONVERTF_BLOCKALIGN); flags = 0; calls++; if (r) { printf("FAIL acmStreamConvert %u\n", r); break; }
        all.insert(all.end(), ob.data(), ob.data() + h.cbDstLengthUsed); if (!h.cbSrcLengthUsed) break; at += h.cbSrcLengthUsed; }
    h.cbSrcLength = chunk; acmStreamUnprepareHeader(s, &h, 0); acmStreamClose(s, 0); writewav(out, { (int)src->nSamplesPerSec, 16, src->nChannels }, all);
    printf("INFO decoded_bytes=%u used=%u of %u calls=%d\n", (unsigned)all.size(), (unsigned)at, (unsigned)data.size(), calls); }
// A bare .mp3 file through ACM (BGM of many engines)
static void acmmp3(const char *in, const char *out, DWORD chunk) {
    Bytes data = readfile(in); MPEGLAYER3WAVEFORMAT m = {}; m.wfx.wFormatTag = 0x55; m.wfx.nChannels = 2; m.wfx.nSamplesPerSec = 44100; m.wfx.nAvgBytesPerSec = 16000; m.wfx.nBlockAlign = 1; m.wfx.cbSize = 12;
    m.wID = 1; m.fdwFlags = 2; m.nBlockSize = 417; m.nFramesPerBlock = 1; m.nCodecDelay = 1393;
    WAVEFORMATEX dst = wfx(F44); HACMSTREAM s; MMRESULT r = acmStreamOpen(&s, NULL, &m.wfx, &dst, NULL, 0, 0, 0); if (r) { printf("FAIL acmStreamOpen %u\n", r); exit(1); }
    DWORD need = 0; acmStreamSize(s, chunk, &need, ACM_STREAMSIZEF_SOURCE); Bytes ib(chunk), ob(need + 65536); ACMSTREAMHEADER h = {}; h.cbStruct = sizeof h; h.pbSrc = ib.data(); h.cbSrcLength = chunk; h.pbDst = ob.data(); h.cbDstLength = ob.size(); CK(acmStreamPrepareHeader(s, &h, 0));
    Bytes all; size_t at = 0; int calls = 0, stall = 0;
    while (at < data.size() && calls < 100000 && stall < 3) { DWORD n = data.size() - at < chunk ? data.size() - at : chunk; memcpy(ib.data(), &data[at], n); h.cbSrcLength = n; h.cbSrcLengthUsed = h.cbDstLengthUsed = 0;
        r = acmStreamConvert(s, &h, ACM_STREAMCONVERTF_BLOCKALIGN); calls++; if (r) { printf("FAIL acmStreamConvert %u\n", r); break; }
        all.insert(all.end(), ob.data(), ob.data() + h.cbDstLengthUsed); at += h.cbSrcLengthUsed; if (!h.cbSrcLengthUsed && !h.cbDstLengthUsed) stall++; }
    h.cbSrcLength = chunk; acmStreamUnprepareHeader(s, &h, 0); acmStreamClose(s, 0); writewav(out, F44, all);
    printf("INFO suggested_out=%lu decoded_bytes=%u used=%u of %u calls=%d\n", need, (unsigned)all.size(), (unsigned)at, (unsigned)data.size(), calls); }

// ---- waveOut: `count` headers of bufMs kept queued by a CALLBACK_EVENT loop (double buffering)
static void waveplay(Fmt f, const Bytes &src, int bufMs, int count, int action) {
    WAVEFORMATEX w = wfx(f); HWAVEOUT wo; HANDLE ev = CreateEventA(0, 0, 0, 0); MMRESULT r = waveOutOpen(&wo, WAVE_MAPPER, &w, (DWORD_PTR)ev, 0, CALLBACK_EVENT); if (r) { printf("FAIL waveOutOpen %u\n", r); exit(1); }
    size_t len = f.rate * bufMs / 1000 * f.ch * f.bits / 8, at = 0; std::vector<Bytes> d(count, Bytes(len)); std::vector<WAVEHDR> h(count);
    auto feed = [&](int i) { if (at >= src.size()) return false; size_t n = src.size() - at < len ? src.size() - at : len; memcpy(d[i].data(), &src[at], n); at += n; h[i].dwBufferLength = n; h[i].dwFlags &= ~WHDR_DONE; CK(waveOutWrite(wo, &h[i], sizeof h[i])); return true; };
    for (int i = 0; i < count; i++) { h[i] = {}; h[i].lpData = (char *)d[i].data(); h[i].dwBufferLength = len; CK(waveOutPrepareHeader(wo, &h[i], sizeof h[i])); }
    mark("play"); double t = now(); for (int i = 0; i < count; i++) feed(i);
    int next = 0; bool did = false; MMTIME m = {}; m.wType = TIME_SAMPLES;
    while (now() - t < 20000) {
        WaitForSingleObject(ev, 20);
        if (action && !did && now() - t > 500) { did = true;
            if (action == 1) { waveOutPause(wo); waveOutGetPosition(wo, &m, sizeof m); DWORD p1 = m.u.sample; Sleep(500); waveOutGetPosition(wo, &m, sizeof m); printf("INFO paused_pos=%lu later=%lu\n", p1, m.u.sample); waveOutRestart(wo); }
            if (action == 2) { double t0 = now(); waveOutReset(wo); double el = now() - t0; waveOutGetPosition(wo, &m, sizeof m); int done = 0; for (auto &x : h) done += !!(x.dwFlags & WHDR_DONE);
                printf("INFO reset_ms=%.0f pos_after=%lu done=%d/%d\n", el, m.u.sample, done, count); Sleep(400); at = src.size() / 2; for (int i = 0; i < count; i++) feed(i); next = 0; continue; } }
        while (h[next].dwFlags & WHDR_DONE) { if (!feed(next)) break; next = (next + 1) % count; }
        bool all = at >= src.size(); for (auto &x : h) all = all && (x.dwFlags & WHDR_DONE); if (all) break; }
    waveOutGetPosition(wo, &m, sizeof m); printf("INFO done_after_ms=%.0f final_samples=%lu\n", now() - t, m.u.sample);
    Sleep(300); waveOutReset(wo); for (auto &x : h) waveOutUnprepareHeader(wo, &x, sizeof x); waveOutClose(wo); }

static void mci(const char *cmd) { char r[128] = ""; double t = now(); MCIERROR e = mciSendStringA(cmd, r, sizeof r, 0); char m[128] = ""; if (e) mciGetErrorStringA(e, m, sizeof m);
    printf("INFO mci '%s' -> %s%s ms=%.0f\n", cmd, e ? "ERR " : "", e ? m : r, now() - t); }

// DirectShow: RenderFile, Run, wait for EC_COMPLETE, release at once (what a VN does after a movie)
static void dshow(const char *file, int stopAt) {
    CoInitialize(0); IGraphBuilder *g; CK(CoCreateInstance(CLSID_FilterGraph, 0, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&g));
    WCHAR w[MAX_PATH]; MultiByteToWideChar(CP_ACP, 0, file, -1, w, MAX_PATH); CK(g->RenderFile(w, NULL));
    IMediaControl *mc; IMediaEventEx *me; IMediaSeeking *sk; g->QueryInterface(IID_IMediaControl, (void **)&mc); g->QueryInterface(IID_IMediaEventEx, (void **)&me); g->QueryInterface(IID_IMediaSeeking, (void **)&sk);
    IVideoWindow *vw; if (SUCCEEDED(g->QueryInterface(IID_IVideoWindow, (void **)&vw))) vw->put_AutoShow(OATRUE);
    LONGLONG dur = 0; sk->GetDuration(&dur); mark("play"); double t = now(); CK(mc->Run()); long code = 0;
    if (stopAt) { Sleep(stopAt); mc->Stop(); printf("INFO stopped by program\n"); }
    else { HRESULT hr = me->WaitForCompletion(20000, &code); LONGLONG pos = 0; sk->GetCurrentPosition(&pos); printf("INFO complete=%08lx code=%ld after_ms=%.0f duration_ms=%lld pos_ms=%lld\n", hr, code, now() - t, dur / 10000, pos / 10000); mc->Stop(); }
    mc->Release(); me->Release(); sk->Release(); g->Release(); Sleep(400); }

int main(int argc, char **argv) {
    setvbuf(stdout, 0, _IONBF, 0);
    std::string t = argc > 1 ? argv[1] : ""; const char *a2 = argc > 2 ? argv[2] : ""; int n2 = argc > 2 ? atoi(a2) : 0;
    Fmt f; char kind[16];
    if (sscanf(t.c_str(), "fmt_%d_%d_%d", &f.rate, &f.bits, &f.ch) == 3) { dsinit(); playwait(statbuf(f, tone(f, f.rate)), 1000); }
    else if (t == "noise_static") { dsinit(); playwait(statbuf(F48, noise(48000)), 1000); }
    else if (t == "noise_tiny") { dsinit(); playwait(statbuf(F48, noise(1440)), 30); }
    else if (t == "noise_loop") { dsinit(); auto b = statbuf(F48, noise(4801)); mark("play"); CK(b->Play(0, 0, DSBPLAY_LOOPING)); Sleep(3000); b->Stop(); Sleep(300); }
    else if (t == "noise_loop_short") { dsinit(); auto b = statbuf(F48, noise(331)); CK(b->Play(0, 0, DSBPLAY_LOOPING)); Sleep(1500); b->Stop(); Sleep(300); }
    else if (t == "noise_notify") { dsinit(); stream(F48, noise(48000 * 4), 200, 4, true, 0); }
    else if (t == "noise_poll") { dsinit(); stream(F48, noise(48000 * 4), 1000, 8, false, 30); }
    else if (t == "tone_stream22") { dsinit(); Fmt g = { 22050, 16, 2 }; stream(g, tone(g, 22050 * 3), 200, 4, true, 0); }
    else if (t == "tone_loop22") { dsinit(); Fmt g = { 22050, 16, 2 }; auto b = statbuf(g, tone(g, 2205)); CK(b->Play(0, 0, DSBPLAY_LOOPING)); Sleep(2000); b->Stop(); Sleep(300); }
    else if (t == "tone_loop44") { dsinit(); auto b = statbuf(F44, tone(F44, 4410)); CK(b->Play(0, 0, DSBPLAY_LOOPING)); Sleep(2000); b->Stop(); Sleep(300); }
    else if (t == "notify_times") { // events at 0, 250, 500, 750 ms and OFFSETSTOP of a 1 s buffer
        dsinit(); auto b = statbuf(F48, noise(48000)); HANDLE ev[5]; DSBPOSITIONNOTIFY pn[5];
        for (int i = 0; i < 5; i++) { ev[i] = CreateEventA(0, 0, 0, 0); pn[i].dwOffset = i < 4 ? i * 48000 : DSBPN_OFFSETSTOP; pn[i].hEventNotify = ev[i]; }
        IDirectSoundNotify *nt; CK(b->QueryInterface(IID_IDirectSoundNotify, (void **)&nt)); CK(nt->SetNotificationPositions(5, pn));
        double t0 = now(); CK(b->Play(0, 0, 0)); for (int k = 0; k < 5; k++) { DWORD w = WaitForMultipleObjects(5, ev, FALSE, 2000); printf("INFO event=%ld at_ms=%.0f status=%lu\n", w < 5 ? (long)w : -1L, now() - t0, status(b)); if (w >= 4) break; }
        CK(b->Play(0, 0, 0)); Sleep(100); ResetEvent(ev[4]); b->Stop(); printf("INFO stop_event=%lu\n", WaitForSingleObject(ev[4], 500)); }
    else if (t == "cursor") { dsinit(); auto b = statbuf(F48, noise(48000 * 2)); double t0 = now(); CK(b->Play(0, 0, 0)); double mn = 1e9, mx = -1e9, lead0 = 1e9, lead1 = 0; int back = 0; DWORD prev = 0;
        while (now() - t0 < 1800) { Sleep(7); DWORD pc, wc; b->GetCurrentPosition(&pc, &wc); double e = pc / 192.0 - (now() - t0); if (e < mn) mn = e; if (e > mx) mx = e; if (pc < prev) back++; prev = pc; double l = ((wc + 384000 - pc) % 384000) / 192.0; if (l < lead0) lead0 = l; if (l > lead1) lead1 = l; }
        printf("INFO cursor_minus_wall_ms=%.0f..%.0f backwards=%d write_lead_ms=%.0f..%.0f\n", mn, mx, back, lead0, lead1); }
    else if (t == "setpos") { dsinit(); auto b = statbuf(F48, noise(48000)); CK(b->SetCurrentPosition(24000 * 4)); DWORD p; b->GetCurrentPosition(&p, NULL); printf("INFO pos_set=%lu\n", p); playwait(b, 500); }
    else if (t == "stopplay") { dsinit(); auto b = statbuf(F48, noise(48000)); CK(b->Play(0, 0, 0)); Sleep(400); b->Stop(); DWORD p, q, w; b->GetCurrentPosition(&p, &w); Sleep(400); b->GetCurrentPosition(&q, &w); printf("INFO pos_at_stop=%lu later=%lu status=%lu\n", p, q, status(b)); b->Play(0, 0, 0); waitstop(b, 3000); Sleep(300); }
    else if (t == "seek_playing") { dsinit(); auto b = statbuf(F48, noise(96000)); CK(b->Play(0, 0, 0)); Sleep(400); CK(b->SetCurrentPosition(72000 * 4)); DWORD p; b->GetCurrentPosition(&p, NULL); printf("INFO pos_after_seek=%lu\n", p); waitstop(b, 3000); Sleep(300); }
    else if (t == "replay_end") { dsinit(); auto b = statbuf(F48, noise(12000)); for (int i = 0; i < 4; i++) { CK(b->Play(0, 0, 0)); waitstop(b, 2000); Sleep(100); } Sleep(300); }
    else if (t == "release_playing") { dsinit(); auto a = statbuf(F44, tone(F44, 44100)); a->Play(0, 0, 0); Sleep(400); a->Release(); Sleep(200); auto b = statbuf(F44, tone(F44, 13230)); playwait(b, 300); }
    else if (t == "dup") { dsinit(); auto a = statbuf(F44, tone(F44, 44100)); IDirectSoundBuffer *b; CK(ds->DuplicateSoundBuffer(a, &b)); a->Play(0, 0, 0); Sleep(500); b->Play(0, 0, 0); a->Release(); waitstop(b, 3000); Sleep(300); }
    else if (t == "vol") { dsinit(); auto b = statbuf(F48, tone(F48, 48000 * 5, 0.5)); b->Play(0, 0, DSBPLAY_LOOPING); Sleep(400);
        const long v[] = { -600, -2000, -4000, DSBVOLUME_MIN, 0 }; for (long x : v) { CK(b->SetVolume(x)); Sleep(300); }
        const long p[] = { -600, 600, -10000, 10000, 0 }; for (long x : p) { CK(b->SetPan(x)); Sleep(300); } b->Stop(); Sleep(300); }
    else if (t == "vol_before") { dsinit(); auto b = statbuf(F48, tone(F48, 24000, 0.5)); b->SetVolume(-1200); b->SetPan(-600); playwait(b, 500); }
    else if (t == "fade") { dsinit(); auto b = statbuf(F48, tone(F48, 48000 * 3, 0.5)); b->Play(0, 0, DSBPLAY_LOOPING); Sleep(300); for (int i = 1; i <= 100; i++) { b->SetVolume(-i * 40); Sleep(12); } b->Stop(); Sleep(300); }
    else if (t == "freqchange") { dsinit(); auto b = statbuf(F44, tone(F44, 44100 * 4, 0.25)); b->Play(0, 0, DSBPLAY_LOOPING); Sleep(500); CK(b->SetFrequency(22050)); Sleep(500); CK(b->SetFrequency(88200)); Sleep(500); CK(b->SetFrequency(48000)); Sleep(500); CK(b->SetFrequency(DSBFREQUENCY_ORIGINAL)); DWORD q; b->GetFrequency(&q); printf("INFO original=%lu\n", q); Sleep(500); b->Stop(); Sleep(300); }
    else if (t == "voices") { dsinit(); std::vector<IDirectSoundBuffer *> v; for (int i = 0; i < n2; i++) v.push_back(statbuf(F48, tone(F48, 48000, 0.2, 500, 500))); for (auto b : v) b->Play(0, 0, 0); Sleep(1500); }
    else if (t == "voices44") { dsinit(); std::vector<IDirectSoundBuffer *> v; for (int i = 0; i < 32; i++) v.push_back(statbuf(F44, tone(F44, 44100, 0.02, 300 + 100 * (i % 8), 300 + 100 * (i % 8)))); double t0 = now(); for (auto b : v) b->Play(0, 0, 0); waitstop(v[31], 3000); printf("INFO 32voices_done_ms=%.0f\n", now() - t0); Sleep(300); }
    else if (t == "focus") { // n2: 0 = no focus flag, 1 = GLOBALFOCUS, 2 = STICKYFOCUS
        dsinit(DSSCL_NORMAL); auto b = statbuf(F48, noise(48000 * 3), ALL | (n2 == 1 ? DSBCAPS_GLOBALFOCUS : n2 == 2 ? DSBCAPS_STICKYFOCUS : 0));
        SetForegroundWindow(hwnd); pump(200); b->Play(0, 0, DSBPLAY_LOOPING); pump(600);
        STARTUPINFOA si = { sizeof si }; PROCESS_INFORMATION pi; char cmd[600]; GetModuleFileNameA(0, cmd, 500); std::string c = std::string("\"") + cmd + "\" otherwin";
        CreateProcessA(0, (char *)c.c_str(), 0, 0, 0, 0, 0, 0, &si, &pi); pump(1500); printf("INFO other_in_front fg_is_mine=%d status=%lu restore=%08lx\n", GetForegroundWindow() == hwnd, status(b), b->Restore());
        WaitForSingleObject(pi.hProcess, 5000); SetForegroundWindow(hwnd); pump(600); DWORD p; b->GetCurrentPosition(&p, NULL); printf("INFO back status=%lu pos=%lu\n", status(b), p); b->Stop(); Sleep(300); }
    else if (t == "otherwin") { HWND o = mkwin("other"); ShowWindow(o, SW_SHOW); SetForegroundWindow(o); pump(1500); }
    else if (t == "api") { // return codes and formats, compared between builds
        hwnd = mkwin("snd"); CK(DirectSoundCreate8(NULL, &ds, NULL));
        WAVEFORMATEX w = wfx(F44); DSBUFFERDESC d = {}; d.dwSize = sizeof d; d.dwBufferBytes = 4096; d.lpwfxFormat = &w; IDirectSoundBuffer *b;
        HRESULT hr = ds->CreateSoundBuffer(&d, &b, NULL); printf("API create_before_coop %08lx\n", hr);
        for (DWORD lv = 1; lv <= 4; lv++) { printf("API coop%lu %08lx\n", lv, ds->SetCooperativeLevel(hwnd, lv));
            DSBUFFERDESC pd = {}; pd.dwSize = sizeof pd; pd.dwFlags = DSBCAPS_PRIMARYBUFFER; IDirectSoundBuffer *pr; hr = ds->CreateSoundBuffer(&pd, &pr, NULL); printf("API primary %08lx\n", hr); if (FAILED(hr)) continue;
            WAVEFORMATEX q = wfx({ 22050, 8, 1 }); printf("API primary_setformat %08lx\n", pr->SetFormat(&q)); WAVEFORMATEX g = {}; hr = pr->GetFormat(&g, sizeof g, NULL); printf("API primary_format %08lx tag=%d %lu/%d/%d\n", hr, g.wFormatTag, g.nSamplesPerSec, g.wBitsPerSample, g.nChannels);
            DSBCAPS cp = { sizeof cp }; hr = pr->GetCaps(&cp); printf("API primary_caps %08lx flags=%08lx bytes=%lu\n", hr, cp.dwFlags, cp.dwBufferBytes);
            void *p1; DWORD n1; hr = pr->Lock(0, 0, &p1, &n1, 0, 0, DSBLOCK_ENTIREBUFFER); printf("API primary_lock %08lx\n", hr); if (SUCCEEDED(hr)) pr->Unlock(p1, n1, 0, 0);
            hr = pr->Play(0, 0, DSBPLAY_LOOPING); printf("API primary_play %08lx\n", hr); printf("API primary_stop %08lx\n", pr->Stop());
            hr = ds->CreateSoundBuffer(&d, &b, NULL); printf("API secondary %08lx\n", hr); if (SUCCEEDED(hr)) { printf("API sec_setformat %08lx restore %08lx status %lu\n", b->SetFormat(&w), b->Restore(), status(b)); b->Release(); } pr->Release(); }
        ds->SetCooperativeLevel(hwnd, DSSCL_PRIORITY);
        const DWORD fl[] = { 0, DSBCAPS_CTRL3D, DSBCAPS_CTRLFX, DSBCAPS_LOCSOFTWARE, DSBCAPS_LOCHARDWARE, DSBCAPS_STATIC, DSBCAPS_STICKYFOCUS, DSBCAPS_MUTE3DATMAXDISTANCE, 0x00080000 /* TRUEPLAYPOSITION */ };
        for (DWORD x : fl) { d.dwFlags = x | DSBCAPS_CTRLVOLUME; hr = ds->CreateSoundBuffer(&d, &b, NULL); DSBCAPS cp = { sizeof cp }; if (SUCCEEDED(hr)) b->GetCaps(&cp); printf("API flags %08lx -> %08lx caps %08lx\n", x, hr, cp.dwFlags);
            if (SUCCEEDED(hr)) { printf("API  pan %08lx freq %08lx vol_over %08lx playterm %08lx lock_over %08lx\n", b->SetPan(0), b->SetFrequency(44100), b->SetVolume(1), b->Play(0, 0, DSBPLAY_TERMINATEBY_TIME), (long)0); b->Stop(); b->Release(); } }
        const DWORD sz[] = { 0, 1, 3, 4, 100000000 }; for (DWORD x : sz) { d.dwFlags = 0; d.dwBufferBytes = x; hr = ds->CreateSoundBuffer(&d, &b, NULL); printf("API size %lu -> %08lx\n", x, hr); if (SUCCEEDED(hr)) b->Release(); }
        DSCAPS c = { sizeof c }; hr = ds->GetCaps(&c); printf("API caps %08lx flags %08lx min %lu max %lu\n", hr, c.dwFlags, c.dwMinSecondarySampleRate, c.dwMaxSecondarySampleRate);
        DWORD sc; ds->GetSpeakerConfig(&sc); printf("API speaker %08lx\n", sc); }
    else if (t == "primary22") { dsinit(); DSBUFFERDESC pd = {}; pd.dwSize = sizeof pd; pd.dwFlags = DSBCAPS_PRIMARYBUFFER; IDirectSoundBuffer *pr; CK(ds->CreateSoundBuffer(&pd, &pr, NULL)); WAVEFORMATEX q = wfx({ 22050, 8, 1 }); pr->SetFormat(&q); playwait(statbuf(F44, tone(F44, 44100)), 1000); }
    else if (sscanf(t.c_str(), "tail_%d_%d", &f.rate, &n2) == 2) { // n2 one-shot voices: 500 Hz, the last 10 ms 3000 Hz
        dsinit(); f.bits = 16; f.ch = 1;
        for (int k = 0; k < n2; k++) { int frames = f.rate * (100 + k * 3) / 1000, end = f.rate / 100; Bytes d = tone(f, frames, 0.25, 500, 500), e = tone(f, end, 0.5, 3000, 3000);
            memcpy(d.data() + (frames - end) * 2, e.data(), end * 2); auto b = statbuf(f, d); CK(b->Play(0, 0, 0)); waitstop(b, 2000); Sleep(150); b->Release(); }
        Sleep(300); }
    // ---- XAudio2
    else if (sscanf(t.c_str(), "xa%d_%15s", &n2, kind) == 2) { std::string k = kind; xinit(n2); WAVEFORMATEX w48 = wfx(F48), w44 = wfx(F44);
        if (k == "static") { Bytes d = noise(48000); auto s = xsrc(&w48); auto b = xbuf(d); CK(s->SubmitSourceBuffer(&b)); mark("play"); CK(s->Start(0)); xwait(s, 3000); }
        else if (k == "loop") { Bytes d = noise(4801 * 2); auto s = xsrc(&w48); auto b = xbuf(d); b.LoopBegin = 4801; b.LoopLength = 4801; b.LoopCount = 10; CK(s->SubmitSourceBuffer(&b)); CK(s->Start(0)); xwait(s, 4000); }
        else if (k == "queue") { Bytes all = noise(48000 * 3); std::vector<Bytes> c; for (size_t o = 0; o < all.size(); o += 4 * 2400) c.emplace_back(all.begin() + o, all.begin() + o + 4 * 2400);
            auto s = xsrc(&w48); size_t i = 0; auto feed = [&] { while (i < c.size() && xstate(s).BuffersQueued < 3) { auto b = xbuf(c[i], i == c.size() - 1); CK(s->SubmitSourceBuffer(&b)); i++; } }; feed(); CK(s->Start(0)); double t0 = now(); while ((i < c.size() || xstate(s).BuffersQueued) && now() - t0 < 6000) { Sleep(5); feed(); } printf("INFO samples=%llu\n", (unsigned long long)xstate(s).SamplesPlayed); Sleep(300); }
        else if (k == "rate") { Bytes d = tone(F44, 44100); auto s = xsrc(&w44); auto b = xbuf(d); CK(s->SubmitSourceBuffer(&b)); CK(s->Start(0)); xwait(s, 3000); }
        else if (k == "ratio") { Bytes d = tone(F44, 44100 * 2); auto s = xsrc(&w44); auto b = xbuf(d); CK(s->SubmitSourceBuffer(&b)); CK(s->SetFrequencyRatio(2.0f)); CK(s->Start(0)); Sleep(500); CK(s->SetFrequencyRatio(0.5f)); Sleep(500); CK(s->SetFrequencyRatio(1.0f)); xwait(s, 4000); }
        else if (k == "submix") { Bytes d = tone(F44, 44100, 0.5); IXAudio2SubmixVoice *sm; if (xver == 27) CK(((IXAudio27 *)xa)->CreateSubmixVoice(&sm, 2, 48000)); else CK(xa->CreateSubmixVoice(&sm, 2, 48000));
            XAUDIO2_SEND_DESCRIPTOR sd = { 0, sm }; XAUDIO2_VOICE_SENDS se = { 1, &sd }; auto s = xsrc(&w44, &se); CK(sm->SetVolume(0.5f)); CK(s->SetVolume(0.5f)); auto b = xbuf(d); CK(s->SubmitSourceBuffer(&b)); CK(s->Start(0)); xwait(s, 3000); }
        else if (k == "stopflush") { Bytes d = noise(48000), e = noise(24000); auto s = xsrc(&w48); auto b = xbuf(d); CK(s->SubmitSourceBuffer(&b)); CK(s->Start(0)); Sleep(300); CK(s->Stop(0)); auto p = xstate(s).SamplesPlayed; Sleep(300); printf("INFO samples_stop=%llu later=%llu\n", (unsigned long long)p, (unsigned long long)xstate(s).SamplesPlayed); CK(s->Start(0)); Sleep(200); CK(s->Stop(0)); CK(s->FlushSourceBuffers()); Sleep(100); printf("INFO queued_after_flush=%u\n", xstate(s).BuffersQueued); auto b2 = xbuf(e); CK(s->SubmitSourceBuffer(&b2)); CK(s->Start(0)); xwait(s, 3000); }
        else if (k == "voices") { Bytes d = tone(F48, 48000, 0.2, 500, 500); std::vector<IXAudio2SourceVoice *> v; for (int i = 0; i < 8; i++) { auto s = xsrc(&w48); auto b = xbuf(d); s->SubmitSourceBuffer(&b); v.push_back(s); } for (auto s : v) s->Start(0); xwait(v[7], 3000); }
        else if (k == "adpcm") { Bytes fm, d; wav("adpcm.wav", fm, d); auto s = xsrc((WAVEFORMATEX *)fm.data()); auto b = xbuf(d); CK(s->SubmitSourceBuffer(&b)); CK(s->Start(0)); xwait(s, 4000); }
        else if (k == "adpcmloop") { Bytes fm, d; wav("adpcm.wav", fm, d); auto s = xsrc((WAVEFORMATEX *)fm.data()); auto b = xbuf(d); b.LoopCount = 2; CK(s->SubmitSourceBuffer(&b)); CK(s->Start(0)); xwait(s, 8000); }
        else printf("FAIL unknown\n"); }
    // ---- waveOut
    else if (t == "wo_noise") waveplay(F48, noise(48000 * 3), 100, 2, 0);
    else if (t == "wo_small") waveplay(F48, noise(48000 * 2), 20, 4, 0);
    else if (t == "wo_pause") waveplay(F48, noise(48000 * 2), 100, 3, 1);
    else if (t == "wo_reset") waveplay(F48, noise(48000 * 2), 100, 3, 2);
    else if (t == "wo_tone22") { Fmt g = { 22050, 8, 1 }; waveplay(g, tone(g, 22050 * 2), 100, 3, 0); }
    else if (t == "wo_tone44") waveplay(F44, tone(F44, 44100 * 2), 100, 3, 0);
    else if (t == "wo_loop") { WAVEFORMATEX w = wfx(F48); HWAVEOUT wo; CK(waveOutOpen(&wo, WAVE_MAPPER, &w, 0, 0, 0)); Bytes d = noise(4801); WAVEHDR h = {}; h.lpData = (char *)d.data(); h.dwBufferLength = d.size(); CK(waveOutPrepareHeader(wo, &h, sizeof h)); h.dwFlags |= WHDR_BEGINLOOP | WHDR_ENDLOOP; h.dwLoops = 15; double t0 = now(); CK(waveOutWrite(wo, &h, sizeof h)); while (!(h.dwFlags & WHDR_DONE) && now() - t0 < 5000) Sleep(5); printf("INFO done_after_ms=%.0f\n", now() - t0); Sleep(300); waveOutReset(wo); waveOutClose(wo); }
    else if (t == "wo_adpcm") { Bytes fm, d; wav("adpcm.wav", fm, d); HWAVEOUT wo; CK(waveOutOpen(&wo, WAVE_MAPPER, (WAVEFORMATEX *)fm.data(), 0, 0, 0)); WAVEHDR h = {}; h.lpData = (char *)d.data(); h.dwBufferLength = d.size(); CK(waveOutPrepareHeader(wo, &h, sizeof h)); double t0 = now(); CK(waveOutWrite(wo, &h, sizeof h)); while (!(h.dwFlags & WHDR_DONE) && now() - t0 < 8000) Sleep(5); printf("INFO done_after_ms=%.0f\n", now() - t0); Sleep(300); waveOutReset(wo); waveOutClose(wo); }
    else if (t == "playsound") { writewav("ps.wav", F48, noise(48000)); double t0 = now(); PlaySoundA("ps.wav", 0, SND_FILENAME | SND_SYNC); printf("INFO sync_ms=%.0f\n", now() - t0); Sleep(300); }
    // ---- ACM (no sound, files)
    else if (t == "acm_mp3") acmmp3("tone.mp3", "acm_mp3.wav", n2 ? n2 : 4096);
    else if (t == "acm_adpcm") acmdecode("adpcm.wav", "acm_adpcm.wav", 4);
    // ---- MCI
    else if (t == "mci_wave") { writewav("mci.wav", F48, noise(48000)); mci("open mci.wav type waveaudio alias a"); mark("play"); mci("play a wait"); mci("status a position"); mci("status a mode"); mci("close a"); Sleep(300); }
    else if (t == "mci_wave_seek") { writewav("mci.wav", F48, noise(48000 * 2)); mci("open mci.wav type waveaudio alias a"); mci("set a time format samples"); mci("status a length"); mci("play a from 24000 to 48000 wait"); Sleep(300); mci("seek a to 72000"); mci("play a"); Sleep(150); mci("pause a"); mci("status a mode"); Sleep(300); mci("resume a"); Sleep(800); mci("status a position"); mci("close a"); Sleep(300); }
    else if (t == "mci_wave_stop") { writewav("mci.wav", F48, noise(48000 * 2)); mci("open mci.wav type waveaudio alias a"); mci("play a"); Sleep(600); mci("stop a"); mci("status a position"); Sleep(300); mci("play a"); Sleep(1800); mci("status a mode"); mci("close a"); Sleep(300); }
    else if (t == "mci_wave_pos") { writewav("mci.wav", F48, noise(48000 * 2)); mci("open mci.wav type waveaudio alias a"); mci("play a"); Sleep(500); mci("status a position"); mci("pause a"); Sleep(300); mci("status a position"); mci("status a mode"); mci("resume a"); Sleep(300); mci("stop a"); mci("status a position"); Sleep(200);
        mci("play a"); Sleep(300); mci("pause a"); mci("status a position"); mci("stop a"); mci("status a position"); mci("play a from 200 to 600 wait"); mci("status a position"); mci("seek a to 1500"); mci("status a position"); mci("play a wait"); mci("status a position"); mci("play a wait"); mci("status a position"); mci("status a mode"); mci("seek a to start"); mci("play a to 300"); Sleep(700); mci("status a position"); mci("status a mode"); mci("close a"); Sleep(300); }
    else if (t == "mci_adpcm") { mci("open adpcm.wav type waveaudio alias a"); mci("status a length"); mci("play a"); Sleep(400); mci("stop a"); mci("status a position"); Sleep(200); mci("play a wait"); mci("status a position"); mci("close a"); Sleep(300); }
    else if (t == "mci_mp3") { mci("open tone.mp3 type mpegvideo alias m"); mci("status m length"); mark("play"); mci("play m wait"); mci("status m position"); mci("close m"); Sleep(300); }
    else if (t == "mci_mp3_loop") { mci("open tone.mp3 type mpegvideo alias m"); mci("play m repeat"); Sleep(4600); mci("status m mode"); mci("stop m"); mci("close m"); Sleep(300); }
    else if (t == "mci_mp3_ops") { mci("open tone.mp3 type mpegvideo alias m"); mci("play m from 500 to 1500 wait"); Sleep(200); mci("seek m to start"); mci("play m"); Sleep(500); mci("pause m"); mci("status m position"); Sleep(300); mci("resume m"); Sleep(300); mci("setaudio m volume to 500"); Sleep(300); mci("stop m"); mci("close m"); Sleep(300); }
    else if (t == "mci_cd") { mci("open cdaudio alias cd"); mci("set cd time format tmsf"); mci("status cd number of tracks"); mci("status cd length track 2"); mark("play"); mci("play cd from 2 to 3 wait"); mci("status cd mode"); Sleep(300); mci("play cd from 3"); Sleep(500); mci("status cd mode"); mci("pause cd"); mci("status cd position"); Sleep(200); mci("resume cd"); Sleep(2500); mci("status cd mode"); mci("stop cd"); mci("close cd"); Sleep(300); }
    else if (t == "mci_cd_one") { mci("open cdaudio alias cd"); mci("set cd time format tmsf"); mark("play"); mci("play cd from 2 to 3 wait"); Sleep(500); mci("close cd"); Sleep(300); }
    // ---- DirectShow
    else if (t == "ds_file") dshow(a2, argc > 3 ? atoi(argv[3]) : 0);
    else { puts("FAIL unknown case"); return 2; }
    return 0; }
