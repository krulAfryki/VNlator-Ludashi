/* Replays what UnityPlayer (2022.3) WindowsVideoMedia does with Media Foundation. */
#define COBJMACROS
#include <initguid.h>
#include <windows.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <mferror.h>
#include <d3d11.h>
#include <d3d10.h>
#include <dxgi.h>
#include <stdio.h>
#include <stdlib.h>
DEFINE_GUID(A_ZERO,0,0,0,0,0,0,0,0,0,0,0);
DEFINE_GUID(A_MIME,0xfc37c49e,0xe4f4,0x4f1a,0x8b,0x9b,0x1b,0x58,0xc9,0x5a,0xdf,0x54);
DEFINE_GUID(A_D3D_MANAGER,0xec822da2,0xe1e9,0x4b29,0xa0,0xd8,0x56,0x3c,0x71,0x9f,0x52,0x69);
DEFINE_GUID(A_ASYNC,0x1e3dbeac,0xbb43,0x4c35,0xb5,0x07,0xcd,0x64,0x44,0x64,0xc9,0x65);
DEFINE_GUID(A_DISABLE_DXVA,0xaa456cfd,0x3943,0x4a1e,0xa7,0x7d,0x18,0x38,0xc0,0xea,0x2e,0x35);
DEFINE_GUID(A_HWXFORMS,0xa634a91c,0x822b,0x41b9,0xa4,0x94,0x4d,0xe4,0x64,0x36,0x12,0xb0);
DEFINE_GUID(A_ADVPROC,0x0f81da2c,0xb537,0x4672,0xa8,0xb2,0xa6,0x81,0xb1,0x73,0x07,0xa3);
DEFINE_GUID(A_BINDFLAGS,0x33f3197b,0xf73a,0x4e14,0x8d,0x85,0x0e,0x4c,0x43,0x68,0x78,0x8d);
DEFINE_GUID(A_DISABLE_FRC,0x2c0afa19,0x7a97,0x4d5a,0x9e,0xe8,0x16,0xd4,0xfc,0x51,0x8d,0x8c);
DEFINE_GUID(A_SHARED_NOMUTEX,0x39dbd44d,0x2e44,0x4931,0xa4,0xc8,0x35,0x2d,0x3d,0xc4,0x21,0x15);
DEFINE_GUID(A_SA_USAGE,0xf0ff9a18,0x9ebb,0x4ba1,0xa9,0xd1,0x84,0x8c,0x46,0x07,0x80,0x61);
DEFINE_GUID(A_SA_BIND,0xeacf97ad,0x065c,0x4408,0xbe,0xe3,0xfd,0xcb,0xfd,0x12,0x8b,0xe2);

static int noaudio=0, use_d3d=1, legacy=0, want_nv12=0, frames=12;
static HANDLE ev; static IMFSample *got; static DWORD got_flags; static HRESULT got_hr; static LONGLONG got_ts;

/* ---- async callback ---- */
static HRESULT WINAPI cb_QI(IMFSourceReaderCallback *i, REFIID r, void **o){ if(IsEqualGUID(r,&IID_IUnknown)||IsEqualGUID(r,&IID_IMFSourceReaderCallback)){*o=i;return S_OK;} *o=NULL;return E_NOINTERFACE;}
static ULONG WINAPI cb_AddRef(IMFSourceReaderCallback *i){return 2;}
static HRESULT WINAPI cb_Read(IMFSourceReaderCallback *i,HRESULT hr,DWORD idx,DWORD flags,LONGLONG ts,IMFSample *s){
    got_hr=hr; got_flags=flags; got_ts=ts; got=s; if(s) IMFSample_AddRef(s); SetEvent(ev); return S_OK;}
static HRESULT WINAPI cb_Flush(IMFSourceReaderCallback *i,DWORD idx){SetEvent(ev);return S_OK;}
static HRESULT WINAPI cb_Event(IMFSourceReaderCallback *i,DWORD idx,IMFMediaEvent *e){return S_OK;}
static const IMFSourceReaderCallbackVtbl cbv={cb_QI,cb_AddRef,cb_AddRef,cb_Read,cb_Flush,cb_Event};
static IMFSourceReaderCallback cb={(void*)&cbv};

