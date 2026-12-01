// Audio APIs VN engines use for BGM/voice/SE: waveOut, DirectSound (with position
// notifications for streaming), XAudio2, DirectMusic, MIDI, ACM decoders.
#include "common.h"
#include <mmsystem.h>
#include <mmreg.h>
#include <msacm.h>
#include <dsound.h>
#include <xaudio2.h>
#include <dmusici.h>
#include <cmath>
#include <cstring>

static std::vector<short> sine(int frames, int rate = 44100) {
    std::vector<short> s(frames * 2);
    for (int i = 0; i < frames; i++) s[i * 2] = s[i * 2 + 1] = (short)(8000 * sin(i * 2 * M_PI * 440 / rate));
    return s;
}
static WAVEFORMATEX pcmFormat() {
    WAVEFORMATEX f = {}; f.wFormatTag = WAVE_FORMAT_PCM; f.nChannels = 2; f.nSamplesPerSec = 44100;
    f.wBitsPerSample = 16; f.nBlockAlign = 4; f.nAvgBytesPerSec = 176400;
    return f;
}

static Result waveOut() {
    UINT devs = waveOutGetNumDevs();
    WAVEFORMATEX f = pcmFormat();
    HANDLE ev = CreateEventA(NULL, FALSE, FALSE, NULL);
    HWAVEOUT wo;
    MMRESULT mr = waveOutOpen(&wo, WAVE_MAPPER, &f, (DWORD_PTR)ev, 0, CALLBACK_EVENT);
    if (mr) { CloseHandle(ev); return res(ST_FAIL, "waveOutOpen error %u (%u devices)", mr, devs); }
    auto data = sine(22050);
    WAVEHDR hdr = {}; hdr.lpData = (LPSTR)data.data(); hdr.dwBufferLength = (DWORD)data.size() * 2;
    waveOutPrepareHeader(wo, &hdr, sizeof hdr);
    double t0 = nowMs();
    waveOutWrite(wo, &hdr, sizeof hdr);
    while (!(hdr.dwFlags & WHDR_DONE) && nowMs() - t0 < 3000) WaitForSingleObject(ev, 50);
    double el = nowMs() - t0;
    bool done = hdr.dwFlags & WHDR_DONE;
    waveOutReset(wo); waveOutUnprepareHeader(wo, &hdr, sizeof hdr); waveOutClose(wo); CloseHandle(ev);
    if (!done) return res(ST_FAIL, "0.5 s buffer never finished (audio stalls)");
    Status st = el < 350 || el > 900 ? ST_WARN : ST_PASS;
    return res(st, "%u devices, 0.5 s buffer played in %.0f ms%s", devs, el, st == ST_WARN ? " (wrong speed / latency)" : "");
}

