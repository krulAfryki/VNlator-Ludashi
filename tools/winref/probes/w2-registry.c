#include "w2.h"
/* Registry behaviour installers and engines rely on. Writes only under HKCU\Software\w2probe. */
static HKEY k;
static void q(const char *name, DWORD size)
{
    BYTE b[64]; DWORD t = 0xdead, n = size; LONG r;
    memset(b, '#', sizeof(b));
    r = RegQueryValueExA(k, name, NULL, &t, size == 0xffffffff ? NULL : b, size == 0xffffffff ? NULL : &n);
    printf("query %s size=%ld r=%ld type=%ld need=%ld data:", name ? name : "(default)", (long)size, r, (long)t, (long)n);
    for (int i = 0; i < 12; i++) printf(" %02x", b[i]);
    printf("\n");
}

int main(void)
{
    HKEY s; DWORD disp, n, t, v = 5, i; char b[64], cls[64]; DWORD subs, vals, maxsub, maxname, maxval; LONG r; WCHAR w[32];
    RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\w2probe\\zeta"); RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\w2probe\\Alpha\\deep"); RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\w2probe\\Alpha"); RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\w2probe\\beta"); RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\w2probe\\_x"); RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\w2probe");
    r = RegCreateKeyExA(HKEY_CURRENT_USER, "Software\\w2probe", 0, NULL, 0, KEY_ALL_ACCESS, NULL, &k, &disp); P("create r=%ld disp=%lu", r, disp);
    r = RegCreateKeyExA(HKEY_CURRENT_USER, "software\\W2PROBE", 0, NULL, 0, KEY_ALL_ACCESS, NULL, &s, &disp); P("create again r=%ld disp=%lu", r, disp); RegCloseKey(s);
    RegSetValueExA(k, "noterm", 0, REG_SZ, (BYTE *)"abc", 3); RegSetValueExA(k, "term", 0, REG_SZ, (BYTE *)"abc", 4); RegSetValueExA(k, "empty", 0, REG_SZ, (BYTE *)"", 0);
    RegSetValueExA(k, "jp", 0, REG_SZ, (BYTE *)"\x82\xa0\x95\\", 5); RegSetValueExA(k, "dw", 0, REG_DWORD, (BYTE *)&v, 4); RegSetValueExA(k, "ex", 0, REG_EXPAND_SZ, (BYTE *)"%windir%\\x", 11);
    RegSetValueExA(k, "multi", 0, REG_MULTI_SZ, (BYTE *)"a\0b\0", 5); RegSetValueExA(k, NULL, 0, REG_SZ, (BYTE *)"def", 4);
    q("noterm", 64); q("noterm", 3); q("noterm", 2); q("term", 64); q("term", 3); q("term", 0); q("term", 0xffffffff); q("empty", 64); q("jp", 64); q("jp", 4); q("dw", 2); q("missing", 64); q(NULL, 64); q("", 64); q("DW", 64);
    n = sizeof(w); r = RegQueryValueExW(k, L"jp", NULL, &t, (BYTE *)w, &n); P("wide jp r=%ld n=%lu %04x %04x", r, n, w[0], w[1]);
    n = sizeof(b); r = RegQueryValueA(k, NULL, b, (LONG *)&n); P("RegQueryValue r=%ld n=%lu %s", r, n, r ? "" : b);
    for (i = 0; i < 2; i++) { memset(b, '#', 16); n = sizeof(b); r = RegGetValueA(k, NULL, i ? "noterm" : "ex", RRF_RT_REG_SZ, &t, b, &n); P("getvalue %lu r=%ld type=%lu n=%lu len=%d", i, r, t, n, r ? -1 : (int)strlen(b) > 3); }
    n = sizeof(b); r = RegGetValueA(k, NULL, "dw", RRF_RT_REG_SZ, &t, b, &n); P("getvalue wrong type r=%ld", r);
    for (i = 0; i < 12; i++) { char nm[64]; DWORD nl = sizeof(nm), dl = sizeof(b); r = RegEnumValueA(k, i, nm, &nl, NULL, &t, (BYTE *)b, &dl); if (r) { P("enum end r=%ld", r); break; } P("enum %lu [%s] type=%lu len=%lu", i, nm, t, dl); }
    { char nm[3]; DWORD nl = 3; r = RegEnumValueA(k, 0, nm, &nl, NULL, NULL, NULL, NULL); P("enum small name r=%ld", r); }
    RegCreateKeyA(k, "zeta", &s); RegCloseKey(s); RegCreateKeyA(k, "Alpha\\deep", &s); RegCloseKey(s); RegCreateKeyA(k, "beta", &s); RegCloseKey(s); RegCreateKeyA(k, "_x", &s); RegCloseKey(s);
    for (i = 0; i < 8; i++) { n = sizeof(b); r = RegEnumKeyExA(k, i, b, &n, NULL, NULL, NULL, NULL); if (r) { P("enumkey end r=%ld", r); break; } P("key %lu %s", i, b); }
    n = sizeof(cls); r = RegQueryInfoKeyA(k, cls, &n, NULL, &subs, &maxsub, NULL, &vals, &maxname, &maxval, NULL, NULL); P("info r=%ld subs=%lu maxsub=%lu vals=%lu maxname=%lu maxval=%lu", r, subs, maxsub, vals, maxname, maxval);
    P("delete nonleaf=%ld", RegDeleteKeyA(k, "Alpha")); P("delete value missing=%ld", RegDeleteValueA(k, "nothing")); P("open missing=%ld", RegOpenKeyExA(k, "nothing", 0, KEY_READ, &s));
    r = RegOpenKeyExA(k, "", 0, KEY_READ, &s); P("open empty=%ld same=%d", r, s == k); if (!r && s != k) RegCloseKey(s);
    r = RegOpenKeyExA(HKEY_CURRENT_USER, "Software\\w2probe", 0, KEY_READ, &s); P("write on read key=%ld", RegSetValueExA(s, "no", 0, REG_SZ, (BYTE *)"x", 2)); RegCloseKey(s);
    r = RegOpenKeyExA(HKEY_CURRENT_USER, "Software\\w2probe\\", 0, KEY_READ, &s); P("open trailing bs=%ld", r); if (!r) RegCloseKey(s);
    r = RegOpenKeyExA(HKEY_CURRENT_USER, "\\Software", 0, KEY_READ, &s); P("open leading bs=%ld", r); if (!r) RegCloseKey(s);
    r = RegOpenKeyExA(HKEY_LOCAL_MACHINE, "SOFTWARE", 0, KEY_ALL_ACCESS, &s); P("open hklm all access=%ld", r); if (!r) RegCloseKey(s);
    r = RegOpenKeyExA((HKEY)0x1234, "x", 0, KEY_READ, &s); P("bad handle=%ld", r);
    P("close bad=%ld", RegCloseKey((HKEY)0x1234));
    RegDeleteKeyA(k, "zeta"); RegDeleteKeyA(k, "Alpha\\deep"); RegDeleteKeyA(k, "Alpha"); RegDeleteKeyA(k, "beta"); RegDeleteKeyA(k, "_x");
    RegCloseKey(k); P("cleanup=%ld", RegDeleteKeyA(HKEY_CURRENT_USER, "Software\\w2probe"));
    return 0;
}