/* ---- Unity's ResourceByteStream: IMFByteStream only, a window [off,off+len) of a file ---- */
typedef struct { IMFByteStream i; HANDLE f; QWORD off,len,pos; LONG ref; } RBS;
static HRESULT WINAPI b_QI(IMFByteStream *i,REFIID r,void **o){ if(IsEqualGUID(r,&IID_IUnknown)||IsEqualGUID(r,&IID_IMFByteStream)){*o=i;return S_OK;} *o=NULL;return E_NOINTERFACE;}
static ULONG WINAPI b_AddRef(IMFByteStream *i){return InterlockedIncrement(&((RBS*)i)->ref);}
static ULONG WINAPI b_Release(IMFByteStream *i){return InterlockedDecrement(&((RBS*)i)->ref);}
static HRESULT WINAPI b_Caps(IMFByteStream *i,DWORD *c){*c=MFBYTESTREAM_IS_READABLE|MFBYTESTREAM_IS_SEEKABLE;return S_OK;}
static HRESULT WINAPI b_GetLength(IMFByteStream *i,QWORD *l){*l=((RBS*)i)->len;return S_OK;}
static HRESULT WINAPI b_SetLength(IMFByteStream *i,QWORD l){return E_NOTIMPL;}
static HRESULT WINAPI b_GetPos(IMFByteStream *i,QWORD *p){*p=((RBS*)i)->pos;return S_OK;}
static HRESULT WINAPI b_SetPos(IMFByteStream *i,QWORD p){((RBS*)i)->pos=p;return S_OK;}
static HRESULT WINAPI b_IsEnd(IMFByteStream *i,BOOL *e){RBS*s=(RBS*)i;*e=s->pos>=s->len;return S_OK;}
static HRESULT WINAPI b_Read(IMFByteStream *i,BYTE *b,ULONG n,ULONG *r){RBS*s=(RBS*)i;DWORD d=0;LARGE_INTEGER p;
    if(s->pos>=s->len){*r=0;return S_OK;} if(n>s->len-s->pos)n=s->len-s->pos; p.QuadPart=s->off+s->pos;
    SetFilePointerEx(s->f,p,NULL,FILE_BEGIN); ReadFile(s->f,b,n,&d,NULL); s->pos+=d; *r=d; return S_OK;}
static HRESULT WINAPI b_BeginRead(IMFByteStream *i,BYTE *b,ULONG n,IMFAsyncCallback *c,IUnknown *st){
    ULONG r; IMFAsyncResult *res; IUnknown *cnt; IMFMediaBuffer *mb; HRESULT hr;
    b_Read(i,b,n,&r); MFCreateMemoryBuffer(4,&mb); IMFMediaBuffer_SetCurrentLength(mb,0); cnt=(IUnknown*)mb;
    /* result count carried in an attribute-less object: keep it in a table */
    hr=MFCreateAsyncResult(cnt,c,st,&res); IUnknown_Release(cnt);
    if(FAILED(hr))return hr; 
    { extern void put_count(IMFAsyncResult*,ULONG); put_count(res,r); }
    hr=MFInvokeCallback(res); IMFAsyncResult_Release(res); return hr;}