static Result dsound() {
    CP<IDirectSound8> ds;
    HRESULT hr = DirectSoundCreate8(NULL, &ds, NULL);
    if (FAILED(hr)) return res(ST_FAIL, "DirectSoundCreate8 %s", hrs(hr).c_str());
    HWND h = makeWindow("VNprobe DirectSound", 160, 90);
    hr = ds->SetCooperativeLevel(h, DSSCL_PRIORITY);
    DSBUFFERDESC pd = {}; pd.dwSize = sizeof pd; pd.dwFlags = DSBCAPS_PRIMARYBUFFER;
    CP<IDirectSoundBuffer> prim;
    WAVEFORMATEX f = pcmFormat();
    HRESULT hp = ds->CreateSoundBuffer(&pd, &prim, NULL);
    HRESULT hf = SUCCEEDED(hp) ? prim->SetFormat(&f) : hp;
    DSBUFFERDESC bd = {}; bd.dwSize = sizeof bd;
    bd.dwFlags = DSBCAPS_GETCURRENTPOSITION2 | DSBCAPS_GLOBALFOCUS | DSBCAPS_CTRLVOLUME | DSBCAPS_CTRLPAN | DSBCAPS_CTRLFREQUENCY | DSBCAPS_CTRLPOSITIONNOTIFY;
    bd.dwBufferBytes = 176400; bd.lpwfxFormat = &f;
    CP<IDirectSoundBuffer> buf;
    hr = ds->CreateSoundBuffer(&bd, &buf, NULL);
    if (FAILED(hr)) { closeWindow(h); return res(ST_FAIL, "CreateSoundBuffer %s", hrs(hr).c_str()); }
    void *p1, *p2; DWORD n1, n2;
    if (SUCCEEDED(buf->Lock(0, 0, &p1, &n1, &p2, &n2, DSBLOCK_ENTIREBUFFER))) {
        auto s = sine(44100); memcpy(p1, s.data(), n1 < s.size() * 2 ? n1 : s.size() * 2); buf->Unlock(p1, n1, p2, n2);
    }
    // Streaming engines refill the buffer on position notifications.
    CP<IDirectSoundNotify> notify;
    HANDLE evs[4]; DSBPOSITIONNOTIFY pn[4];
    for (int i = 0; i < 4; i++) { evs[i] = CreateEventA(NULL, FALSE, FALSE, NULL); pn[i].dwOffset = i * 44100 + 44096; pn[i].hEventNotify = evs[i]; }
    HRESULT hn = buf->QueryInterface(IID_IDirectSoundNotify, PPV(notify));
    if (SUCCEEDED(hn)) hn = notify->SetNotificationPositions(4, pn);
    buf->SetVolume(-1500);
    hr = buf->Play(0, 0, DSBPLAY_LOOPING);
    DWORD lastPlay = 0, cur, wr; buf->GetCurrentPosition(&lastPlay, &wr);
    double t0 = nowMs(); long long moved = 0; int notes = 0;
    while (nowMs() - t0 < 1500) {
        DWORD w = WaitForMultipleObjects(4, evs, FALSE, 5);
        if (w < WAIT_OBJECT_0 + 4) notes++;
        buf->GetCurrentPosition(&cur, &wr);
        moved += (cur + 176400 - lastPlay) % 176400; lastPlay = cur;
    }
    double el = nowMs() - t0;
    buf->Stop();
    for (HANDLE e : evs) CloseHandle(e);
    notify.reset(); buf.reset(); prim.reset(); ds.reset();
    closeWindow(h);
    double rate = moved * 1000.0 / el;
    bool rateOk = rate > 176400 * 0.85 && rate < 176400 * 1.15;
    bool notesOk = notes >= 4 && notes <= 8;
    Status st = FAILED(hr) || moved == 0 ? ST_FAIL : (!rateOk || !notesOk || FAILED(hn)) ? ST_WARN : ST_PASS;
    return res(st, "coop ok, primary SetFormat=%s, play=%s, cursor rate=%.0f B/s (expect 176400), notifications=%d in %.1f s (expect ~6) notify=%s",
               hrs(hf).c_str(), hrs(hr).c_str(), rate, notes, el / 1000, hrs(hn).c_str());
}

static Result xaudio2() {
    typedef HRESULT (WINAPI *PCreate)(IXAudio2**, UINT32, XAUDIO2_PROCESSOR);
    const char* dlls[] = {"xaudio2_9.dll", "xaudio2_8.dll"};
    std::string out; bool anyOk = false;
    for (const char* dll : dlls) {
        HMODULE m = LoadLibraryA(dll);
        PCreate create = m ? (PCreate)GetProcAddress(m, "XAudio2Create") : NULL;
        if (!create) { out += fmt("%s: missing; ", dll); continue; }
        IXAudio2* xa = NULL;
        HRESULT hr = create(&xa, 0, XAUDIO2_DEFAULT_PROCESSOR);
        if (FAILED(hr)) { out += fmt("%s: create %s; ", dll, hrs(hr).c_str()); continue; }
        IXAudio2MasteringVoice* mv = NULL; IXAudio2SourceVoice* sv = NULL;
        WAVEFORMATEX f = pcmFormat();
        hr = xa->CreateMasteringVoice(&mv);
        if (SUCCEEDED(hr)) hr = xa->CreateSourceVoice(&sv, &f);
        UINT64 played = 0;
        if (SUCCEEDED(hr)) {
            auto data = sine(22050);
            XAUDIO2_BUFFER b = {}; b.AudioBytes = (UINT32)data.size() * 2; b.pAudioData = (const BYTE*)data.data(); b.Flags = XAUDIO2_END_OF_STREAM;
            sv->SetVolume(0.3f);
            sv->SubmitSourceBuffer(&b); sv->Start();
            Sleep(400);
            XAUDIO2_VOICE_STATE st; sv->GetState(&st, 0); played = st.SamplesPlayed;
            sv->Stop(); sv->DestroyVoice();
        }
        if (mv) mv->DestroyVoice();
        xa->Release();
        bool ok = SUCCEEDED(hr) && played > 44100 * 0.4 * 0.6 && played < 44100 * 0.4 * 1.5;
        anyOk |= ok;
        out += fmt("%s: %s, %llu samples in 400 ms (expect ~17640); ", dll, hrs(hr).c_str(), (unsigned long long)played);
    }
    return res(anyOk ? ST_PASS : ST_FAIL, "%s", out.c_str());
}

