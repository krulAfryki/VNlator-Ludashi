/*
 * vnopen.exe "<file>"
 *
 * The program VNnlator registers for documents Wine cannot show: .pdf, .html and pictures (a game's "manual" or
 * "web page" button). Wine's winebrowser drops local files on Android. The path goes to the app's
 * WineRequestHandler (127.0.0.1:20000): big-endian int32 request code 4, int32 size, UTF-8 Windows path; the app
 * answers int32 0 (it shows the file, or asks the player first) or 1 (refused). Without an answer (an app that
 * does not know the request) winebrowser gets the file as before.
 */
#include <winsock2.h>
#include <windows.h>
#include <shellapi.h>
#include <shlwapi.h>

#define REQUEST_OPEN_FILE 4
#define MAX_PATH_CHARS 1024

static BOOL transfer(SOCKET s, char *data, int size, BOOL receive)
{
    while (size > 0)
    {
        int n = receive ? recv(s, data, size, 0) : send(s, data, size, 0);
        if (n <= 0) return FALSE;
        data += n;
        size -= n;
    }
    return TRUE;
}

/* -1: no answer */
static int ask_app(const WCHAR *path)
{
    char utf8[MAX_PATH_CHARS * 3];
    struct sockaddr_in addr = {0};
    DWORD header[2], reply, timeout = 5000;
    int len, ret = -1;
    WSADATA wsa;
    SOCKET s;

    if (!(len = WideCharToMultiByte(CP_UTF8, 0, path, -1, utf8, sizeof(utf8), NULL, NULL))) return -1;
    len--;
    if (WSAStartup(MAKEWORD(2, 2), &wsa)) return -1;
    if ((s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP)) != INVALID_SOCKET)
    {
        setsockopt(s, SOL_SOCKET, SO_SNDTIMEO, (const char *)&timeout, sizeof(timeout));
        setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, (const char *)&timeout, sizeof(timeout));
        addr.sin_family = AF_INET;
        addr.sin_port = htons(20000);
        addr.sin_addr.s_addr = inet_addr("127.0.0.1");
        header[0] = htonl(REQUEST_OPEN_FILE);
        header[1] = htonl(len);
        if (!connect(s, (struct sockaddr *)&addr, sizeof(addr)) && transfer(s, (char *)header, sizeof(header), FALSE)
                && transfer(s, utf8, len, FALSE) && transfer(s, (char *)&reply, sizeof(reply), TRUE))
            ret = ntohl(reply);
        closesocket(s);
    }
    WSACleanup();
    return ret;
}

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE prev, WCHAR *cmdline, int show)
{
    WCHAR full[MAX_PATH_CHARS], file[MAX_PATH_CHARS];
    DWORD size = MAX_PATH_CHARS;
    const WCHAR *arg;
    WCHAR **argv;
    int argc;

    if (!(argv = CommandLineToArgvW(GetCommandLineW(), &argc)) || argc < 2) return 1;
    arg = argv[1];
    if (UrlIsFileUrlW(arg) && SUCCEEDED(PathCreateFromUrlW(arg, file, &size, 0))) arg = file;
    size = GetFullPathNameW(arg, MAX_PATH_CHARS, full, NULL);
    if (!size || size >= MAX_PATH_CHARS) return 1;
    if (ask_app(full) < 0)
    {
        WCHAR quoted[MAX_PATH_CHARS + 2];
        wsprintfW(quoted, L"\"%s\"", full);
        ShellExecuteW(NULL, NULL, L"winebrowser.exe", quoted, NULL, show);
    }
    return 0;
}
