/* Window-system scenes for comparing X++ (tools/vnlab/xpp.sh) with Xvfb: Space advances.
 * i686-w64-mingw32-gcc -O1 -o scenes.exe xpp-scenes.c -lgdi32 -lmsimg32 -lopengl32 -mwindows */
#include <windows.h>
#include <GL/gl.h>
#include <stdio.h>

static int scene;
static HWND top, extra, child;
static HMENU bar;

static void text(HDC dc, int x, int y, const char *s) { TextOutA(dc, x, y, s, lstrlenA(s)); }

static void draw_primitives(HDC dc)
{
    int i;
    HPEN pens[6];
    HBRUSH hatch = CreateHatchBrush(HS_DIAGCROSS, RGB(0, 128, 0));
    for (i = 0; i < 5; i++) pens[i] = CreatePen(i, 1, RGB(200, 0, 0));
    pens[5] = CreatePen(PS_SOLID, 7, RGB(0, 0, 200));
    for (i = 0; i < 6; i++) { SelectObject(dc, pens[i]); MoveToEx(dc, 20, 30 + i * 10, NULL); LineTo(dc, 300, 30 + i * 10); }
    SelectObject(dc, hatch);
    Ellipse(dc, 20, 100, 140, 180);
    RoundRect(dc, 160, 100, 300, 180, 30, 30);
    SetROP2(dc, R2_XORPEN);
    MoveToEx(dc, 20, 100, NULL); LineTo(dc, 300, 180);
    Rectangle(dc, 60, 120, 220, 160);
    SetROP2(dc, R2_COPYPEN);
    PatBlt(dc, 320, 30, 100, 100, BLACKNESS);
    PatBlt(dc, 340, 50, 100, 100, DSTINVERT);
    BitBlt(dc, 450, 30, 140, 150, dc, 20, 30, SRCINVERT);
    StretchBlt(dc, 620, 30, 280, 100, dc, 20, 30, 140, 50, SRCCOPY);
    {
        TRIVERTEX v[2] = { {320, 200, 0xff00, 0, 0, 0}, {600, 260, 0, 0, 0xff00, 0} };
        GRADIENT_RECT r = { 0, 1 };
        GradientFill(dc, v, 2, &r, 1, GRADIENT_FILL_RECT_H);
    }
    {
        HDC mem = CreateCompatibleDC(dc);
        HBITMAP bmp = CreateCompatibleBitmap(dc, 100, 60);
        BLENDFUNCTION bf = { AC_SRC_OVER, 0, 128, 0 };
        RECT rc = { 0, 0, 100, 60 };
        HBRUSH y = CreateSolidBrush(RGB(255, 255, 0));
        SelectObject(mem, bmp);
        FillRect(mem, &rc, y);
        AlphaBlend(dc, 380, 230, 100, 60, mem, 0, 0, 100, 60, bf);
        TransparentBlt(dc, 500, 270, 100, 60, mem, 0, 0, 100, 60, RGB(0, 0, 0));
        DeleteObject(y); DeleteObject(bmp); DeleteDC(mem);
    }
    text(dc, 20, 200, "Primitives: ABC abc 123 \x82\xa0");
    for (i = 0; i < 6; i++) DeleteObject(pens[i]);
    DeleteObject(hatch);
}

static LRESULT CALLBACK popup_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp)
{
    if (msg == WM_PAINT)
    {
        PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps); RECT rc; HBRUSH b;
        GetClientRect(hwnd, &rc);
        b = CreateSolidBrush((COLORREF)GetWindowLongPtrA(hwnd, GWLP_USERDATA));
        FillRect(dc, &rc, b); DeleteObject(b);
        b = CreateSolidBrush(RGB(255, 0, 255)); /* colour key */
        { RECT in = { 40, 40, rc.right - 40, rc.bottom - 40 }; FillRect(dc, &in, b); }
        DeleteObject(b);
        text(dc, 5, 5, "popup");
        EndPaint(hwnd, &ps); return 0;
    }
    return DefWindowProcA(hwnd, msg, wp, lp);
}

