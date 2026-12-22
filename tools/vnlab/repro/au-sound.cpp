// Sound tests with known signals: run one test per process, record the output, check with au-sound.py.
// Build: i686-w64-mingw32-g++ -O2 -static au-sound.cpp -o au-sound.exe -ldsound -lwinmm -lole32 -luuid -ldxguid
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <initguid.h>
#include <mmsystem.h>
#include <mmreg.h>
#include <dsound.h>
#include <xaudio2.h>
#include <mmdeviceapi.h>
#include <audioclient.h>
#include <cstdio>
#include <cmath>
#include <cstring>
#include <vector>

static double now() { static LARGE_INTEGER f; LARGE_INTEGER c; if (!f.QuadPart) QueryPerformanceFrequency(&f); QueryPerformanceCounter(&c); return c.QuadPart * 1000.0 / f.QuadPart; }
#define CK(x) do { HRESULT h_ = (x); if (FAILED(h_)) { printf("FAIL %s:%d %08lx\n", #x, __LINE__, h_); exit(1); } } while (0)

struct Fmt { int rate, bits, ch; bool flt; };
static WAVEFORMATEX wfx(Fmt f) {
    WAVEFORMATEX w = {}; w.wFormatTag = f.flt ? 3 : 1; w.nChannels = f.ch; w.nSamplesPerSec = f.rate; w.wBitsPerSample = f.bits;
    w.nBlockAlign = f.ch * f.bits / 8; w.nAvgBytesPerSec = f.rate * w.nBlockAlign; return w;
}
// Sine at amplitude 0.25, sample index n (phase continuous across refills).
static void gen(unsigned char *p, long long n, int frames, Fmt f, double hz) {
    for (int i = 0; i < frames; i++, n++) {
        double v = 0.25 * sin(2 * M_PI * hz * (double)n / f.rate);
        for (int c = 0; c < f.ch; c++) {
            if (f.flt) { float x = (float)v; memcpy(p, &x, 4); p += 4; }
            else if (f.bits == 8) *p++ = (unsigned char)(128 + lrint(v * 127));
            else if (f.bits == 16) { short x = (short)lrint(v * 32767); memcpy(p, &x, 2); p += 2; }
            else { int x = (int)lrint(v * 8388607); *p++ = x; *p++ = x >> 8; *p++ = x >> 16; }
        }
    }
}

static IDirectSound8 *ds;
static HWND hwnd;
static void dsinit() {
    hwnd = CreateWindowA("static", "au", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 0, 100, 100, 0, 0, 0, 0);
    CK(DirectSoundCreate8(NULL, &ds, NULL));
    CK(ds->SetCooperativeLevel(hwnd, DSSCL_PRIORITY));
}
static IDirectSoundBuffer *mkbuf(Fmt f, DWORD bytes, DWORD extra = 0) {
    WAVEFORMATEX w = wfx(f); DSBUFFERDESC d = {}; d.dwSize = sizeof d; d.dwBufferBytes = bytes; d.lpwfxFormat = &w;
    d.dwFlags = DSBCAPS_GETCURRENTPOSITION2 | DSBCAPS_GLOBALFOCUS | DSBCAPS_CTRLVOLUME | DSBCAPS_CTRLPAN | DSBCAPS_CTRLFREQUENCY | DSBCAPS_CTRLPOSITIONNOTIFY | extra;
    IDirectSoundBuffer *b; CK(ds->CreateSoundBuffer(&d, &b, NULL)); return b;
}
static void fill(IDirectSoundBuffer *b, DWORD off, DWORD len, long long n, Fmt f, double hz) {
    void *p1, *p2; DWORD n1, n2; int ba = f.ch * f.bits / 8;
    CK(b->Lock(off, len, &p1, &n1, &p2, &n2, 0));
    gen((unsigned char *)p1, n, n1 / ba, f, hz);
    if (p2) gen((unsigned char *)p2, n + n1 / ba, n2 / ba, f, hz);
    b->Unlock(p1, n1, p2, n2);
}
static bool playing(IDirectSoundBuffer *b) { DWORD s = 0; b->GetStatus(&s); return s & DSBSTATUS_PLAYING; }

