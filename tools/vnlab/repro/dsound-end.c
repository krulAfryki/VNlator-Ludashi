// A sound effect restarted just as it ends must play again (wine-patches/dsound/0002).
// 200 rounds per way: a 100 ms buffer is started, restarted 80-119 ms later and timed until it stops.
//   i686-w64-mingw32-gcc -O1 -o dsound-end.exe dsound-end.c -ldsound -ldxguid
#include <windows.h>
#include <mmsystem.h>
#include <dsound.h>
#include <stdio.h>
#include <string.h>
static double now(void){static LARGE_INTEGER f;LARGE_INTEGER c;if(!f.QuadPart)QueryPerformanceFrequency(&f);QueryPerformanceCounter(&c);return c.QuadPart*1000.0/f.QuadPart;}
static DWORD status(IDirectSoundBuffer *b){DWORD s=0;IDirectSoundBuffer_GetStatus(b,&s);return s;}
int main(void){
    IDirectSound8 *ds; IDirectSoundBuffer *b; DSBUFFERDESC d={sizeof d}; WAVEFORMATEX w={1,1,48000,96000,2,16,0};
    HWND h=CreateWindowA("static","end",WS_OVERLAPPEDWINDOW|WS_VISIBLE,0,0,100,100,0,0,0,0); void *p; DWORD n;
    if(DirectSoundCreate8(0,&ds,0))return 1; IDirectSound8_SetCooperativeLevel(ds,h,DSSCL_PRIORITY);
    d.dwFlags=DSBCAPS_GLOBALFOCUS|DSBCAPS_GETCURRENTPOSITION2; d.dwBufferBytes=9600; d.lpwfxFormat=&w;
    if(IDirectSound8_CreateSoundBuffer(ds,&d,&b,0))return 1;
    IDirectSoundBuffer_Lock(b,0,9600,&p,&n,0,0,0); memset(p,0,n); IDirectSoundBuffer_Unlock(b,p,n,0,0);
    // Ways 2 and 3 cannot reach 0: a call that lands while the sound still runs rightly continues it.
    static const char *ways[]={"SetCurrentPosition(0)+Play","Stop+SetCurrentPosition(0)+Play","Play alone","Stop+Play"};
    for(int way=0;way<4;way++){ int lost=0;
        for(int i=0;i<200;i++){
            IDirectSoundBuffer_Stop(b); IDirectSoundBuffer_SetCurrentPosition(b,0); Sleep(15); IDirectSoundBuffer_Play(b,0,0,0);
            Sleep(80+i%40);
            if(way==1||way==3) IDirectSoundBuffer_Stop(b);
            if(way<2) IDirectSoundBuffer_SetCurrentPosition(b,0);
            double t=now(); IDirectSoundBuffer_Play(b,0,0,0); while(status(b)&DSBSTATUS_PLAYING)Sleep(1); if(now()-t<60)lost++; }
        printf("%-34s stopped within 60 ms %d of 200\n",ways[way],lost); }
    return 0; }
