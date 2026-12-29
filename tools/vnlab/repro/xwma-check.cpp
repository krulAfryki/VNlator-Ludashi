// Plays a real xWMA file through XAudio2 2.9 and records what arrives. Modes:
//   whole, short (PlayLength 0.1 s), seek (2 s from the middle), loop (0.5 s loop, 3 times), twice (two buffers)
//   split   the file as three buffers of packets, queued together: one stream, must play without a seam
//   starve  the same, each buffer submitted only when the one before has ended (a seam is expected)
//   late    the whole file, and again after it has ended
//   flush   1 s of the file, Stop, FlushSourceBuffers, then "seek"
//   pause   Stop after 1 s, Start again 0.5 s later
// Record the sink monitor and compare with xwma-check.py (whole, short, seek, loop, twice) or by hand.
// File: fate-suite.ffmpeg.org/xwma/ergon.xwma; a PCM wav of it shows what FAudio does without WMA.
// Build: i686-w64-mingw32-g++ -O2 -static xwma-check.cpp -o xwma-check.exe -lole32
// Usage: xwma-check.exe file.xwma|file.wav mode
#include <windows.h>
#include <xaudio2.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <string>

struct Cb : IXAudio2VoiceCallback
{
    volatile LONG ends = 0, loops = 0, streams = 0;
    IXAudio2SourceVoice *voice = 0;
    std::string log;
    void note(const char *what, void *context = 0)
    {
        char line[64];
        XAUDIO2_VOICE_STATE st = {};
        if (voice) voice->GetState(&st, 0);
        snprintf(line, sizeof(line), " %s %d @%u q%u;", what, (int)(INT_PTR)context, (unsigned)st.SamplesPlayed, (unsigned)st.BuffersQueued);
        log += line;
    }
    void STDMETHODCALLTYPE OnVoiceProcessingPassStart(UINT32) override {}
    void STDMETHODCALLTYPE OnVoiceProcessingPassEnd() override {}
    void STDMETHODCALLTYPE OnStreamEnd() override { streams++; note("stream end"); }
    void STDMETHODCALLTYPE OnBufferStart(void *c) override { note("start", c); }
    void STDMETHODCALLTYPE OnBufferEnd(void *c) override { ends++; note("end", c); }
    void STDMETHODCALLTYPE OnLoopEnd(void *) override { loops++; }
    void STDMETHODCALLTYPE OnVoiceError(void *, HRESULT hr) override { printf("FAIL voice error %#lx\n", hr); }
} cb;