// Static (one-shot) buffer of `sec` seconds; reports how long until the status says stopped.
static void staticTone(Fmt f, double hz, double sec) {
    int ba = f.ch * f.bits / 8; DWORD bytes = (DWORD)(sec * f.rate) * ba;
    IDirectSoundBuffer *b = mkbuf(f, bytes); fill(b, 0, bytes, 0, f, hz);
    double t = now(); CK(b->Play(0, 0, 0));
    while (playing(b) && now() - t < sec * 1000 + 2000) Sleep(2);
    double el = now() - t; DWORD pc, wc; b->GetCurrentPosition(&pc, &wc);
    printf("RESULT status_stopped_after_ms=%.0f expected=%.0f final_pos=%lu\n", el, sec * 1000, pc);
    Sleep(300); b->Release();
}

// Streaming: ring of `ringMs`, refilled in `parts` parts by notification (notify=true) or by polling.
static void stream(Fmt f, double hz, int ringMs, int parts, bool notify, double sec, int pollMs) {
    int ba = f.ch * f.bits / 8; DWORD part = (DWORD)(f.rate * ringMs / 1000 / parts) * ba, ring = part * parts;
    IDirectSoundBuffer *b = mkbuf(f, ring);
    fill(b, 0, ring, 0, f, hz); long long written = ring / ba;
    std::vector<HANDLE> ev;
    if (notify) {
        std::vector<DSBPOSITIONNOTIFY> pn;
        for (int i = 0; i < parts; i++) { ev.push_back(CreateEventA(0, 0, 0, 0)); pn.push_back({ i * part + part - ba, ev[i] }); }
        IDirectSoundNotify *nt; CK(b->QueryInterface(IID_IDirectSoundNotify, (void **)&nt)); CK(nt->SetNotificationPositions(parts, pn.data())); nt->Release();
    }
    double t = now(); CK(b->Play(0, 0, DSBPLAY_LOOPING));
    int next = 0; long long played = 0; DWORD last = 0; int notes = 0, late = 0, nonMono = 0; double maxStep = 0, lastMove = t;
    while (now() - t < sec * 1000) {
        if (notify) { DWORD w = WaitForMultipleObjects(parts, ev.data(), FALSE, 20); if (w < (DWORD)parts) notes++; }
        else Sleep(pollMs);
        DWORD pc, wc; CK(b->GetCurrentPosition(&pc, &wc));
        DWORD d = (pc + ring - last) % ring; last = pc; played += d;
        if (d) { double g = now() - lastMove; if (g > maxStep) maxStep = g; lastMove = now(); }
        if (d > ring * 3 / 4) nonMono++;
        // Refill every part the play cursor has left.
        while ((int)(pc / part) != next) {
            fill(b, next * part, part, written, f, hz); written += part / ba; next = (next + 1) % parts;
        }
    }
    double el = now() - t; b->Stop();
    double expected = el / 1000 * f.rate * ba;
    printf("RESULT ring_ms=%d parts=%d notes=%d expected_notes=%.0f cursor_bytes=%lld expected=%.0f ratio=%.4f max_cursor_stall_ms=%.0f big_steps=%d\n",
        ringMs, parts, notes, el / (ringMs / (double)parts), played, expected, played / expected, maxStep, nonMono);
    Sleep(300); b->Release();
}

static void positions(Fmt f, double sec) {
    int ba = f.ch * f.bits / 8; DWORD bytes = (DWORD)(sec * f.rate) * ba;
    IDirectSoundBuffer *b = mkbuf(f, bytes); fill(b, 0, bytes, 0, f, 1000);
    double t = now(); CK(b->Play(0, 0, 0));
    double maxErr = 0, minErr = 0, sum = 0; int n = 0; DWORD prev = 0; int back = 0; double firstMove = -1; DWORD minLead = ~0u, maxLead = 0;
    while (now() - t < sec * 1000 - 200) {
        Sleep(10); DWORD pc, wc; b->GetCurrentPosition(&pc, &wc); double el = (now() - t) / 1000;
        if (pc && firstMove < 0) firstMove = el * 1000;
        if (pc < prev) back++; prev = pc;
        double err = (pc / (double)(f.rate * ba) - el) * 1000; if (err > maxErr) maxErr = err; if (err < minErr) minErr = err; sum += err; n++;
        DWORD lead = wc >= pc ? wc - pc : wc + bytes - pc; if (lead < minLead) minLead = lead; if (lead > maxLead) maxLead = lead;
    }
    printf("RESULT first_move_ms=%.0f cursor_minus_wall_ms: min=%.0f max=%.0f avg=%.0f backwards=%d write_lead_ms=%.0f..%.0f\n",
        firstMove, minErr, maxErr, sum / n, back, minLead * 1000.0 / (f.rate * ba), maxLead * 1000.0 / (f.rate * ba));
    b->Stop(); b->Release();
}