static Result dmusic() {
    CP<IDirectMusicPerformance8> perf;
    HRESULT hr = CoCreateInstance(CLSID_DirectMusicPerformance, NULL, CLSCTX_INPROC_SERVER, IID_IDirectMusicPerformance8, PPV(perf));
    if (FAILED(hr)) return res(ST_FAIL, "CoCreateInstance(DirectMusicPerformance) %s", hrs(hr).c_str());
    hr = perf->InitAudio(NULL, NULL, NULL, DMUS_APATH_SHARED_STEREOPLUSREVERB, 64, DMUS_AUDIOF_ALL, NULL);
    if (SUCCEEDED(hr)) perf->CloseDown();
    return res(SUCCEEDED(hr) ? ST_PASS : ST_FAIL, "InitAudio %s", hrs(hr).c_str());
}

static Result midi() {
    UINT n = midiOutGetNumDevs();
    std::string names;
    for (UINT i = 0; i < n && i < 4; i++) { MIDIOUTCAPSA c; if (!midiOutGetDevCapsA(i, &c, sizeof c)) names += fmt("'%s' ", c.szPname); }
    HMIDIOUT mo;
    MMRESULT mr = midiOutOpen(&mo, MIDI_MAPPER, 0, 0, CALLBACK_NULL);
    if (mr) return res(ST_WARN, "%u MIDI devices %s, open MIDI_MAPPER error %u: MIDI BGM (older VNs) will be silent", n, names.c_str(), mr);
    midiOutShortMsg(mo, 0x00403C90); Sleep(200); midiOutShortMsg(mo, 0x00003C80);
    midiOutClose(mo);
    return res(ST_PASS, "%u MIDI devices %s, MIDI_MAPPER opens", n, names.c_str());
}

// ---- ACM decoders (WAV with compressed audio, MP3 via msacm) ----
static bool parseWav(const std::vector<BYTE>& d, std::vector<BYTE>& fmtOut, const BYTE*& data, size_t& len) {
    if (d.size() < 12 || memcmp(d.data(), "RIFF", 4) || memcmp(d.data() + 8, "WAVE", 4)) return false;
    size_t p = 12; data = NULL;
    while (p + 8 <= d.size()) {
        DWORD sz = *(const DWORD*)(d.data() + p + 4);
        if (!memcmp(d.data() + p, "fmt ", 4)) fmtOut.assign(d.begin() + p + 8, d.begin() + p + 8 + sz);
        if (!memcmp(d.data() + p, "data", 4)) { data = d.data() + p + 8; len = sz < d.size() - p - 8 ? sz : d.size() - p - 8; }
        p += 8 + sz + (sz & 1);
    }
    if (fmtOut.size() < 16 || !data) return false;
    if (fmtOut.size() < sizeof(WAVEFORMATEX)) fmtOut.resize(sizeof(WAVEFORMATEX));
    return true;
}

static Result acmDecode(const WAVEFORMATEX* src, const BYTE* data, size_t len, double seconds) {
    WAVEFORMATEX dst = {}; dst.wFormatTag = WAVE_FORMAT_PCM;
    MMRESULT mr = acmFormatSuggest(NULL, (LPWAVEFORMATEX)src, &dst, sizeof dst, ACM_FORMATSUGGESTF_WFORMATTAG);
    if (mr) return res(ST_FAIL, "no ACM decoder for format tag 0x%04x (error %u)", src->wFormatTag, mr);
    HACMSTREAM hs;
    mr = acmStreamOpen(&hs, NULL, (LPWAVEFORMATEX)src, &dst, NULL, 0, 0, ACM_STREAMOPENF_NONREALTIME);
    if (mr) return res(ST_FAIL, "acmStreamOpen error %u", mr);
    DWORD chunk = src->nBlockAlign > 1 ? src->nBlockAlign * 16 : 8192;
    DWORD outSize = 0; acmStreamSize(hs, chunk, &outSize, ACM_STREAMSIZEF_SOURCE);
    std::vector<BYTE> in(chunk), out(outSize + 65536);
    size_t pos = 0, total = 0; int peak = 0; bool first = true;
    while (pos < len) {
        DWORD n = (DWORD)(len - pos < chunk ? len - pos : chunk);
        memcpy(in.data(), data + pos, n);
        ACMSTREAMHEADER sh = {}; sh.cbStruct = sizeof sh; sh.pbSrc = in.data(); sh.cbSrcLength = n; sh.pbDst = out.data(); sh.cbDstLength = (DWORD)out.size();
        acmStreamPrepareHeader(hs, &sh, 0);
        mr = acmStreamConvert(hs, &sh, ACM_STREAMCONVERTF_BLOCKALIGN | (first ? ACM_STREAMCONVERTF_START : 0) | (pos + n >= len ? ACM_STREAMCONVERTF_END : 0));
        first = false;
        acmStreamUnprepareHeader(hs, &sh, 0);
        if (mr) break;
        for (DWORD i = 0; i + 1 < sh.cbDstLengthUsed; i += 2) { int v = abs(*(short*)(out.data() + i)); if (v > peak) peak = v; }
        total += sh.cbDstLengthUsed;
        if (!sh.cbSrcLengthUsed) break;
        pos += sh.cbSrcLengthUsed;
    }
    acmStreamClose(hs, 0);
    double ratio = total / (seconds * dst.nAvgBytesPerSec);
    Status st = mr ? ST_FAIL : (ratio < 0.8 || peak < 1000) ? ST_FAIL : ST_PASS;
    return res(st, "-> %luHz %uch: %.2f s of PCM decoded (expect %.1f), peak %d%s", dst.nSamplesPerSec, dst.nChannels,
               total / (double)(dst.nAvgBytesPerSec ? dst.nAvgBytesPerSec : 1), seconds, peak, mr ? fmt(" convert error %u", mr).c_str() : "");
}

