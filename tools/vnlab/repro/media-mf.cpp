// Media Foundation on a movie held in memory (engines with packed movies): byte stream on an
// IStream, no URL, source reader with RGB32 output, read to the end, seek back, read again.
//   media-mf.exe <movie> [url]     "url" keeps the file name as origin name
//   i686-w64-mingw32-g++ -O1 -static -o media-mf.exe media-mf.cpp -lmfplat -lmfreadwrite -lmfuuid -lshlwapi -lole32
#include <windows.h>
#include <shlwapi.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mfreadwrite.h>
#include <cstdio>

extern "C" HRESULT WINAPI MFCreateMFByteStreamOnStream(IStream *, IMFByteStream **);

static int count(IMFSourceReader *r, DWORD stream, DWORD *first_pixel)
{
    int n = 0;
    for (;;)
    {
        DWORD flags = 0, index; LONGLONG time; IMFSample *s = NULL;
        HRESULT hr = r->ReadSample(stream, 0, &index, &flags, &time, &s);
        if (FAILED(hr)) { printf(" read %#lx", hr); return -1; }
        if (s)
        {
            if (!n && first_pixel)
            {
                IMFMediaBuffer *b; BYTE *p; DWORD len;
                s->ConvertToContiguousBuffer(&b); b->Lock(&p, NULL, &len);
                *first_pixel = *(DWORD *)(p + len / 4 / 320 / 4 * 320 * 4 + 160 * 4) & 0xffffff;
                b->Unlock(); b->Release();
            }
            s->Release(); ++n;
        }
        if (flags & MF_SOURCE_READERF_ENDOFSTREAM) return n;
    }
}

int main(int argc, char **argv)
{
    WCHAR name[MAX_PATH]; IStream *stream; IMFByteStream *bytes; IMFSourceReader *reader; IMFAttributes *attr;
    IMFMediaType *type; HRESULT hr;
    setvbuf(stdout, NULL, _IONBF, 0);
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, name, MAX_PATH);
    CoInitialize(NULL); MFStartup(MF_VERSION, MFSTARTUP_FULL);

    HANDLE f = CreateFileW(name, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
    DWORD size = GetFileSize(f, NULL), got; BYTE *data = (BYTE *)malloc(size);
    ReadFile(f, data, size, &got, NULL);
    stream = SHCreateMemStream(data, size);
    hr = MFCreateMFByteStreamOnStream(stream, &bytes);
    if (argc > 2)
    {
        IMFAttributes *a; bytes->QueryInterface(IID_IMFAttributes, (void **)&a);
        a->SetString(MF_BYTESTREAM_ORIGIN_NAME, name);
    }
    MFCreateAttributes(&attr, 1);
    attr->SetUINT32(MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING, 1);
    hr = MFCreateSourceReaderFromByteStream(bytes, attr, &reader);
    printf("%s %s: create %#lx", argv[1], argc > 2 ? "url" : "nourl", hr);
    if (FAILED(hr)) { printf(" FAIL\n"); return 1; }
    MFCreateMediaType(&type);
    type->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video);
    type->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_RGB32);
    hr = reader->SetCurrentMediaType(MF_SOURCE_READER_FIRST_VIDEO_STREAM, NULL, type);
    printf(" rgb32 %#lx", hr);
    DWORD pixel = 0;
    reader->SetStreamSelection(MF_SOURCE_READER_ALL_STREAMS, FALSE);
    reader->SetStreamSelection(MF_SOURCE_READER_FIRST_VIDEO_STREAM, TRUE);
    int n = count(reader, MF_SOURCE_READER_FIRST_VIDEO_STREAM, &pixel);
    PROPVARIANT pos = {}; pos.vt = VT_I8;
    hr = reader->SetCurrentPosition(GUID_NULL, pos);
    int again = count(reader, MF_SOURCE_READER_FIRST_VIDEO_STREAM, NULL);
    printf(" frames %d pixel %06lx seek %#lx again %d %s\n", n, pixel, hr, again, n > 80 && again > 80 ? "PASS" : "FAIL");
    TerminateProcess(GetCurrentProcess(), 0);
}
