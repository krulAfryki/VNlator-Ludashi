#include "w2.h"
#include <io.h>
#include <fcntl.h>
#include <errno.h>
#include <sys/stat.h>
#include <share.h>
/* msvcrt file functions and file times: save data of older engines. */
static void dumpfile(const char *n) { FILE *f = fopen(n, "rb"); int c, i = 0; printf(" bytes:"); if (f) { while ((c = fgetc(f)) != EOF && i++ < 48) printf(" %02x", c); fclose(f); } printf("\n"); }
static void raw(const char *n, const char *s, int len) { FILE *f = fopen(n, "wb"); fwrite(s, 1, len, f); fclose(f); }

int main(void)
{
    static const char *modes[] = { "r", "r+", "w", "w+", "a", "a+", "rb", "wb", "ab+", "rt", "wt", "x", "wx", "r, ccs=UTF-8", "rbt", "q", "" };
    FILE *f; char b[64]; int i, c, fd; long h; struct _finddata_t d; struct _stat st; FILETIME ft, ft2; SYSTEMTIME s = {2004, 2, 0, 9, 3, 4, 5, 0}; WORD dd, tt; HANDLE hf;
    for (i = 0; i < 17; i++)
    {
        raw("w2c.txt", "abc\r\ndef", 8); errno = 0; f = fopen("w2c.txt", modes[i]);
        printf("mode [%s] ok=%d errno=%d", modes[i], f != NULL, f ? 0 : errno);
        if (f) { long p0 = ftell(f); size_t n = fread(b, 1, 16, f); printf(" tell=%ld read=%d", p0, (int)n); fseek(f, 0, SEEK_CUR); n = fwrite("Z\n", 1, 2, f); printf(" wrote=%d tell=%ld", (int)n, ftell(f)); fclose(f); dumpfile("w2c.txt"); } else printf("\n");
    }
    raw("w2c.txt", "l1\r\nl2\nl3\r\r\n\x1a" "tail", 17);
    f = fopen("w2c.txt", "r"); printf("text read:"); while ((c = fgetc(f)) != EOF) printf(" %02x", c); P(" eof=%d", feof(f) != 0);
    fseek(f, 0, SEEK_END); P("end tell=%ld", ftell(f));
    fseek(f, 0, SEEK_SET); fgets(b, sizeof(b), f); P("after line tell=%ld", ftell(f)); fclose(f);
    f = fopen("w2c.txt", "a+"); P("a+ opened size=%ld", (fseek(f, 0, SEEK_END), ftell(f))); fclose(f); dumpfile("w2c.txt");
    raw("w2c.txt", "0123456789", 10);
    f = fopen("w2c.txt", "r+"); fgetc(f); fputc('X', f); fflush(f); P("write after read without seek: tell=%ld", ftell(f)); fclose(f); dumpfile("w2c.txt");
    f = fopen("w2c.txt", "a+"); fseek(f, 0, SEEK_SET); fputc('Y', f); fclose(f); dumpfile("w2c.txt");
    f = _fsopen("w2c.txt", "rb", _SH_DENYWR); P("fsopen=%d second writer=%d", f != NULL, fopen("w2c.txt", "r+b") != NULL); fclose(f);
    errno = 0; fd = _open("w2c.txt", _O_RDONLY | _O_BINARY); P("open=%d len=%ld tell=%ld", fd >= 0, _filelength(fd), _tell(fd));
    errno = 0; c = _write(fd, "x", 1); P("write on readonly=%d errno=%d", c, errno); _close(fd);
    errno = 0; c = _close(fd); P("double close=%d errno=%d", c, errno);
    errno = 0; fd = _open("w2c.txt", _O_CREAT | _O_EXCL | _O_WRONLY, _S_IWRITE); P("excl existing=%d errno=%d", fd, errno);
    errno = 0; c = _access("w2c.txt", 0); P("access=%d %d %d", c, _access("w2c.txt", 2), _access("w2none", 0));
    P("access X=%d errno=%d", _access(".", 6), errno);
    c = _chmod("w2c.txt", _S_IREAD); P("chmod=%d access w=%d", c, _access("w2c.txt", 2)); errno = 0; P("remove readonly=%d errno=%d", remove("w2c.txt"), errno); _chmod("w2c.txt", _S_IREAD | _S_IWRITE);
    c = _stat("w2c.txt", &st); P("stat=%d mode=%x size=%ld nlink=%d dev>=0=%d", c, st.st_mode, (long)st.st_size, st.st_nlink, st.st_dev >= 0);
    P("stat trailing slash=%d dir=%d dirslash=%d root=%d", _stat("w2c.txt\\", &st), _stat(".", &st), _stat(".\\", &st), _stat("C:\\", &st));
    _mkdir("w2cd"); raw("w2cd\\b.txt", "1", 1); raw("w2cd\\a.txt", "1", 1); raw("w2cd\\\x95\\.sav", "1", 1);
    h = _findfirst("w2cd\\*", &d); printf("findfirst:"); if (h != -1) { do { printf(" %d/%x/%ld", (int)strlen(d.name), d.attrib & ~_A_ARCH, (long)d.size > 0 && !(d.attrib & _A_SUBDIR)); } while (!_findnext(h, &d)); printf(" errno=%d", errno); _findclose(h); } printf("\n");
    errno = 0; h = _findfirst("w2cd\\*.none", &d); P("findfirst none=%ld errno=%d", h, errno);
    P("rename onto existing=%d errno=%d", rename("w2cd\\a.txt", "w2cd\\b.txt"), errno);
    remove("w2cd\\a.txt"); remove("w2cd\\b.txt"); P("remove sjis=%d", remove("w2cd\\\x95\\.sav")); P("rmdir=%d", _rmdir("w2cd"));
    f = tmpfile(); P("tmpfile=%d", f != NULL); if (f) fclose(f);
    /* file times */
    SystemTimeToFileTime(&s, &ft);
    hf = CreateFileA("w2c.txt", GENERIC_WRITE, 0, NULL, OPEN_EXISTING, 0, NULL);
    P("setfiletime=%d", SetFileTime(hf, &ft, &ft, &ft)); CloseHandle(hf);
    hf = CreateFileA("w2c.txt", GENERIC_READ, 1, NULL, OPEN_EXISTING, 0, NULL); GetFileTime(hf, NULL, NULL, &ft2); CloseHandle(hf);
    P("write time exact=%d", !CompareFileTime(&ft, &ft2));
    _stat("w2c.txt", &st); P("stat mtime=%ld", (long)st.st_mtime);
    FileTimeToDosDateTime(&ft, &dd, &tt); P("dos=%04x %04x", dd, tt);
    ft.dwLowDateTime = 0; ft.dwHighDateTime = 0; SetLastError(0); c = FileTimeToDosDateTime(&ft, &dd, &tt); P("dos of 1601=%d err=%lu", c, GetLastError());
    ft.dwLowDateTime = ft.dwHighDateTime = 0xffffffff; hf = CreateFileA("w2c.txt", GENERIC_WRITE, 0, NULL, OPEN_EXISTING, 0, NULL); P("settime -1 (keep)=%d", SetFileTime(hf, NULL, &ft, &ft)); CloseHandle(hf);
    remove("w2c.txt");
    return 0;
}
