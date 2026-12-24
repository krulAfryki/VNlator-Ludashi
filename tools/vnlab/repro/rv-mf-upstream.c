/* Two upstream fixes: an asynchronous write to a memory/stream byte stream (mfplat/0003), and
 * a relative timer on a presentation clock without a time source (mf/0004). Both crash without them.
 * i686-w64-mingw32-gcc -O2 rv-mf-upstream.c -o rv-mf.exe -lmf -lmfplat -lmfuuid -lole32 -luuid */
#define COBJMACROS
#include <windows.h>
#include <stdio.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mferror.h>

static HANDLE done;
static IMFByteStream *stream;
static HRESULT write_hr;
static ULONG written;

static HRESULT WINAPI cb_QueryInterface(IMFAsyncCallback *iface, REFIID riid, void **out)
{
    *out = iface;
    return S_OK;
}
static ULONG WINAPI cb_AddRef(IMFAsyncCallback *iface) { return 2; }
static ULONG WINAPI cb_Release(IMFAsyncCallback *iface) { return 1; }
static HRESULT WINAPI cb_GetParameters(IMFAsyncCallback *iface, DWORD *flags, DWORD *queue) { return E_NOTIMPL; }
static HRESULT WINAPI cb_Invoke(IMFAsyncCallback *iface, IMFAsyncResult *result)
{
    write_hr = IMFByteStream_EndWrite(stream, result, &written);
    SetEvent(done);
    return S_OK;
}
static IMFAsyncCallbackVtbl cb_vtbl = {cb_QueryInterface, cb_AddRef, cb_Release, cb_GetParameters, cb_Invoke};
static IMFAsyncCallback cb = {&cb_vtbl};

int main(void)
{
    static const BYTE data[1000] = {1, 2, 3};
    IMFPresentationClock *clock;
    IMFTimer *timer;
    IStream *base;
    IUnknown *cancel;
    HRESULT hr;

    setvbuf(stdout, NULL, _IONBF, 0);
    CoInitialize(NULL);
    MFStartup(MF_VERSION, MFSTARTUP_FULL);
    done = CreateEventW(NULL, FALSE, FALSE, NULL);

    CreateStreamOnHGlobal(NULL, TRUE, &base);
    ((HRESULT (WINAPI *)(IStream *, IMFByteStream **))GetProcAddress(GetModuleHandleW(L"mfplat.dll"),
            "MFCreateMFByteStreamOnStream"))(base, &stream);
    hr = IMFByteStream_BeginWrite(stream, data, sizeof(data), &cb, NULL);
    printf("BeginWrite %#lx\n", hr);
    if (FAILED(hr) || WaitForSingleObject(done, 5000)) { printf("FAIL: write did not finish\n"); return 1; }
    printf("EndWrite %#lx, %lu bytes\n", write_hr, written);
    if (write_hr != S_OK || written != sizeof(data)) { printf("FAIL: write\n"); return 1; }

    MFCreatePresentationClock(&clock);
    IMFPresentationClock_QueryInterface(clock, &IID_IMFTimer, (void **)&timer);
    hr = IMFTimer_SetTimer(timer, MFTIMER_RELATIVE, 100000, &cb, NULL, &cancel);
    printf("SetTimer %#lx\n", hr);
    if (hr != MF_E_CLOCK_NO_TIME_SOURCE) { printf("FAIL: timer\n"); return 1; }
    printf("PASS\n");
    return 0;
}
