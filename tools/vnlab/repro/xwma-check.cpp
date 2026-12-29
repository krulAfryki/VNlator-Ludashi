// Plays a real xWMA file through XAudio2 2.9: whole, a 0.5 s loop played 3 times, from the middle, and
// Result 2026-12-29: whole and seek play sample for sample but the last 85 ms are silent although FAudio hands
// them to its mixer (cause not found); PlayLength 4800 is cut too; a loop region repeats the whole buffer (FAudio
// does that on purpose). PCM of the same file is complete. File: fate-suite.ffmpeg.org/xwma/ergon.xwma.
// stream end callbacks. Record the sink and compare with xwma-check.py.
// Build: i686-w64-mingw32-g++ -O2 -static xwma-check.cpp -o xwma-check.exe -lole32
// Usage: xwma-check.exe file.xwma|file.wav whole|loop|seek|short|twice (a PCM wav shows what FAudio does without WMA)
#include <windows.h>
#include <xaudio2.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <string>

struct Cb : IXAudio2VoiceCallback
{
    volatile LONG ends = 0, loops = 0, streams = 0;
    void STDMETHODCALLTYPE OnVoiceProcessingPassStart(UINT32) override {}
    void STDMETHODCALLTYPE OnVoiceProcessingPassEnd() override {}
    void STDMETHODCALLTYPE OnStreamEnd() override { streams++; }
    void STDMETHODCALLTYPE OnBufferStart(void *) override {}
    void STDMETHODCALLTYPE OnBufferEnd(void *) override { ends++; }
    void STDMETHODCALLTYPE OnLoopEnd(void *) override { loops++; }
    void STDMETHODCALLTYPE OnVoiceError(void *, HRESULT hr) override { printf("FAIL voice error %#lx\n", hr); }
} cb;

int main(int argc, char **argv)
{
    static BYTE file[4 << 20], fmt[64];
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
    if (mode == "twice")
    {
        b.Flags = 0;
        s->SubmitSourceBuffer(&b, packets ? &w : NULL);
        b.Flags = XAUDIO2_END_OF_STREAM;
        expect = 2 * total;
    }
    hr = s->SubmitSourceBuffer(&b, packets ? &w : NULL);
    printf("INFO submit %#lx\n", hr);
    DWORD t = GetTickCount();
    s->Start(0);
    XAUDIO2_VOICE_STATE st;
    do { Sleep(5); s->GetState(&st, 0); } while (st.BuffersQueued && GetTickCount() - t < 45000);
    printf("INFO done after %lu ms (%u), played %u (expected %u), buffer ends %ld, loop ends %ld, stream ends %ld\n",
           GetTickCount() - t, expect * 1000 / rate, (unsigned)st.SamplesPlayed, (unsigned)expect,
           cb.ends, cb.loops, cb.streams);
    Sleep(1500);
    xa->Release();
    return 0;
}
