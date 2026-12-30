#include "w2.h"
/* Shift-JIS character functions and string comparison (beyond the plain tables of nls-gdi). */
static void hx(const void *p, int n) { const BYTE *b = p; for (int i = 0; i < n; i++) printf(" %02x", b[i]); }
static void hw(const WCHAR *p, int n) { for (int i = 0; i < n; i++) printf(" %04x", p[i]); }

int main(void)
{
    static const WCHAR best[] = { 0x00a5, 0x203e, 0x2014, 0x2015, 0x2212, 0x301c, 0xff5e, 0x2016, 0x2225, 0x00a2, 0x00a3, 0x00ac, 0x00a9, 0x00ae, 0x00e9, 0x00c4, 0x2022, 0x30fb, 0x00b7, 0x2013, 0x00a0, 0x20ac, 0xfffd, 0xd83d, 0x5c, 0x7e, 0x2122, 0x266a, 0x2665, 0x3099, 0x9ad9, 0xfa11 };
    static const char *pairs[][2] = { { "a", "A" }, { "a", "b" }, { "B", "a" }, { "\x82\xa0", "\x83""A" }, { "\x83""A", "\xb1" }, { "a", "\x82\x81" }, { "A", "\x82\x81" }, { "\x82\xa0", "\x82\x9f" }, { "\x82\xa0", "\x82\xa2" }, { "1", "\x82\x50" }, { "a-b", "ab" }, { "a'b", "ab" }, { "_a", "a" }, { "a10", "a9" }, { "\x88\x9f", "\x82\xa0" }, { "\x81[", "-" }, { "data", "data " }, { "", "a" }, { "\x82\xa0\x81\x5b", "\x82\xa0\x82\xa0" } };
    static const DWORD flags[] = { 0, NORM_IGNORECASE, NORM_IGNOREWIDTH, NORM_IGNOREKANATYPE, NORM_IGNORENONSPACE, NORM_IGNORESYMBOLS, SORT_STRINGSORT, NORM_IGNORECASE | NORM_IGNOREWIDTH | NORM_IGNOREKANATYPE };
    int i, j, r; BOOL used; char out[64]; WCHAR w[64]; const char *s = "a\x82\xa0\xb1\x95\\z\x81";
    P("acp=%u oem=%u", GetACP(), GetOEMCP());
    for (i = 0; i < (int)(sizeof(best) / sizeof(best[0])); i++)
    {
        used = 0; r = WideCharToMultiByte(932, 0, best + i, 1, out, 8, NULL, &used); printf("wc %04x:", best[i]); hx(out, r); printf(" def=%d", used);
        used = 0; r = WideCharToMultiByte(932, WC_NO_BEST_FIT_CHARS, best + i, 1, out, 8, NULL, &used); printf(" nobest:"); hx(out, r); printf(" def=%d\n", used);
    }
    used = 0; r = WideCharToMultiByte(932, 0, L"\x3042\x3044", 2, out, 3, NULL, NULL); P("small buffer r=%d err=%lu", r, GetLastError()); printf(" out:"); hx(out, 3); printf("\n");
    r = MultiByteToWideChar(932, 0, "\x82\xa0\x82\xa2", 4, w, 1); P("mb small r=%d err=%lu first=%04x", r, GetLastError(), w[0]);
    P("lengths %d %d %d %d", MultiByteToWideChar(932, 0, "", -1, NULL, 0), MultiByteToWideChar(932, 0, "\x82", -1, NULL, 0), MultiByteToWideChar(932, 0, s, -1, NULL, 0), WideCharToMultiByte(932, 0, L"\x3042x", -1, NULL, 0, NULL, NULL));
    SetLastError(0); r = MultiByteToWideChar(932, MB_PRECOMPOSED | MB_USEGLYPHCHARS, "\x5c\x7e", 2, w, 8); printf("glyphchars r=%d err=%lu", r, GetLastError()); hw(w, r > 0 ? r : 0); printf("\n");
    SetLastError(0); r = MultiByteToWideChar(65001, 0, "\x82\xa0\xc0\xaf\xed\xa0\x80\xe3\x81", 9, w, 16); printf("utf8 bad r=%d", r); hw(w, r); printf("\n");
    printf("lead:"); for (i = 0; i < 256; i++) if (IsDBCSLeadByteEx(932, i) != IsDBCSLeadByteEx(932, i - 1)) printf(" %02x", i); printf(" acp81=%d\n", IsDBCSLeadByte(0x81));
    printf("next:"); for (const char *p = s; *p; p = CharNextExA(932, p, 0)) printf(" %d", (int)(p - s)); printf("\nnextA(acp):"); { int n = 0; for (const char *p = s; *p && n++ < 16; p = CharNextA(p)) printf(" %d", (int)(p - s)); } printf("\nprev:"); for (i = (int)strlen(s); i > 0; i = (int)(CharPrevExA(932, s, s + i, 0) - s)) printf(" %d", i); printf("\n");
    P("prev at start=%d next at nul=%d", CharPrevExA(932, s, s, 0) == s, CharNextExA(932, "", 0)[0] == 0);
    for (i = 0; i < (int)(sizeof(pairs) / sizeof(pairs[0])); i++)
    {
        printf("cmp %d:", i);
        for (j = 0; j < 8; j++) printf(" %d", CompareStringA(0x411, flags[j], pairs[i][0], -1, pairs[i][1], -1) - 2);
        printf(" | lstrcmp=%d lstrcmpi=%d\n", lstrcmpA(pairs[i][0], pairs[i][1]), lstrcmpiA(pairs[i][0], pairs[i][1]));
    }
    SetLastError(0); P("compare bad=%d err=%lu len0=%d", CompareStringA(0x411, 0, NULL, -1, "a", -1), GetLastError(), CompareStringA(0x411, 0, "a", 0, "", -1));
    { char u[] = "abc\x82\x81\x82\xa0\x95\\[", l[] = "ABC\x82\x60\x83""A\x95\\"; CharUpperA(u); CharLowerA(l); printf("upper:"); hx(u, strlen(u)); printf("\nlower:"); hx(l, strlen(l)); printf("\n");
      strcpy(u, "abcd"); r = CharUpperBuffA(u, 2); P("upperbuff=%d %s charupper('q')=%c", r, u, (char)(UINT_PTR)CharUpperA((char *)(UINT_PTR)'q')); }
    { static const DWORD m[] = { LCMAP_UPPERCASE, LCMAP_LOWERCASE, LCMAP_HIRAGANA, LCMAP_KATAKANA, LCMAP_HALFWIDTH, LCMAP_FULLWIDTH, LCMAP_HALFWIDTH | LCMAP_HIRAGANA };
      for (i = 0; i < 7; i++) { r = LCMapStringA(0x411, m[i], "aB1 \x82\xa0\x83K\xb6\xde\x82\x60\x81\x5b\x95\\", -1, out, sizeof(out)); printf("map %lx r=%d:", m[i], r); hx(out, r); printf("\n"); }
      r = LCMapStringA(0x411, LCMAP_SORTKEY, "a", -1, out, sizeof(out)); P("sortkey r>0=%d", r > 0); }
    { WORD t[16]; static const char c[] = "a1 \x82\xa0\x83""A\x88\x9f\xb1\x81\x41\x81\x40"; r = MultiByteToWideChar(932, 0, c, -1, w, 16);
      GetStringTypeW(CT_CTYPE1, w, r - 1, t); printf("ctype1:"); for (i = 0; i < r - 1; i++) printf(" %03x", t[i]); printf("\n");
      GetStringTypeW(CT_CTYPE3, w, r - 1, t); printf("ctype3:"); for (i = 0; i < r - 1; i++) printf(" %04x", t[i]); printf("\n");
      printf("isalpha:"); for (i = 0; i < r - 1; i++) printf(" %d%d%d", IsCharAlphaW(w[i]) != 0, IsCharUpperW(w[i]) != 0, IsCharAlphaNumericW(w[i]) != 0); printf("\nisalphaA(b1)=%d(82)=%d\n", IsCharAlphaA((char)0xb1) != 0, IsCharAlphaA((char)0x82) != 0); }
    { char b[64]; wsprintfA(b, "%s/%3d/%-4x|%c%S", "\x95\\", 5, 255, 'A', L"\x3042"); printf("wsprintf:"); hx(b, strlen(b)); printf("\n"); }
    r = FoldStringA(MAP_FOLDDIGITS, "\x82\x50\x82\x51", -1, out, sizeof(out)); printf("fold digits r=%d:", r); hx(out, r > 0 ? r : 0); printf("\n");
    return 0;
}