int main(int argc, char **argv)
{
    static BYTE file[16 << 20], fmt[64];
    BYTE *data = 0, *dpds = 0;
    DWORD size, data_size = 0, dpds_size = 0, p;
    std::string mode = argc > 2 ? argv[2] : "whole";
    FILE *f = fopen(argv[1], "rb");
    if (!f) return 1;
    size = fread(file, 1, sizeof(file), f);
    for (p = 12; p + 8 <= size;)
    {
        DWORD len = *(DWORD *)(file + p + 4);
        if (!memcmp(file + p, "fmt ", 4)) memcpy(fmt, file + p + 8, len);
        if (!memcmp(file + p, "dpds", 4)) dpds = file + p + 8, dpds_size = len;
        if (!memcmp(file + p, "data", 4)) data = file + p + 8, data_size = len;
        p += 8 + len + (len & 1);
    }
    WAVEFORMATEX *wf = (WAVEFORMATEX *)fmt;
    UINT32 packets = dpds_size / 4, *cum = (UINT32 *)dpds;
    UINT32 total = packets ? cum[packets - 1] / (2 * wf->nChannels) : data_size / wf->nBlockAlign;
    printf("INFO %lu Hz, %u packets, %u frames\n", wf->nSamplesPerSec, (unsigned)packets, (unsigned)total);

    CoInitializeEx(0, COINIT_MULTITHREADED);
    typedef HRESULT (WINAPI *Create)(IXAudio2 **, UINT32, XAUDIO2_PROCESSOR);
    Create create = (Create)GetProcAddress(LoadLibraryA("xaudio2_9.dll"), "XAudio2Create");
    IXAudio2 *xa; IXAudio2MasteringVoice *mv; IXAudio2SourceVoice *s;
    HRESULT hr;
    if (FAILED(hr = create(&xa, 0, XAUDIO2_DEFAULT_PROCESSOR)) || FAILED(hr = xa->CreateMasteringVoice(&mv, 2, 48000))
            || FAILED(hr = xa->CreateSourceVoice(&s, wf, 0, 2.0f, &cb))) { printf("FAIL %#lx\n", hr); return 1; }

    XAUDIO2_BUFFER b = {XAUDIO2_END_OF_STREAM, data_size, data};
    XAUDIO2_BUFFER_WMA w = {cum, packets};
    UINT32 rate = wf->nSamplesPerSec, expect = total;
    if (mode == "loop")
    {
        b.PlayLength = 3 * rate; b.LoopBegin = rate; b.LoopLength = rate / 2; b.LoopCount = 3;
        expect = 3 * rate + 3 * (rate / 2);
    }
    else if (mode == "seek") { b.PlayBegin = 7 * rate + 123; b.PlayLength = 2 * rate; expect = 2 * rate; }
    else if (mode == "short") { b.PlayLength = rate / 10; expect = rate / 10; }
    DWORD t = GetTickCount();
    XAUDIO2_VOICE_STATE st;
    cb.voice = s;
    auto wait = [&] { do { Sleep(5); s->GetState(&st, 0); } while (st.BuffersQueued && GetTickCount() - t < 45000); };
    if (mode == "split" || mode == "starve")
    {
        static UINT32 part[3][4096];
        UINT32 first = 0;
        s->Start(0);
        for (int i = 0; i < 3; i++)
        {
            UINT32 end = packets * (i + 1) / 3, before = first ? cum[first - 1] : 0, n;
            for (n = 0; first + n < end; n++) part[i][n] = cum[first + n] - before;
            XAUDIO2_BUFFER c = {i == 2 ? XAUDIO2_END_OF_STREAM : 0u, (end - first) * wf->nBlockAlign, data + first * wf->nBlockAlign};
            XAUDIO2_BUFFER_WMA cw = {part[i], n};
            c.pContext = (void *)(INT_PTR)(i + 1);
            hr = s->SubmitSourceBuffer(&c, &cw);
            if (FAILED(hr)) printf("FAIL submit %#lx\n", hr);
            first = end;
            if (mode == "starve") wait();
        }
        wait();
    }
    else
    {
        if (mode == "twice")
        {
            b.Flags = 0;
            b.pContext = (void *)1;
            s->SubmitSourceBuffer(&b, packets ? &w : NULL);
            b.Flags = XAUDIO2_END_OF_STREAM;
            b.pContext = (void *)2;
            expect = 2 * total;
        }
        hr = s->SubmitSourceBuffer(&b, packets ? &w : NULL);
        printf("INFO submit %#lx\n", hr);
        s->Start(0);
        if (mode == "late")
        {
            wait();
            Sleep(300);
            s->SubmitSourceBuffer(&b, packets ? &w : NULL);
        }
        if (mode == "flush" || mode == "pause")
        {
            Sleep(1000);
            s->Stop(0);
            Sleep(200);
            s->GetState(&st, 0);
            printf("INFO stopped at %u\n", (unsigned)st.SamplesPlayed);
            if (mode == "flush")
            {
                s->FlushSourceBuffers();
                Sleep(100);
                b.PlayBegin = 7 * rate + 123;
                b.PlayLength = 2 * rate;
                s->SubmitSourceBuffer(&b, packets ? &w : NULL);
            }
            Sleep(200);
            s->Start(0);
        }
        wait();
    }
    printf("INFO done after %lu ms (%u), played %u (expected %u), buffer ends %ld, loop ends %ld, stream ends %ld\n",
           GetTickCount() - t, expect * 1000 / rate, (unsigned)st.SamplesPlayed, (unsigned)expect,
           cb.ends, cb.loops, cb.streams);
    printf("INFO calls:%s\n", cb.log.c_str());
    Sleep(1500);
    xa->Release();
    return 0;
}