static void waveOutChain(double hz, int bufMs, int count) {
    Fmt f = { 44100, 16, 2, false }; WAVEFORMATEX w = wfx(f); HWAVEOUT wo; HANDLE ev = CreateEventA(0, 0, 0, 0);
    if (waveOutOpen(&wo, WAVE_MAPPER, &w, (DWORD_PTR)ev, 0, CALLBACK_EVENT)) { puts("FAIL waveOutOpen"); exit(1); }
    int frames = f.rate * bufMs / 1000; std::vector<std::vector<unsigned char>> d(count, std::vector<unsigned char>(frames * 4)); std::vector<WAVEHDR> h(count);
    for (int i = 0; i < count; i++) { gen(d[i].data(), (long long)i * frames, frames, f, hz); h[i] = {}; h[i].lpData = (char *)d[i].data(); h[i].dwBufferLength = frames * 4; waveOutPrepareHeader(wo, &h[i], sizeof h[i]); }
    double t = now(); for (auto &x : h) waveOutWrite(wo, &x, sizeof x);
    double maxErr = 0;
    while (!(h[count - 1].dwFlags & WHDR_DONE) && now() - t < bufMs * count + 3000) {
        Sleep(10); MMTIME m = {}; m.wType = TIME_SAMPLES; waveOutGetPosition(wo, &m, sizeof m);
        double e = (m.u.sample / 44.1) - (now() - t); if (fabs(e) > fabs(maxErr)) maxErr = e;
    }
    double el = now() - t; MMTIME m = {}; m.wType = TIME_SAMPLES; waveOutGetPosition(wo, &m, sizeof m);
    printf("RESULT done_after_ms=%.0f expected=%d final_samples=%lu expected=%d worst_pos_minus_wall_ms=%.0f\n", el, bufMs * count, m.u.sample, frames * count, maxErr);
    Sleep(300); waveOutReset(wo); for (auto &x : h) waveOutUnprepareHeader(wo, &x, sizeof x); waveOutClose(wo);
}

// XAudio2: intro (0.5 s at 500 Hz) then a loop region of exactly 100 periods of 1000 Hz, 9 repeats,
// ExitLoop is not used: LoopCount=9 => loop region plays 10 times = 1.0 s. Total 1.5 s.
static void xaudio(int version) {
    Fmt f = { 48000, 16, 2, false }; WAVEFORMATEX w = wfx(f);
    int intro = 24000, loop = 4800;
    std::vector<unsigned char> d((intro + loop) * 4);
    gen(d.data(), 0, intro, f, 500); gen(d.data() + intro * 4, 0, loop, f, 1000);
    XAUDIO2_BUFFER b = {}; b.Flags = XAUDIO2_END_OF_STREAM; b.AudioBytes = d.size(); b.pAudioData = d.data();
    b.PlayBegin = 0; b.LoopBegin = intro; b.LoopLength = loop; b.LoopCount = 9;
    double el = 0; UINT64 played = 0;
    if (version == 27) {
        CoInitializeEx(0, COINIT_MULTITHREADED); IXAudio27 *xa;
        CK(CoCreateInstance(CLSID_XAudio27, 0, CLSCTX_INPROC_SERVER, IID_IXAudio27, (void **)&xa));
        CK(xa->Initialize(0, XAUDIO2_DEFAULT_PROCESSOR));
        IXAudio2MasteringVoice *mv; CK(xa->CreateMasteringVoice(&mv));
        IXAudio2SourceVoice *s2; CK(xa->CreateSourceVoice(&s2, &w)); IXAudio27SourceVoice *sv = (IXAudio27SourceVoice *)s2;
        CK(sv->SubmitSourceBuffer(&b)); double t = now(); CK(sv->Start(0));
        XAUDIO2_VOICE_STATE st; do { Sleep(5); sv->GetState(&st); } while (st.BuffersQueued && now() - t < 4000);
        el = now() - t; played = st.SamplesPlayed; Sleep(300);
    } else {
        const char *dll = version == 29 ? "xaudio2_9.dll" : "xaudio2_8.dll";
        typedef HRESULT (WINAPI *PC)(IXAudio2 **, UINT32, XAUDIO2_PROCESSOR);
        PC create = (PC)GetProcAddress(LoadLibraryA(dll), "XAudio2Create");
        CoInitializeEx(0, COINIT_MULTITHREADED); IXAudio2 *xa; CK(create(&xa, 0, XAUDIO2_DEFAULT_PROCESSOR));
        IXAudio2MasteringVoice *mv; CK(xa->CreateMasteringVoice(&mv));
        IXAudio2SourceVoice *sv; CK(xa->CreateSourceVoice(&sv, &w));
        CK(sv->SubmitSourceBuffer(&b)); double t = now(); CK(sv->Start(0));
        XAUDIO2_VOICE_STATE st; do { Sleep(5); sv->GetState(&st, 0); } while (st.BuffersQueued && now() - t < 4000);
        el = now() - t; played = st.SamplesPlayed; Sleep(300);
    }
    printf("RESULT xaudio%d drained_after_ms=%.0f expected=1500 samples_played=%llu expected=%d\n", version, el, (unsigned long long)played, intro + loop * 10);
}

