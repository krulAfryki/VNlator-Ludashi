/* waveOutGetPosition against the time since the start: Windows reports what was played, never more than
 * the time that passed. i686-w64-mingw32-gcc -O2 winmm-wavepos.c -o winmm-wavepos.exe -lwinmm */
#include <windows.h>
#include <mmsystem.h>
#include <stdio.h>

static LARGE_INTEGER freq, t0;
static double ms(void)
{
    LARGE_INTEGER t;
    QueryPerformanceCounter(&t);
    return (t.QuadPart - t0.QuadPart) * 1000.0 / freq.QuadPart;
}
static double pos(HWAVEOUT wo)
{
    MMTIME mt = { TIME_SAMPLES };
    waveOutGetPosition(wo, &mt, sizeof(mt));
    return mt.u.sample * 1000.0 / 44100;
}

int main(void)
{
    static short data[44100 * 2 * 2];
    WAVEFORMATEX fmt = { WAVE_FORMAT_PCM, 2, 44100, 44100 * 4, 4, 16, 0 };
    WAVEHDR hdr[20] = {{0}}, one = {0};
    double p, last = 0, maxd = -1e9, mind = 1e9, paused, a, b;
    HWAVEOUT wo;
    int i, back = 0, done[20] = {0};

    QueryPerformanceFrequency(&freq);
    if (waveOutOpen(&wo, WAVE_MAPPER, &fmt, 0, 0, 0)) return 1;

    /* one long buffer */
    one.lpData = (char *)data; one.dwBufferLength = sizeof(data);
    waveOutPrepareHeader(wo, &one, sizeof(one));
    QueryPerformanceCounter(&t0);
    waveOutWrite(wo, &one, sizeof(one));
    while (!(one.dwFlags & WHDR_DONE))
    {
        Sleep(10);
        p = pos(wo); a = ms();
        if (p < last) back++;
        last = p;
        if (a > 200 && a < 1800) { if (p - a > maxd) maxd = p - a; if (p - a < mind) mind = p - a; }
    }
    printf("long: position - time %.0f..%.0f ms, went back %d times, done at %.0f ms, end position %.1f ms (2000)\n",
           mind, maxd, back, ms(), pos(wo));

    /* pause and reset */
    waveOutReset(wo);
    printf("after reset: %.1f ms (0)\n", pos(wo));
    one.dwFlags &= ~WHDR_DONE;
    QueryPerformanceCounter(&t0);
    waveOutWrite(wo, &one, sizeof(one));
    Sleep(700);
    waveOutPause(wo); paused = ms();
    Sleep(100); a = pos(wo); Sleep(300); b = pos(wo);
    printf("paused after %.0f ms: position %.1f, 300 ms later %.1f\n", paused, a, b);
    waveOutRestart(wo);
    while (!(one.dwFlags & WHDR_DONE)) Sleep(10);
    printf("resumed, end position %.1f ms (2000)\n", pos(wo));

    /* 20 buffers of 100 ms: position when each is returned */
    waveOutReset(wo);
    for (i = 0; i < 20; i++)
    {
        hdr[i].lpData = (char *)data + i * 17640; hdr[i].dwBufferLength = 17640;
        waveOutPrepareHeader(wo, &hdr[i], sizeof(*hdr));
    }
    for (i = 0; i < 20; i++) waveOutWrite(wo, &hdr[i], sizeof(*hdr));
    maxd = -1e9; mind = 1e9;
    while (!done[19])
    {
        Sleep(5);
        for (i = 0; i < 20; i++)
            if (!done[i] && (hdr[i].dwFlags & WHDR_DONE))
            {
                done[i] = 1;
                p = pos(wo) - (i + 1) * 100.0;
                if (p > maxd) maxd = p;
                if (p < mind) mind = p;
            }
    }
    printf("returned buffers: position - buffer end %.0f..%.0f ms (>= 0 wanted), end %.1f\n", mind, maxd, pos(wo));
    waveOutClose(wo);
    return 0;
}
