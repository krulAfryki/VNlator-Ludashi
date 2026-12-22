// CD audio through MCI, for wine-patches/mcicda/0001 (disc: cdda-disc.py). Prints each command's
// result and every MM_MCINOTIFY; ends with a BGM loop restarted from the notification.
//   i686-w64-mingw32-gcc -O1 -o cdda-test.exe cdda-test.c -lwinmm
#include <windows.h>
#include <mmsystem.h>
#include <stdio.h>
static HWND hw; static int notes,loops; static DWORD t0;
static LRESULT CALLBACK wp(HWND h,UINT m,WPARAM w,LPARAM l){ if(m==MM_MCINOTIFY){printf("  [MM_MCINOTIFY %u at %lu ms]\n",(unsigned)w,GetTickCount()-t0);notes++;if(loops>0&&w==MCI_NOTIFY_SUCCESSFUL){loops--;t0=GetTickCount();mciSendStringA("play cd from 2 to 3 notify",0,0,h);}return 0;} return DefWindowProcA(h,m,w,l);}
static void mci(const char *c){char r[128]="",m[128]="";MCIERROR e=mciSendStringA(c,r,sizeof r,hw);if(e)mciGetErrorStringA(e,m,sizeof m);printf("%-42s -> %lu '%s' %s\n",c,e,r,m);}
static void pump(DWORD ms){DWORD s=GetTickCount();MSG m;while(GetTickCount()-s<ms){while(PeekMessageA(&m,0,0,0,PM_REMOVE))DispatchMessageA(&m);Sleep(10);}}
int main(void){
    WNDCLASSA wc={0};wc.lpfnWndProc=wp;wc.lpszClassName="t";RegisterClassA(&wc);hw=CreateWindowA("t","t",0,0,0,0,0,0,0,0,0);
    printf("GetDriveType(E:)=%u auxGetNumDevs=%u\n",GetDriveTypeA("E:\\"),auxGetNumDevs());
    mci("open cdaudio alias cd wait"); mci("status cd media present"); mci("status cd number of tracks"); mci("status cd mode");
    mci("status cd type track 1"); mci("status cd type track 2"); mci("info cd identity");
    mci("set cd time format tmsf"); mci("status cd length"); mci("status cd length track 2"); mci("status cd position track 3");
    mci("set cd time format milliseconds"); mci("status cd length track 4"); mci("status cd position track 2"); mci("set cd time format msf"); mci("status cd position track 2");
    mci("set cd time format tmsf");
    t0=GetTickCount(); mci("play cd from 2 to 3 notify"); pump(1200); mci("status cd mode"); mci("status cd position"); mci("status cd current track");
    mci("pause cd"); mci("status cd mode"); mci("status cd position"); pump(500); mci("status cd position"); mci("resume cd"); pump(3000); mci("status cd mode"); mci("status cd position"); printf("notifications so far %d\n",notes);
    t0=GetTickCount(); mci("play cd from 3 notify"); pump(500); mci("stop cd"); pump(200);
    t0=GetTickCount(); mci("play cd from 2 to 3 wait"); printf("wait took %lu ms\n",GetTickCount()-t0);
    mci("seek cd to 4"); mci("status cd position"); mci("status cd current track");
    t0=GetTickCount(); mci("play cd notify"); pump(4200); mci("status cd mode");
    loops=2;t0=GetTickCount(); notes=0; mci("play cd from 2 to 3 notify"); pump(10500); printf("loop notifications %d\n",notes); mci("status cd mode");
    mci("close cd"); mci("open e: type cdaudio alias cd"); mci("status cd number of tracks");
    mci("close cd");
    return 0;
}
