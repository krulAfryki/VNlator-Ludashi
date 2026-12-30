#include "w2.h"
/* Clipboard formats and the conversions the system makes between them. */
static void set(UINT f, const void *d, size_t n) { HGLOBAL g = GlobalAlloc(GMEM_MOVEABLE, n); memcpy(GlobalLock(g), d, n); GlobalUnlock(g); if (!SetClipboardData(f, g)) P("set %u failed %lu", f, GetLastError()); }
static void list(const char *label)
{
    UINT f = 0; printf("%s:", label);
    while ((f = EnumClipboardFormats(f))) if (f < 0xc000) printf(" %u", f);
    printf(" count>0=%d\n", CountClipboardFormats() > 0);
}
static void get(UINT f)
{
    HGLOBAL g = GetClipboardData(f); const BYTE *p; size_t n;
    if (!g) { P("get %u: none %lu", f, GetLastError()); return; }
    p = GlobalLock(g); n = GlobalSize(g); printf("get %u:", f); for (size_t i = 0; p && i < n && i < 16; i++) printf(" %02x", p[i]); printf("\n"); GlobalUnlock(g);
}

int main(void)
{
    HWND w = mkwin("w2cb", WS_OVERLAPPEDWINDOW, 0, 0, 0, 100, 100, NULL); HGLOBAL g; DWORD lc = 0x411; UINT a[2] = { CF_TEXT, CF_DIB };
    { int r; SetLastError(0); r = SetClipboardData(CF_TEXT, NULL) != NULL; P("set without open=%d err=%lu", r, GetLastError()); }
    { int r; SetLastError(0); r = EmptyClipboard(); P("empty without open=%d err=%lu", r, GetLastError()); }
    P("open=%d", OpenClipboard(w)); P("open twice=%d", OpenClipboard(w)); P("empty=%d", EmptyClipboard());
    set(CF_UNICODETEXT, L"\x3042\x3044\x00a5", 8); set(CF_LOCALE, &lc, 4); CloseClipboard();
    OpenClipboard(w); list("unicode+locale"); get(CF_TEXT); get(CF_OEMTEXT); get(CF_UNICODETEXT); CloseClipboard();
    OpenClipboard(w); EmptyClipboard(); set(CF_TEXT, "\x82\xa0\x95\\", 5); CloseClipboard();
    OpenClipboard(w); list("text"); get(CF_UNICODETEXT); get(CF_LOCALE); get(CF_TEXT); CloseClipboard();
    P("available text=%d uni=%d oem=%d bitmap=%d", IsClipboardFormatAvailable(CF_TEXT), IsClipboardFormatAvailable(CF_UNICODETEXT), IsClipboardFormatAvailable(CF_OEMTEXT), IsClipboardFormatAvailable(CF_BITMAP));
    P("owner=%d", GetClipboardOwner() == w);
    OpenClipboard(w); EmptyClipboard(); { HBITMAP b = CreateBitmap(2, 2, 1, 32, NULL); SetClipboardData(CF_BITMAP, b); } CloseClipboard();
    OpenClipboard(w); list("bitmap"); P("dib=%d", GetClipboardData(CF_DIB) != NULL); P("dibv5=%d", GetClipboardData(CF_DIBV5) != NULL); CloseClipboard();
    P("priority=%d", GetPriorityClipboardFormat(a, 2));
    P("register same=%d case=%d", RegisterClipboardFormatA("w2fmt") == RegisterClipboardFormatA("w2fmt"), RegisterClipboardFormatA("W2FMT") == RegisterClipboardFormatA("w2fmt"));
    SetLastError(0); g = GetClipboardData(CF_TEXT); P("get without open=%d err=%lu", g != NULL, GetLastError());
    return 0;
}