// WASAPI shared, event driven (Unity / FMOD default path).
static void wasapi(double hz, double sec) {
    CoInitializeEx(0, COINIT_MULTITHREADED);
    IMMDeviceEnumerator *en; CK(CoCreateInstance(__uuidof(MMDeviceEnumerator), 0, CLSCTX_ALL, __uuidof(IMMDeviceEnumerator), (void **)&en));
    IMMDevice *dev; CK(en->GetDefaultAudioEndpoint(eRender, eConsole, &dev));
    IAudioClient *ac; CK(dev->Activate(__uuidof(IAudioClient), CLSCTX_ALL, 0, (void **)&ac));
    WAVEFORMATEX *mix; CK(ac->GetMixFormat(&mix));
    CK(ac->Initialize(AUDCLNT_SHAREMODE_SHARED, AUDCLNT_STREAMFLAGS_EVENTCALLBACK, 200000, 0, mix, 0));
    HANDLE ev = CreateEventA(0, 0, 0, 0); CK(ac->SetEventHandle(ev));
    UINT32 size; CK(ac->GetBufferSize(&size)); IAudioRenderClient *rc; CK(ac->GetService(__uuidof(IAudioRenderClient), (void **)&rc));
    IAudioClock *clk; CK(ac->GetService(__uuidof(IAudioClock), (void **)&clk)); UINT64 freq; clk->GetFrequency(&freq);
    int ch = mix->nChannels, rate = mix->nSamplesPerSec; long long n = 0, total = (long long)(sec * rate);
    CK(ac->Start()); double t = now(); int events = 0; double maxClkErr = 0;
    while (n < total && now() - t < sec * 1000 + 3000) {
        if (WaitForSingleObject(ev, 1000) == WAIT_OBJECT_0) events++;
        UINT32 pad; CK(ac->GetCurrentPadding(&pad)); UINT32 avail = size - pad; if (n + avail > total) avail = total - n;
        BYTE *p; if (!avail) continue; CK(rc->GetBuffer(avail, &p));
        float *fp = (float *)p;
        for (UINT32 i = 0; i < avail; i++, n++) { float v = 0.25f * sinf(2 * M_PI * hz * (double)n / rate); for (int c = 0; c < ch; c++) *fp++ = c < 2 ? v : 0; }
        CK(rc->ReleaseBuffer(avail, 0));
        UINT64 pos; clk->GetPosition(&pos, 0); double e = pos * 1000.0 / freq - (now() - t); if (fabs(e) > fabs(maxClkErr)) maxClkErr = e;
    }
    for (;;) { UINT32 pad; ac->GetCurrentPadding(&pad); if (!pad) break; Sleep(5); }
    double el = now() - t; UINT64 pos; clk->GetPosition(&pos, 0);
    printf("RESULT mix=%dHz/%dch buffer=%u events=%d drained_after_ms=%.0f expected=%.0f clock_ms=%.0f worst_clock_minus_wall_ms=%.0f\n",
        rate, ch, size, events, el, sec * 1000, pos * 1000.0 / freq, maxClkErr);
    Sleep(300); ac->Stop();
}

