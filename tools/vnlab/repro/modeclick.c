/* modeclick [gdi|ddraw|d3d9|list] W H [bpp] : switch display mode, draw quadrants, log clicks */
#define COBJMACROS
#define INITGUID
#include <windows.h>
#include <ddraw.h>
#include <d3d9.h>
#include <stdio.h>
#include <stdarg.h>
static int W=640,H=480,BPP=32; static const char *mode="gdi";
static void out(const char *f,...){va_list a;va_start(a,f);vprintf(f,a);va_end(a);fflush(stdout);}
static void report(const char *when,HWND hwnd){
  RECT wr={0},cr={0},clip={0},vr; MONITORINFO mi={sizeof(mi)}; DEVMODEA dm={.dmSize=sizeof(dm)}; HDC dc=GetDC(0); POINT o={0,0},p;
  if(hwnd){GetWindowRect(hwnd,&wr);GetClientRect(hwnd,&cr);ClientToScreen(hwnd,&o);GetMonitorInfoA(MonitorFromWindow(hwnd,2),&mi);}
  else GetMonitorInfoA(MonitorFromPoint((POINT){0,0},1),&mi);
  EnumDisplaySettingsA(NULL,ENUM_CURRENT_SETTINGS,&dm); GetCursorPos(&p); GetClipCursor(&clip);
  out("[%s] SM=%dx%d mode=%lux%lux%lu@%lu mon=%ld,%ld-%ld,%ld win=%ld,%ld-%ld,%ld client=%ldx%ld@%ld,%ld clip=%ld,%ld-%ld,%ld cur=%ld,%ld caps=%dx%d bpp=%d hz=%d cmon=%d virt=%dx%d\n",when,
   GetSystemMetrics(SM_CXSCREEN),GetSystemMetrics(SM_CYSCREEN),dm.dmPelsWidth,dm.dmPelsHeight,dm.dmBitsPerPel,dm.dmDisplayFrequency,
   mi.rcMonitor.left,mi.rcMonitor.top,mi.rcMonitor.right,mi.rcMonitor.bottom,wr.left,wr.top,wr.right,wr.bottom,cr.right,cr.bottom,o.x,o.y,
   clip.left,clip.top,clip.right,clip.bottom,p.x,p.y,GetDeviceCaps(dc,HORZRES),GetDeviceCaps(dc,VERTRES),GetDeviceCaps(dc,BITSPIXEL),GetDeviceCaps(dc,VREFRESH),
   GetSystemMetrics(SM_CMONITORS),GetSystemMetrics(SM_CXVIRTUALSCREEN),GetSystemMetrics(SM_CYVIRTUALSCREEN));
  ReleaseDC(0,dc);
}
static void paint(HDC dc){ /* quadrants red,green,blue,yellow + white 40px square at (W-60,H-60) */
  COLORREF c[4]={RGB(200,0,0),RGB(0,160,0),RGB(0,0,200),RGB(200,200,0)};
  for(int i=0;i<4;i++){RECT r={(i&1)*W/2,(i/2)*H/2,((i&1)+1)*W/2,(i/2+1)*H/2};HBRUSH b=CreateSolidBrush(c[i]);FillRect(dc,&r,b);DeleteObject(b);}
  RECT r={W-60,H-60,W-20,H-20};FillRect(dc,&r,GetStockObject(WHITE_BRUSH));
}
static LRESULT CALLBACK proc(HWND h,UINT m,WPARAM w,LPARAM l){
  switch(m){
  case WM_PAINT:{PAINTSTRUCT ps;HDC dc=BeginPaint(h,&ps);if(!strcmp(mode,"gdi"))paint(dc);EndPaint(h,&ps);return 0;}
  case WM_LBUTTONDOWN:{POINT p;GetCursorPos(&p);out("CLICK client=%d,%d screen=%ld,%ld\n",(short)LOWORD(l),(short)HIWORD(l),p.x,p.y);return 0;}
  case WM_DISPLAYCHANGE:out("WM_DISPLAYCHANGE %ux%u %u\n",LOWORD(l),HIWORD(l),(UINT)w);break;
  case WM_ACTIVATEAPP:out("WM_ACTIVATEAPP %d\n",(int)w);break;
  case WM_SIZE:out("WM_SIZE %ux%u type=%d\n",LOWORD(l),HIWORD(l),(int)w);break;
  case WM_TIMER:if(w==2){PostQuitMessage(0);}else report("tick",h);return 0;
  }
  return DefWindowProcA(h,m,w,l);
}
int main(int argc,char **argv){ if(getenv("MC_LOG"))freopen(getenv("MC_LOG"),"a",stdout);
  if(argc>1)mode=argv[1]; if(argc>3){W=atoi(argv[2]);H=atoi(argv[3]);} if(argc>4)BPP=atoi(argv[4]);
  DEVMODEA dm={.dmSize=sizeof(dm)}; int n=0; report("start",NULL);
  out("modes32:"); for(int i=0;EnumDisplaySettingsA(NULL,i,&dm);i++){n++; if(dm.dmBitsPerPel==32)out(" %lux%lu@%lu",dm.dmPelsWidth,dm.dmPelsHeight,dm.dmDisplayFrequency);} out(" (total %d)\n",n);
  {int b8=0,b16=0;for(int i=0;EnumDisplaySettingsA(NULL,i,&dm);i++){b8+=dm.dmBitsPerPel==8;b16+=dm.dmBitsPerPel==16;}out("8bpp=%d 16bpp=%d\n",b8,b16);}
  if(!strcmp(mode,"list"))return 0;
  if(!strcmp(mode,"set")){DEVMODEA s={.dmSize=sizeof(s),.dmFields=DM_PELSWIDTH|DM_PELSHEIGHT,.dmPelsWidth=W,.dmPelsHeight=H};out("registry set -> %ld\n",ChangeDisplaySettingsA(&s,CDS_UPDATEREGISTRY));return 0;}
  WNDCLASSA wc={.lpfnWndProc=proc,.lpszClassName="mc",.hInstance=GetModuleHandleA(NULL),.hCursor=LoadCursorA(NULL,(char*)IDC_ARROW)}; RegisterClassA(&wc);
  HWND h=CreateWindowExA(0,"mc","mc",WS_POPUP,0,0,W,H,0,0,wc.hInstance,0);
  if(!strcmp(mode,"gdi")){
    DEVMODEA s={.dmSize=sizeof(s),.dmFields=DM_PELSWIDTH|DM_PELSHEIGHT|DM_BITSPERPEL,.dmPelsWidth=W,.dmPelsHeight=H,.dmBitsPerPel=BPP};
    out("ChangeDisplaySettings -> %ld\n",ChangeDisplaySettingsA(&s,CDS_FULLSCREEN));
    ShowWindow(h,SW_SHOW);SetForegroundWindow(h);UpdateWindow(h);
  } else if(!strcmp(mode,"ddraw")){
    IDirectDraw7 *dd; DirectDrawCreateEx(NULL,(void**)&dd,&IID_IDirectDraw7,NULL);
    ShowWindow(h,SW_SHOW);
    out("coop %#lx\n",IDirectDraw7_SetCooperativeLevel(dd,h,DDSCL_EXCLUSIVE|DDSCL_FULLSCREEN|DDSCL_ALLOWMODEX));
    out("setmode %#lx\n",IDirectDraw7_SetDisplayMode(dd,W,H,BPP,0,0));
    DDSURFACEDESC2 sd={.dwSize=sizeof(sd),.dwFlags=DDSD_CAPS,.ddsCaps.dwCaps=DDSCAPS_PRIMARYSURFACE};
    IDirectDrawSurface7 *prim; HRESULT hr=IDirectDraw7_CreateSurface(dd,&sd,&prim,NULL); out("primary %#lx\n",hr);
    if(!hr){ if(BPP==8){PALETTEENTRY pe[256];for(int i=0;i<256;i++){pe[i].peRed=i;pe[i].peGreen=255-i;pe[i].peBlue=128;pe[i].peFlags=0;}
        IDirectDrawPalette *pal;IDirectDraw7_CreatePalette(dd,DDPCAPS_8BIT|DDPCAPS_ALLOW256,pe,&pal,NULL);out("setpal %#lx\n",IDirectDrawSurface7_SetPalette(prim,pal));
        DDBLTFX fx={.dwSize=sizeof(fx),.dwFillColor=40};out("fill %#lx\n",IDirectDrawSurface7_Blt(prim,NULL,NULL,NULL,DDBLT_COLORFILL|DDBLT_WAIT,&fx));
      } else { HDC dc; if(!IDirectDrawSurface7_GetDC(prim,&dc)){paint(dc);IDirectDrawSurface7_ReleaseDC(prim,dc);} }
      IUnknown *g; if(!IDirectDraw7_QueryInterface(dd,&IID_IDirectDraw7,(void**)&g)){
        IDirectDrawGammaControl *gc; hr=IDirectDrawSurface7_QueryInterface(prim,&IID_IDirectDrawGammaControl,(void**)&gc); out("gammacontrol %#lx",hr);
        if(!hr){DDGAMMARAMP r;hr=IDirectDrawGammaControl_GetGammaRamp(gc,0,&r);out(" get %#lx r[255]=%u",hr,r.red[255]);hr=IDirectDrawGammaControl_SetGammaRamp(gc,0,&r);out(" set %#lx",hr);} out("\n");}
    }
  } else {
    IDirect3D9 *d=Direct3DCreate9(D3D_SDK_VERSION); D3DPRESENT_PARAMETERS pp={.BackBufferWidth=W,.BackBufferHeight=H,.BackBufferFormat=D3DFMT_X8R8G8B8,.SwapEffect=D3DSWAPEFFECT_DISCARD,.hDeviceWindow=h,.Windowed=FALSE};
    IDirect3DDevice9 *dev; ShowWindow(h,SW_SHOW);
    HRESULT hr=IDirect3D9_CreateDevice(d,0,D3DDEVTYPE_HAL,h,D3DCREATE_SOFTWARE_VERTEXPROCESSING,&pp,&dev); out("createdevice %#lx\n",hr);
    if(!hr){for(int k=0;k<3;k++){IDirect3DDevice9_Clear(dev,0,NULL,D3DCLEAR_TARGET,0xff800080,1,0);D3DRECT r={W-60,H-60,W-20,H-20};IDirect3DDevice9_Clear(dev,1,&r,D3DCLEAR_TARGET,0xffffffff,1,0);IDirect3DDevice9_Present(dev,0,0,0,0);Sleep(100);}}
  }
  {WORD r[768];HDC dc=GetDC(0);BOOL g=GetDeviceGammaRamp(dc,r);out("GetDeviceGammaRamp %d r[255]=%u",g,g?r[255]:0);out(" Set %d\n",SetDeviceGammaRamp(dc,r));ReleaseDC(0,dc);}
  report("set",h); SetTimer(h,1,2000,NULL); SetTimer(h,2,14000,NULL);
  MSG msg; while(GetMessageA(&msg,0,0,0)>0){TranslateMessage(&msg);DispatchMessageA(&msg);}
  return 0;
}
