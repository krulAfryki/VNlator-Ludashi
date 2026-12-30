#include "w2.h"
/* Key messages and key state: skip keys (Ctrl, Space, Enter) and engines that poll GetAsyncKeyState. */
static HWND a;
static void key(int vk, int scan, DWORD flags)
{
    INPUT in = {0};
    in.type = INPUT_KEYBOARD; in.ki.wVk = vk; in.ki.wScan = scan; in.ki.dwFlags = flags;
    SendInput(1, &in, sizeof(in));
}
static void drain(const char *label)
{
    MSG msg; char s[2048] = "";
    Sleep(50);
    while (PeekMessageA(&msg, NULL, 0, 0, PM_REMOVE))
    {
        TranslateMessage(&msg);
        if (msg.message >= WM_KEYFIRST && msg.message <= WM_KEYLAST && strlen(s) < 1900)
            sprintf(s + strlen(s), " %s(%x,%08lx)", mname(msg.message), (int)msg.wParam, (long)msg.lParam);
        DispatchMessageA(&msg);
    }
    P("%s:%s", label, s);
}
static void tap(const char *label, int vk, int scan, DWORD flags)
{
    key(vk, scan, flags); key(vk, scan, flags | KEYEVENTF_KEYUP); drain(label);
}

int main(void)
{
    static const int vks[] = { VK_RETURN, VK_ESCAPE, VK_SPACE, VK_CONTROL, VK_LCONTROL, VK_RCONTROL, VK_SHIFT, VK_RSHIFT, VK_MENU, VK_UP, VK_DOWN, VK_PRIOR, VK_DELETE, VK_F5, VK_F12, VK_NUMPAD5, VK_DIVIDE, VK_TAB, VK_BACK, VK_LWIN, VK_SNAPSHOT, 'A', '1', VK_OEM_1, VK_OEM_5 };
    BYTE ks[256]; WORD ch[4]; char name[64]; int i; unsigned short s1, s2;
    a = mkwin("w2k", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 0, 20, 20, 300, 200, NULL);
    SetForegroundWindow(a); SetFocus(a); pump(300);
    P("layout=%08lx type=%d subtype=%d fkeys=%d", (long)(LONG_PTR)GetKeyboardLayout(0), GetKeyboardType(0), GetKeyboardType(1), GetKeyboardType(2));
    for (i = 0; i < (int)(sizeof(vks) / sizeof(vks[0])); i++)
    {
        UINT sc = MapVirtualKeyA(vks[i], 0), back = MapVirtualKeyA(sc, 1), ex = MapVirtualKeyA(vks[i], 4);
        name[0] = 0; GetKeyNameTextA(sc << 16, name, sizeof(name));
        P("vk %02x scan=%x ex=%x back=%x char=%x name=%s", vks[i], sc, ex, back, MapVirtualKeyA(vks[i], 2), name);
    }
    for (i = 0; i < (int)(sizeof(vks) / sizeof(vks[0])); i++)
        if (vks[i] != VK_LWIN && vks[i] != VK_SNAPSHOT && vks[i] != VK_MENU && vks[i] != VK_ESCAPE)
        { char l[16]; sprintf(l, "tap %02x", vks[i]); tap(l, vks[i], MapVirtualKeyA(vks[i], 0), 0); }
    tap("escape", VK_ESCAPE, 1, 0);
    tap("right ctrl ext", VK_CONTROL, 0x1d, KEYEVENTF_EXTENDEDKEY);
    tap("numpad enter", VK_RETURN, 0x1c, KEYEVENTF_EXTENDEDKEY);
    tap("vk without scan", VK_RETURN, 0, 0);
    tap("scan only A", 0, 0x1e, KEYEVENTF_SCANCODE);
    tap("scan only ext up", 0, 0x48, KEYEVENTF_SCANCODE | KEYEVENTF_EXTENDEDKEY);
    tap("unicode kana", 0, 0x3042, KEYEVENTF_UNICODE);
    key(VK_SPACE, 0x39, 0); key(VK_SPACE, 0x39, 0); key(VK_SPACE, 0x39, 0); drain("three downs no up");
    Sleep(800); drain("no autorepeat after injected down");
    key(VK_SPACE, 0x39, KEYEVENTF_KEYUP); drain("up");
    key(VK_SPACE, 0x39, KEYEVENTF_KEYUP); drain("second up");
    GetAsyncKeyState('Z');
    key('Z', 0x2c, 0); Sleep(30);
    s1 = GetAsyncKeyState('Z'); s2 = GetAsyncKeyState('Z');
    P("async held first=%04x second=%04x state-before-peek=%04x", s1, s2, (unsigned short)GetKeyState('Z'));
    drain("z down");
    P("state after=%04x", (unsigned short)GetKeyState('Z'));
    key('Z', 0x2c, KEYEVENTF_KEYUP); Sleep(30);
    P("async released=%04x", (unsigned short)GetAsyncKeyState('Z')); drain("z up");
    key('Z', 0x2c, 0); key('Z', 0x2c, KEYEVENTF_KEYUP); Sleep(30);
    s1 = GetAsyncKeyState('Z'); s2 = GetAsyncKeyState('Z');
    P("async tap missed first=%04x second=%04x", s1, s2); drain("tap");
    key(VK_LSHIFT, 0x2a, 0); Sleep(30); GetKeyboardState(ks);
    P("shift down async: shift=%04x lshift=%04x rshift=%04x", (unsigned short)GetAsyncKeyState(VK_SHIFT), (unsigned short)GetAsyncKeyState(VK_LSHIFT), (unsigned short)GetAsyncKeyState(VK_RSHIFT));
    drain("lshift"); GetKeyboardState(ks); P("kbstate shift=%02x lshift=%02x", ks[VK_SHIFT] & 0x80, ks[VK_LSHIFT] & 0x80);
    tap("shifted 1", '1', 2, 0);
    key(VK_LSHIFT, 0x2a, KEYEVENTF_KEYUP); drain("lshift up");
    keybd_event(VK_CONTROL, 0x1d, 0, 0); P("keybd_event async ctrl=%04x", (unsigned short)(GetAsyncKeyState(VK_CONTROL) & 0x8000));
    keybd_event(VK_CONTROL, 0x1d, KEYEVENTF_KEYUP, 0); drain("keybd_event");
    memset(ks, 0, sizeof(ks)); ch[0] = 0;
    i = ToAscii('A', 0x1e, ks, ch, 0); P("ToAscii a=%d %x", i, ch[0]);
    ks[VK_SHIFT] = 0x80; ch[0] = 0; i = ToAscii('A', 0x1e, ks, ch, 0); P("ToAscii A=%d %x", i, ch[0]);
    ks[VK_SHIFT] = 0; ks[VK_CONTROL] = 0x80; ch[0] = 0; i = ToAscii('A', 0x1e, ks, ch, 0); P("ToAscii ^A=%d %x", i, ch[0]);
    P("VkKeyScan a=%x A=%x \\=%x :=%x", VkKeyScanA('a'), VkKeyScanA('A'), VkKeyScanA('\\'), VkKeyScanA(':'));
    SetFocus(NULL); key(VK_RETURN, 0x1c, 0); key(VK_RETURN, 0x1c, KEYEVENTF_KEYUP); drain("no focus");
    return 0;
}