static struct {IMFAsyncResult *r; ULONG n;} tab[64]; static int ntab;
void put_count(IMFAsyncResult *r,ULONG n){int k=InterlockedIncrement((LONG*)&ntab)&63;tab[k].r=r;tab[k].n=n;}
static HRESULT WINAPI b_EndRead(IMFByteStream *i,IMFAsyncResult *res,ULONG *n){int k;*n=0;for(k=0;k<64;k++)if(tab[k].r==res){*n=tab[k].n;tab[k].r=NULL;return S_OK;}return E_FAIL;}
static HRESULT WINAPI b_Write(IMFByteStream *i,const BYTE *b,ULONG n,ULONG *w){return E_NOTIMPL;}
static HRESULT WINAPI b_BeginWrite(IMFByteStream *i,const BYTE *b,ULONG n,IMFAsyncCallback *c,IUnknown *s){return E_NOTIMPL;}
static HRESULT WINAPI b_EndWrite(IMFByteStream *i,IMFAsyncResult *r,ULONG *n){return E_NOTIMPL;}
static HRESULT WINAPI b_Seek(IMFByteStream *i,MFBYTESTREAM_SEEK_ORIGIN o,LONGLONG off,DWORD f,QWORD *cur){RBS*s=(RBS*)i;s->pos=(o==msoBegin?0:s->pos)+off;if(cur)*cur=s->pos;return S_OK;}
static HRESULT WINAPI b_Flush(IMFByteStream *i){return S_OK;}
static HRESULT WINAPI b_Close(IMFByteStream *i){return S_OK;}
static const IMFByteStreamVtbl bv={b_QI,b_AddRef,b_Release,b_Caps,b_GetLength,b_SetLength,b_GetPos,b_SetPos,b_IsEnd,b_Read,b_BeginRead,b_EndRead,b_Write,b_BeginWrite,b_EndWrite,b_Seek,b_Flush,b_Close};

#define CHK(x) do{HRESULT h_=(x); if(FAILED(h_)) printf("  FAIL %s hr=%#lx\n",#x,h_); }while(0)

static ID3D11Device *mkdev(UINT flags){ ID3D11Device *d=NULL; D3D_FEATURE_LEVEL fl=0; HRESULT hr;
    hr=D3D11CreateDevice(NULL,D3D_DRIVER_TYPE_HARDWARE,NULL,flags,NULL,0,D3D11_SDK_VERSION,&d,&fl,NULL);
    printf("D3D11CreateDevice flags=%#x hr=%#lx level=%#x\n",flags,hr,fl); return d;}

static void centre_of_texture(ID3D11Device *dev, ID3D11Texture2D *t, const char *what){
    D3D11_TEXTURE2D_DESC d; ID3D11Texture2D *st=NULL; ID3D11DeviceContext *ctx; D3D11_MAPPED_SUBRESOURCE m;
    ID3D11Texture2D_GetDesc(t,&d); d.Usage=D3D11_USAGE_STAGING; d.BindFlags=0; d.CPUAccessFlags=D3D11_CPU_ACCESS_READ; d.MiscFlags=0; d.MipLevels=d.ArraySize=1;
    if(FAILED(ID3D11Device_CreateTexture2D(dev,&d,NULL,&st))){puts("  staging failed");return;}
    ID3D11Device_GetImmediateContext(dev,&ctx); ID3D11DeviceContext_CopySubresourceRegion(ctx,(ID3D11Resource*)st,0,0,0,0,(ID3D11Resource*)t,0,NULL);
    if(SUCCEEDED(ID3D11DeviceContext_Map(ctx,(ID3D11Resource*)st,0,D3D11_MAP_READ,0,&m))){
        unsigned char *p=(unsigned char*)m.pData+m.RowPitch*(d.Height/2)+4*(d.Width/2);
        printf("  %s centre BGRA=%d,%d,%d,%d (want ~40,60,200)\n",what,p[0],p[1],p[2],p[3]); ID3D11DeviceContext_Unmap(ctx,(ID3D11Resource*)st,0);}
    ID3D11Texture2D_Release(st); ID3D11DeviceContext_Release(ctx);}

