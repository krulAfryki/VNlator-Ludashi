// Plays a MIDI file through DirectMusic (dmsynth and gm.dls) and reports the times a program sees.
// Put a SoundFont or DLS as system32\drivers\gm.dls first. Cases: once, repeat (SetRepeats(1)),
// stop (after 0.3 s), volume (-10 dB), tempo (master tempo x2).
// Build: i686-w64-mingw32-g++ -O2 -static dmusic-check.cpp -o dmusic-check.exe -lole32 -loleaut32 -luuid -ldxguid
#include <windows.h>
#include <initguid.h>
#include <dmusici.h>
#include <stdio.h>
#include <string>

#define CK(x) do { HRESULT h_ = (x); if (FAILED(h_)) { printf("FAIL %s %#lx\n", #x, h_); return 1; } } while (0)

int main(int argc, char **argv)
{
    std::string mode = argc > 2 ? argv[2] : "once";
    WCHAR path[MAX_PATH], full[MAX_PATH];
    IDirectMusicPerformance8 *perf;
    IDirectMusicLoader8 *loader;
    IDirectMusicSegment8 *seg;
    IDirectMusicSegmentState *state;
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, path, MAX_PATH);
    GetFullPathNameW(path, MAX_PATH, full, 0);
    CoInitialize(0);
    CK(CoCreateInstance(CLSID_DirectMusicPerformance, 0, CLSCTX_INPROC, IID_IDirectMusicPerformance8, (void **)&perf));
    CK(CoCreateInstance(CLSID_DirectMusicLoader, 0, CLSCTX_INPROC, IID_IDirectMusicLoader8, (void **)&loader));
    CK(perf->InitAudio(0, 0, 0, DMUS_APATH_SHARED_STEREOPLUSREVERB, 64, DMUS_AUDIOF_ALL, 0));
    CK(loader->LoadObjectFromFile(CLSID_DirectMusicSegment, IID_IDirectMusicSegment8, full, (void **)&seg));
    CK(seg->SetParam(GUID_StandardMIDIFile, 0xffffffff, 0, 0, 0));
    CK(seg->Download((IUnknown *)perf));
    if (mode == "repeat") CK(seg->SetRepeats(1));
    if (mode == "volume") { long v = -1000; CK(perf->SetGlobalParam(GUID_PerfMasterVolume, &v, sizeof(v))); }
    if (mode == "tempo") { float t = 2.0f; CK(perf->SetGlobalParam(GUID_PerfMasterTempo, &t, sizeof(t))); }
    Sleep(500);
    DWORD t0 = GetTickCount(), started = 0;
    CK(perf->PlaySegmentEx((IUnknown *)seg, 0, 0, 0, 0, &state, 0, 0));
    if (mode == "stop") { Sleep(300); CK(perf->StopEx(0, 0, 0)); }
    while (GetTickCount() - t0 < 8000)
    {
        HRESULT hr = perf->IsPlaying((IDirectMusicSegment *)seg, 0);
        if (hr == S_OK && !started) started = GetTickCount() - t0 + 1;
        if (hr != S_OK && (started || GetTickCount() - t0 > 1000)) break;
        Sleep(10);
    }
    printf("INFO playing from %ld ms to %lu ms\n", (long)started - 1, GetTickCount() - t0);
    Sleep(1500);
    perf->CloseDown();
    return 0;
}
