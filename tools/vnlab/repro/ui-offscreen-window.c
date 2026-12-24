/* wine-patches/user32/0006: which windows are brought back onto the desktop.
 * i686-w64-mingw32-gcc ui-offscreen-window.c -o t.exe -lgdi32 -luser32 */
#include <stdio.h>
#include <windows.h>

static int failed;

static void check( const char *what, DWORD ex, DWORD style, int x, int y, int w, int h, HWND parent, BOOL moved )
{
    HWND hwnd = CreateWindowExA( ex, "static", "t", style, x, y, w, h, parent, 0, 0, 0 );
    RECT r;
    BOOL now;

    GetWindowRect( hwnd, &r );
    now = r.left != x || r.top != y;
    if (now != moved) failed++;
    printf( "%s %s: %d,%d -> %ld,%ld\n", now == moved ? "ok  " : "FAIL", what, x, y, r.left, r.top );
    DestroyWindow( hwnd );
}

int main(void)
{
    int sw = GetSystemMetrics( SM_CXSCREEN ), sh = GetSystemMetrics( SM_CYSCREEN );
    DWORD game = WS_POPUP | WS_CAPTION | WS_SYSMENU;

    check( "saved on a second monitor", 0, game, sw + 896, 93, 800, 600, 0, TRUE );
    check( "below the screen", 0, game, 10, sh + 5, 800, 600, 0, TRUE );
    check( "partly visible", 0, game, sw - 50, 93, 800, 600, 0, FALSE );
    check( "parked at a negative place", 0, game, -2000, 93, 800, 600, 0, FALSE );
    check( "parked far away", 0, game, 32000, 32000, 800, 600, 0, FALSE );
    check( "no caption", 0, WS_POPUP, sw + 896, 93, 800, 600, 0, FALSE );
    check( "small helper", 0, game, sw + 896, 93, 100, 100, 0, FALSE );
    check( "tool window", WS_EX_TOOLWINDOW, game, sw + 896, 93, 800, 600, 0, FALSE );
    printf( "%d failed\n", failed );
    return failed;
}
