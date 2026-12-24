/* D3D7: a texture without a colour key drawn after one with a key, with COLORKEYENABLE on, must not be keyed.
 * i686-w64-mingw32-gcc -O2 ddraw-ckey-switch.c -o ddraw-ckey-switch.exe -lddraw -ldxguid    (exit code 0 = ok) */
#define COBJMACROS
#include <initguid.h>
#include <windows.h>
#include <ddraw.h>
#include <d3d.h>
#include <stdio.h>

static IDirectDraw7 *ddraw;
static IDirect3DDevice7 *device;

static IDirectDrawSurface7 *create_texture(BOOL keyed)
{
    DDSURFACEDESC2 desc = {sizeof(desc)};
    IDirectDrawSurface7 *surface;
    DDCOLORKEY key = {0, 0};
    DDBLTFX fx = {sizeof(fx)};

    desc.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT | DDSD_PIXELFORMAT;
    desc.ddsCaps.dwCaps = DDSCAPS_TEXTURE;
    desc.dwWidth = desc.dwHeight = 16;
    desc.ddpfPixelFormat.dwSize = sizeof(desc.ddpfPixelFormat);
    desc.ddpfPixelFormat.dwFlags = DDPF_RGB;
    desc.ddpfPixelFormat.dwRGBBitCount = 32;
    desc.ddpfPixelFormat.dwRBitMask = 0x00ff0000;
    desc.ddpfPixelFormat.dwGBitMask = 0x0000ff00;
    desc.ddpfPixelFormat.dwBBitMask = 0x000000ff;
    if (FAILED(IDirectDraw7_CreateSurface(ddraw, &desc, &surface, NULL))) exit(2);
    fx.dwFillColor = 0; /* black, the key colour */
    IDirectDrawSurface7_Blt(surface, NULL, NULL, NULL, DDBLT_COLORFILL | DDBLT_WAIT, &fx);
    if (keyed) IDirectDrawSurface7_SetColorKey(surface, DDCKEY_SRCBLT, &key);
    return surface;
}

static DWORD draw(IDirectDrawSurface7 *texture, IDirectDrawSurface7 *target)
{
    static struct { float x, y, z, rhw, u, v; } quad[] =
    {
        { 0,  0, 0, 1, 0, 0}, {64,  0, 0, 1, 1, 0},
        { 0, 64, 0, 1, 0, 1}, {64, 64, 0, 1, 1, 1},
    };
    DDSURFACEDESC2 desc = {sizeof(desc)};
    DWORD colour;

    IDirect3DDevice7_Clear(device, 0, NULL, D3DCLEAR_TARGET, 0x0000ff00, 1.0f, 0);
    IDirect3DDevice7_SetTexture(device, 0, texture);
    IDirect3DDevice7_BeginScene(device);
    IDirect3DDevice7_DrawPrimitive(device, D3DPT_TRIANGLESTRIP, D3DFVF_XYZRHW | D3DFVF_TEX1, quad, 4, 0);
    IDirect3DDevice7_EndScene(device);
    IDirectDrawSurface7_Lock(target, NULL, &desc, DDLOCK_WAIT | DDLOCK_READONLY, NULL);
    colour = *(DWORD *)((char *)desc.lpSurface + 32 * desc.lPitch + 32 * 4) & 0xffffff;
    IDirectDrawSurface7_Unlock(target, NULL);
    return colour;
}

int main(void)
{
    IDirectDrawSurface7 *target, *keyed, *plain;
    DDSURFACEDESC2 desc = {sizeof(desc)};
    IDirect3D7 *d3d;
    DWORD a, b, c;

    if (FAILED(DirectDrawCreateEx(NULL, (void **)&ddraw, &IID_IDirectDraw7, NULL))) return 2;
    IDirectDraw7_SetCooperativeLevel(ddraw, GetDesktopWindow(), DDSCL_NORMAL);
    desc.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT;
    desc.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN | DDSCAPS_3DDEVICE;
    desc.dwWidth = desc.dwHeight = 64;
    if (FAILED(IDirectDraw7_CreateSurface(ddraw, &desc, &target, NULL))) return 2;
    if (FAILED(IDirectDraw7_QueryInterface(ddraw, &IID_IDirect3D7, (void **)&d3d))) return 2;
    if (FAILED(IDirect3D7_CreateDevice(d3d, &IID_IDirect3DHALDevice, target, &device))) return 2;
    keyed = create_texture(TRUE);
    plain = create_texture(FALSE);
    IDirect3DDevice7_SetRenderState(device, D3DRENDERSTATE_COLORKEYENABLE, TRUE);
    IDirect3DDevice7_SetRenderState(device, D3DRENDERSTATE_LIGHTING, FALSE);
    IDirect3DDevice7_SetRenderState(device, D3DRENDERSTATE_ZENABLE, FALSE);
    a = draw(plain, target);
    b = draw(keyed, target);
    c = draw(plain, target);
    printf("plain %06lx (want 000000), keyed %06lx (want 00ff00), plain again %06lx (want 000000)\n", a, b, c);
    return !(a == 0 && b == 0x00ff00 && c == 0);
}
