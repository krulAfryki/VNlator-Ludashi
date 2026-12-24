// Many movies one after another in one process: prints address space, handles and GDI objects, so
// that a leak per movie (fatal in a 32-bit game after enough scenes) shows.
//   media-repeat.exe <movie> <count> <dshow|reader|quick>     quick = released right after Run
//   i686-w64-mingw32-g++ -O1 -static -o media-repeat.exe media-repeat.cpp -lstrmiids -lmfplat -lmfreadwrite -lmfuuid -lole32 -loleaut32 -luuid -lpsapi
#include <windows.h>
#include <dshow.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <psapi.h>
#include <tlhelp32.h>
#include <cstdio>

static void pump(DWORD ms)
{
    DWORD end = GetTickCount() + ms;
    MSG msg;
    do
    {
        while (PeekMessageA(&msg, 0, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
        Sleep(5);
    } while (GetTickCount() < end);
}

static void report(int i)
{
    MEMORY_BASIC_INFORMATION info;
    SIZE_T used = 0;
    DWORD handles = 0, threads = 0;
    THREADENTRY32 entry = {sizeof(entry)};
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPTHREAD, 0);
    for (char *p = 0; VirtualQuery(p, &info, sizeof(info)); p = (char *)info.BaseAddress + info.RegionSize)
        if (info.State != MEM_FREE) used += info.RegionSize;
    GetProcessHandleCount(GetCurrentProcess(), &handles);
    if (Thread32First(snapshot, &entry))
        do threads += entry.th32OwnerProcessID == GetCurrentProcessId(); while (Thread32Next(snapshot, &entry));
    CloseHandle(snapshot);
    printf("after %3d: address space %lu MB, handles %lu, threads %lu, gdi %lu, user %lu\n", i,
            (unsigned long)(used >> 20), handles, threads, GetGuiResources(GetCurrentProcess(), GR_GDIOBJECTS),
            GetGuiResources(GetCurrentProcess(), GR_USEROBJECTS));
}

int main(int argc, char **argv)
{
    WCHAR name[MAX_PATH];
    int count = atoi(argv[2]);
    bool reader = !strcmp(argv[3], "reader"), quick = !strcmp(argv[3], "quick");

    setvbuf(stdout, NULL, _IONBF, 0);
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, name, MAX_PATH);
    CoInitialize(NULL);
    MFStartup(MF_VERSION, MFSTARTUP_FULL);
    for (int i = 1; i <= count; ++i)
    {
        if (reader)
        {
            IMFSourceReader *r;
            if (FAILED(MFCreateSourceReaderFromURL(name, NULL, &r))) { printf("FAIL create %d\n", i); break; }
            for (int n = 0; n < 10; ++n)
            {
                DWORD flags = 0, index; LONGLONG time; IMFSample *s = NULL;
                r->ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, &index, &flags, &time, &s);
                if (s) s->Release();
            }
            r->Release();
        }
        else
        {
            IGraphBuilder *g; IMediaControl *mc; IVideoWindow *vw; HRESULT hr;
            CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&g);
            DWORD t0 = GetTickCount();
            if (FAILED(hr = g->RenderFile(name, NULL))) { printf("FAIL render %d %#lx\n", i, hr); break; }
            LONG d; static LONG total; d = GetTickCount() - t0; total += d;
            if (i == 1 || !(i % (count / 4))) printf("RenderFile %ld ms, average %ld ms\n", d, total / i);
            g->QueryInterface(IID_IMediaControl, (void **)&mc);
            g->QueryInterface(IID_IVideoWindow, (void **)&vw);
            mc->Run();
            if (!quick) pump(150);
            /* what most games do when a movie is skipped */
            mc->Stop();
            vw->put_Visible(OAFALSE);
            vw->put_Owner(0);
            vw->Release();
            mc->Release();
            if (g->Release()) printf("graph still referenced\n");
        }
        pump(20);
        if (i == 1 || !(i % (count / 4))) report(i);
    }
    TerminateProcess(GetCurrentProcess(), 0);
}
