#include "w2.h"
#include <commdlg.h>
#include <cderr.h>
#include <dlgs.h>
/* GetOpenFileName / GetSaveFileName: installers and save/load menus. A hook presses OK or Cancel. */
static int press; static const char *typed;
static UINT_PTR CALLBACK hook(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    if (m == WM_NOTIFY && ((OFNOTIFYA *)lp)->hdr.code == CDN_INITDONE)
    {
        HWND d = GetParent(h);
        if (typed) SendMessageA(d, CDM_SETCONTROLTEXT, cmb13, (LPARAM)typed);
        if (typed) SendMessageA(d, CDM_SETCONTROLTEXT, edt1, (LPARAM)typed);
        PostMessageA(d, WM_COMMAND, press, 0);
    }
    return 0;
}
/* A message box of the dialog ("file not found", "overwrite?") would wait for ever: report and close it. */
static BOOL CALLBACK boxes(HWND h, LPARAM all)
{
    char c[16], t[64] = ""; DWORD pid;
    GetWindowThreadProcessId(h, &pid); GetClassNameA(h, c, sizeof(c));
    if (pid != GetCurrentProcessId() || strcmp(c, "#32770") || !IsWindowVisible(h)) return TRUE;
    GetWindowTextA(h, t, sizeof(t));
    if (GetWindow(h, GW_OWNER) && (GetWindowLongA(GetWindow(h, GW_OWNER), GWL_STYLE) & WS_DISABLED)) P("  extra window: %s", t);
    PostMessageA(h, WM_COMMAND, IDNO, 0); PostMessageA(h, WM_CLOSE, 0, 0);
    return TRUE;
}
static volatile LONG running;
static DWORD WINAPI watchdog(void *p)
{
    LONG seen = 0; int ticks = 0;
    for (;;) { Sleep(500); if (running != seen) { seen = running; ticks = 0; } else if (++ticks >= 6) { EnumWindows(boxes, 0); ticks = 4; } }
}
static BOOL (WINAPI *pOpen)(OPENFILENAMEA *), (WINAPI *pSave)(OPENFILENAMEA *);
static DWORD (WINAPI *pErr)(void);
static void base(const char *p, char *out) { const char *b = p, *c; for (c = p; *c; c = CharNextExA(932, c, 0)) if (*c == '\\') b = c + 1; strcpy(out, b); }
static void run(const char *label, int save, const char *init, const char *type, int btn, DWORD flags, int size, const char *defext, int index)
{
    OPENFILENAMEA o = {0}; char file[MAX_PATH] = "", title[64] = "", n[MAX_PATH], cur[MAX_PATH], cur2[MAX_PATH]; BOOL r;
    strcpy(file, init);
    o.lStructSize = sizeof(o); o.lpstrFile = file; o.nMaxFile = size; o.lpstrFileTitle = title; o.nMaxFileTitle = sizeof(title);
    o.lpstrFilter = "Save (*.sav)\0*.sav\0All\0*.*\0"; o.nFilterIndex = index; o.lpstrDefExt = defext; o.lpstrInitialDir = "w2dlg";
    o.Flags = flags | OFN_EXPLORER | OFN_ENABLEHOOK; o.lpfnHook = hook;
    press = btn; typed = type; InterlockedIncrement(&running);
    GetCurrentDirectoryA(MAX_PATH, cur);
    r = save ? pSave(&o) : pOpen(&o);
    GetCurrentDirectoryA(MAX_PATH, cur2);
    base(file, n);
    P("%s: ret=%d err=%lx file=%s title=%s off=%d ext=%d index=%lu flags=%lx cwdchanged=%d", label, r, pErr(), r ? n : "-", title, r ? (int)(o.nFileOffset == strlen(file) - strlen(n)) : -1,
      r ? (o.nFileExtension ? (int)strlen(file + o.nFileExtension) : 0) : -1, o.nFilterIndex, o.Flags & ~(OFN_EXPLORER | OFN_ENABLEHOOK) & ~flags, strcmp(cur, cur2) != 0);
    SetCurrentDirectoryA(cur);
}

int main(void)
{
    HMODULE m = LoadLibraryA("comdlg32.dll"); OPENFILENAMEA o = {0}; char f[4] = "";
    pOpen = (void *)GetProcAddress(m, "GetOpenFileNameA"); pSave = (void *)GetProcAddress(m, "GetSaveFileNameA"); pErr = (void *)GetProcAddress(m, "CommDlgExtendedError");
    CloseHandle(CreateThread(NULL, 0, watchdog, NULL, 0, NULL));
    CreateDirectoryA("w2dlg", NULL); CloseHandle(CreateFileA("w2dlg\\data01.sav", GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL));
    o.lStructSize = 4; P("bad size: ret=%d err=%lx", pOpen(&o), pErr());
    run("cancel", 0, "", NULL, IDCANCEL, 0, MAX_PATH, NULL, 1);
    run("open existing", 0, "", "data01.sav", IDOK, OFN_FILEMUSTEXIST, MAX_PATH, NULL, 1);
    run("open no ext", 0, "", "data01", IDOK, OFN_FILEMUSTEXIST, MAX_PATH, "sav", 1);
    run("open preset", 0, "data01.sav", NULL, IDOK, OFN_HIDEREADONLY, MAX_PATH, NULL, 1);
    run("save new no ext", 1, "", "slot2", IDOK, 0, MAX_PATH, "sav", 1);
    run("save new filter ext", 1, "", "slot2", IDOK, 0, MAX_PATH, "dat", 1);
    run("save filter all", 1, "", "slot2", IDOK, 0, MAX_PATH, "dat", 2);
    run("save no defext", 1, "", "slot2", IDOK, 0, MAX_PATH, NULL, 1);
    run("save japanese", 1, "", "\x95\xdb\x91\xb6\x95\\", IDOK, OFN_NOCHANGEDIR, MAX_PATH, "sav", 1);
    run("buffer small", 0, "", "data01.sav", IDOK, 0, 8, NULL, 1);
    P("small buffer f: %02x %02x", (BYTE)f[0], (BYTE)f[1]);
    DeleteFileA("w2dlg\\data01.sav"); RemoveDirectoryA("w2dlg");
    return 0;
}
