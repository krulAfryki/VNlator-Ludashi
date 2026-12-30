#include "w2.h"
/* Activation and focus between a game window, its owned dialogs and a second window. */
static HWND a, b, o, c;
static void state(const char *label)
{
    pump(100);
    flushlog(label);
    P(" active=%s focus=%s fg=%s top=%s lastpopup(A)=%s", wname(GetActiveWindow()), wname(GetFocus()), wname(GetForegroundWindow()),
      wname(GetTopWindow(NULL)), wname(GetLastActivePopup(a)));
}

int main(void)
{
    a = mkwin("w2a", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 20, 20, 400, 300, NULL); setname(0, a, "A");
    b = mkwin("w2b", WS_OVERLAPPEDWINDOW, 0, 120, 120, 300, 200, NULL); setname(1, b, "B");
    o = mkwin("w2o", WS_POPUP | WS_CAPTION, 0, 60, 60, 200, 100, a); setname(2, o, "O");
    c = mkwin("w2k", WS_CHILD | WS_VISIBLE, 0, 10, 10, 100, 100, a); setname(3, c, "C");
    pump(200);
    logging = 1;
    SetForegroundWindow(a); state("fg A");
    SetFocus(c); state("focus C");
    ShowWindow(b, SW_SHOW); state("show B");
    SetActiveWindow(a); state("active A");
    SetFocus(c); state("focus C again");
    ShowWindow(o, SW_SHOW); state("show owned O");
    EnableWindow(a, FALSE); state("disable A");
    EnableWindow(a, TRUE); state("enable A");
    DestroyWindow(o); setname(2, NULL, "O"); state("destroy O");
    SetFocus(NULL); state("focus NULL");
    SetFocus(a); state("focus A");
    ShowWindow(a, SW_HIDE); state("hide A");
    ShowWindow(a, SW_SHOW); state("show A");
    EnableWindow(a, FALSE); SetActiveWindow(b); state("active B with A disabled");
    DestroyWindow(b); setname(1, NULL, "B"); state("destroy B");
    EnableWindow(a, TRUE); ShowWindow(a, SW_MINIMIZE); state("min A");
    ShowWindow(a, SW_RESTORE); state("restore A");
    DestroyWindow(a); state("destroy A");
    return 0;
}
