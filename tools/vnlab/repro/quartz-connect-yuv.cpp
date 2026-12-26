// What a video renderer connects to with RenderFile, and which formats of the upstream pin it takes
// when the program names them in ConnectDirect (quartz/0033; for the EVR evr/0007 and quartz/0034), and
// what it takes when the program names none. Compare with stock Wine: the "ConnectDirect:" line should be
// equal, the lines without a named format may differ (ours prefer RGB32 or NV12).
//   quartz-connect-yuv.exe <movie> vmr7|vmr9|evr|old
//   i686-w64-mingw32-g++ -O1 -static quartz-connect-yuv.cpp -o quartz-connect-yuv.exe -lole32 -loleaut32 -lstrmiids -luuid
#include <initguid.h>
#include <windows.h>
#include <dshow.h>
#include <d3d9.h>
#include <vmr9.h>
#include <cstdio>
#include <cstring>
DEFINE_GUID(C_EVR, 0xfa10746c,0x9b63,0x4b6c,0xbc,0x49,0xfc,0x30,0x0e,0xa5,0xf2,0x56);
static const char *fcc(const GUID &g){static char b[4][40];static int i;i=(i+1)&3;
 if(g.Data1>0x20202020)sprintf(b[i],"%.4s",(const char*)&g.Data1);else sprintf(b[i],"%08lx",g.Data1);return b[i];}
static void chain(IGraphBuilder *g, IBaseFilter *end){
 IEnumFilters *e; IBaseFilter *f; g->EnumFilters(&e); while(e->Next(1,&f,0)==S_OK){FILTER_INFO fi;f->QueryFilterInfo(&fi);printf(" [%ls",fi.achName);
  IEnumPins*ep;IPin*p;f->EnumPins(&ep);while(ep->Next(1,&p,0)==S_OK){PIN_DIRECTION d;p->QueryDirection(&d);AM_MEDIA_TYPE mt;if(d==PINDIR_INPUT&&p->ConnectionMediaType(&mt)==S_OK&&mt.majortype==MEDIATYPE_Video)printf(" in=%s",fcc(mt.subtype));p->Release();}
  printf("]");if(fi.pGraph)fi.pGraph->Release();f->Release();}printf("\n");}
static void connected(IGraphBuilder *g, IPin *up, IPin *in, const char *how, HRESULT hr){
 AM_MEDIA_TYPE mt;printf("   %s: %#lx",how,hr);if(hr==S_OK&&in->ConnectionMediaType(&mt)==S_OK)printf(" %s",fcc(mt.subtype));printf("\n");g->Disconnect(up);g->Disconnect(in);}
static IPin *pin(IBaseFilter *f, PIN_DIRECTION dir){IEnumPins*ep;IPin*p;f->EnumPins(&ep);while(ep->Next(1,&p,0)==S_OK){PIN_DIRECTION d;p->QueryDirection(&d);if(d==dir)return p;p->Release();}return 0;}
int main(int argc,char**argv){
 setvbuf(stdout,0,_IONBF,0); WCHAR file[MAX_PATH];MultiByteToWideChar(CP_ACP,0,argv[1],-1,file,MAX_PATH);CoInitialize(0);
 const char *mode=argv[2];
 IGraphBuilder*g;CoCreateInstance(CLSID_FilterGraph,0,1,IID_IGraphBuilder,(void**)&g);
 IBaseFilter*r;CLSID c=!strcmp(mode,"vmr9")?CLSID_VideoMixingRenderer9:!strcmp(mode,"evr")?C_EVR:!strcmp(mode,"old")?CLSID_VideoRenderer:CLSID_VideoMixingRenderer;
 CoCreateInstance(c,0,1,IID_IBaseFilter,(void**)&r);g->AddFilter(r,L"R");
 HRESULT hr=g->RenderFile(file,0);IPin*in=pin(r,PINDIR_INPUT),*up=0;in->ConnectedTo(&up);
 printf("%s %s: render %#lx renderer connected %d:",argv[1],mode,hr,!!up);chain(g,r);
 if(!up)return 0;
 AM_MEDIA_TYPE *mt;IEnumMediaTypes*em;g->Disconnect(up);g->Disconnect(in);up->EnumMediaTypes(&em);
 printf("   ConnectDirect:");
 AM_MEDIA_TYPE *list[64];int n=0;while(n<64&&em->Next(1,&mt,0)==S_OK)list[n++]=mt;
 for(int i=0;i<n;i++){hr=g->ConnectDirect(up,in,list[i]);printf(" %s=%#lx",fcc(list[i]->subtype),hr);if(hr==S_OK){g->Disconnect(up);g->Disconnect(in);}}
 printf("\n");
 // No format, or only the major type: the renderer's own choice must stay.
 g->Disconnect(up);g->Disconnect(in);
 connected(g,up,in,"ConnectDirect(NULL)",g->ConnectDirect(up,in,0));
 AM_MEDIA_TYPE part={};part.majortype=MEDIATYPE_Video;
 connected(g,up,in,"ConnectDirect(major type)",g->ConnectDirect(up,in,&part));
 connected(g,up,in,"Connect",g->Connect(up,in));
 // Once more after the named ones: nothing may stick.
 for(int i=0;i<n;i++){if(g->ConnectDirect(up,in,list[i])==S_OK){g->Disconnect(up);g->Disconnect(in);}}
 connected(g,up,in,"ConnectDirect(NULL) after the named ones",g->ConnectDirect(up,in,0));
 return 0;}
