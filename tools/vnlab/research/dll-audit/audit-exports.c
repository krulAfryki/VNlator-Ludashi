/* audit-exports.exe: LoadLibraryA + GetProcAddress for "dll:Export" pairs.
 * usage: audit-exports.exe xaudio2_7.dll:XAudio2Create xinput1_3.dll:XInputGetState ...
 * Build: i686-w64-mingw32-gcc -O1 -o audit-exports.exe audit-exports.c */
#include <windows.h>
#include <stdio.h>
#include <string.h>

int main(int argc, char **argv) {
    int i;
    for (i = 1; i < argc; i++) {
        char buf[512], *colon;
        HMODULE h;
        strncpy(buf, argv[i], sizeof buf - 1); buf[sizeof buf - 1] = 0;
        colon = strchr(buf, ':');
        if (!colon) { printf("BAD %s\n", argv[i]); continue; }
        *colon = 0;
        h = LoadLibraryA(buf);
        if (!h) { printf("EXPORT NOLIB %-40s err=%lu\n", argv[i], GetLastError()); continue; }
        printf("EXPORT %-4s %s\n", GetProcAddress(h, colon + 1) ? "OK" : "MISS", argv[i]);
    }
    return 0;
}
