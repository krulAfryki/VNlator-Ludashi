#include "w2.h"
#include <commdlg.h>
#include <cderr.h>
/* Hooks of the file dialog, old style and Explorer style: games' save/load windows and patchers use them. */
static UINT fileok;
static BOOL (WINAPI *pSave)(LPOPENFILENAMEA);
static DWORD (WINAPI *pError)(void);
static int explorer, done;
static void ids(HWND d)
{
    static const int id[] = { 0x460 /* lst1 */, 0x461, 0x470 /* cmb1 */, 0x471, 0x480 /* edt1 */, 0x47c /* cmb13 */, 1, 2 };
    int i; printf(" controls:"); for (i = 0; i < 8; i++) printf(" %x=%d", id[i], GetDlgItem(d, id[i]) != 0); P("");
}
static UINT_PTR CALLBACK hook(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    HWND d = explorer ? GetParent(h) : h;
    if (m == WM_INITDIALOG)
    {
        P(" init: child=%d", (GetWindowLongA(h, GWL_STYLE) & WS_CHILD) != 0);
        if (!explorer) { ids(d); PostMessageA(h, WM_APP, 0, 0); }
        return TRUE;
    }
    if (m == WM_APP)
    {
        SetDlgItemTextA(d, explorer && GetDlgItem(d, 0x47c) ? 0x47c : 0x480, "w4hook.sav");
        if (explorer) { char s[MAX_PATH] = ""; int n = SendMessageA(d, CDM_GETSPEC, MAX_PATH, (LPARAM)s); P(" getspec=%d %s", n, s); }
        PostMessageA(d, WM_COMMAND, IDOK, 0); return TRUE;
    }
    if (m == WM_NOTIFY && ((NMHDR *)lp)->code == CDN_INITDONE) { P(" CDN_INITDONE"); ids(d); PostMessageA(h, WM_APP, 0, 0); }
    if (m == WM_NOTIFY && ((NMHDR *)lp)->code == CDN_FILEOK) { P(" CDN_FILEOK"); done = 1; }
    if (m == fileok && fileok) { P(" FILEOKSTRING file-tail=%s", ((OPENFILENAMEA *)lp)->lpstrFile + ((OPENFILENAMEA *)lp)->nFileOffset); done = 1; }
    return 0;
}
static DWORD WINAPI watchdog(void *p) { Sleep(20000); P("timeout: dialog did not close"); ExitProcess(3); return 0; }
static void one(const char *label, DWORD flags)
{
    OPENFILENAMEA o = {0}; char file[MAX_PATH] = ""; BOOL r;
    explorer = (flags & OFN_EXPLORER) != 0; done = 0;
    o.lStructSize = sizeof(o); o.lpstrFilter = "save\0*.sav\0"; o.lpstrFile = file; o.nMaxFile = MAX_PATH; o.lpstrDefExt = "sav";
    o.Flags = flags | OFN_ENABLEHOOK | OFN_NOCHANGEDIR; o.lpfnHook = hook;
    P("== %s", label);
    r = pSave(&o); P(" ret=%d err=%lu tail=%s ext=%d", r, pError(), r ? file + o.nFileOffset : "-", r ? o.nFileExtension - o.nFileOffset : -1);
}
int main(void)
{
    fileok = RegisterWindowMessageA(FILEOKSTRINGA); 
    { HMODULE m = LoadLibraryA("comdlg32.dll"); pSave = (void *)GetProcAddress(m, "GetSaveFileNameA"); pError = (void *)GetProcAddress(m, "CommDlgExtendedError"); }
    CreateThread(NULL, 0, watchdog, NULL, 0, NULL); remove("w4hook.sav");
    one("old style", 0);
    one("explorer", OFN_EXPLORER);
    one("explorer sizing", OFN_EXPLORER | OFN_ENABLESIZING);
    return 0;
}