static void check_sample(ID3D11Device *gfx, IMFSample *s){
    IMFMediaBuffer *b=NULL; IMFDXGIBuffer *x=NULL; DWORD len=0;
    IMFSample_GetBufferByIndex(s,0,&b);
    if(SUCCEEDED(IMFMediaBuffer_QueryInterface(b,&IID_IMFDXGIBuffer,(void**)&x))){
        ID3D11Texture2D *t=NULL; IDXGIResource *r=NULL; HANDLE h=NULL; D3D11_TEXTURE2D_DESC d; HRESULT hr;
        IMFDXGIBuffer_GetResource(x,&IID_ID3D11Texture2D,(void**)&t); ID3D11Texture2D_GetDesc(t,&d);
        ID3D11Texture2D_QueryInterface(t,&IID_IDXGIResource,(void**)&r); hr=IDXGIResource_GetSharedHandle(r,&h);
        printf("  DXGI buffer %ux%u fmt=%d bind=%#x misc=%#x GetSharedHandle hr=%#lx handle=%p\n",d.Width,d.Height,d.Format,d.BindFlags,d.MiscFlags,hr,h);
        if(h){ ID3D11Texture2D *o=NULL; hr=ID3D11Device_OpenSharedResource(gfx,h,&IID_ID3D11Texture2D,(void**)&o);
            printf("  OpenSharedResource hr=%#lx\n",hr); if(o){centre_of_texture(gfx,o,"other-device");ID3D11Texture2D_Release(o);} }
        { ID3D11Device *own; ID3D11Texture2D_GetDevice(t,&own); centre_of_texture(own,t,"decode-device"); ID3D11Device_Release(own);}
        IDXGIResource_Release(r); ID3D11Texture2D_Release(t); IMFDXGIBuffer_Release(x);
    } else {
        BYTE *p; if(SUCCEEDED(IMFMediaBuffer_Lock(b,&p,NULL,&len))){ printf("  memory buffer len=%lu first=%02x%02x%02x%02x mid=%02x%02x%02x%02x\n",len,p[0],p[1],p[2],p[3],p[len/3],p[len/3+1],p[len/3+2],p[len/3+3]); IMFMediaBuffer_Unlock(b);} }
    IMFMediaBuffer_Release(b);}

static int read_one(IMFSourceReader *r, DWORD stream){
    ResetEvent(ev); got=NULL; HRESULT hr=IMFSourceReader_ReadSample(r,stream,0,NULL,NULL,NULL,NULL);
    if(FAILED(hr)){printf("  ReadSample hr=%#lx\n",hr);return 0;}
    if(WaitForSingleObject(ev,8000)!=WAIT_OBJECT_0){puts("  ReadSample TIMEOUT (hang)");return 0;}
    if(FAILED(got_hr)){printf("  callback hr=%#lx flags=%#lx\n",got_hr,got_flags);return 0;}
    return 1;}

