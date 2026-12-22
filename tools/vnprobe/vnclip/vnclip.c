/*
 * vnclip.exe
 *
 * Copies the text a game (or texthooker) puts on the Windows clipboard to the Android clipboard. Wine's Android
 * clipboard hook (WINE_TO_ANDROID_CLIPBOARD) is missing from the bundled runtime, so this hidden program listens
 * for clipboard changes and sends the text to VNnlator's WineRequestHandler (127.0.0.1:20000):
 * big-endian int32 request code 2, int32 format (13 = CF_UNICODETEXT), int32 size, UTF-16LE text.
 * Single instance; runs until the Wine session ends. Started by GuestClipboard.java.
 */
#include <winsock2.h>
#include <windows.h>

#define REQUEST_TO_ANDROID 2
#define MAX_BYTES (256 * 1024)
#define MAX_CHARS (MAX_BYTES / sizeof(WCHAR))
#define DEBOUNCE_MS 100
#define DUPLICATE_MS 2000
#define RETRIES 10

static WCHAR text[MAX_CHARS], last[MAX_CHARS];
static DWORD text_len, last_len, last_time;
static int retries;

static BOOL send_all(SOCKET s, const void *data, int size)
{
    const char *p = data;
    while (size > 0)
    {
        int n = send(s, p, size, 0);
        if (n <= 0) return FALSE;
        p += n;
        size -= n;
    }
    return TRUE;
}

static BOOL send_text(void)
{
    struct sockaddr_in addr = {0};
    DWORD header[3], timeout = 2000;
    SOCKET s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    BOOL ok;

    if (s == INVALID_SOCKET) return FALSE;
    setsockopt(s, SOL_SOCKET, SO_SNDTIMEO, (const char *)&timeout, sizeof(timeout));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(20000);
    addr.sin_addr.s_addr = inet_addr("127.0.0.1");
    header[0] = htonl(REQUEST_TO_ANDROID);
    header[1] = htonl(CF_UNICODETEXT);
    header[2] = htonl(text_len * sizeof(WCHAR));
    ok = !connect(s, (struct sockaddr *)&addr, sizeof(addr)) && send_all(s, header, sizeof(header)) &&
         send_all(s, text, text_len * sizeof(WCHAR));
    closesocket(s);
    return ok;
}

/* FALSE: the clipboard is held by someone else, try again. */
static BOOL read_clipboard(HWND hwnd)
{
    HANDLE data;
    const WCHAR *src;

    text_len = 0;
    if (!IsClipboardFormatAvailable(CF_UNICODETEXT)) return TRUE;
    if (!OpenClipboard(hwnd)) return FALSE;
    if ((data = GetClipboardData(CF_UNICODETEXT)) && (src = GlobalLock(data)))
    {
        DWORD max = GlobalSize(data) / sizeof(WCHAR);
        if (max > MAX_CHARS) max = MAX_CHARS;
        while (text_len < max && src[text_len])
        {
            text[text_len] = src[text_len];
            text_len++;
        }
        GlobalUnlock(data);
    }
    CloseClipboard();
    return TRUE;
}

static void forward(HWND hwnd)
{
    if (!read_clipboard(hwnd))
    {
        if (retries++ < RETRIES) SetTimer(hwnd, 1, DEBOUNCE_MS, NULL);
        return;
    }
    if (!text_len) return;
    /* Some games set the same line several times in a row. */
    if (text_len == last_len && !memcmp(text, last, text_len * sizeof(WCHAR)) &&
        GetTickCount() - last_time < DUPLICATE_MS) return;
    if (!send_text()) return;
    memcpy(last, text, text_len * sizeof(WCHAR));
    last_len = text_len;
    last_time = GetTickCount();
}

static LRESULT CALLBACK wndproc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp)
{
    switch (msg)
    {
    case WM_CLIPBOARDUPDATE:
        retries = 0;
        SetTimer(hwnd, 1, DEBOUNCE_MS, NULL);
        return 0;
    case WM_TIMER:
        KillTimer(hwnd, 1);
        forward(hwnd);
        return 0;
    }
    return DefWindowProcW(hwnd, msg, wp, lp);
}

int WINAPI wWinMain(HINSTANCE inst, HINSTANCE prev, PWSTR cmdline, int show)
{
    WNDCLASSW wc = {0};
    LONG (WINAPI *make_system)(HANDLE, ULONG, void *, ULONG);
    HANDLE no_programs = NULL;
    WSADATA wsa;
    HWND hwnd;
    MSG msg;

    CreateMutexW(NULL, FALSE, L"VNlator.vnclip");
    if (GetLastError() == ERROR_ALREADY_EXISTS) return 0;
    if (WSAStartup(MAKEWORD(2, 2), &wsa)) return 1;

    wc.lpfnWndProc = wndproc;
    wc.hInstance = inst;
    wc.lpszClassName = L"vnclip";
    if (!RegisterClassW(&wc)) return 1;
    hwnd = CreateWindowExW(0, L"vnclip", L"", 0, 0, 0, 0, 0, HWND_MESSAGE, NULL, inst, NULL);
    if (!hwnd || !AddClipboardFormatListener(hwnd)) return 1;

    /* A normal program would keep the desktop open after the game exits. Wine's own background services mark
     * themselves like this; the event is signalled when no user program is left. */
    make_system = (void *)GetProcAddress(GetModuleHandleW(L"ntdll.dll"), "NtSetInformationProcess");
    if (!make_system || make_system(GetCurrentProcess(), 1000 /* ProcessWineMakeProcessSystem */,
                                    &no_programs, sizeof(no_programs))) return 1;
    for (;;)
    {
        while (PeekMessageW(&msg, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&msg);
        if (MsgWaitForMultipleObjects(1, &no_programs, FALSE, INFINITE, QS_ALLINPUT) == WAIT_OBJECT_0) return 0;
    }
}
