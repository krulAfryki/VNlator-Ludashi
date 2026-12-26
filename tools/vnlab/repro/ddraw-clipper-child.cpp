/* DirectDraw without a cooperative window: a clipper on a child window, then Blts to the primary
 * (how CatSystem2 draws its opening movie). The child area must show the colour (200,60,40).
 * Build: i686-w64-mingw32-g++ -O1 -static ddraw-clipper-child.cpp -o ddraw-clipper-child.exe -lddraw -ldxguid
 * Run: ddraw-clipper-child.exe [top|thread|coop]   (top: clip to the top window; coop: cooperative window = parent; thread: blit from a second thread) */
#include <windows.h>
#include <ddraw.h>
#include <cstdio>
#include <cstring>

static IDirectDrawSurface7 *primary, *offscreen;
static HWND target;

static void draw(void)
{
    RECT rect;
    GetClientRect(target, &rect);
    MapWindowPoints(target, NULL, (POINT *)&rect, 2);
    DDBLTFX fx = {sizeof(fx)};
    fx.dwFillColor = 0xc83c28;
    offscreen->Blt(NULL, NULL, NULL, DDBLT_COLORFILL | DDBLT_WAIT, &fx);
    HRESULT hr = primary->Blt(&rect, offscreen, NULL, DDBLT_WAIT, NULL);
    static int printed;
    if (!printed++) { printf("Blt %#lx\n", hr); fflush(stdout); }
}

static DWORD WINAPI run(void *arg)
{
    for (DWORD start = GetTickCount(); GetTickCount() - start < 12000; Sleep(30))
        draw();
    return 0;
}

int main(int argc, char **argv)
{
    HWND parent = CreateWindowA("static", "parent", WS_POPUP | WS_VISIBLE, 0, 0, 1280, 720, 0, 0, 0, 0);
    HWND child = CreateWindowA("static", "", WS_CHILD | WS_VISIBLE, 0, 0, 1280, 720, parent, 0, 0, 0);
    IDirectDraw7 *ddraw;
    IDirectDrawClipper *clipper;
    DDSURFACEDESC2 desc = {sizeof(desc)};
    MSG msg;

    target = argc > 1 && !strcmp(argv[1], "top") ? parent : child;
    DirectDrawCreateEx(NULL, (void **)&ddraw, IID_IDirectDraw7, NULL);
    ddraw->SetCooperativeLevel(argc > 1 && !strcmp(argv[1], "coop") ? parent : NULL, DDSCL_NORMAL);
    desc.dwFlags = DDSD_CAPS;
    desc.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE;
    ddraw->CreateSurface(&desc, &primary, NULL);
    desc.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT;
    desc.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN;
    desc.dwWidth = 1280;
    desc.dwHeight = 720;
    ddraw->CreateSurface(&desc, &offscreen, NULL);
    ddraw->CreateClipper(0, &clipper, NULL);
    clipper->SetHWnd(0, target);
    primary->SetClipper(clipper);

    HANDLE thread = argc > 1 && !strcmp(argv[1], "thread") ? CreateThread(NULL, 0, run, NULL, 0, NULL) : NULL;
    for (DWORD start = GetTickCount(); GetTickCount() - start < 12000; Sleep(30))
    {
        while (PeekMessageA(&msg, 0, 0, 0, PM_REMOVE))
            DispatchMessageA(&msg);
        if (!thread)
            draw();
    }
    return 0;
}
