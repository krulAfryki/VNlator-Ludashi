/* Exercises every GDI text path the text capture (wine-patches/gdi32/0010) records.
 *   i686-w64-mingw32-gcc -municode -O1 -o vntext-api.exe vntext-api.c -lgdi32 -luser32
 * Run with WINE_VN_TEXT=C:\vntext.log; prints the time for 20000 ExtTextOut calls (compare with the variable unset). */
#include <windows.h>
#include <stdio.h>

int wmain(void)
{
    HDC screen = GetDC( 0 ), dc = CreateCompatibleDC( screen );
    HBITMAP bmp = CreateCompatibleBitmap( screen, 640, 480 );
    HFONT font = CreateFontW( -24, 0, 0, 0, FW_BOLD, 0, 0, 0, SHIFTJIS_CHARSET, 0, 0, 0, 0, L"MS Gothic" );
    MAT2 mat = { {0, 1}, {0, 0}, {0, 0}, {0, 1} };
    GLYPHMETRICS gm;
    RECT rect = { 0, 100, 600, 400 };
    GCP_RESULTSW gcp = { sizeof(gcp) };
    WORD glyphs[16];
    SIZE size;
    BYTE buf[4096];
    DWORD ret, t;
    int i;

    SelectObject( dc, bmp );
    SelectObject( dc, font );
    ExtTextOutW( dc, 10, 20, 0, NULL, L"\x3042\x3044\x3046", 3, NULL );
    TextOutA( dc, 10, 50, "\x82\xa0\x82\xa2", 4 );
    DrawTextW( dc, L"DrawText line", -1, &rect, DT_LEFT );
    GetTextExtentPoint32W( dc, L"\x6e2c", 1, &size );
    gcp.lpGlyphs = (WCHAR *)glyphs;
    gcp.nGlyphs = 16;
    GetCharacterPlacementW( dc, L"gcp", 3, 0, &gcp, 0 );
    ret = GetGlyphOutlineA( dc, 0x82a0, GGO_GRAY8_BITMAP, &gm, 0, NULL, &mat );
    GetGlyphOutlineA( dc, 0x82a0, GGO_GRAY8_BITMAP, &gm, sizeof(buf), buf, &mat );
    GetGlyphOutlineW( dc, 0x300c, GGO_METRICS, &gm, 0, NULL, &mat );
    SetLastError( 0x1234 );
    ExtTextOutW( dc, 0, 0, 0, NULL, L"a\tb\nc", 5, NULL );
    printf( "glyph size %lu, last error %lx\n", ret, GetLastError() );

    t = GetTickCount();
    for (i = 0; i < 20000; i++) ExtTextOutW( dc, 1, 1, 0, NULL, L"\x3042\x3044\x3046\x3048\x304a", 5, NULL );
    printf( "20000 ExtTextOut: %lu ms\n", GetTickCount() - t );
    return 0;
}
