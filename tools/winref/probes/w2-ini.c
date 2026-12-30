#include "w2.h"
/* GetPrivateProfile*: engine config files, often Shift-JIS with backslash trail bytes, sometimes odd. */
static void dump(const char *p, int n) { for (int i = 0; i < n; i++) { BYTE c = p[i]; if (c >= 32 && c < 127) putchar(c); else printf("<%02x>", c); } }
static char path[MAX_PATH];
static void put(const char *name, const void *data, size_t n) { FILE *f; GetFullPathNameA(name, MAX_PATH, path, NULL); f = fopen(path, "wb"); fwrite(data, 1, n, f); fclose(f); }
#define PUT(n, s) put(n, s, sizeof(s) - 1)
static void get(const char *sec, const char *key, const char *def, int size)
{
    char buf[512]; DWORD r;
    memset(buf, '#', sizeof(buf)); SetLastError(0xdead);
    r = GetPrivateProfileStringA(sec, key, def, buf, size, path);
    printf("get [%s] %s size=%d r=%lu err=%lu: ", sec ? sec : "(null)", key ? key : "(null)", size, r, GetLastError());
    dump(buf, size && r + 2 < (DWORD)size ? r + 2 : size < 24 ? size : r + 2); printf("\n");
}
static void show(void)
{
    FILE *f = fopen(path, "rb"); char buf[1024]; int n = f ? fread(buf, 1, sizeof(buf), f) : -1;
    if (f) fclose(f);
    printf(" file(%d): ", n); dump(buf, n); printf("\n");
}

int main(void)
{
    static const char *keys[] = { "plain", "spaces", "quoted", "squoted", "halfquote", "empty", "noeq", "sjis", "\x95\\\x8e\xa6", "dup", "semi", "hash", "eq", "num", "neg", "hex", "junk", "huge", "tab", "trail" };
    char b[1024]; int i; BOOL r;
    PUT("w2a.ini", "; comment\r\n  [ Main ]  \r\n plain = value \r\nspaces=   a  b   \r\nquoted=\" q \"\r\nsquoted=' s '\r\nhalfquote=\"abc\r\nempty=\r\nnoeq\r\n"
        "sjis=\x95\\\x8e\xa6\x94\\\r\n\x95\\\x8e\xa6=ok\r\ndup=1\r\ndup=2\r\nsemi=a;b ;c\r\nhash=#x\r\neq=a=b=c\r\nnum=42abc\r\nneg=-5\r\nhex=0x1F\r\njunk=abc\r\nhuge=99999999999\r\ntab=\tx\t\r\ntrail=x\x81\r\n"
        "[other]\r\nk=v\r\n[Main]\r\nlate=1\r\n;[hidden]\r\n;z=1\r\n[empty]\r\n[ \x90\xdd\x92\xe8 ]\r\nj=1\r\n");
    for (i = 0; i < (int)(sizeof(keys) / sizeof(keys[0])); i++) get("Main", keys[i], "def", 64);
    get("main", "PLAIN", "def", 64); get(" Main ", "plain", "def", 64); get("Main", " plain ", "def", 64); get("Main", "late", "def", 64);
    get("Main", "missing", "d  ", 64); get("Main", "missing", NULL, 64); get("Main", "missing", "\"q\"", 64);
    get("Main", "plain", "def", 3); get("Main", "plain", "def", 5); get("Main", "plain", "def", 6); get("Main", "plain", "def", 1); get("Main", "plain", "def", 0);
    get("Main", "sjis", "def", 4); get("\x90\xdd\x92\xe8", "j", "def", 16);
    get(NULL, "x", "def", 200); get("Main", NULL, "def", 300); get("Main", NULL, "def", 10); get("nosection", NULL, "def", 16);
    for (i = 0; i < 6; i++) { static const char *k[] = { "num", "neg", "hex", "junk", "huge", "empty" }; P("int %s=%d", k[i], GetPrivateProfileIntA("Main", k[i], 7, path)); }
    memset(b, '#', sizeof(b)); i = GetPrivateProfileSectionA("other", b, sizeof(b), path); printf("section r=%d ", i); dump(b, i + 2); printf("\n");
    i = GetPrivateProfileSectionA("Main", b, 20, path); printf("section small r=%d ", i); dump(b, 20); printf("\n");
    i = GetPrivateProfileSectionNamesA(b, sizeof(b), path); printf("names r=%d ", i); dump(b, i + 2); printf("\n");
    get("Main", "plain", "def", 64);
    PUT("w2b.ini", "[s]\nk=lf\nk2=v2"); get("s", "k", "d", 32); get("s", "k2", "d", 32);
    r = WritePrivateProfileStringA("s", "new", "1", path); P("write=%d", r); WritePrivateProfileStringA(NULL, NULL, NULL, path); show();
    WritePrivateProfileStringA("s", "k", "\x95\\ x  ", path); show();
    WritePrivateProfileStringA("s", "k", NULL, path); show();
    WritePrivateProfileStringA("t", " sp ", " v ", path); show();
    WritePrivateProfileStringA("s", NULL, NULL, path); show();
    GetFullPathNameA("w2new.ini", MAX_PATH, path, NULL); DeleteFileA(path);
    P("write new=%d", WritePrivateProfileStringA("a", "b", "\x82\xa0", path)); show();
    WritePrivateProfileSectionA("a", "x=1\0y=2\0", path); show();
    GetFullPathNameA("w2none\\z.ini", MAX_PATH, path, NULL); SetLastError(0); r = WritePrivateProfileStringA("a", "b", "c", path); P("write into missing dir=%d err=%lu", r, GetLastError());
    get("a", "b", "nofile", 16);
    PUT("w2u.ini", "\xff\xfe[\0s\0]\0\r\0\n\0k\0=\0B\x30" "\r\0\n\0"); get("s", "k", "d", 32);
    WritePrivateProfileStringA("s", "k2", "\x82\xa2", path); show();
    PUT("w2u8.ini", "\xef\xbb\xbf[s]\r\nk=v\r\n[t]\r\nk=w\r\n"); get("s", "k", "d", 32); get("t", "k", "d", 32);
    PUT("w2n.ini", "k=nosec\r\n[s]\r\nk=v\0hidden=1\r\nafter=2\r\n"); get("", "k", "d", 32); get("s", "k", "d", 32); get("s", "after", "d", 32);
    PUT("w2z.ini", "[s]\r\nk=v\r\n\x1a\r\nafter=2\r\n"); get("s", "after", "d", 32);
    /* A relative name means the Windows directory, not the current one. */
    put("w2rel.ini", "[s]\r\nk=cwd\r\n", 12); strcpy(path, "w2rel.ini"); get("s", "k", "windowsdir", 32);
    strcpy(path, ".\\w2rel.ini"); get("s", "k", "d", 32);
    P("profile win.ini missing=%lu", GetProfileStringA("w2none", "k", "dd", b, 32));
    return 0;
}
