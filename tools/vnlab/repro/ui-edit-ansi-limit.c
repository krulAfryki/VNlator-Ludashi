/* EM_LIMITTEXT of an ANSI edit control counts bytes (Japanese name entry boxes). Run with a Japanese locale.
 * i686-w64-mingw32-gcc -o ui-edit-ansi-limit.exe ui-edit-ansi-limit.c -luser32 */
#include <windows.h>
#include <stdio.h>
#include <string.h>

static int fails;

static void type(HWND edit, const char *bytes)
{
    while (*bytes) SendMessageA(edit, WM_CHAR, (BYTE)*bytes++, 0);
}

static void check(HWND edit, const char *want, const char *what)
{
    char buf[64] = "";
    GetWindowTextA(edit, buf, sizeof(buf));
    if (strcmp(buf, want)) { printf("FAIL %s: %d bytes, want %d\n", what, (int)strlen(buf), (int)strlen(want)); fails++; }
    else printf("ok %s\n", what);
}

int main(void)
{
    HWND edit = CreateWindowExA(0, "EDIT", "", WS_POPUP | ES_AUTOHSCROLL, 0, 0, 200, 30, NULL, NULL, NULL, NULL);

    if (GetACP() != 932) { printf("skip: ACP %u\n", GetACP()); return 0; }
    SendMessageA(edit, EM_LIMITTEXT, 5, 0);
    type(edit, "\x82\xa0\x82\xa2\x82\xa4\x82\xa6"); /* four hiragana, two fit */
    check(edit, "\x82\xa0\x82\xa2", "typed hiragana");
    type(edit, "ab");
    check(edit, "\x82\xa0\x82\xa2" "a", "one more single byte");
    SendMessageA(edit, EM_SETSEL, 0, 1);
    type(edit, "\x82\xa6");
    check(edit, "\x82\xa6\x82\xa2" "a", "replacing the selection");
    SetWindowTextA(edit, "");
    type(edit, "abcdefg");
    check(edit, "abcde", "single byte limit");
    printf("%d failure(s)\n", fails);
    return fails;
}