static HWND popup(int x, int y, int w, int h, COLORREF color, DWORD ex)
{
    HWND hwnd = CreateWindowExA(ex | WS_EX_TOPMOST, "xpppopup", "popup", WS_POPUP, x, y, w, h, top, NULL,
                                GetModuleHandleA(NULL), NULL);
    SetWindowLongPtrA(hwnd, GWLP_USERDATA, color);
    return hwnd;
}

static void gl_child(void)
{
    PIXELFORMATDESCRIPTOR pfd = { sizeof(pfd), 1, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER, PFD_TYPE_RGBA, 32 };
    HDC dc; HGLRC rc;
    child = CreateWindowExA(0, "static", "", WS_CHILD | WS_VISIBLE, 400, 80, 300, 200, top, NULL, NULL, NULL);
    dc = GetDC(child);
    SetPixelFormat(dc, ChoosePixelFormat(dc, &pfd), &pfd);
    rc = wglCreateContext(dc);
    wglMakeCurrent(dc, rc);
    glClearColor(0.1f, 0.6f, 0.2f, 1); glClear(GL_COLOR_BUFFER_BIT);
    glBegin(GL_TRIANGLES); glColor3f(1, 0, 0); glVertex2f(-.8f, -.8f); glVertex2f(.8f, -.8f); glVertex2f(0, .8f); glEnd();
    SwapBuffers(dc);
}

static void next(void)
{
    scene++;
    if (extra) { DestroyWindow(extra); extra = NULL; }
    if (child) { DestroyWindow(child); child = NULL; }
    switch (scene)
    {
    case 1: break; /* primitives */
    case 2: /* SetWindowRgn: elliptic popup */
        extra = popup(200, 150, 400, 300, RGB(0, 160, 255), 0);
        SetWindowRgn(extra, CreateEllipticRgn(0, 0, 400, 300), TRUE);
        ShowWindow(extra, SW_SHOWNA);
        break;
    case 3: /* layered, colour key */
        extra = popup(200, 150, 400, 300, RGB(255, 160, 0), WS_EX_LAYERED);
        SetLayeredWindowAttributes(extra, RGB(255, 0, 255), 0, LWA_COLORKEY);
        ShowWindow(extra, SW_SHOWNA);
        break;
    case 4: /* layered, half transparent */
        extra = popup(200, 150, 400, 300, RGB(0, 0, 160), WS_EX_LAYERED);
        SetLayeredWindowAttributes(extra, 0, 128, LWA_ALPHA);
        ShowWindow(extra, SW_SHOWNA);
        break;
    case 5: /* UpdateLayeredWindow with per-pixel alpha */
    {
        BITMAPINFO bi = { { sizeof(BITMAPINFOHEADER), 300, -200, 1, 32, BI_RGB } };
        DWORD *bits; HDC screen = GetDC(0), mem = CreateCompatibleDC(screen);
        HBITMAP bmp = CreateDIBSection(screen, &bi, 0, (void **)&bits, NULL, 0);
        POINT pos = { 250, 200 }, src = { 0, 0 }; SIZE size = { 300, 200 };
        BLENDFUNCTION bf = { AC_SRC_OVER, 0, 255, AC_SRC_ALPHA };
        int x, y;
        for (y = 0; y < 200; y++) for (x = 0; x < 300; x++)
        {
            unsigned a = x < 100 ? 0 : x < 200 ? 128 : 255;
            bits[y * 300 + x] = a << 24 | (a / 2) << 8 | a; /* premultiplied */
        }
        SelectObject(mem, bmp);
        extra = popup(250, 200, 300, 200, 0, WS_EX_LAYERED);
        ShowWindow(extra, SW_SHOWNA);
        UpdateLayeredWindow(extra, screen, &pos, &size, mem, &src, 0, &bf, ULW_ALPHA);
        DeleteObject(bmp); DeleteDC(mem); ReleaseDC(0, screen);
        break;
    }
    case 6: gl_child(); break;
    case 7: /* popup menu */
    {
        HMENU m = CreatePopupMenu();
        AppendMenuA(m, 0, 1, "Save"); AppendMenuA(m, 0, 2, "Load"); AppendMenuA(m, MF_SEPARATOR, 0, NULL);
        AppendMenuA(m, MF_CHECKED, 3, "Auto mode");
        InvalidateRect(top, NULL, TRUE); UpdateWindow(top);
        TrackPopupMenu(m, TPM_LEFTALIGN, 300, 250, 0, top, NULL);
        DestroyMenu(m);
        return;
    }
    case 8: InvalidateRect(top, NULL, TRUE); UpdateWindow(top);
        MessageBoxA(top, "A message box\nwith two lines.", "Box", MB_YESNOCANCEL | MB_ICONQUESTION); return;
    case 9: /* 800x600 full screen */
    {
        DEVMODEA dm = { .dmSize = sizeof(dm), .dmPelsWidth = 800, .dmPelsHeight = 600, .dmFields = DM_PELSWIDTH | DM_PELSHEIGHT };
        ChangeDisplaySettingsA(&dm, CDS_FULLSCREEN);
        SetMenu(top, NULL);
        SetWindowLongA(top, GWL_STYLE, WS_POPUP | WS_VISIBLE);
        SetWindowPos(top, HWND_TOPMOST, 0, 0, 800, 600, SWP_FRAMECHANGED);
        break;
    }
    case 10: /* back to the window */
        ChangeDisplaySettingsA(NULL, 0);
        SetWindowLongA(top, GWL_STYLE, WS_OVERLAPPEDWINDOW | WS_VISIBLE);
        SetMenu(top, bar);
        SetWindowPos(top, HWND_NOTOPMOST, 100, 40, 960, 640, SWP_FRAMECHANGED);
        break;
    case 11: /* screen DC read back into the window */
    {
        HDC screen = GetDC(0), dc;
        InvalidateRect(top, NULL, TRUE); UpdateWindow(top);
        dc = GetDC(top);
        BitBlt(dc, 400, 250, 400, 300, screen, 0, 0, SRCCOPY);
        ReleaseDC(top, dc); ReleaseDC(0, screen);
        return;
    }
    case 12: /* move the window while another covers part of it, then scroll */
        SetWindowPos(top, 0, 160, 60, 0, 0, SWP_NOSIZE | SWP_NOZORDER);
        UpdateWindow(top);
        ScrollWindowEx(top, 50, 30, NULL, NULL, NULL, NULL, SW_INVALIDATE);
        UpdateWindow(top);
        return;
    default: DestroyWindow(top); return;
    }
    InvalidateRect(top, NULL, TRUE);
}