int main(int argc,char **argv){
    const char *file=argv[1]; QWORD off=0,len=0; int i,bytestream=0; setvbuf(stdout,NULL,_IONBF,0);
    for(i=2;i<argc;i++){ if(!strcmp(argv[i],"noaudio"))noaudio=1; else if(!strcmp(argv[i],"nod3d"))use_d3d=0; else if(!strcmp(argv[i],"legacy"))legacy=1;
        else if(!strcmp(argv[i],"nv12"))want_nv12=1; else if(!strncmp(argv[i],"res=",4)){bytestream=1;off=strtoull(argv[i]+4,0,0);} else if(!strncmp(argv[i],"len=",4))len=strtoull(argv[i]+4,0,0);}
    ev=CreateEventA(NULL,FALSE,FALSE,NULL); CoInitializeEx(NULL,COINIT_MULTITHREADED); CHK(MFStartup(MF_VERSION,MFSTARTUP_FULL));
    ID3D11Device *gfx=NULL,*dec=NULL; IMFDXGIDeviceManager *mgr=NULL; UINT tok;
    if(use_d3d){ gfx=mkdev(0); dec=mkdev(D3D11_CREATE_DEVICE_VIDEO_SUPPORT|D3D11_CREATE_DEVICE_BGRA_SUPPORT);
        if(!gfx||!dec)return 2; ID3D10Multithread *mt; CHK(ID3D11Device_QueryInterface(dec,&IID_ID3D10Multithread,(void**)&mt)); ID3D10Multithread_SetMultithreadProtected(mt,TRUE);
        CHK(MFCreateDXGIDeviceManager(&tok,&mgr)); CHK(IMFDXGIDeviceManager_ResetDevice(mgr,(IUnknown*)dec,tok)); }
    IMFAttributes *a; MFCreateAttributes(&a,8);
    IMFAttributes_SetUINT32(a,&A_DISABLE_DXVA,0); IMFAttributes_SetUINT32(a,&A_HWXFORMS,1); IMFAttributes_SetUINT32(a,&A_ADVPROC,1);
    IMFAttributes_SetUINT32(a,&A_BINDFLAGS,8); IMFAttributes_SetUINT32(a,&A_DISABLE_FRC,1);
    if(legacy)IMFAttributes_SetUINT32(a,&A_SHARED_NOMUTEX,1);
    if(mgr)IMFAttributes_SetUnknown(a,&A_D3D_MANAGER,(IUnknown*)mgr);
    IMFAttributes_SetUnknown(a,&A_ASYNC,(IUnknown*)&cb);
    WCHAR w[MAX_PATH]; MultiByteToWideChar(CP_ACP,0,file,-1,w,MAX_PATH);
    IMFSourceReader *rd=NULL; HRESULT hr;
    if(bytestream){ static RBS s; s.i.lpVtbl=(void*)&bv; s.ref=1; s.off=off;
        s.f=CreateFileA(file,GENERIC_READ,FILE_SHARE_READ,NULL,OPEN_EXISTING,0,NULL); LARGE_INTEGER sz; GetFileSizeEx(s.f,&sz); s.len=len?len:sz.QuadPart-off;
        IMFSourceResolver *res; CHK(MFCreateSourceResolver(&res)); MF_OBJECT_TYPE ot; IUnknown *src=NULL;
        hr=IMFSourceResolver_CreateObjectFromByteStream(res,&s.i,w,MF_RESOLUTION_MEDIASOURCE,NULL,&ot,&src);
        printf("CreateObjectFromByteStream(url=%s, off=%llu len=%llu) hr=%#lx\n",file,off,s.len,hr); if(FAILED(hr))return 3;
        IMFMediaSource *ms; IUnknown_QueryInterface(src,&IID_IMFMediaSource,(void**)&ms);
        hr=MFCreateSourceReaderFromMediaSource(ms,a,&rd); }
    else hr=MFCreateSourceReaderFromURL(w,a,&rd);
    printf("create reader hr=%#lx\n",hr); if(FAILED(hr))return 3;
    DWORD vs=~0u,as=~0u,n;
    for(n=0;;n++){ IMFMediaType *t; GUID mj; if(FAILED(IMFSourceReader_GetNativeMediaType(rd,n,0,&t)))break; IMFMediaType_GetMajorType(t,&mj);
        if(IsEqualGUID(&mj,&MFMediaType_Video)&&vs==~0u)vs=n; if(IsEqualGUID(&mj,&MFMediaType_Audio)&&as==~0u)as=n; IMFMediaType_Release(t);
        IMFSourceReader_SetStreamSelection(rd,n,FALSE);}
    printf("streams=%lu video=%ld audio=%ld\n",n,(long)vs,(long)as);
    IMFMediaType *mt; MFCreateMediaType(&mt); IMFMediaType_SetGUID(mt,&MF_MT_MAJOR_TYPE,&MFMediaType_Video);
    IMFMediaType_SetGUID(mt,&MF_MT_SUBTYPE,want_nv12?&MFVideoFormat_NV12:&MFVideoFormat_ARGB32); IMFMediaType_SetUINT32(mt,&MF_MT_VIDEO_ROTATION,0);
    hr=IMFSourceReader_SetCurrentMediaType(rd,vs,NULL,mt); printf("SetCurrentMediaType(video %s) hr=%#lx\n",want_nv12?"NV12":"ARGB32",hr); IMFMediaType_Release(mt); if(FAILED(hr))return 4;
    if(mgr){ IMFTransform *x=NULL; hr=IMFSourceReader_GetServiceForStream(rd,vs,&A_ZERO,&IID_IMFTransform,(void**)&x); printf("GetServiceForStream(video processor) hr=%#lx\n",hr);
        if(x){ IMFAttributes *oa=NULL; hr=IMFTransform_GetOutputStreamAttributes(x,0,&oa); printf("GetOutputStreamAttributes hr=%#lx\n",hr);
            if(oa){IMFAttributes_SetUINT32(oa,&A_SA_USAGE,0);IMFAttributes_SetUINT32(oa,&A_SA_BIND,0x208);IMFAttributes_SetUINT32(oa,&A_SHARED_NOMUTEX,1);} } }
    CHK(IMFSourceReader_SetStreamSelection(rd,vs,TRUE));
    if(noaudio)as=~0u; if(as!=~0u){ MFCreateMediaType(&mt); IMFMediaType_SetGUID(mt,&MF_MT_MAJOR_TYPE,&MFMediaType_Audio); IMFMediaType_SetGUID(mt,&MF_MT_SUBTYPE,&MFAudioFormat_Float);
        hr=IMFSourceReader_SetCurrentMediaType(rd,as,NULL,mt); printf("SetCurrentMediaType(audio float) hr=%#lx\n",hr); IMFMediaType_Release(mt); CHK(IMFSourceReader_SetStreamSelection(rd,as,TRUE)); }
    { UINT32 st=0,ch=0; PROPVARIANT v; PropVariantInit(&v); hr=IMFSourceReader_GetPresentationAttribute(rd,MF_SOURCE_READER_MEDIASOURCE,&MF_PD_DURATION,&v); printf("duration hr=%#lx %llu\n",hr,v.uhVal.QuadPart);
      PropVariantInit(&v); hr=IMFSourceReader_GetPresentationAttribute(rd,MF_SOURCE_READER_MEDIASOURCE,&A_MIME,&v); printf("mime hr=%#lx %ls\n",hr,SUCCEEDED(hr)?v.pwszVal:L"-"); }
    for(i=0;i<frames;i++){ if(!read_one(rd,vs))break; if(got){ if(i==0||i==frames-1){printf(" frame %d ts=%lld\n",i,got_ts); check_sample(gfx,got);} IMFSample_Release(got);} if(got_flags&MF_SOURCE_READERF_ENDOFSTREAM)break;}
    printf("read %d video frames, last flags=%#lx\n",i,got_flags);
    if(as!=~0u&&read_one(rd,as)&&got){ DWORD l=0; IMFSample_GetTotalLength(got,&l); printf("audio sample %lu bytes ts=%lld\n",l,got_ts); IMFSample_Release(got);} 
    /* drain to EOS, then loop: seek to 0 like VideoPlayer.isLooping */
    { int k; for(k=0;k<2000;k++){ if(!read_one(rd,vs))break; if(got)IMFSample_Release(got); if(got_flags&MF_SOURCE_READERF_ENDOFSTREAM)break;} printf("EOS after %d more frames (flags=%#lx)\n",k,got_flags); }
    for(n=0;n<3;n++){ PROPVARIANT v; PropVariantInit(&v); v.vt=VT_I8; v.hVal.QuadPart= n==1?10000000:0; hr=IMFSourceReader_SetCurrentPosition(rd,&A_ZERO,&v);
        int ok=read_one(rd,vs); printf("seek to %lld hr=%#lx -> ok=%d ts=%lld flags=%#lx sample=%d\n",v.hVal.QuadPart,hr,ok,got_ts,got_flags,got!=NULL); if(got){ if(n==1)check_sample(gfx,got); IMFSample_Release(got);} }
    ResetEvent(ev); hr=IMFSourceReader_Flush(rd,MF_SOURCE_READER_ALL_STREAMS); printf("Flush hr=%#lx wait=%lu\n",hr,WaitForSingleObject(ev,5000));
    IMFSourceReader_Release(rd); puts("done"); return 0;}
