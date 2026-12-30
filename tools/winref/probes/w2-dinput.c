#define DIRECTINPUT_VERSION 0x0800
#define COBJMACROS
#define INITGUID
#include "w2.h"
#include <dinput.h>
/* DirectInput without game controllers: keyboard and mouse devices as engines use them. */
static HWND w;
static BOOL CALLBACK count(const DIDEVICEINSTANCEA *d, void *n) { ++*(int *)n; return DIENUM_CONTINUE; }
static BOOL CALLBACK objs(const DIDEVICEOBJECTINSTANCEA *o, void *n)
{
    int *c = n;
    if (*c < 6) P("  obj ofs=%lu type=%08lx name_len=%d", o->dwOfs, o->dwType, (int)strlen(o->tszName));
    ++*c; return DIENUM_CONTINUE;
}
static DIOBJECTDATAFORMAT kof[256]; static DIDATAFORMAT kf;
static DIOBJECTDATAFORMAT mof[7]; static DIDATAFORMAT mf;

static void device(IDirectInput8A *di, const GUID *guid, const char *label, DIDATAFORMAT *fmt, DWORD size)
{
    IDirectInputDevice8A *dev; DIDEVCAPS caps = { sizeof(caps) }; BYTE st[512]; DIDEVICEOBJECTDATA od[8]; DWORD n = 8; HRESULT hr; int c = 0; DIPROPDWORD pd = { { sizeof(pd), sizeof(DIPROPHEADER), 0, DIPH_DEVICE }, 16 };
    hr = IDirectInput8_CreateDevice(di, guid, &dev, NULL); P("%s create=%08lx", label, hr); if (FAILED(hr)) return;
    hr = IDirectInputDevice8_GetCapabilities(dev, &caps); P(" caps=%08lx type=%08lx axes=%lu buttons=%lu povs=%lu flags=%lx", hr, caps.dwDevType, caps.dwAxes, caps.dwButtons, caps.dwPOVs, caps.dwFlags);
    P(" state before format=%08lx", IDirectInputDevice8_GetDeviceState(dev, size, st));
    P(" acquire before format=%08lx", IDirectInputDevice8_Acquire(dev));
    P(" format=%08lx", IDirectInputDevice8_SetDataFormat(dev, fmt));
    P(" coop null fg=%08lx", IDirectInputDevice8_SetCooperativeLevel(dev, NULL, DISCL_FOREGROUND | DISCL_NONEXCLUSIVE));
    P(" coop null bg=%08lx", IDirectInputDevice8_SetCooperativeLevel(dev, NULL, DISCL_BACKGROUND | DISCL_NONEXCLUSIVE));
    P(" coop bg excl=%08lx", IDirectInputDevice8_SetCooperativeLevel(dev, w, DISCL_BACKGROUND | DISCL_EXCLUSIVE));
    P(" coop=%08lx", IDirectInputDevice8_SetCooperativeLevel(dev, w, DISCL_FOREGROUND | DISCL_NONEXCLUSIVE));
    P(" buffer=%08lx", IDirectInputDevice8_SetProperty(dev, DIPROP_BUFFERSIZE, &pd.diph));
    P(" state unacquired=%08lx", IDirectInputDevice8_GetDeviceState(dev, size, st));
    P(" data unacquired=%08lx", IDirectInputDevice8_GetDeviceData(dev, sizeof(od[0]), od, &n, 0));
    P(" acquire=%08lx", IDirectInputDevice8_Acquire(dev));
    P(" again=%08lx", IDirectInputDevice8_Acquire(dev));
    memset(st, 0xaa, sizeof(st)); hr = IDirectInputDevice8_GetDeviceState(dev, size, st); P(" state=%08lx first=%02x", hr, st[0]);
    P(" state wrong size=%08lx", IDirectInputDevice8_GetDeviceState(dev, size - 1, st));
    n = 8; hr = IDirectInputDevice8_GetDeviceData(dev, sizeof(od[0]), od, &n, 0); P(" data=%08lx n=%lu", hr, n);
    P(" poll=%08lx", IDirectInputDevice8_Poll(dev));
    P(" format while acquired=%08lx", IDirectInputDevice8_SetDataFormat(dev, fmt));
    ShowWindow(w, SW_MINIMIZE); pump(200);
    P(" after minimize state=%08lx", IDirectInputDevice8_GetDeviceState(dev, size, st));
    P(" acquire=%08lx", IDirectInputDevice8_Acquire(dev));
    ShowWindow(w, SW_RESTORE); SetForegroundWindow(w); pump(200);
    hr = IDirectInputDevice8_GetDeviceState(dev, size, st); P(" after restore state=%08lx", hr); P(" acquire=%08lx", IDirectInputDevice8_Acquire(dev));
    P(" unacquire=%08lx", IDirectInputDevice8_Unacquire(dev));
    P(" again=%08lx", IDirectInputDevice8_Unacquire(dev));
    hr = IDirectInputDevice8_EnumObjects(dev, objs, &c, DIDFT_ALL); P(" enumobjects=%08lx count=%d", hr, c);
    IDirectInputDevice8_Release(dev);
}

