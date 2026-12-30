/*
 * What a game gets from each way of opening sound: the mix format, and for waveOut in several formats whether it
 * opens and how long half a second of sound takes to play.
 *   x86_64-w64-mingw32-gcc -O2 sound-formats.c -o sound-formats.exe -lwinmm -ldsound -lole32
 */
#define COBJMACROS
#include <initguid.h>
#include <windows.h>
#include <mmreg.h>
#include <mmsystem.h>
#include <mmdeviceapi.h>
#include <audioclient.h>
#include <stdio.h>
#include <stdlib.h>

static void wave(int rate, int channels, int bits, int tag) {
    WAVEFORMATEX f = {0};
    HWAVEOUT out;
    WAVEHDR h = {0};
    DWORD begin, took;
    MMRESULT r;
    f.wFormatTag = tag; f.nChannels = channels; f.nSamplesPerSec = rate; f.wBitsPerSample = bits;
    f.nBlockAlign = channels * bits / 8; f.nAvgBytesPerSec = rate * f.nBlockAlign;
    r = waveOutOpen(&out, WAVE_MAPPER, &f, 0, 0, CALLBACK_NULL);
    if (r) { printf("waveOut %6d Hz %d ch %2d bit%s: open failed %u\n", rate, channels, bits, tag == 3 ? " float" : "", r); return; }
    h.dwBufferLength = f.nAvgBytesPerSec / 2;
    h.lpData = calloc(1, h.dwBufferLength);
    waveOutPrepareHeader(out, &h, sizeof(h));
    begin = GetTickCount();
    waveOutWrite(out, &h, sizeof(h));
    while (!(h.dwFlags & WHDR_DONE) && GetTickCount() - begin < 6000) Sleep(5);
    took = GetTickCount() - begin;
    printf("waveOut %6d Hz %d ch %2d bit%s: 500 ms of sound took %lu ms%s\n", rate, channels, bits,
           tag == 3 ? " float" : "", took, h.dwFlags & WHDR_DONE ? "" : " (not finished)");
    waveOutReset(out);
    waveOutUnprepareHeader(out, &h, sizeof(h));
    waveOutClose(out);
}

int main(int argc, char **argv) {
    IMMDeviceEnumerator *devices;
    IMMDevice *device;
    IAudioClient *client;
    WAVEFORMATEX *mix;
    setvbuf(stdout, NULL, _IONBF, 0);
    CoInitialize(NULL);
    if (SUCCEEDED(CoCreateInstance(&CLSID_MMDeviceEnumerator, NULL, CLSCTX_ALL, &IID_IMMDeviceEnumerator, (void **)&devices))
            && SUCCEEDED(IMMDeviceEnumerator_GetDefaultAudioEndpoint(devices, eRender, eConsole, &device))
            && SUCCEEDED(IMMDevice_Activate(device, &IID_IAudioClient, CLSCTX_ALL, NULL, (void **)&client))
            && SUCCEEDED(IAudioClient_GetMixFormat(client, &mix)))
        printf("mix format: %lu Hz %u ch %u bit\n", mix->nSamplesPerSec, mix->nChannels, mix->wBitsPerSample);
    else
        printf("no sound device\n");
    wave(44100, 2, 16, 1);
    wave(48000, 2, 32, 3);
    if (argc > 1) return 0;
    wave(22050, 1, 8, 1);
    wave(22050, 1, 16, 1);
    wave(96000, 2, 16, 1);
    wave(48000, 6, 16, 1);
    wave(48000, 2, 24, 1);
    return 0;
}
