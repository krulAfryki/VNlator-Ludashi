/*
 * vndisc.exe <letter> <unix path>
 *
 * Tells Wine's mount manager that the CD-ROM drive <letter>: now shows <unix path> (a folder with an
 * unpacked disc image, see VirtualDiscs.kt). mountmgr repoints the drive and re-reads the volume label and
 * serial (.windows-label / .windows-serial in that folder); it reads them only when a drive is defined,
 * so without this a running game or installer would still see the previous disc's label.
 * Started by VNnlator from the sidebar's disc panel. Exit code: 0 ok, 1 usage, 2 open, 3 ioctl.
 */
#include <windows.h>
#include <winioctl.h>
#include <string.h>
#include <stdlib.h>

#define IOCTL_MOUNTMGR_DEFINE_UNIX_DRIVE CTL_CODE('m', 32, METHOD_BUFFERED, FILE_READ_ACCESS | FILE_WRITE_ACCESS)

struct mountmgr_unix_drive
{
    ULONG     size;
    ULONG     type;
    ULONG     fs_type;
    DWORD     serial;
    ULONGLONG unix_dev;
    WCHAR     letter;
    USHORT    mount_point_offset;
    USHORT    device_offset;
    USHORT    label_offset;
};

int WINAPI WinMain(HINSTANCE inst, HINSTANCE prev, LPSTR cmdline, int show)
{
    int argc = __argc;
    char **argv = __argv;
    struct mountmgr_unix_drive *drive;
    size_t path_len, size;
    HANDLE mgr;
    DWORD returned;
    BOOL ok;

    if (argc < 3 || !argv[1][0]) return 1;
    path_len = strlen(argv[2]) + 1;
    size = sizeof(*drive) + path_len;
    if (size > 0xffff) return 1;
    drive = calloc(1, size);
    if (!drive) return 1;
    drive->size = size;
    drive->type = DRIVE_CDROM;
    drive->letter = (WCHAR)(argv[1][0] | 0x20);
    drive->mount_point_offset = sizeof(*drive);
    memcpy((char *)drive + sizeof(*drive), argv[2], path_len);

    mgr = CreateFileW(L"\\\\.\\MountPointManager", GENERIC_READ | GENERIC_WRITE,
                      FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (mgr == INVALID_HANDLE_VALUE) return 2;
    ok = DeviceIoControl(mgr, IOCTL_MOUNTMGR_DEFINE_UNIX_DRIVE, drive, size, NULL, 0, &returned, NULL);
    CloseHandle(mgr);
    free(drive);
    return ok ? 0 : 3;
}
