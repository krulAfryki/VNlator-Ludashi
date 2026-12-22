// RenderFile + list of the graph's filters: does a movie get a video renderer at all?
//   i686-w64-mingw32-g++ -O1 -static -o render-graph.exe render-graph.cpp -lole32 -loleaut32 -lstrmiids -luuid
#include <windows.h>
#include <dshow.h>
#include <cstdio>
int main(int argc, char **argv)
{
    WCHAR file[MAX_PATH]; IGraphBuilder *g; IEnumFilters *e; IBaseFilter *f; IMediaControl *mc; IBasicVideo *bv; FILTER_INFO info; long w = 0, h = 0;
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, file, MAX_PATH);
    CoInitialize(NULL); CoCreateInstance(CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&g);
    printf("RenderFile %s %#lx:", argv[1], g->RenderFile(file, NULL)); g->EnumFilters(&e);
    while (e->Next(1, &f, NULL) == S_OK) { f->QueryFilterInfo(&info); printf(" [%ls]", info.achName); f->Release(); }
    g->QueryInterface(IID_IBasicVideo, (void **)&bv); bv->GetVideoSize(&w, &h); printf(" video %ldx%ld\n", w, h); fflush(stdout);
    g->QueryInterface(IID_IMediaControl, (void **)&mc); mc->Run(); Sleep(1500); mc->Stop(); printf("PASS\n"); fflush(stdout);
    TerminateProcess(GetCurrentProcess(), 0);
}
