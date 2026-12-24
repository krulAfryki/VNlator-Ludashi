/* What the DXVK backports change, on any d3d9: YUV to RGB colours, a Present with rectangles keeping the rest of
 * the window, Present after the window is gone, and a Direct3D 8 device.
 * i686-w64-mingw32-gcc -O2 dxvk-present-yuv.c -o dxvk-present-yuv.exe -ld3d9 -lgdi32 -luser32   (exit 0 = ok)
 * tools/vnlab/dxvk.sh PREFIX wine dxvk-present-yuv.exe */
#include <windows.h>
#include <d3d9.h>
#include <stdio.h>
#include <stdlib.h>

static int failures;

static HWND window(int y)
{
    HWND w = CreateWindowA("static", "t", WS_POPUP | WS_VISIBLE, 0, y, 320, 240, NULL, NULL, NULL, NULL);
    MSG msg;
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageA(&msg);
    return w;
}

static void yuv(IDirect3DDevice9 *dev, D3DFORMAT format, const char *name, int y, int u, int v, int height)
{
    IDirect3DSurface9 *src, *rt, *mem;
    D3DLOCKED_RECT lr;
    int w = height * 16 / 9, i, j, r, g, b, er, eg, eb;
    double yy, uu = u - 128, vv = v - 128;
    BYTE *p;

    w &= ~1;
    if (FAILED(IDirect3DDevice9_CreateOffscreenPlainSurface(dev, w, height, format, D3DPOOL_DEFAULT, &src, NULL)))
    {
        printf("yuv %s: cannot create\n", name);
        return;
    }
    IDirect3DSurface9_LockRect(src, &lr, NULL, 0);
    for (j = 0; j < height; ++j)
        for (i = 0, p = (BYTE *)lr.pBits + j * lr.Pitch; i < w / 2; ++i, p += 4)
        {
            if (format == D3DFMT_YUY2) { p[0] = y; p[1] = u; p[2] = y; p[3] = v; }
            else { p[0] = u; p[1] = y; p[2] = v; p[3] = y; }
        }
    IDirect3DSurface9_UnlockRect(src);
    IDirect3DDevice9_CreateRenderTarget(dev, w, height, D3DFMT_X8R8G8B8, D3DMULTISAMPLE_NONE, 0, FALSE, &rt, NULL);
    IDirect3DDevice9_CreateOffscreenPlainSurface(dev, w, height, D3DFMT_X8R8G8B8, D3DPOOL_SYSTEMMEM, &mem, NULL);
    IDirect3DDevice9_StretchRect(dev, src, NULL, rt, NULL, D3DTEXF_POINT);
    IDirect3DDevice9_GetRenderTargetData(dev, rt, mem);
    IDirect3DSurface9_LockRect(mem, &lr, NULL, D3DLOCK_READONLY);
    p = (BYTE *)lr.pBits + height / 2 * lr.Pitch + w / 2 * 4;
    b = p[0]; g = p[1]; r = p[2];
    IDirect3DSurface9_UnlockRect(mem);
    /* BT.601, limited range: what Windows drivers use for these formats at video sizes up to 576 lines. */
    yy = 1.164 * (y - 16);
    er = (int)(yy + 1.596 * vv + .5); eg = (int)(yy - .392 * uu - .813 * vv + .5); eb = (int)(yy + 2.017 * uu + .5);
    er = er < 0 ? 0 : er > 255 ? 255 : er; eg = eg < 0 ? 0 : eg > 255 ? 255 : eg; eb = eb < 0 ? 0 : eb > 255 ? 255 : eb;
    i = abs(r - er) <= 4 && abs(g - eg) <= 4 && abs(b - eb) <= 4;
    printf("yuv %s %3d,%3d,%3d -> %3d %3d %3d, expected %3d %3d %3d %s\n", name, y, u, v, r, g, b, er, eg, eb,
            i ? "ok" : "WRONG");
    failures += !i;
    IDirect3DSurface9_Release(src);
    IDirect3DSurface9_Release(rt);
    IDirect3DSurface9_Release(mem);
}

