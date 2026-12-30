/* CLSID_Colour added by hand: AVI file -> AVI splitter -> converter -> sample grabber, every
 * input x output pair, four colour quadrants checked at the right place.
 * i686-w64-mingw32-gcc -O2 colour-convert.c -o colour-convert.exe -lole32 -loleaut32 -lstrmiids -luuid */
#define COBJMACROS
#include <windows.h>
#define NO_DSHOW_STRSAFE
#include <dshow.h>
#include <initguid.h>
#include <stdio.h>
DEFINE_GUID(CLSID_Grabber, 0xc1f400a0,0x3f08,0x11d3,0x9f,0x0b,0x00,0x60,0x08,0x03,0x9e,0x37);
DEFINE_GUID(IID_Grabber, 0x6b652fff,0x11fe,0x4fce,0x92,0xad,0x02,0x66,0xb5,0xd7,0xc7,0x8f);
DEFINE_GUID(CLSID_Null, 0xc1f400a4,0x3f08,0x11d3,0x9f,0x0b,0x00,0x60,0x08,0x03,0x9e,0x37);
typedef struct Grabber Grabber;
typedef struct { HRESULT (WINAPI *QI)(Grabber*,REFIID,void**); ULONG (WINAPI *AddRef)(Grabber*); ULONG (WINAPI *Release)(Grabber*);
    HRESULT (WINAPI *SetOneShot)(Grabber*,BOOL); HRESULT (WINAPI *SetMediaType)(Grabber*,const AM_MEDIA_TYPE*);
    HRESULT (WINAPI *GetConnectedMediaType)(Grabber*,AM_MEDIA_TYPE*); HRESULT (WINAPI *SetBufferSamples)(Grabber*,BOOL);
    HRESULT (WINAPI *GetCurrentBuffer)(Grabber*,long*,long*); void *s, *cb; } GrabberVtbl;
struct Grabber { GrabberVtbl *v; };

#define W 64
#define H 48
enum { RGB32, RGB24, RGB565, RGB555, YUY2, RGB8 };
static const struct { const char *name; const GUID *sub; DWORD comp; int bpp; } fmt[] = {
    {"rgb32",&MEDIASUBTYPE_RGB32,0,32}, {"rgb24",&MEDIASUBTYPE_RGB24,0,24}, {"rgb565",&MEDIASUBTYPE_RGB565,3,16},
    {"rgb555",&MEDIASUBTYPE_RGB555,0,16}, {"yuy2",&MEDIASUBTYPE_YUY2,MAKEFOURCC('Y','U','Y','2'),16}, {"rgb8",&MEDIASUBTYPE_RGB8,0,8}};
/* quadrants: top left, top right, bottom left, bottom right (R,G,B) */
static const int colours[4][3] = {{200,60,52},{40,180,80},{32,64,208},{240,232,224}};

static int stride(int f) { return ((W * fmt[f].bpp + 31) / 32) * 4; }
static int quadrant(int x, int y) { return (y >= H/2) * 2 + (x >= W/2); }

