#include <windows.h>
#include <stdio.h>
int main(void)
{
    static const WCHAR *faces[] = { L"MS UI Gothic", L"Meiryo UI", L"Yu Gothic UI", L"Meiryo", L"Ume UI Gothic" };
    static const WCHAR az[] = L"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    static const WCHAR kana[] = L"\x30d5\x30eb\x30b9\x30af\x30ea\x30fc\x30f3\x8868\x793a\x3092\x6709\x52b9\x306b\x3059\x308b";
    HDC dc = CreateCompatibleDC(0);
    int i;
    for (i = 0; i < 5; i++)
    {
        HFONT f = CreateFontW(-12, 0, 0, 0, 400, 0, 0, 0, SHIFTJIS_CHARSET, 0, 0, 0, 0, faces[i]);
        TEXTMETRICW tm; SIZE s, k; WCHAR got[64]; int bx;
        SelectObject(dc, f); GetTextFaceW(dc, 64, got); GetTextMetricsW(dc, &tm);
        GetTextExtentPoint32W(dc, az, 52, &s); GetTextExtentPoint32W(dc, kana, lstrlenW(kana), &k);
        bx = (s.cx / 26 + 1) / 2;
        printf("%ls -> %ls: base %dx%ld, 17 kana/kanji %ld px = %.0f DLU\n", faces[i], got, bx, tm.tmHeight, k.cx, k.cx * 4.0 / bx);
    }
    return 0;
}
