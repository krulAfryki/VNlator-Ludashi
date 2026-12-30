#include "w2.h"
#include <stdlib.h>
#include <math.h>
/* msvcrt number formatting and parsing corner cases (script engines, save files). */
int __cdecl _snprintf(char *, size_t, const char *, ...);
int main(void)
{
    static const double d[] = { 0.0, -0.0, 1.5, 2.5, -2.5, 0.125, 1e-10, 123456789.0, 1e21, 100.0 / 3 }; static const char *s[] = { "1.5e3", " \t-7.25abc", "0x1A", "1d5", "inf", "nan", ".5", "5.", "1e999", "-", "017", "+42", "4294967296", "-2147483649", "99999999999" };
    char b[600]; int i, n, a, c; float f; char w[32];
    HMODULE m = GetModuleHandleA("msvcrt.dll"); int (__cdecl *pf)(char *, const char *, ...) = (void *)GetProcAddress(m, "sprintf"); double (__cdecl *ps)(const char *, char **) = (void *)GetProcAddress(m, "strtod"); int (__cdecl *sc)(const char *, const char *, ...) = (void *)GetProcAddress(m, "sscanf");
    for (i = 0; i < 10; i++) { pf(b, "%f|%.0f|%.2f|%e|%g|%10.3f|%-8.1f|%+d|%.3g", d[i], d[i], d[i], d[i], d[i], d[i], d[i], (int)i, d[i]); P("%s", b); }
    pf(b, "%5s|%-5s|%.2s|%05d|%x|%X|%#x|%#o|%c|%%|%*d|%.*s|%p|%5.3d|%hd|%I64d|%lld|%ls|%S|%z", "ab", "cd", "efg", -42, 255, 255, 255, 8, 'Q', 6, 7, 2, "xyz", (void *)0x1234, 7, 70000, 1234567890123LL, -1LL, L"wide", L"big"); P("%s", b);
    pf(b, "%s|%.3s|%f|%f|%f", (char *)0, (char *)0, HUGE_VAL, -HUGE_VAL, sqrt(-1.0)); P("%s", b);
    for (i = 0; i < 15; i++) { char *e; double v = ps(s[i], &e); P("[%s] strtod=%g used=%d atoi=%d atol=%ld strtol=%ld strtoul=%lu auto=%ld", s[i], v, (int)(e - s[i]), atoi(s[i]), atol(s[i]), strtol(s[i], NULL, 10), strtoul(s[i], NULL, 10), strtol(s[i], NULL, 0)); }
    a = c = -1; f = 0; n = sc("12 3.5 abc", "%d %f %s", &a, &f, w); P("scan %d: %d %g %s", n, a, f, w);
    n = sc("key = value;", "%[^= ] = %[^;]", b, w); P("set %d: [%s][%s]", n, b, w);
    a = -1; n = sc("", "%d", &a); P("empty %d %d", n, a); n = sc("abc", "%d", &a); P("nomatch %d %d", n, a); a = c = -1; n = sc("123456", "%3d%n%d", &a, &c, &i); P("width %d %d %d %d", n, a, c, i);
    memset(b, '#', 10); n = _snprintf(b, 4, "abcdef"); P("snprintf n=%d b4=%c", n, b[4]); memset(b, '#', 10); n = _snprintf(b, 6, "abcdef"); P("exact n=%d term=%d", n, b[6] == '#');
    { char t[] = "a,,b;c", *q; for (q = strtok(t, ",;"); q; q = strtok(NULL, ",;")) printf("<%s>", q); P(""); }
    srand(1); printf("rand:"); for (i = 0; i < 8; i++) printf(" %d", rand()); P("");
    { int v[] = { 5, 1, 4, 1, 3 }; char x[16]; _itoa(-255, x, 16); printf("itoa16 %s", x); _itoa(-255, x, 10); P(" itoa10 %s bsearch-ready %d", x, v[0]); }
    return 0;
}
