/* What plain disc checks of games see on a CD drive. Run: cdcheck.exe E
 * Build: i686-w64-mingw32-gcc -O2 -o cdcheck.exe pd-cdcheck.c -lwinmm
 * Prints one line per check: name, OK/FAIL and the value or error. Nothing is written to the disc. */
#include <windows.h>
#include <winioctl.h>
#include <ntddscsi.h>
#include <ntddcdrm.h>
#include <mmsystem.h>
#include <stdio.h>

static void res(const char *name, BOOL ok, const char *fmt, ...)
{
    DWORD err = GetLastError();
    va_list va;
    printf("%-34s %s ", name, ok ? "OK  " : "FAIL");
    if (ok) { va_start(va, fmt); vprintf(fmt, va); va_end(va); }
    else printf("err=%lu", err);
    printf("\n");
}

static BOOL ioctl_(HANDLE h, DWORD code, void *in, DWORD insz, void *out, DWORD outsz, DWORD *got)
{
    SetLastError(0);
    return DeviceIoControl(h, code, in, insz, out, outsz, got, NULL);
}

static void scsi(HANDLE h, const char *name, const UCHAR *cdb, int cdblen, DWORD len)
{
    struct { SCSI_PASS_THROUGH_DIRECT s; ULONG pad; UCHAR sense[32]; } r;
    static UCHAR data[4096];
    DWORD got = 0;
    BOOL ok;
    memset(&r, 0, sizeof(r));
    memset(data, 0, sizeof(data));
    r.s.Length = sizeof(r.s); r.s.CdbLength = cdblen; r.s.SenseInfoLength = 32;
    r.s.DataIn = SCSI_IOCTL_DATA_IN; r.s.DataTransferLength = len; r.s.DataBuffer = data;
    r.s.TimeOutValue = 5; r.s.SenseInfoOffset = (ULONG)((UCHAR *)r.sense - (UCHAR *)&r);
    memcpy(r.s.Cdb, cdb, cdblen);
    ok = ioctl_(h, IOCTL_SCSI_PASS_THROUGH_DIRECT, &r, sizeof(r), &r, sizeof(r), &got);
    res(name, ok && !r.s.ScsiStatus, "status=%u xfer=%lu first=%02x%02x%02x%02x", r.s.ScsiStatus,
        r.s.DataTransferLength, data[0], data[1], data[2], data[3]);
}

static void mci(const char *cmd)
{
    char out[128] = "", err[256] = "";
    MCIERROR e = mciSendStringA(cmd, out, sizeof(out), NULL);
    if (e) mciGetErrorStringA(e, err, sizeof(err));
    printf("mci %-30s %s %s\n", cmd, e ? "FAIL" : "OK  ", e ? err : out);
}