static void pixel(HWND w, const char *what, int x, int y, COLORREF expect)
{
    HDC dc = GetDC(w);
    COLORREF c = GetPixel(dc, x, y);
    ReleaseDC(w, dc);
    printf("%s at %d,%d: %06lx, expected %06lx %s\n", what, x, y, c, expect, c == expect ? "ok" : "WRONG");
    failures += c != expect;
}

int main(void)
{
    D3DPRESENT_PARAMETERS pp = {0};
    IDirect3DDevice9 *dev;
    IDirect3D9 *d3d;
    HMODULE d3d8;
    RECT rect = {100, 60, 200, 120};
    HWND w = window(0), w2;
    HRESULT hr;
    int i;

    setvbuf(stdout, NULL, _IONBF, 0);
    d3d = Direct3DCreate9(D3D_SDK_VERSION);
    pp.Windowed = TRUE;
    pp.SwapEffect = D3DSWAPEFFECT_COPY;
    pp.BackBufferFormat = D3DFMT_X8R8G8B8;
    pp.BackBufferWidth = 320;
    pp.BackBufferHeight = 240;
    hr = IDirect3D9_CreateDevice(d3d, 0, D3DDEVTYPE_HAL, w, D3DCREATE_HARDWARE_VERTEXPROCESSING, &pp, &dev);
    if (FAILED(hr)) { printf("no d3d9 device %08lx\n", hr); return 2; }

    yuv(dev, D3DFMT_YUY2, "YUY2", 81, 90, 240, 240);
    yuv(dev, D3DFMT_YUY2, "YUY2", 145, 54, 34, 240);
    yuv(dev, D3DFMT_YUY2, "YUY2", 126, 128, 128, 240);
    yuv(dev, D3DFMT_UYVY, "UYVY", 41, 240, 110, 240);

    for (i = 0; i < 3; ++i)
    {
        IDirect3DDevice9_Clear(dev, 0, NULL, D3DCLEAR_TARGET, 0xffff0000, 1.0f, 0);
        IDirect3DDevice9_Present(dev, NULL, NULL, NULL, NULL);
        Sleep(100);
    }
    pixel(w, "full present", 50, 30, RGB(255, 0, 0));
    IDirect3DDevice9_Clear(dev, 0, NULL, D3DCLEAR_TARGET, 0xff00ff00, 1.0f, 0);
    hr = IDirect3DDevice9_Present(dev, &rect, &rect, NULL, NULL);
    printf("Present with rects: %08lx\n", hr);
    Sleep(300);
    pixel(w, "inside the rect", 150, 90, RGB(0, 255, 0));
    pixel(w, "outside keeps", 50, 30, RGB(255, 0, 0));
    pixel(w, "outside keeps", 300, 220, RGB(255, 0, 0));

    DestroyWindow(w);
    hr = IDirect3DDevice9_Present(dev, NULL, NULL, NULL, NULL);
    printf("Present without the window: %08lx %s\n", hr, SUCCEEDED(hr) ? "ok" : "WRONG");
    failures += FAILED(hr);
    w2 = window(10);
    pp.hDeviceWindow = w2;
    hr = IDirect3DDevice9_Reset(dev, &pp);
    printf("Reset to a new window: %08lx %s\n", hr, SUCCEEDED(hr) ? "ok" : "WRONG");
    failures += FAILED(hr);
    IDirect3DDevice9_Clear(dev, 0, NULL, D3DCLEAR_TARGET, 0xff0000ff, 1.0f, 0);
    IDirect3DDevice9_Present(dev, NULL, NULL, NULL, NULL);
    Sleep(300);
    pixel(w2, "after reset", 50, 30, RGB(0, 0, 255));
    IDirect3DDevice9_Release(dev);
    IDirect3D9_Release(d3d);

    /* Direct3D 8 through the same d3d9 (the archive's d3d8.dll, or d8vk). */
    d3d8 = LoadLibraryA("d3d8.dll");
    {
        void *(WINAPI *create)(UINT) = d3d8 ? (void *)GetProcAddress(d3d8, "Direct3DCreate8") : NULL;
        IUnknown *o = create ? create(220) : NULL;
        printf("Direct3DCreate8: %s\n", o ? "ok" : "WRONG");
        failures += !o;
        if (o) o->lpVtbl->Release(o);
    }
    printf("%d failures\n", failures);
    return !!failures;
}
