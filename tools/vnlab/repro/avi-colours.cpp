// What a DirectShow graph shows for AVI files with a red (c83c28) box: RenderFile, Pause, GetCurrentImage.
// Build: i686-w64-mingw32-g++ -O2 -static avi-colours.cpp -o avi-colours.exe -lstrmiids -lole32 -loleaut32 -luuid
// Files: ffmpeg -f lavfi -i "color=c=black:s=320x240:r=10:d=1,drawbox=x=110:y=70:w=100:h=100:color=0xC83C28:t=fill" -c:v png|msrle|mpeg4 x.avi
#include <windows.h>
#include <dshow.h>
#include <stdio.h>
int main(int argc, char **argv)
{
    IGraphBuilder *g; IMediaControl *c; IBasicVideo *bv; OAFilterState st;
    WCHAR path[MAX_PATH]; long size = 0, *buf; HRESULT hr;
    CoInitialize(0);
    for (int i = 1; i < argc; i++)
    {
        MultiByteToWideChar(CP_ACP, 0, argv[i], -1, path, MAX_PATH);
        CoCreateInstance(CLSID_FilterGraph, 0, CLSCTX_INPROC_SERVER, IID_IGraphBuilder, (void **)&g);
        hr = g->RenderFile(path, 0);
        printf("%s: render %#lx", argv[i], hr);
        g->QueryInterface(IID_IMediaControl, (void **)&c);
        g->QueryInterface(IID_IBasicVideo, (void **)&bv);
        c->Pause(); hr = c->GetState(5000, &st); printf(" pause %#lx", hr);
        size = 0;
        if (SUCCEEDED(bv->GetCurrentImage(&size, 0)) && size)
        {
            buf = (long *)malloc(size);
            if (SUCCEEDED(hr = bv->GetCurrentImage(&size, buf)))
            {
                BITMAPINFOHEADER *h = (BITMAPINFOHEADER *)buf;
                BYTE *p = (BYTE *)(h + 1) + h->biClrUsed * 4;
                int bpp = h->biBitCount / 8, stride = (h->biWidth * bpp + 3) & ~3;
                long w2 = h->biWidth / 2 * bpp; p += stride * (abs(h->biHeight) / 2) + w2;
                printf(" %ld bpp %d centre rgb %02x%02x%02x (c83c28)\n", h->biWidth, h->biBitCount, p[2], p[1], p[0]); if (getenv("ROW")) { BYTE *r = p - w2; for (int x = 0; x < 320; x += 10) printf(" %02x%02x%02x", r[x*bpp+2], r[x*bpp+1], r[x*bpp]); printf("\n"); }
            }
            else printf(" image %#lx\n", hr);
            free(buf);
        }
        else printf(" no image\n");
        c->Stop(); c->Release(); bv->Release(); g->Release();
    }
    return 0;
}
