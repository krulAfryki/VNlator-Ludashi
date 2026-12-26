/* The calls CatSystem2 makes for a save thumbnail (ISLAND trial, +d3d9 trace): after a Present of a
 * part of the back buffer, the scene is drawn again into a render target texture and read back with
 * GetRenderTargetData + LockRect. Prints PASS when the read pixels are the drawn ones.
 *   i686-w64-mingw32-gcc -O1 -o d3d9-thumbnail.exe d3d9-thumbnail.c -ld3d9
 */
#define COBJMACROS
#include <d3d9.h>
#include <stdio.h>

#define W 1280
#define H 720
#define CHECK(call) do { HRESULT hr_ = (call); if (FAILED(hr_)) { \
    printf("FAIL %s: %#lx\n", #call, (unsigned long)hr_); return 1; } } while (0)

struct vertex { float x, y, z, rhw; DWORD color; float u, v; };

static void quad(IDirect3DDevice9 *dev, float l, float t, float r, float b, DWORD color)
{
    struct vertex v[4] = {{l, t, 0, 1, color}, {r, t, 0, 1, color}, {l, b, 0, 1, color}, {r, b, 0, 1, color}};
    IDirect3DDevice9_SetFVF(dev, D3DFVF_XYZRHW | D3DFVF_DIFFUSE | D3DFVF_TEX1);
    IDirect3DDevice9_DrawPrimitiveUP(dev, D3DPT_TRIANGLESTRIP, 2, v, sizeof(*v));
}

int main(void)
{
    static const struct { int x, y; DWORD color; } expect[] =
        {{10, 10, 0x204060}, {320, 180, 0xc83c28}, {960, 540, 0x28c850}, {1270, 710, 0x204060}};
    D3DPRESENT_PARAMETERS pp = {0};
    IDirect3D9 *d3d = Direct3DCreate9(D3D_SDK_VERSION);
    IDirect3DDevice9 *dev;
    IDirect3DTexture9 *target, *copy;
    IDirect3DSurface9 *back, *target_surface, *copy_surface;
    RECT part = {1023, 548, 1272, 720};
    D3DLOCKED_RECT lock;
    HWND window;
    int round, i, fails = 0;

    window = CreateWindowA("static", "thumb", WS_POPUP | WS_VISIBLE, 0, 0, W, H, 0, 0, 0, 0);
    pp.Windowed = TRUE;
    pp.SwapEffect = D3DSWAPEFFECT_COPY;
    pp.BackBufferWidth = W;
    pp.BackBufferHeight = H;
    pp.BackBufferFormat = D3DFMT_X8R8G8B8;
    pp.hDeviceWindow = window;
    CHECK(IDirect3D9_CreateDevice(d3d, 0, D3DDEVTYPE_HAL, window, D3DCREATE_HARDWARE_VERTEXPROCESSING, &pp, &dev));

    for (round = 0; round < 3; round++)
    {
        if (round == 1) CHECK(IDirect3DDevice9_Reset(dev, &pp));
        CHECK(IDirect3DDevice9_GetRenderTarget(dev, 0, &back));
        CHECK(IDirect3DDevice9_Clear(dev, 0, NULL, D3DCLEAR_TARGET, 0, 1.0f, 0));
        CHECK(IDirect3DDevice9_Present(dev, &part, &part, NULL, NULL));

        CHECK(IDirect3DDevice9_CreateTexture(dev, W, H, 1, D3DUSAGE_RENDERTARGET, D3DFMT_A8R8G8B8,
                D3DPOOL_DEFAULT, &target, NULL));
        CHECK(IDirect3DTexture9_GetSurfaceLevel(target, 0, &target_surface));
        CHECK(IDirect3DDevice9_SetRenderTarget(dev, 0, target_surface));
        CHECK(IDirect3DDevice9_Clear(dev, 0, NULL, D3DCLEAR_TARGET, 0xff204060, 1.0f, 0));
        CHECK(IDirect3DDevice9_BeginScene(dev));
        quad(dev, 160, 90, 480, 270, 0xffc83c28);
        quad(dev, 800, 450, 1120, 630, 0xff28c850);
        CHECK(IDirect3DDevice9_EndScene(dev));
        CHECK(IDirect3DDevice9_SetRenderTarget(dev, 0, back));

        CHECK(IDirect3DDevice9_CreateTexture(dev, W, H, 1, 0, D3DFMT_A8R8G8B8, D3DPOOL_SYSTEMMEM, &copy, NULL));
        CHECK(IDirect3DTexture9_GetSurfaceLevel(copy, 0, &copy_surface));
        CHECK(IDirect3DDevice9_GetRenderTargetData(dev, target_surface, copy_surface));
        CHECK(IDirect3DSurface9_LockRect(copy_surface, &lock, NULL, D3DLOCK_READONLY | D3DLOCK_NO_DIRTY_UPDATE));
        for (i = 0; i < 4; i++)
        {
            DWORD got = *(DWORD *)((char *)lock.pBits + expect[i].y * lock.Pitch + expect[i].x * 4) & 0xffffff;
            if (got != expect[i].color)
            {
                printf("FAIL round %d (%d,%d): %06lx, expected %06lx\n", round, expect[i].x, expect[i].y,
                        (unsigned long)got, (unsigned long)expect[i].color);
                fails++;
            }
        }
        IDirect3DSurface9_UnlockRect(copy_surface);
        IDirect3DSurface9_Release(copy_surface);
        IDirect3DTexture9_Release(copy);
        IDirect3DSurface9_Release(target_surface);
        IDirect3DTexture9_Release(target);
        IDirect3DSurface9_Release(back);
    }
    printf("%s\n", fails ? "FAIL" : "PASS");
    return !!fails;
}
