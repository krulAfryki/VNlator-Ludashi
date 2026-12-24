/* LB_GETTEXT / CB_GETLBTEXT across ANSI and Unicode with items longer than 512 characters.
 * i686-w64-mingw32-gcc -o ui-listbox-long.exe ui-listbox-long.c -luser32 */
#include <windows.h>
#include <stdio.h>
#include <string.h>
#include <wchar.h>

#define LEN 3000
static int fails;
static WNDPROC oldA, oldW;

static LRESULT CALLBACK procA(HWND w, UINT msg, WPARAM wp, LPARAM lp) { return CallWindowProcA(oldA, w, msg, wp, lp); }
static LRESULT CALLBACK procW(HWND w, UINT msg, WPARAM wp, LPARAM lp) { return CallWindowProcW(oldW, w, msg, wp, lp); }

static void check(const char *cls, UINT add, UINT get)
{
    static WCHAR textW[LEN + 1], outW[LEN + 1];
    static char textA[LEN + 1], outA[LEN + 1];
    WCHAR clsW[32];
    HWND w;
    LRESULT len;
    int i;

    for (i = 0; i < LEN; i++) textA[i] = textW[i] = 'a' + i % 26;
    MultiByteToWideChar(CP_ACP, 0, cls, -1, clsW, 32);

    /* Unicode control, ANSI caller */
    w = CreateWindowExW(0, clsW, L"", WS_POPUP | (clsW[0] == 'C' ? CBS_DROPDOWNLIST : LBS_HASSTRINGS), 0, 0, 100, 100, 0, 0, 0, 0);
    SendMessageW(w, add, 0, (LPARAM)textW);
    /* subclassed with a Unicode procedure: user32 translates the message */
    oldW = (WNDPROC)SetWindowLongPtrW(w, GWLP_WNDPROC, (LONG_PTR)procW);
    memset(outA, 0, sizeof(outA));
    len = SendMessageA(w, get, 0, (LPARAM)outA);
    if (len != LEN || strcmp(outA, textA)) { printf("FAIL %s unicode control: %d\n", cls, (int)len); fails++; }
    else printf("ok %s unicode control\n", cls);
    DestroyWindow(w);

    /* ANSI control, Unicode caller */
    w = CreateWindowExA(0, cls, "", WS_POPUP | (cls[0] == 'C' ? CBS_DROPDOWNLIST : LBS_HASSTRINGS), 0, 0, 100, 100, 0, 0, 0, 0);
    SendMessageA(w, add, 0, (LPARAM)textA);
    oldA = (WNDPROC)SetWindowLongPtrA(w, GWLP_WNDPROC, (LONG_PTR)procA);
    memset(outW, 0, sizeof(outW));
    len = SendMessageW(w, get, 0, (LPARAM)outW);
    if (len != LEN || wcscmp(outW, textW)) { printf("FAIL %s ansi control: %d\n", cls, (int)len); fails++; }
    else printf("ok %s ansi control\n", cls);
    DestroyWindow(w);
}

int main(void)
{
    setvbuf(stdout, NULL, _IONBF, 0);
    check("LISTBOX", LB_ADDSTRING, LB_GETTEXT);
    check("COMBOBOX", CB_ADDSTRING, CB_GETLBTEXT);
    printf("%d failure(s)\n", fails);
    return fails;
}
