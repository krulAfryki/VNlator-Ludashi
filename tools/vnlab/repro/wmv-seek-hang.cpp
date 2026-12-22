// WMV/ASF: seek while an audio buffer is only partly read (Wine bug 59748; our winegstreamer/0012).
//   i686-w64-mingw32-g++ -O1 -static -o wmv-seek-hang.exe wmv-seek-hang.cpp -lole32 -loleaut32 -lstrmiids -luuid
//   clip: ffmpeg -i wmv2_wma.wmv -c:v copy -c:a pcm_s16le -af asetnsamples=16384 -f asf big.wmv
//   wmv-seek-hang.exe sync|ds big.wmv
#include <windows.h>
#include <dshow.h>
#include <wmsdkidl.h>
#include <cstdio>
#include <cstring>

typedef HRESULT (WINAPI *CreateSync)(IUnknown *, DWORD, IWMSyncReader **);
static volatile LONG step;
static DWORD WINAPI watchdog(void *) { for (LONG s = -1;;) { Sleep(8000); if (s == step) { printf("HANG at step %ld\n", s); fflush(stdout); TerminateProcess(GetCurrentProcess(), 9); } s = step; } }

static int sync_reader(const WCHAR *file)
{
    CreateSync create = (CreateSync)GetProcAddress(LoadLibraryA("wmvcore.dll"), "WMCreateSyncReader");
    IWMSyncReader *r; IWMProfile *p; IWMStreamConfig *c; DWORD n; GUID type; WORD audio = 0;
    if (FAILED(create(NULL, 0, &r)) || FAILED(r->Open(file))) return printf("open failed\n"), 1;
    r->QueryInterface(__uuidof(IWMProfile), (void **)&p); p->GetStreamCount(&n);
    for (DWORD i = 0; i < n; ++i) { WORD num; p->GetStream(i, &c); c->GetStreamNumber(&num); c->GetStreamType(&type); if (type == WMMEDIATYPE_Audio) audio = num; }
    int shown = 0; static const QWORD target[] = {0, 15000000, 0, 5000000};
    for (int k = 0; k < 4; ++k)
    {
        int full = 0, samples = 0; HRESULT hr = S_OK; QWORD first = ~(QWORD)0;
        for (; samples < 200 && full < 3; ++samples)          // 3 chunks of 16 KiB: inside a 64 KiB buffer
        {
            INSSBuffer *b; QWORD pts, dur; DWORD flags, out, len; WORD num;
            InterlockedIncrement(&step);
            if ((hr = r->GetNextSample(0, &b, &pts, &dur, &flags, &out, &num))) break;
            BYTE *data; b->GetBufferAndLength(&data, &len); if (first == ~(QWORD)0) first = pts;
            if (num == audio) { if (k == 0 && ++shown <= 4) printf("audio chunk of %lu bytes at %I64u\n", len, pts); if (len == 16384) ++full; }
            b->Release();
        }
        hr = r->SetRange(target[k], 0);
        printf("round %d: %d samples, first pts %I64u, %d audio chunks, SetRange(%I64u) %#lx\n", k, samples, first, full, target[k], hr); fflush(stdout);
    }
    int left = 0; INSSBuffer *b; QWORD pts, dur; DWORD flags, out; WORD num;
    while (InterlockedIncrement(&step), !r->GetNextSample(0, &b, &pts, &dur, &flags, &out, &num)) { b->Release(); ++left; }
    printf("read %d samples to the end\nPASS\n", left);
    return 0;
}

static int dshow(const WCHAR *file)
{
    IGraphBuilder *g; IMediaControl *mc; IMediaSeeking *ms; HRESULT hr;
    CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&g);
    if (FAILED(hr = g->RenderFile(file, NULL))) return printf("RenderFile %#lx\n", hr), 1;
    g->QueryInterface(IID_IMediaControl, (void **)&mc); g->QueryInterface(IID_IMediaSeeking, (void **)&ms);
    mc->Run();
    for (int k = 0; k < 8; ++k)
    {
        LONGLONG a = 0, z = 0; MSG msg;
        for (DWORD t = GetTickCount(); GetTickCount() - t < 700 + 130u * k;) { while (PeekMessageA(&msg, 0, 0, 0, PM_REMOVE)) DispatchMessageA(&msg); Sleep(10); }
        ms->GetCurrentPosition(&a);
        InterlockedIncrement(&step); hr = ms->SetPositions(&z, AM_SEEKING_AbsolutePositioning, NULL, AM_SEEKING_NoPositioning);
        printf("loop %d: position before the seek %I64d ms, seek %#lx\n", k, a / 10000, hr); fflush(stdout);
        InterlockedIncrement(&step);
    }
    InterlockedIncrement(&step); mc->Stop(); printf("PASS\n");
    return 0;
}

int main(int argc, char **argv)
{
    WCHAR file[MAX_PATH]; if (argc < 3) return 2;
    MultiByteToWideChar(CP_ACP, 0, argv[2], -1, file, MAX_PATH);
    CoInitializeEx(NULL, COINIT_MULTITHREADED); CreateThread(NULL, 0, watchdog, NULL, 0, NULL);
    int ret = strcmp(argv[1], "ds") ? sync_reader(file) : dshow(file);
    fflush(stdout); TerminateProcess(GetCurrentProcess(), ret); return ret;
}