int main(int argc, char **argv)
{
    char letter = argc > 1 ? argv[1][0] : 'E';
    char root[4] = {letter, ':', '\\', 0}, dev[7] = {'\\', '\\', '.', '\\', letter, ':', 0};
    char label[64] = "", fs[32] = "", pat[16], buf[65536];
    DWORD serial = 0, maxlen = 0, flags = 0, got = 0, spc, bps, fc, tc;
    ULARGE_INTEGER avail, total, freeb;
    HANDLE h;
    WIN32_FIND_DATAA fd;
    BOOL ok;

    SetErrorMode(SEM_FAILCRITICALERRORS | SEM_NOOPENFILEERRORBOX);
    res("GetDriveType", TRUE, "%u (5=cdrom)", GetDriveTypeA(root));
    res("GetLogicalDrives", (GetLogicalDrives() >> ((letter | 32) - 'a')) & 1, "present");
    ok = GetVolumeInformationA(root, label, sizeof(label), &serial, &maxlen, &flags, fs, sizeof(fs));
    res("GetVolumeInformation", ok, "label=\"%s\" serial=%08lx fs=%s maxcomp=%lu flags=%lx", label, serial, fs, maxlen, flags);
    res("GetDiskFreeSpace", GetDiskFreeSpaceA(root, &spc, &bps, &fc, &tc), "bps=%lu spc=%lu free=%lu total=%lu", bps, spc, fc, tc);
    res("GetDiskFreeSpaceEx", GetDiskFreeSpaceExA(root, &avail, &total, &freeb), "total=%llu free=%llu", total.QuadPart, freeb.QuadPart);
    sprintf(pat, "%c:\\*", letter);
    h = FindFirstFileA(pat, &fd);
    res("FindFirstFile root", h != INVALID_HANDLE_VALUE, "%s", fd.cFileName);
    if (h != INVALID_HANDLE_VALUE) FindClose(h);
    sprintf(buf, "%c:\\no-such-file.tmp", letter);
    h = CreateFileA(buf, GENERIC_WRITE, 0, NULL, CREATE_NEW, FILE_FLAG_DELETE_ON_CLOSE, NULL);
    res("write is refused (real CD: yes)", h == INVALID_HANDLE_VALUE, "refused");
    if (h != INVALID_HANDLE_VALUE) CloseHandle(h);

    h = CreateFileA(dev, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    res("CreateFile \\\\.\\X: GENERIC_READ", h != INVALID_HANDLE_VALUE, "handle");
    if (h == INVALID_HANDLE_VALUE)
        h = CreateFileA(dev, 0, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (h != INVALID_HANDLE_VALUE)
    {
        CDROM_TOC toc;
        DISK_GEOMETRY geo;
        STORAGE_DEVICE_NUMBER num;
        STORAGE_PROPERTY_QUERY q = {StorageDeviceProperty, PropertyStandardQuery};
        SCSI_ADDRESS addr;
        GET_LENGTH_INFORMATION li;
        UCHAR sect[4096];
        LARGE_INTEGER pos;

        res("IOCTL_STORAGE_CHECK_VERIFY", ioctl_(h, IOCTL_STORAGE_CHECK_VERIFY, NULL, 0, NULL, 0, &got), "ready");
        res("IOCTL_CDROM_CHECK_VERIFY", ioctl_(h, IOCTL_CDROM_CHECK_VERIFY, NULL, 0, NULL, 0, &got), "ready");
        memset(&toc, 0, sizeof(toc));
        ok = ioctl_(h, IOCTL_CDROM_READ_TOC, NULL, 0, &toc, sizeof(toc), &got);
        res("IOCTL_CDROM_READ_TOC", ok, "first=%u last=%u ctrl1=%x", toc.FirstTrack, toc.LastTrack, toc.TrackData[0].Control);
        res("IOCTL_CDROM_GET_DRIVE_GEOMETRY", ioctl_(h, IOCTL_CDROM_GET_DRIVE_GEOMETRY, NULL, 0, &geo, sizeof(geo), &got),
            "media=%d bps=%lu", geo.MediaType, geo.BytesPerSector);
        res("IOCTL_DISK_GET_DRIVE_GEOMETRY", ioctl_(h, IOCTL_DISK_GET_DRIVE_GEOMETRY, NULL, 0, &geo, sizeof(geo), &got),
            "media=%d bps=%lu", geo.MediaType, geo.BytesPerSector);
        res("IOCTL_DISK_GET_LENGTH_INFO", ioctl_(h, IOCTL_DISK_GET_LENGTH_INFO, NULL, 0, &li, sizeof(li), &got),
            "%llu bytes", li.Length.QuadPart);
        res("IOCTL_STORAGE_GET_DEVICE_NUMBER", ioctl_(h, IOCTL_STORAGE_GET_DEVICE_NUMBER, NULL, 0, &num, sizeof(num), &got),
            "type=%lu num=%lu", num.DeviceType, num.DeviceNumber);
        res("IOCTL_STORAGE_QUERY_PROPERTY", ioctl_(h, IOCTL_STORAGE_QUERY_PROPERTY, &q, sizeof(q), buf, sizeof(buf), &got),
            "bytes=%lu", got);
        res("IOCTL_SCSI_GET_ADDRESS", ioctl_(h, IOCTL_SCSI_GET_ADDRESS, NULL, 0, &addr, sizeof(addr), &got),
            "port=%u id=%u", addr.PortNumber, addr.TargetId);
        {
            static const UCHAR inq[6] = {0x12, 0, 0, 0, 36, 0};
            static const UCHAR tur[6] = {0};
            static const UCHAR cap[10] = {0x25};
            static const UCHAR rtoc[10] = {0x43, 0, 0, 0, 0, 0, 1, 0, 100, 0};
            scsi(h, "SCSI INQUIRY", inq, 6, 36);
            scsi(h, "SCSI TEST UNIT READY", tur, 6, 0);
            scsi(h, "SCSI READ CAPACITY", cap, 10, 8);
            scsi(h, "SCSI READ TOC", rtoc, 10, 100);
        }
        pos.QuadPart = 16 * 2048;
        SetLastError(0);
        ok = SetFilePointerEx(h, pos, NULL, FILE_BEGIN) && ReadFile(h, sect, 2048, &got, NULL);
        res("ReadFile raw sector 16 (PVD)", ok && got == 2048 && !memcmp(sect + 1, "CD001", 5), "id=%.5s", sect + 1);
        {
            RAW_READ_INFO ri;
            ri.DiskOffset.QuadPart = 16 * 2048; ri.SectorCount = 1; ri.TrackMode = YellowMode2;
            res("IOCTL_CDROM_RAW_READ", ioctl_(h, IOCTL_CDROM_RAW_READ, &ri, sizeof(ri), buf, 2352, &got), "bytes=%lu", got);
        }
        CloseHandle(h);
    }

    mci("open cdaudio alias cd");
    mci("status cd media present");
    mci("status cd mode");
    mci("status cd number of tracks");
    mci("status cd type track 1");
    mci("status cd length");
    mci("info cd identity");
    mci("info cd upc");
    mci("capability cd device type");
    mci("close cd");
    sprintf(buf, "open %c: type cdaudio alias cd2", letter);
    mci(buf);
    mci("close cd2");
    return 0;
}
