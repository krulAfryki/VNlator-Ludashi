// Seek after end of stream with the source reader (games that loop a movie).
//   mfseek.exe file.wmv : every variant must print seek=0 after=10
//   i686-w64-mingw32-g++ -O1 -static mfseek.cpp -o mfseek.exe -lole32 -lmfplat -lmfreadwrite -lmfuuid -luuid
#include <initguid.h>
#include <windows.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <cstdio>
int main(int argc, char **argv)
{
    WCHAR file[MAX_PATH]; MultiByteToWideChar(CP_ACP, 0, argv[1], -1, file, MAX_PATH); CoInitializeEx(NULL, 0); MFStartup(MF_VERSION, 0);
    for (int variant = 0; variant < 4; ++variant) {   // 0 native types, 1 NV12, 2 RGB32 (video processor), 3 RGB32 + audio
        IMFAttributes *a; MFCreateAttributes(&a, 1); if (variant >= 2) a->SetUINT32(MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING, TRUE);
        IMFSourceReader *r; if (FAILED(MFCreateSourceReaderFromURL(file, a, &r))) return puts("create failed"), 1;
        HRESULT shr = S_OK; if (variant) { IMFMediaType *t; MFCreateMediaType(&t); t->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video); t->SetGUID(MF_MT_SUBTYPE, variant == 1 ? MFVideoFormat_NV12 : MFVideoFormat_RGB32);
            shr = r->SetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, NULL, t); }
        int n = 0; for (;;) { DWORD idx, fl = 0; LONGLONG ts; IMFSample *s = NULL; if (FAILED(r->ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, &idx, &fl, &ts, &s))) break; if (s) { s->Release(); ++n; } if (fl & (MF_SOURCE_READERF_ENDOFSTREAM | MF_SOURCE_READERF_ERROR)) break; }
        PROPVARIANT pv = {}; pv.vt = VT_I8; HRESULT hr = r->SetCurrentPosition(GUID(), pv);
        int m = 0; for (int i = 0; i < 10; ++i) { DWORD idx, fl = 0; LONGLONG ts; IMFSample *s = NULL; if (FAILED(r->ReadSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM, 0, &idx, &fl, &ts, &s))) break; if (s) { s->Release(); ++m; } if (fl & MF_SOURCE_READERF_ENDOFSTREAM) break; }
        printf("variant %d type=%#lx read=%d seek=%#lx after=%d\n", variant, shr, n, hr, m); fflush(stdout); r->Release();
    }
    return 0;
}
