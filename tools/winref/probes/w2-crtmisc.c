#include "w2.h"
#include <stdlib.h>
#include <math.h>
#include <time.h>
#include <locale.h>
#include <mbstring.h>
#include <mbctype.h>
#include <errno.h>
#include <stdint.h>
/* The old msvcrt.dll itself: printf, numbers, time, locale and multibyte functions. Called by name so that
 * mingw's own replacements are not measured. */
#define X(r, n, a) static r (__cdecl *p_##n) a;
X(int, sprintf, (char *, const char *, ...)) X(int, sscanf, (const char *, const char *, ...)) X(int, _snprintf, (char *, size_t, const char *, ...))
X(double, atof, (const char *)) X(int, atoi, (const char *)) X(long, strtol, (const char *, char **, int)) X(double, strtod, (const char *, char **)) X(char *, _itoa, (int, char *, int)) X(char *, _gcvt, (double, int, char *))
X(void, srand, (unsigned)) X(int, rand, (void)) X(char *, setlocale, (int, const char *)) X(size_t, mbstowcs, (wchar_t *, const char *, size_t)) X(int, _setmbcp, (int)) X(int, _getmbcp, (void))
X(unsigned char *, _mbsrchr, (const unsigned char *, unsigned)) X(unsigned char *, _mbschr, (const unsigned char *, unsigned)) X(unsigned char *, _mbsinc, (const unsigned char *)) X(size_t, _mbslen, (const unsigned char *)) X(unsigned char *, _mbslwr, (unsigned char *)) X(unsigned char *, _mbsupr, (unsigned char *)) X(int, _ismbblead, (unsigned)) X(int, _mbsicmp, (const unsigned char *, const unsigned char *))
X(void, _splitpath, (const char *, char *, char *, char *, char *)) X(char *, _fullpath, (char *, const char *, size_t)) X(int, isspace, (int)) X(int, isalpha, (int)) X(int, toupper, (int)) X(int, _stricmp, (const char *, const char *)) X(int, stricoll, (const char *, const char *))
#define G(n) p_##n = (void *)GetProcAddress(m, #n)

