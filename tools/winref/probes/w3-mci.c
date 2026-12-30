#include "w2.h"
#include <mmsystem.h>
/* mciSendString as old engines use it: error numbers, messages and states. */
static void m(const char *cmd)
{
    char out[128] = "", err[128] = ""; MCIERROR r = mciSendStringA(cmd, out, sizeof(out), 0);
    if (r) mciGetErrorStringA(r, err, sizeof(err));
    P("%s -> %lu [%s]", cmd, (unsigned long)r, out);
}
int main(void)
{
    HANDLE f; DWORD n; int i; short s[4410];
    struct { char r[4]; DWORD sz; char w[8]; DWORD fs; WORD tag, ch; DWORD rate, bps; WORD align, bits; char d[4]; DWORD ds; } h = {"RIFF", 36 + sizeof(s), "WAVEfmt ", 16, 1, 1, 22050, 44100, 2, 16, "data", sizeof(s)};
    for (i = 0; i < 4410; i++) s[i] = (i & 31) * 100;
    f = CreateFileA("w3 tone.wav", GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL); WriteFile(f, &h, sizeof(h), &n, NULL); WriteFile(f, s, sizeof(s), &n, NULL); CloseHandle(f);
    m("open missing.wav alias z"); m("play z"); m("status z mode"); m("close z"); m("open \"w3 tone.wav\" type waveaudio alias t"); m("open \"w3 tone.wav\" alias t");
    m("status t mode"); m("status t length"); m("set t time format milliseconds"); m("status t length"); m("status t position"); m("status t ready");
    m("status t channels"); m("status t samplespersec"); m("seek t to 50"); m("status t position"); m("seek t to end"); m("status t position"); m("seek t to 100000");
    m("play t from 0 to 100 wait"); m("status t mode"); m("status t position"); m("pause t"); m("status t mode"); m("resume t"); m("stop t"); m("status t mode");
    m("play t from 150 to 20"); m("window t state show"); m("put t destination at 0 0 10 10"); m("where t destination"); m("capability t has video"); m("capability t device type");
    m("info t file"); m("status t bogus"); m("bogus t"); m("close t"); m("close t"); m("status t mode"); m("close all");
    m("sysinfo all quantity"); m("capability cdaudio can eject"); m("open w3nothing.mid"); m("open \"w3 tone.wav\""); m("status \"w3 tone.wav\" mode"); m("close \"w3 tone.wav\""); m("");
    DeleteFileA("w3 tone.wav");
    return 0;
}