int main(void)
{
    IDirectInput8A *di = NULL; int i, n; HRESULT hr; HMODULE m = LoadLibraryA("dinput8.dll");
    HRESULT (WINAPI *create)(HINSTANCE, DWORD, REFIID, void **, IUnknown *) = (void *)GetProcAddress(m, "DirectInput8Create");
    w = mkwin("w2di", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 20, 20, 300, 200, NULL); SetForegroundWindow(w); pump(300);
    hr = create(GetModuleHandleA(NULL), 0x800, &IID_IDirectInput8A, (void **)&di, NULL); P("create=%08lx", hr); if (FAILED(hr)) return 0;
    P("create version 0x700=%08lx", create(GetModuleHandleA(NULL), 0x700, &IID_IDirectInput8A, (void **)&di, NULL));
    create(GetModuleHandleA(NULL), 0x800, &IID_IDirectInput8A, (void **)&di, NULL);
    for (i = 0; i <= 4; i++) { n = 0; hr = IDirectInput8_EnumDevices(di, i, count, &n, DIEDFL_ATTACHEDONLY); P("enum class %d hr=%08lx n>0=%d", i, hr, n > 0); if (i == DI8DEVCLASS_GAMECTRL) P(" gamectrl n=%d", n); }
    for (i = 0; i < 256; i++) { kof[i].pguid = &GUID_Key; kof[i].dwOfs = i; kof[i].dwType = DIDFT_BUTTON | DIDFT_MAKEINSTANCE(i) | DIDFT_OPTIONAL; }
    kf.dwSize = sizeof(kf); kf.dwObjSize = sizeof(kof[0]); kf.dwFlags = DIDF_RELAXIS; kf.dwDataSize = 256; kf.dwNumObjs = 256; kf.rgodf = kof;
    for (i = 0; i < 3; i++) { static const GUID *ax[] = { &GUID_XAxis, &GUID_YAxis, &GUID_ZAxis }; mof[i].pguid = ax[i]; mof[i].dwOfs = i * 4; mof[i].dwType = DIDFT_AXIS | DIDFT_ANYINSTANCE; }
    for (i = 0; i < 4; i++) { mof[3 + i].dwOfs = 12 + i; mof[3 + i].dwType = DIDFT_BUTTON | DIDFT_ANYINSTANCE | (i > 1 ? DIDFT_OPTIONAL : 0); }
    mf.dwSize = sizeof(mf); mf.dwObjSize = sizeof(mof[0]); mf.dwFlags = DIDF_RELAXIS; mf.dwDataSize = 16; mf.dwNumObjs = 7; mf.rgodf = mof;
    device(di, &GUID_SysKeyboard, "keyboard", &kf, 256);
    device(di, &GUID_SysMouse, "mouse", &mf, 16);
    { IDirectInputDevice8A *d; P("create unknown=%08lx", IDirectInput8_CreateDevice(di, &IID_IUnknown, &d, NULL)); P("status unknown=%08lx", IDirectInput8_GetDeviceStatus(di, &IID_IUnknown)); P("status keyboard=%08lx", IDirectInput8_GetDeviceStatus(di, &GUID_SysKeyboard)); }
    return 0;
}
