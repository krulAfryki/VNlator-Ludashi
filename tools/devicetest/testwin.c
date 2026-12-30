/* Small window program of our own for the device test (tools/devicetest).
 * Writes what happens to D:\vntest-<kind>.txt (Android's Download folder), so the test sees from outside
 * that Wine ran it, that it draws, and that taps and keys arrive. A kind with "d3d" also clears and
 * presents with Direct3D 9. */
#define COBJMACROS
#include <windows.h>
#include <stdio.h>
#ifdef WITH_D3D9
#include <d3d9.h>
static IDirect3DDevice9 *device;
#define KIND "d3d9"
#elif defined(_WIN64)
#define KIND "win64"
#else
#define KIND "win32"
#endif

static unsigned ticks;

static void report(const char *format, ...)
{
    FILE *f = fopen("D:\\vntest-" KIND ".txt", "a");
    va_list args;
    if (!f) return;
    va_start(args, format);
    vfprintf(f, format, args);
    va_end(args);
    fputc('\n', f);
    fclose(f);
}

static void draw(HWND window, HDC dc)
{
    static const COLORREF colors[] = { RGB(200, 60, 40), RGB(40, 160, 60), RGB(40, 80, 200) };
    RECT all, box;
    char text[64];
    HBRUSH brush;

    GetClientRect(window, &all);
    FillRect(dc, &all, GetStockObject(WHITE_BRUSH));
    SetRect(&box, 40 + (ticks % 20) * 10, 80, 240 + (ticks % 20) * 10, 280);
    brush = CreateSolidBrush(colors[ticks % 3]);
    FillRect(dc, &box, brush);
    DeleteObject(brush);
    sprintf(text, "VNlator test %s tick %u", KIND, ticks);
    TextOutA(dc, 20, 20, text, lstrlenA(text));
}

static LRESULT CALLBACK proc(HWND window, UINT message, WPARAM wp, LPARAM lp)
{
    switch (message)
    {
    case WM_TIMER:
        ticks++;
        if (ticks % 25 == 0) report("tick %u", ticks);
#ifdef WITH_D3D9
        if (device)
        {
            IDirect3DDevice9_Clear(device, 0, NULL, D3DCLEAR_TARGET, ticks % 40 < 20 ? 0xffc83c28 : 0xff28a03c, 1.0f, 0);
            IDirect3DDevice9_Present(device, NULL, NULL, NULL, NULL);
        }
#else
        InvalidateRect(window, NULL, FALSE);
#endif
        return 0;
#ifndef WITH_D3D9
    case WM_PAINT:
    {
        PAINTSTRUCT paint;
        HDC dc = BeginPaint(window, &paint);
        draw(window, dc);
        EndPaint(window, &paint);
        return 0;
    }
#endif
    case WM_LBUTTONDOWN:
        report("click %d %d", (int)(short)LOWORD(lp), (int)(short)HIWORD(lp));
        return 0;
    case WM_CHAR:
        report("char %u", (unsigned)wp);
        return 0;
    case WM_CLOSE:
        report("close");
        DestroyWindow(window);
        return 0;
    case WM_DESTROY:
        PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcA(window, message, wp, lp);
}

int WINAPI WinMain(HINSTANCE instance, HINSTANCE previous, LPSTR command, int show)
{
    WNDCLASSA class = { 0 };
    HWND window;
    MSG msg;

    DeleteFileA("D:\\vntest-" KIND ".txt");
    report("start pid %lu screen %d %d acp %u", GetCurrentProcessId(),
           GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN), GetACP());

    class.lpfnWndProc = proc;
    class.hInstance = instance;
    class.hCursor = LoadCursorA(NULL, (const char *)IDC_ARROW);
    class.lpszClassName = "vntest";
    RegisterClassA(&class);
    window = CreateWindowA("vntest", "VNlator test " KIND, WS_POPUP | WS_VISIBLE, 0, 0,
                           GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN), NULL, NULL, instance, NULL);
    report("window %s", window ? "ok" : "failed");
#ifdef WITH_D3D9
    {
        IDirect3D9 *d3d = Direct3DCreate9(D3D_SDK_VERSION);
        D3DPRESENT_PARAMETERS params = { 0 };
        HRESULT hr = E_FAIL;
        params.Windowed = TRUE;
        params.SwapEffect = D3DSWAPEFFECT_DISCARD;
        params.hDeviceWindow = window;
        if (d3d) hr = IDirect3D9_CreateDevice(d3d, 0, D3DDEVTYPE_HAL, window,
                                              D3DCREATE_SOFTWARE_VERTEXPROCESSING, &params, &device);
        report("d3d9 device 0x%08lx", (unsigned long)hr);
    }
#endif
    SetTimer(window, 1, 200, NULL);
    while (GetMessageA(&msg, NULL, 0, 0) > 0)
    {
        TranslateMessage(&msg);
        DispatchMessageA(&msg);
    }
    report("exit");
    return 0;
}