static LRESULT CALLBACK proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp)
{
    switch (msg)
    {
    case WM_KEYDOWN: if (wp == VK_SPACE) next(); return 0;
    case WM_PAINT:
    {
        PAINTSTRUCT ps; HDC dc = BeginPaint(hwnd, &ps); char buf[64];
        if (scene != 6) draw_primitives(dc);
        sprintf(buf, "scene %d", scene); text(dc, 20, 400, buf);
        EndPaint(hwnd, &ps); return 0;
    }
    case WM_DESTROY: PostQuitMessage(0); return 0;
    }
    return DefWindowProcA(hwnd, msg, wp, lp);
}

int WINAPI WinMain(HINSTANCE inst, HINSTANCE prev, LPSTR cmd, int show)
{
    WNDCLASSA wc = { 0, proc, 0, 0, inst, NULL, LoadCursorA(NULL, (char *)IDC_ARROW), (HBRUSH)(COLOR_WINDOW + 1), NULL, "xppscenes" };
    WNDCLASSA pc = { 0, popup_proc, 0, 0, inst, NULL, LoadCursorA(NULL, (char *)IDC_HAND), NULL, NULL, "xpppopup" };
    MSG msg;
    RegisterClassA(&wc); RegisterClassA(&pc);
    bar = CreateMenu(); AppendMenuA(bar, 0, 1, "File"); AppendMenuA(bar, 0, 2, "Help");
    top = CreateWindowA("xppscenes", "X server scenes", WS_OVERLAPPEDWINDOW | WS_VISIBLE, 100, 40, 960, 640, NULL, bar, inst, NULL);
    SetForegroundWindow(top);
    while (GetMessageA(&msg, NULL, 0, 0) > 0) { TranslateMessage(&msg); DispatchMessageA(&msg); }
    return 0;
}
