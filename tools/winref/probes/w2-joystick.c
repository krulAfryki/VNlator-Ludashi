#include "w2.h"
#include <mmsystem.h>
/* winmm joystick and XInput with no controller: engines poll these every frame. */
int main(void)
{
    JOYCAPSA c; JOYINFO ji; JOYINFOEX ex = { sizeof(ex), JOY_RETURNALL }; UINT i, a, b2; DWORD t0; HMODULE m;
    static const UINT ids[] = { 0, 1, 15, 16, 100, (UINT)-1 };
    P("numdevs=%u", joyGetNumDevs());
    for (i = 0; i < 6; i++)
    {
        memset(&c, 0, sizeof(c));
        a = joyGetDevCapsA(ids[i], &c, sizeof(c)); b2 = joyGetPos(ids[i], &ji);
        P("id=%d caps=%u pos=%u posex=%u", (int)ids[i], a, b2, joyGetPosEx(ids[i], &ex));
    }
    ex.dwSize = 4; P("posex bad size=%u", joyGetPosEx(0, &ex)); P("pos null=%u", joyGetPos(0, NULL));
    P("threshold set=%u", joySetThreshold(0, 100)); P("capture=%u", joySetCapture(GetDesktopWindow(), 0, 0, FALSE)); P("release=%u", joyReleaseCapture(0));
    ex.dwSize = sizeof(ex); t0 = GetTickCount(); for (i = 0; i < 200; i++) joyGetPosEx(0, &ex); P("200 polls under 500 ms=%d", GetTickCount() - t0 < 500);
    m = LoadLibraryA("xinput1_3.dll"); if (!m) m = LoadLibraryA("xinput1_4.dll"); if (!m) m = LoadLibraryA("xinput9_1_0.dll");
    if (m)
    {
        DWORD (WINAPI *gs)(DWORD, void *) = (void *)GetProcAddress(m, "XInputGetState"); DWORD (WINAPI *gc)(DWORD, DWORD, void *) = (void *)GetProcAddress(m, "XInputGetCapabilities"); BYTE b[64];
        for (i = 0; i < 5; i++) { a = gs(i, b); P("xinput %u state=%u caps=%lu", i, a, gc(i, 0, b)); }
    }
    else P("no xinput");
    return 0;
}
