#include "w2.h"
#include <commctrl.h>
#include <prsht.h>
/* Property sheets (engine settings windows): page notifications, button order and return values. */
static int step, apply_ret;
static INT_PTR (WINAPI *pSheet)(LPCPROPSHEETHEADERA);
static HWND sheet;
static const char *psn(int c)
{
    static char b[16];
    switch (c) { case PSN_SETACTIVE: return "setactive"; case PSN_KILLACTIVE: return "killactive"; case PSN_APPLY: return "apply";
    case PSN_RESET: return "reset"; case PSN_QUERYCANCEL: return "querycancel"; case PSN_WIZFINISH: return "finish"; }
    sprintf(b, "%d", c); return b;
}
static INT_PTR CALLBACK page(HWND h, UINT m, WPARAM wp, LPARAM lp)
{
    int n = m == WM_INITDIALOG ? (int)((PROPSHEETPAGEA *)lp)->lParam : (int)GetWindowLongPtrA(h, GWLP_USERDATA);
    if (m == WM_INITDIALOG) { SetWindowLongPtrA(h, GWLP_USERDATA, n); logf_(" p%d.init", n); return TRUE; }
    if (m == WM_DESTROY) logf_(" p%d.destroy", n);
    if (m == WM_NOTIFY)
    {
        NMHDR *hdr = (NMHDR *)lp; sheet = GetParent(h); logf_(" p%d.%s", n, psn(hdr->code));
        if (hdr->code == PSN_APPLY) { logf_("(%d)", (int)((PSHNOTIFY *)lp)->lParam); SetWindowLongPtrA(h, DWLP_MSGRESULT, apply_ret); return TRUE; }
    }
    return FALSE;
}
static void CALLBACK timer(HWND h, UINT m, UINT_PTR id, DWORD t)
{
    if (!sheet) return;
    switch (step++)
    {
    case 0: flushlog("open"); P("apply enabled=%d", IsWindowEnabled(GetDlgItem(sheet, 0x3021))); SendMessageA(sheet, PSM_SETCURSEL, 1, 0); flushlog("setcursel 1"); break;
    case 1: SendMessageA(sheet, PSM_CHANGED, (WPARAM)GetParent(GetFocus()), 0); SendMessageA(sheet, PSM_CHANGED, SendMessageA(sheet, PSM_GETCURRENTPAGEHWND, 0, 0), 0); P("apply enabled=%d", IsWindowEnabled(GetDlgItem(sheet, 0x3021))); SendMessageA(sheet, WM_COMMAND, 0x3021, 0); flushlog("apply button"); P("apply enabled=%d", IsWindowEnabled(GetDlgItem(sheet, 0x3021))); break;
    case 2: SendMessageA(sheet, PSM_SETCURSEL, 0, 0); flushlog("setcursel 0"); PostMessageA(sheet, PSM_PRESSBUTTON, apply_ret == -99 ? PSBTN_CANCEL : PSBTN_OK, 0); break;
    case 8: P("stuck"); DestroyWindow(sheet); break;
    }
}
static void run(const char *label, int aret)
{
    static DWORD tmpl[64]; DLGTEMPLATE *d = (DLGTEMPLATE *)tmpl; PROPSHEETPAGEA p[2] = {{0}}; PROPSHEETHEADERA h = {0}; UINT_PTR t; INT_PTR r; int i;
    d->style = WS_CHILD; d->cx = 150; d->cy = 80;
    for (i = 0; i < 2; i++) { p[i].dwSize = sizeof(p[i]); p[i].dwFlags = PSP_DLGINDIRECT | PSP_USETITLE; p[i].pResource = d; p[i].pszTitle = i ? "B" : "A"; p[i].pfnDlgProc = page; p[i].lParam = i; }
    h.dwSize = sizeof(h); h.dwFlags = PSH_PROPSHEETPAGE; h.pszCaption = "cap"; h.nPages = 2; h.ppsp = p;
    step = 0; apply_ret = aret; sheet = 0; msglog[0] = 0;
    t = SetTimer(NULL, 0, 250, timer);
    r = pSheet(&h);
    KillTimer(NULL, t);
    flushlog(label); P("%s: ret=%d", label, (int)r);
}
int main(void)
{
    HMODULE m = LoadLibraryA("comctl32.dll");
    void (WINAPI *init)(void) = (void *)GetProcAddress(m, "InitCommonControls");
    pSheet = (void *)GetProcAddress(m, "PropertySheetA");
    init();
    run("ok", PSNRET_NOERROR);
    run("cancel", -99);
    return 0;
}