static void writeWav(const char *path, Fmt f, double hz, double sec) {
    int frames = (int)(sec * f.rate), ba = f.ch * f.bits / 8; std::vector<unsigned char> d(frames * ba); gen(d.data(), 0, frames, f, hz);
    FILE *o = fopen(path, "wb"); WAVEFORMATEX w = wfx(f); DWORD dl = d.size(), rl = 36 + dl, fl = 16;
    fwrite("RIFF", 1, 4, o); fwrite(&rl, 4, 1, o); fwrite("WAVEfmt ", 1, 8, o); fwrite(&fl, 4, 1, o); fwrite(&w, 16, 1, o);
    fwrite("data", 1, 4, o); fwrite(&dl, 4, 1, o); fwrite(d.data(), 1, dl, o); fclose(o);
}
static void mci(const char *cmd) { char r[128] = ""; MCIERROR e = mciSendStringA(cmd, r, sizeof r, 0); if (e) { char m[128]; mciGetErrorStringA(e, m, sizeof m); printf("MCI FAIL %s: %s\n", cmd, m); } }

int main(int argc, char **argv) {
    setvbuf(stdout, 0, _IONBF, 0);
    const char *t = argc > 1 ? argv[1] : "";
    Fmt s44 = { 44100, 16, 2, false };
    if (!strcmp(t, "static")) { dsinit(); staticTone(s44, 1000, 1.0); }
    else if (!strcmp(t, "u8m22")) { dsinit(); staticTone({ 22050, 8, 1, false }, 700, 1.0); }
    else if (!strcmp(t, "s24_48")) { dsinit(); staticTone({ 48000, 24, 2, false }, 1500, 1.0); }
    else if (!strcmp(t, "f32")) { dsinit(); staticTone({ 44100, 32, 2, true }, 1200, 1.0); }
    else if (!strcmp(t, "s11")) { dsinit(); staticTone({ 11025, 16, 1, false }, 600, 1.0); }
    else if (!strcmp(t, "tiny")) { dsinit(); staticTone(s44, 1000, 0.05); }
    else if (!strcmp(t, "notify")) { dsinit(); stream(s44, 1000, 500, 4, true, 5.0, 0); }
    else if (!strcmp(t, "poll")) { dsinit(); stream(s44, 1000, 2000, 8, false, 5.0, 20); }
    else if (!strcmp(t, "short100")) { dsinit(); stream(s44, 1000, 100, 4, true, 4.0, 0); }
    else if (!strcmp(t, "short60")) { dsinit(); stream(s44, 1000, 60, 3, false, 4.0, 5); }
    else if (!strcmp(t, "pos")) { dsinit(); positions(s44, 3.0); }
    else if (!strcmp(t, "volpan")) {
        dsinit(); int bytes = 44100 * 4 * 2; IDirectSoundBuffer *b = mkbuf(s44, bytes); fill(b, 0, bytes, 0, s44, 1000);
        CK(b->Play(0, 0, 0)); Sleep(500); CK(b->SetVolume(-1200)); Sleep(500); CK(b->SetPan(-10000)); Sleep(500); CK(b->SetPan(600)); Sleep(800);
        puts("RESULT segments: 0dB, -12dB, -12dB left only, -12dB right favoured (left -6dB more)"); Sleep(200);
    }
    else if (!strcmp(t, "fade")) {   // engines fade BGM with SetVolume every 10-20 ms
        dsinit(); int bytes = 44100 * 4 * 2; IDirectSoundBuffer *b = mkbuf(s44, bytes); fill(b, 0, bytes, 0, s44, 1000);
        CK(b->Play(0, 0, 0)); Sleep(300); for (int i = 1; i <= 50; i++) { CK(b->SetVolume(-i * 60)); Sleep(20); } Sleep(300);
        puts("RESULT fade 0 -> -30 dB in 50 steps"); b->Stop();
    }
    else if (!strcmp(t, "mix")) {
        dsinit(); int bytes = 44100 * 4; IDirectSoundBuffer *a = mkbuf(s44, bytes), *b = mkbuf(s44, bytes), *c = mkbuf(s44, bytes);
        fill(a, 0, bytes, 0, s44, 500); fill(b, 0, bytes, 0, s44, 700); fill(c, 0, bytes, 0, s44, 900);
        a->Play(0, 0, 0); b->Play(0, 0, 0); c->Play(0, 0, 0); Sleep(1500); puts("RESULT 3 voices 500/700/900 for 1 s");
    }
    else if (!strcmp(t, "freq")) {
        dsinit(); int bytes = 44100 * 4; IDirectSoundBuffer *b = mkbuf(s44, bytes); fill(b, 0, bytes, 0, s44, 500);
        CK(b->SetFrequency(88200)); double t0 = now(); b->Play(0, 0, 0); while (playing(b)) Sleep(2);
        printf("RESULT status_stopped_after_ms=%.0f expected=500\n", now() - t0); Sleep(300);
    }
    else if (!strcmp(t, "loop")) {   // 10 periods of 441 Hz = exactly 1000 frames; any seam shows as a click
        dsinit(); IDirectSoundBuffer *b = mkbuf(s44, 4000); fill(b, 0, 4000, 0, s44, 441);
        b->Play(0, 0, DSBPLAY_LOOPING); Sleep(2000); b->Stop(); puts("RESULT 2 s loop"); Sleep(200);
    }
    else if (!strcmp(t, "stoprestart")) {
        dsinit(); int bytes = 44100 * 4; IDirectSoundBuffer *b = mkbuf(s44, bytes); fill(b, 0, bytes, 0, s44, 1000);
        b->Play(0, 0, 0); Sleep(500); b->Stop(); DWORD p1, w; b->GetCurrentPosition(&p1, &w); Sleep(500); DWORD p2; b->GetCurrentPosition(&p2, &w);
        b->Play(0, 0, 0); double t0 = now(); while (playing(b)) Sleep(2);
        printf("RESULT pos_at_stop_ms=%.0f after_wait_ms=%.0f rest_played_in_ms=%.0f (total tone should be 1000 ms)\n", p1 / 176.4, p2 / 176.4, now() - t0); Sleep(300);
    }
    else if (!strcmp(t, "replay")) {   // a voice line: SetCurrentPosition(0) + Play on a buffer that is still playing
        dsinit(); int bytes = 44100 * 4; IDirectSoundBuffer *b = mkbuf(s44, bytes); fill(b, 0, bytes, 0, s44, 1000);
        b->Play(0, 0, 0); for (int i = 0; i < 4; i++) { Sleep(250); b->Stop(); b->SetCurrentPosition(0); b->Play(0, 0, 0); }
        while (playing(b)) Sleep(2); puts("RESULT 4 restarts, ~2 s of tone"); Sleep(300);
    }
    else if (!strcmp(t, "waveout")) waveOutChain(1000, 50, 40);
    else if (!strcmp(t, "waveout_small")) waveOutChain(1000, 10, 200);
    else if (!strcmp(t, "xa27")) xaudio(27);
    else if (!strcmp(t, "xa28")) xaudio(28);
    else if (!strcmp(t, "xa29")) xaudio(29);
    else if (!strcmp(t, "wasapi")) wasapi(1000, 3.0);
    else if (!strcmp(t, "mciwave")) {
        writeWav("au-mci.wav", { 22050, 16, 1, false }, 800, 1.5);
        mci("open au-mci.wav type waveaudio alias a"); double t0 = now(); mci("play a wait"); printf("RESULT play_wait_ms=%.0f expected=1500\n", now() - t0); mci("close a"); Sleep(300);
    }
    else if (!strcmp(t, "mcimp3")) {
        mci("open au-tone.mp3 type mpegvideo alias m"); double t0 = now(); mci("play m wait"); printf("RESULT play_wait_ms=%.0f expected=~2000\n", now() - t0); mci("close m"); Sleep(300);
    }
    else { puts("unknown test"); return 2; }
    return 0;
}