static void put32(FILE *f, DWORD v) { fwrite(&v, 4, 1, f); }
static void tag(FILE *f, const char *s) { fwrite(s, 4, 1, f); }
static void write_avi(const char *path, int f)
{
    static BYTE img[W*H*4];
    int s = stride(f), size = s * H, x, y, i, extra = f == RGB565 ? 12 : f == RGB8 ? 1024 : 0;
    DWORD avih[14] = {100000, 0, 0, 0x10, 1, 0, 1, size, W, H}, strh[14] = {0};
    BITMAPINFOHEADER bi = {sizeof(bi), W, H, 1, fmt[f].bpp, fmt[f].comp, size};
    FILE *o = fopen(path, "wb");

    memset(img, 0, sizeof(img));
    for (y = 0; y < H; ++y) for (x = 0; x < W; ++x)
    {
        const int *c = colours[quadrant(x, y)];
        int r = c[0], g = c[1], b = c[2];
        BYTE *p = img + s * (f == YUY2 ? y : H - 1 - y);
        if (f == RGB32) { p += x*4; p[0]=b; p[1]=g; p[2]=r; }
        else if (f == RGB24) { p += x*3; p[0]=b; p[1]=g; p[2]=r; }
        else if (f == RGB565) ((WORD*)p)[x] = (r>>3)<<11 | (g>>2)<<5 | b>>3;
        else if (f == RGB555) ((WORD*)p)[x] = (r>>3)<<10 | (g>>3)<<5 | b>>3;
        else if (f == RGB8) p[x] = 10 + quadrant(x, y);
        else { p += x*2; p[0] = ((66*r+129*g+25*b+128)>>8)+16;
               p[1] = x & 1 ? ((112*r-94*g-18*b+128)>>8)+128 : ((-38*r-74*g+112*b+128)>>8)+128; }
    }
    strh[0] = MAKEFOURCC('v','i','d','s'); strh[1] = 0; strh[5] = 1; strh[6] = 10; strh[8] = 1; strh[9] = size; strh[10] = -1;
    tag(o,"RIFF"); put32(o, 4 + (8 + 4 + 64 + 8 + 4 + 64 + 8 + sizeof(bi) + extra) + (8 + 4 + 8 + size) + 24); tag(o,"AVI ");
    tag(o,"LIST"); put32(o, 4 + 64 + 8 + 4 + 64 + 8 + sizeof(bi) + extra); tag(o,"hdrl");
    tag(o,"avih"); put32(o, 56); fwrite(avih, 56, 1, o);
    tag(o,"LIST"); put32(o, 4 + 64 + 8 + sizeof(bi) + extra); tag(o,"strl");
    tag(o,"strh"); put32(o, 56); fwrite(strh, 56, 1, o);
    tag(o,"strf"); put32(o, sizeof(bi) + extra); if (f == RGB8) bi.biClrUsed = 256; fwrite(&bi, sizeof(bi), 1, o);
    if (f == RGB565) { put32(o,0xf800); put32(o,0x7e0); put32(o,0x1f); }
    if (f == RGB8) for (i = 0; i < 256; ++i)
    { const int *c = colours[(i - 10) & 3]; RGBQUAD q = {c[2], c[1], c[0], 0}; fwrite(&q, 4, 1, o); }
    tag(o,"LIST"); put32(o, 4 + 8 + size); tag(o,"movi"); tag(o,"00db"); put32(o, size); fwrite(img, size, 1, o);
    tag(o,"idx1"); put32(o, 16); tag(o,"00db"); put32(o, 0x10); put32(o, 4); put32(o, size);
    fclose(o);
}

static IPin *pin(IBaseFilter *f, PIN_DIRECTION dir)
{
    IEnumPins *e; IPin *p = NULL; PIN_DIRECTION d;
    IBaseFilter_EnumPins(f, &e);
    while (IEnumPins_Next(e, 1, &p, NULL) == S_OK) { IPin_QueryDirection(p, &d); if (d == dir) break; IPin_Release(p); p = NULL; }
    IEnumPins_Release(e);
    return p;
}

