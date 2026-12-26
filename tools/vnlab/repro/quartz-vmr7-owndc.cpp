// Windowless VMR7 on a window with its own DC (CS_OWNDC / CS_CLASSDC) on which the program left a
// viewport origin, a clip region or a mapping mode. The movie has to fill the window as on vanilla
// (which blits with DirectDraw); before quartz/0031 it was shifted, clipped or scaled.
// Judge by screenshot (vanilla draws through GL, so GetPixel cannot). The window is at 100,80,
// 640x480; pixel (420,320) is the movie's red box (about c83c28).
//   i686-w64-mingw32-g++ -O1 -static quartz-vmr7-owndc.cpp -o quartz-vmr7-owndc.exe -lstrmiids -lole32 -loleaut32 -luuid -lgdi32
//   quartz-vmr7-owndc.exe [owndc|classdc] [org] [clip] [mapmode] [clipchildren]
// Needs mpeg1_mp2.mpg (VNprobe media) in the working directory.
#include <windows.h>
#define NO_DSHOW_STRSAFE
#include <dshow.h>
#include <d3d9.h>
#include <vmr9.h>
#include <cstdio>
#include <cstring>
static int has(const char *s){for(int i=1;i<__argc;i++)if(!strcmp(__argv[i],s))return 1;return 0;}
static void pump(int ms){MSG m;DWORD s=GetTickCount();do{while(PeekMessageA(&m,0,0,0,PM_REMOVE))DispatchMessageA(&m);Sleep(10);}while(GetTickCount()-s<ms);}
int main()
{
    setvbuf(stdout,0,_IONBF,0); CoInitialize(0);
    WNDCLASSA wc={0}; wc.lpfnWndProc=DefWindowProcA; wc.lpszClassName="w"; wc.hbrBackground=(HBRUSH)GetStockObject(BLACK_BRUSH);
    wc.style=has("owndc")?CS_OWNDC:has("classdc")?CS_CLASSDC:0; RegisterClassA(&wc);
    HWND win=CreateWindowA("w","w",WS_POPUP|WS_VISIBLE|(has("clipchildren")?WS_CLIPCHILDREN:0),100,80,640,480,0,0,0,0); pump(300);
    IGraphBuilder *g; CoCreateInstance(CLSID_FilterGraph,0,1,IID_IGraphBuilder,(void**)&g);
    IBaseFilter *vmr; CoCreateInstance(CLSID_VideoMixingRenderer,0,1,IID_IBaseFilter,(void**)&vmr); g->AddFilter(vmr,L"v");
    IVMRFilterConfig *cfg; vmr->QueryInterface(IID_IVMRFilterConfig,(void**)&cfg); cfg->SetRenderingMode(VMRMode_Windowless);
    IVMRWindowlessControl *wl; vmr->QueryInterface(IID_IVMRWindowlessControl,(void**)&wl); wl->SetVideoClippingWindow(win);
    RECT r={0,0,640,480}; wl->SetVideoPosition(0,&r);
    HRESULT hr=g->RenderFile(L"mpeg1_mp2.mpg",0); printf("render %#lx\n",hr);
    HDC dc=GetDC(win);
    if(has("org"))SetViewportOrgEx(dc,400,300,0);
    if(has("clip")){HRGN rg=CreateRectRgn(0,0,50,50);SelectClipRgn(dc,rg);}
    if(has("mapmode")){SetMapMode(dc,MM_ANISOTROPIC);SetWindowExtEx(dc,2,2,0);SetViewportExtEx(dc,1,1,0);}
    if(!has("owndc")&&!has("classdc"))ReleaseDC(win,dc);
    IMediaControl *mc; g->QueryInterface(IID_IMediaControl,(void**)&mc); hr=mc->Run(); printf("run %#lx\n",hr);
    pump(20000); return 0;
}