static Result acmWav(const char* file) {
    std::wstring p = mediaPath(file);
    std::vector<BYTE> d, f; const BYTE* data = NULL; size_t len = 0;
    if (!readFile(p, d)) return res(ST_SKIP, "media missing");
    if (!parseWav(d, f, data, len)) return res(ST_FAIL, "bad WAV");
    return acmDecode((const WAVEFORMATEX*)f.data(), data, len, 3);
}

static Result acmMp3() {
    std::vector<BYTE> d;
    if (!readFile(mediaPath("tone.mp3"), d)) return res(ST_SKIP, "media missing");
    size_t off = 0;
    if (d.size() > 10 && !memcmp(d.data(), "ID3", 3)) off = 10 + ((d[6] & 127) << 21 | (d[7] & 127) << 14 | (d[8] & 127) << 7 | (d[9] & 127));
    MPEGLAYER3WAVEFORMAT m = {};
    m.wfx.wFormatTag = WAVE_FORMAT_MPEGLAYER3; m.wfx.nChannels = 2; m.wfx.nSamplesPerSec = 44100; m.wfx.nAvgBytesPerSec = 16000;
    m.wfx.nBlockAlign = 1; m.wfx.cbSize = MPEGLAYER3_WFX_EXTRA_BYTES; m.wID = MPEGLAYER3_ID_MPEG;
    m.fdwFlags = MPEGLAYER3_FLAG_PADDING_ISO; m.nBlockSize = 418; m.nFramesPerBlock = 1; m.nCodecDelay = 1393;
    return acmDecode(&m.wfx, d.data() + off, d.size() - off, 3);
}

static BOOL CALLBACK driverProc(HACMDRIVERID id, DWORD_PTR p, DWORD) {
    ACMDRIVERDETAILSA dd = {}; dd.cbStruct = sizeof dd;
    if (!acmDriverDetailsA(id, &dd, 0)) *(std::string*)p += std::string(dd.szShortName) + ", ";
    return TRUE;
}

static Result acmDrivers() {
    std::string names;
    acmDriverEnum(driverProc, (DWORD_PTR)&names, 0);
    return res(ST_INFO, "ACM drivers: %s", names.c_str());
}

void registerAudioTests() {
    addTest("audio.waveout", "engines using winmm for BGM/voice", 10000, waveOut);
    addTest("audio.dsound", "most VN engines (KiriKiri, CatSystem2, BGI, ...)", 15000, dsound);
    addTest("audio.xaudio2", "newer engines", 10000, xaudio2);
    addTest("audio.dmusic", "older VNs with DirectMusic", 10000, dmusic);
    addTest("audio.midi", "older VNs with MIDI BGM", 10000, midi);
    addTest("audio.acm_drivers", NULL, 5000, acmDrivers);
    addTest("audio.acm_mp3", "engines decoding MP3 via msacm", 15000, acmMp3);
    addTest("audio.acm_msadpcm", "ADPCM voice/SE WAVs", 15000, [] { return acmWav("tone_msadpcm.wav"); });
    addTest("audio.acm_imaadpcm", "ADPCM voice/SE WAVs", 15000, [] { return acmWav("tone_imaadpcm.wav"); });
}