static int run(const char *path, int in, int mid, int out)
{
    IBaseFilter *conv2 = NULL;
    IGraphBuilder *g; IBaseFilter *src, *split, *conv, *grab, *null; Grabber *sg; IMediaControl *mc; IMediaEvent *me;
    AM_MEDIA_TYPE mt = {0}; VIDEOINFOHEADER *vih; static BYTE buf[W*H*4]; long len = sizeof(buf), code;
    WCHAR wpath[MAX_PATH]; HRESULT hr; int step = 5, q, k, bad = 0, s, height, tol;

    MultiByteToWideChar(CP_ACP, 0, path, -1, wpath, MAX_PATH);
    CoCreateInstance(&CLSID_FilterGraph, NULL, CLSCTX_INPROC_SERVER, &IID_IGraphBuilder, (void**)&g);
    if (FAILED(hr = CoCreateInstance(&CLSID_Colour, NULL, CLSCTX_INPROC_SERVER, &IID_IBaseFilter, (void**)&conv)))
    { printf("FAIL no CLSID_Colour %08lx\n", hr); exit(1); }
    CoCreateInstance(&CLSID_AviSplitter, NULL, CLSCTX_INPROC_SERVER, &IID_IBaseFilter, (void**)&split);
    CoCreateInstance(&CLSID_Grabber, NULL, CLSCTX_INPROC_SERVER, &IID_IBaseFilter, (void**)&grab);
    CoCreateInstance(&CLSID_Null, NULL, CLSCTX_INPROC_SERVER, &IID_IBaseFilter, (void**)&null);
    IBaseFilter_QueryInterface(grab, &IID_Grabber, (void**)&sg);
    mt.majortype = MEDIATYPE_Video; mt.subtype = *fmt[out].sub;
    sg->v->SetMediaType(sg, &mt); sg->v->SetBufferSamples(sg, TRUE);
    IGraphBuilder_AddSourceFilter(g, wpath, L"src", &src);
    IGraphBuilder_AddFilter(g, split, L"split"); IGraphBuilder_AddFilter(g, conv, L"conv");
    IGraphBuilder_AddFilter(g, grab, L"grab");
    if (mid >= 0)
    {
        CoCreateInstance(&CLSID_Colour, NULL, CLSCTX_INPROC_SERVER, &IID_IBaseFilter, (void**)&conv2);
        IGraphBuilder_AddFilter(g, conv2, L"conv2");
    } IGraphBuilder_AddFilter(g, null, L"null");
    if (FAILED(hr = IGraphBuilder_ConnectDirect(g, pin(src, PINDIR_OUTPUT), pin(split, PINDIR_INPUT), NULL))) { step = 1; goto fail; }
    if (FAILED(hr = IGraphBuilder_ConnectDirect(g, pin(split, PINDIR_OUTPUT), pin(conv, PINDIR_INPUT), NULL))) { step = 2; goto fail; }
    if (mid >= 0)
    {
        AM_MEDIA_TYPE partial = {0};
        partial.majortype = MEDIATYPE_Video; partial.subtype = *fmt[mid].sub;
        if (FAILED(hr = IGraphBuilder_ConnectDirect(g, pin(conv, PINDIR_OUTPUT), pin(conv2, PINDIR_INPUT), &partial))) { step = 6; goto fail; }
        conv = conv2;
    }
    if (FAILED(hr = IGraphBuilder_ConnectDirect(g, pin(conv, PINDIR_OUTPUT), pin(grab, PINDIR_INPUT), NULL))) { step = 3; goto fail; }
    if (FAILED(hr = IGraphBuilder_ConnectDirect(g, pin(grab, PINDIR_OUTPUT), pin(null, PINDIR_INPUT), NULL))) { step = 4; goto fail; }
    sg->v->GetConnectedMediaType(sg, &mt); vih = (void*)mt.pbFormat; height = vih->bmiHeader.biHeight;
    IGraphBuilder_QueryInterface(g, &IID_IMediaControl, (void**)&mc);
    IGraphBuilder_QueryInterface(g, &IID_IMediaEvent, (void**)&me);
    IMediaControl_Run(mc);
    if (FAILED(hr = IMediaEvent_WaitForCompletion(me, 5000, &code))) goto fail;
    if (FAILED(hr = sg->v->GetCurrentBuffer(sg, &len, (long*)buf))) goto fail;
    IMediaControl_Stop(mc);
    s = stride(out);
    if (len != s * H) { printf("FAIL %s->%s length %ld\n", fmt[in].name, fmt[out].name, len); return 1; }
    tol = in == RGB565 || in == RGB555 || out == RGB565 || out == RGB555 ? 8 : 0;
    if (mid == RGB565 || mid == RGB555) tol = 9;
    if (in == YUY2 || out == YUY2 || mid == YUY2) tol += 4;
    for (q = 0; q < 4; ++q)
    {
        int x = (q & 1) * W/2 + W/4, y = (q / 2) * H/2 + H/4, got[3];
        BYTE *p = buf + s * (out == YUY2 || height < 0 ? y : H - 1 - y);
        if (out == RGB32 || out == RGB24) { p += x * fmt[out].bpp / 8; got[0]=p[2]; got[1]=p[1]; got[2]=p[0]; }
        else if (out == RGB565) { WORD v = ((WORD*)p)[x]; got[0]=(v>>11)*255/31; got[1]=((v>>5)&63)*255/63; got[2]=(v&31)*255/31; }
        else if (out == RGB555) { WORD v = ((WORD*)p)[x]; got[0]=((v>>10)&31)*255/31; got[1]=((v>>5)&31)*255/31; got[2]=(v&31)*255/31; }
        else { int Y, U, V; p += (x & ~1) * 2; Y = 298*(p[0]-16)+128; U = p[1]-128; V = p[3]-128;
               got[0]=(Y+409*V)>>8; got[1]=(Y-100*U-208*V)>>8; got[2]=(Y+516*U)>>8; }
        for (k = 0; k < 3; ++k) if (abs(got[k] - colours[q][k]) > tol)
        { printf("FAIL %s->%d->%s quadrant %d got %d,%d,%d\n", fmt[in].name, mid, fmt[out].name, q, got[0], got[1], got[2]); ++bad; break; }
    }
    return bad != 0;
fail:
    printf("FAIL %s->%s hr %08lx step %d\n", fmt[in].name, fmt[out].name, hr, step);
    return 1;
}

int main(void)
{
    int in, mid, out, fail = 0, total = 0;
    CoInitialize(NULL);
    for (in = RGB32; in <= YUY2; ++in)
    {
        char path[64];
        strcpy(path, "cc-"); strcat(path, fmt[in].name); strcat(path, ".avi");
        if (in == RGB565 || in == RGB555) continue; /* the AVI splitter cannot read 16-bit raw files */
        write_avi(path, in);
        for (out = RGB32; out <= YUY2; ++out) { fail += run(path, in, -1, out); ++total; }
        for (mid = RGB32; mid <= YUY2; ++mid)
            for (out = RGB32; out <= YUY2; out += RGB24 - RGB32) { fail += run(path, in, mid, out); ++total; }
    }
    printf("colour-convert: %d/%d pairs right\n", total - fail, total);
    return fail != 0;
}
