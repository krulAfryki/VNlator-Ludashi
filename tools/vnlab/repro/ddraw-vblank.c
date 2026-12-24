/* IDirectDraw7::WaitForVerticalBlank must block until the vertical blank.
 * i686-w64-mingw32-gcc -O2 ddraw-vblank.c -o ddraw-vblank.exe -lddraw -ldxguid    (exit code 0 = ok) */
#define COBJMACROS
#include <initguid.h>
#include <windows.h>
#include <ddraw.h>
#include <stdio.h>

int main(void)
{
    unsigned int i, in_blank = 0, active = 0;
    LARGE_INTEGER freq, a, b;
    IDirectDraw7 *ddraw;
    double begin_ms, end_ms;
    BOOL status;

    if (FAILED(DirectDrawCreateEx(NULL, (void **)&ddraw, &IID_IDirectDraw7, NULL))) return 2;
    IDirectDraw7_SetCooperativeLevel(ddraw, GetDesktopWindow(), DDSCL_NORMAL);
    QueryPerformanceFrequency(&freq);

    QueryPerformanceCounter(&a);
    for (i = 0; i < 60; ++i)
    {
        IDirectDraw7_WaitForVerticalBlank(ddraw, DDWAITVB_BLOCKBEGIN, NULL);
        IDirectDraw7_GetVerticalBlankStatus(ddraw, &status);
        in_blank += !!status;
    }
    QueryPerformanceCounter(&b);
    begin_ms = (b.QuadPart - a.QuadPart) * 1000.0 / freq.QuadPart;

    QueryPerformanceCounter(&a);
    for (i = 0; i < 60; ++i)
    {
        IDirectDraw7_WaitForVerticalBlank(ddraw, DDWAITVB_BLOCKEND, NULL);
        IDirectDraw7_GetVerticalBlankStatus(ddraw, &status);
        active += !status;
    }
    QueryPerformanceCounter(&b);
    end_ms = (b.QuadPart - a.QuadPart) * 1000.0 / freq.QuadPart;

    printf("60 x BLOCKBEGIN %.0f ms (%u/60 in blank), 60 x BLOCKEND %.0f ms (%u/60 after blank)\n",
            begin_ms, in_blank, end_ms, active);
    return !(begin_ms > 700 && begin_ms < 1600 && end_ms > 700 && end_ms < 1600 && active >= 55);
}
