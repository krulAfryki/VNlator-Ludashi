/*
 * vndisc.exe <letter> [<unix path>]
 *
 * Without a path it is read from vndisc-<letter>.txt next to the exe ("vndisc-request-v2", then the path, UTF-8):
 * winhandler commands are too short to carry it.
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

/* VirtualDiscs.kt looks for this string in the exe to know that request files are understood. */
static const char request_marker[] = "vndisc-request-v2";

static char *read_request(char letter)
{
    static char buffer[8192];
    WCHAR path[MAX_PATH + 16], *dot;
    HANDLE file;
    DWORD size = 0;
    char *line, *end;
    DWORD len = GetModuleFileNameW(NULL, path, MAX_PATH);

    if (!len || len >= MAX_PATH || !(dot = wcsrchr(path, '.'))) return NULL;
    wcscpy(dot, L"-x.txt");
    dot[1] = letter;
    file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING, 0, NULL);
    if (file == INVALID_HANDLE_VALUE) return NULL;
    if (!ReadFile(file, buffer, sizeof(buffer) - 1, &size, NULL)) size = 0;
    CloseHandle(file);
    buffer[size] = 0;
    if (strncmp(buffer, request_marker, sizeof(request_marker) - 1)) return NULL;
    line = strchr(buffer, '\n');
    if (!line) return NULL;
    line++;
    for (end = line; *end && *end != '\r' && *end != '\n'; end++) {}
    *end = 0;
    return *line ? line : NULL;
}

int WINAPI WinMain(HINSTANCE inst, HINSTANCE prev, LPSTR cmdline, int show)
{
    int argc = __argc;
    char **argv = __argv;
    struct mountmgr_unix_drive *drive;
    size_t path_len, size;
    HANDLE mgr;
    DWORD returned;
    BOOL ok;
    const char *unix_path;

    if (argc < 2 || !argv[1][0]) return 1;
    unix_path = argc >= 3 ? argv[2] : read_request((char)(argv[1][0] | 0x20));
    if (!unix_path) return 1;
    path_len = strlen(unix_path) + 1;
    size = sizeof(*drive) + path_len;
    if (size > 0xffff) return 1;
    drive = calloc(1, size);
    if (!drive) return 1;
    drive->size = size;
    drive->type = DRIVE_CDROM;
    drive->letter = (WCHAR)(argv[1][0] | 0x20);
    drive->mount_point_offset = sizeof(*drive);
    memcpy((char *)drive + sizeof(*drive), unix_path, path_len);

    mgr = CreateFileW(L"\\\\.\\MountPointManager", GENERIC_READ | GENERIC_WRITE,
                      FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (mgr == INVALID_HANDLE_VALUE) return 2;
    ok = DeviceIoControl(mgr, IOCTL_MOUNTMGR_DEFINE_UNIX_DRIVE, drive, size, NULL, 0, &returned, NULL);
    CloseHandle(mgr);
    free(drive);
    return ok ? 0 : 3;
}