int main(void)
{
    static const double v[] = { 0.5, 1.5, 2.5, -0.5, 0.125, 1.005, 1e21, 1e-7, 123456789.0, 100.0, 0.0001, 3.14159265358979 };
    static const char *fm[] = { "%.0f", "%f", "%g", "%e", "%.2f", "%10.3f|", "%-8g|", "%#g", "%+.3e" };
    static const char *locs[] = { "", "C", "Japanese", "japanese", "Japanese_Japan.932", "ja-JP", "ja_JP", "ja_JP.UTF-8", ".932", ".65001", "jpn", "English", "en-US", "xx" };
    static const char *paths[] = { "C:\\dir\\sub\\name.ext", "\x95\\\x8e\xa6\\\x94\\.sav", "noext", ".rc", "a.b.c", "C:", "\\\\s\\h\\f", "dir/", "x:y\\z." };
    char b[512], dr[8], di[260], fn[260], ex[260], *end; int i, j; wchar_t w[64]; HMODULE m = LoadLibraryA("msvcrt.dll"); double z = 0;
    G(sprintf); G(sscanf); G(_snprintf); G(atof); G(atoi); G(strtol); G(strtod); G(_itoa); G(_gcvt); G(srand); G(rand); G(setlocale); G(mbstowcs); G(_setmbcp); G(_getmbcp);
    G(_mbsrchr); G(_mbschr); G(_mbsinc); G(_mbslen); G(_mbslwr); G(_mbsupr); G(_ismbblead); G(_mbsicmp); G(_splitpath); G(_fullpath); G(isspace); G(isalpha); G(toupper); G(_stricmp); p_stricoll = (void *)GetProcAddress(m, "strcoll");
    for (i = 0; i < 12; i++) { printf("v%d", i); for (j = 0; j < 9; j++) { p_sprintf(b, fm[j], v[i]); printf(" %s", b); } printf("\n"); }
    p_sprintf(b, "%f %g %e %.0f", 1.0 / z, -1.0 / z, z / z, 1.0 / z); P("inf/nan %s", b);
    p_sprintf(b, "%5s|%-5s|%.1s|%s", "ab", "cd", "ef", (char *)0); P("str %s", b);
    p_sprintf(b, "%p %I64d %lld %zu %hd %05d %+d % d %x %#X %#o", (void *)0x1234, 1234567890123LL, -1LL, (size_t)7, 70000, -42, 5, 5, -1, 255, 8); P("int %s", b);
    p_sprintf(b, "[%.3s]", "\x82\xa0\x82\xa2"); P("prec sjis len=%d", (int)strlen(b));
    memset(b, '#', 8); i = p__snprintf(b, 4, "%s", "abcdef"); P("snprintf long r=%d %c%c%c%c%c", i, b[0], b[1], b[2], b[3], b[4]);
    memset(b, '#', 8); i = p__snprintf(b, 4, "%s", "abcd"); P("snprintf exact r=%d term=%d", i, b[4] == '#');
    { static const char *n[] = { "1.5e3", " \t-0x1A", "inf", "nan", "1,5", "010", "99999999999", "-99999999999", "+ 1", ".5", "1d3", "" };
      for (i = 0; i < 12; i++) { errno = 0; p_sprintf(b, "%.6g", p_atof(n[i])); printf("num [%s] atof=%s atoi=%d", n[i], b, p_atoi(n[i])); errno = 0; printf(" strtol0=%ld", p_strtol(n[i], &end, 0)); printf(" used=%d errno=%d\n", (int)(end - n[i]), errno); } }
    { int a = -1, c = -1, k; float fl = -1; char s[32] = ""; k = p_sscanf("12:34 abc 1.5", "%d:%d %s %f", &a, &c, s, &fl); P("sscanf=%d %d %d %s %g", k, a, c, s, fl); a = -1; k = p_sscanf("", "%d", &a); P("sscanf empty=%d %d", k, a); k = p_sscanf("0x1f 017", "%i %i", &a, &c); P("sscanf i=%d %d %d", k, a, c); }
    P("itoa %s %s %s", p__itoa(-255, b, 16), p__itoa(-255, b + 100, 10), p__itoa(5, b + 200, 2));
    P("gcvt %s %s", p__gcvt(3.5, 8, b), p__gcvt(1e20, 4, b + 100));
    printf("rand default:"); for (i = 0; i < 4; i++) printf(" %d", p_rand()); p_srand(1234); printf(" / 1234:"); for (i = 0; i < 6; i++) printf(" %d", p_rand()); printf("\n");
    for (i = 0; i < 14; i++) { char *r = p_setlocale(LC_ALL, locs[i]); P("setlocale(%s)=%s mbcp=%d", locs[i], r ? r : "(null)", p__getmbcp()); if (r) { w[0] = 0; j = (int)p_mbstowcs(w, "\x82\xa0x", 60); P(" mbstowcs=%d %04x toupper(e9)=%x isalpha(b1)=%d coll=%d", j, w[0], p_toupper(0xe9), p_isalpha(0xb1) != 0, p_stricoll("a", "B") < 0); } }
    p_setlocale(LC_ALL, "C");
    P("initial setmbcp(932)=%d now=%d", p__setmbcp(932), p__getmbcp());
    { unsigned char s[] = "C:\\\x95\\\x8e\xa6\\\x83""A\x41.SAV"; unsigned char *r = p__mbsrchr(s, '\\'); P("mbsrchr=%d strrchr=%d mbschr(A)=%d len=%d", (int)(r - s), (int)((unsigned char *)strrchr((char *)s, '\\') - s), (int)(p__mbschr(s, 'A') - s), (int)p__mbslen(s));
      p__mbslwr(s); printf("lwr:"); for (i = 0; s[i]; i++) printf(" %02x", s[i]); printf("\n"); p__mbsupr(s); printf("upr:"); for (i = 0; s[i]; i++) printf(" %02x", s[i]); printf("\n");
      P("inc=%d lead(81)=%d lead(a1)=%d lead(fc)=%d lead(fd)=%d icmp=%d,%d", (int)(p__mbsinc((unsigned char *)"\x82\xa0") - (unsigned char *)"\x82\xa0"), p__ismbblead(0x81) != 0, p__ismbblead(0xa1) != 0, p__ismbblead(0xfc) != 0, p__ismbblead(0xfd) != 0, p__mbsicmp((unsigned char *)"a\x82\x60", (unsigned char *)"A\x82\x60"), p__mbsicmp((unsigned char *)"\x82\x60", (unsigned char *)"\x82\x81") != 0); }
    for (i = 0; i < 9; i++) { p__splitpath(paths[i], dr, di, fn, ex); printf("split %d [%s][", i, dr); for (j = 0; di[j]; j++) printf("%02x", (BYTE)di[j]); printf("][%d][%s]\n", (int)strlen(fn), ex); }
    { char *r = p__fullpath(b, "a\\..\\b", 260); P("fullpath ends=%s", r ? strrchr(r, '\\') : "-"); P("fullpath small=%d", p__fullpath(b, "abcdefgh", 4) != NULL); }
    { struct tm t = {0}, *g; __time32_t x; time_t big; errno = 0;
      t.tm_year = 104; t.tm_mon = 1; t.tm_mday = 30; t.tm_hour = 25; x = _mktime32(&t); P("mktime32 norm=%ld -> %d-%d-%d %d wday=%d yday=%d", (long)x, t.tm_year, t.tm_mon, t.tm_mday, t.tm_hour, t.tm_wday, t.tm_yday);
      memset(&t, 0, sizeof(t)); t.tm_year = 69; t.tm_mday = 1; P("mktime before 1970=%ld", (long)_mktime32(&t));
      memset(&t, 0, sizeof(t)); t.tm_year = 140; t.tm_mday = 1; P("mktime32 2040=%ld", (long)_mktime32(&t));
      x = -1; g = _localtime32(&x); P("localtime32(-1)=%d", g != NULL); x = 0; g = _gmtime32(&x); P("asctime=%.24s", asctime(g));
      g->tm_year = 104; strftime(b, sizeof(b), "%Y/%m/%d %H:%M:%S %a %b %p %x %X %c %j %%", g); P("strftime %s", b);
      strftime(b, sizeof(b), "%#d %#m %#c", g); P("strftime# %s", b);
      p_setlocale(LC_ALL, "Japanese_Japan.932"); strftime(b, sizeof(b), "%x|%X|%A|%B|%p|%c", g); printf("strftime ja:"); for (i = 0; b[i]; i++) if ((BYTE)b[i] < 128) putchar(b[i]); else printf("<%02x>", (BYTE)b[i]); printf("\n");
      big = 0; P("time64 ok=%d", time(&big) > 0); }
    return 0;
}
