// How long a movie takes to open in DirectShow: each file of the command line is opened twice in one
// process. Times are ms from QueryPerformanceCounter; "mark" lines go to stderr beside Wine's traces.
//   ds-open.exe <movie> [<movie> ...]
//   i686-w64-mingw32-g++ -O1 -static -o ds-open.exe ds-open.cpp -lole32 -loleaut32 -lstrmiids -luuid
#include <windows.h>
#include <dshow.h>
#include <cstdio>
#include <cstring>

static double now() { LARGE_INTEGER f, c; QueryPerformanceFrequency(&f); QueryPerformanceCounter(&c); return c.QuadPart * 1000.0 / f.QuadPart; }
#define CHECK(x) do { HRESULT hr_ = (x); if (FAILED(hr_)) { printf("FAIL %s %#lx\n", #x, hr_); ExitProcess(1); } } while (0)

int main(int argc, char **argv)
{
    setvbuf(stdout, NULL, _IONBF, 0);
    CoInitialize(NULL);
    for (int i = 1; i < argc; ++i) for (int pass = 1; pass <= 2; ++pass)
    {
        WCHAR name[MAX_PATH];
        IGraphBuilder *graph; IMediaControl *control;
        OAFilterState state;
        MultiByteToWideChar(CP_ACP, 0, argv[i], -1, name, MAX_PATH);
        fprintf(stderr, "mark begin %d.%d\n", i, pass);
        double t0 = now();
        CHECK(CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&graph));
        double t1 = now();
        fprintf(stderr, "mark renderfile %d.%d\n", i, pass);
        CHECK(graph->RenderFile(name, NULL));
        double t2 = now();
        fprintf(stderr, "mark pause %d.%d\n", i, pass);
        CHECK(graph->QueryInterface(IID_IMediaControl, (void **)&control));
        CHECK(control->Pause());
        CHECK(control->GetState(10000, &state));
        double t3 = now();
        fprintf(stderr, "mark end %d.%d\n", i, pass);
        printf("open %s pass %d: graph %.0f renderfile %.0f pause %.0f total %.0f\n",
                strrchr(argv[i], '\\') ? strrchr(argv[i], '\\') + 1 : argv[i], pass, t1 - t0, t2 - t1, t3 - t2, t3 - t0);
        control->Stop(); control->Release(); graph->Release();
    }
    TerminateProcess(GetCurrentProcess(), 0);
}
