/* Draws at a known rate, to compare with what the HUD reports (tools/vnlab/hudrates.sh).
 *   hud-rates.exe MODE FPS SECONDS        MODE: gdi, gdismall, ddraw, ddflip, gl, d3d9, still
 * i686-w64-mingw32-gcc -O1 -o hud-rates.exe hud-rates.c -lgdi32 -lopengl32 -lddraw -ldxguid -ld3d9 -lwinmm */
#define COBJMACROS
#include <windows.h>
#include <mmsystem.h>
#include <ddraw.h>
#include <d3d9.h>
#include <GL/gl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#define W 1280
#define H 720
static DWORD pixels[W * H];
static LRESULT CALLBACK proc(HWND w, UINT m, WPARAM a, LPARAM b) {
    if (m == WM_ERASEBKGND) return 1;
    return DefWindowProcA(w, m, a, b);
}
int main(int argc, char **argv) {
    const char *mode = argc > 1 ? argv[1] : "gdi";
    double fps = argc > 2 ? atof(argv[2]) : 30, seconds = argc > 3 ? atof(argv[3]) : 5;
    WNDCLASSA c = {0}; c.lpfnWndProc = proc; c.lpszClassName = "hudrates"; c.hInstance = GetModuleHandleA(NULL);
    RegisterClassA(&c);
    HWND w = CreateWindowA("hudrates", mode, WS_POPUP | WS_VISIBLE, 0, 0, W, H, 0, 0, c.hInstance, 0);
    HDC dc = GetDC(w);
    BITMAPINFO bi = {{sizeof(BITMAPINFOHEADER), W, -H, 1, 32, BI_RGB}};
    IDirectDraw7 *dd = 0; IDirectDrawSurface7 *front = 0, *back = 0; IDirect3DDevice9 *dev = 0;
    timeBeginPeriod(1);
    if (!strncmp(mode, "dd", 2)) {
        DDSURFACEDESC2 d = {sizeof(d)}; int flip = !strcmp(mode, "ddflip"); HRESULT hr;
        DirectDrawCreateEx(0, (void **)&dd, &IID_IDirectDraw7, 0);
        IDirectDraw7_SetCooperativeLevel(dd, w, flip ? DDSCL_EXCLUSIVE | DDSCL_FULLSCREEN : DDSCL_NORMAL);
        if (flip) IDirectDraw7_SetDisplayMode(dd, W, H, 32, 0, 0);
        d.dwFlags = DDSD_CAPS | (flip ? DDSD_BACKBUFFERCOUNT : 0); d.dwBackBufferCount = 1;
        d.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE | (flip ? DDSCAPS_FLIP | DDSCAPS_COMPLEX : 0);
        hr = IDirectDraw7_CreateSurface(dd, &d, &front, 0);
        if (flip) { DDSCAPS2 caps = {DDSCAPS_BACKBUFFER}; hr = IDirectDrawSurface7_GetAttachedSurface(front, &caps, &back); }
        else {
            memset(&d, 0, sizeof(d)); d.dwSize = sizeof(d); d.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT;
            d.dwWidth = W; d.dwHeight = H; d.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN;
            hr = IDirectDraw7_CreateSurface(dd, &d, &back, 0);
        }
        if (FAILED(hr)) { printf("ddraw %lx\n", hr); return 1; }
    } else if (!strcmp(mode, "gl")) {
        PIXELFORMATDESCRIPTOR p = {sizeof(p), 1, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER, 0, 32};
        SetPixelFormat(dc, ChoosePixelFormat(dc, &p), &p); wglMakeCurrent(dc, wglCreateContext(dc));
    } else if (!strcmp(mode, "d3d9")) {
        IDirect3D9 *d3d = Direct3DCreate9(D3D_SDK_VERSION); D3DPRESENT_PARAMETERS p = {W, H, D3DFMT_X8R8G8B8, 1};
        p.SwapEffect = D3DSWAPEFFECT_DISCARD; p.hDeviceWindow = w; p.Windowed = TRUE; p.PresentationInterval = D3DPRESENT_INTERVAL_IMMEDIATE;
        if (FAILED(IDirect3D9_CreateDevice(d3d, 0, D3DDEVTYPE_HAL, w, D3DCREATE_SOFTWARE_VERTEXPROCESSING, &p, &dev))) { printf("d3d9 failed\n"); return 1; }
    }
    LARGE_INTEGER f, start, now; QueryPerformanceFrequency(&f); QueryPerformanceCounter(&start);
    unsigned n = 0;
    for (;;) {
        MSG m; while (PeekMessageA(&m, 0, 0, 0, PM_REMOVE)) DispatchMessageA(&m);
        QueryPerformanceCounter(&now);
        double t = (double)(now.QuadPart - start.QuadPart) / f.QuadPart;
        if (t >= seconds) break;
        if (t < n / fps || (!strcmp(mode, "still") && n)) { Sleep(1); continue; }
        DWORD color = 0xff000000 | (n * 0x050301 & 0xffffff);
        if (!strncmp(mode, "gdi", 3) || !strcmp(mode, "still")) {
            int small = !strcmp(mode, "gdismall"); /* a typed letter somewhere in the text box */
            for (int i = 0; i < W * H; i++) pixels[i] = color;
            if (small) StretchDIBits(dc, 100 + n % 40 * 24, 500 + n / 40 % 4 * 30, 24, 28, 0, 0, 24, 28, pixels, &bi, 0, SRCCOPY);
            else StretchDIBits(dc, 0, 0, W, H, 0, 0, W, H, pixels, &bi, 0, SRCCOPY);
            GdiFlush();
        } else if (dd) {
            DDBLTFX fx = {sizeof(fx)}; RECT r = {0, 0, W, H}; fx.dwFillColor = color;
            IDirectDrawSurface7_Blt(back, 0, 0, 0, DDBLT_COLORFILL | DDBLT_WAIT, &fx);
            if (!strcmp(mode, "ddflip")) IDirectDrawSurface7_Flip(front, 0, DDFLIP_WAIT);
            else IDirectDrawSurface7_Blt(front, &r, back, &r, DDBLT_WAIT, 0);
        } else if (dev) {
            IDirect3DDevice9_Clear(dev, 0, 0, D3DCLEAR_TARGET, color, 1, 0); IDirect3DDevice9_Present(dev, 0, 0, 0, 0);
        } else { glClearColor(n % 60 / 60.f, 0, 1, 1); glClear(GL_COLOR_BUFFER_BIT); SwapBuffers(dc); }
        n++;
    }
    printf("drew %u frames in %.1f s = %.1f fps\n", n, seconds, n / seconds); fflush(stdout);
    return 0;
}
