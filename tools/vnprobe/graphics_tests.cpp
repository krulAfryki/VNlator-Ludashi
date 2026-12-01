// Rendering APIs: Direct3D 9 (most VN engines), DirectDraw (older engines, VMR7), OpenGL,
// Direct3D 11. Each test renders the probe colour and reads it back through the API, then
// reports what the screen shows.
#include "common.h"
#include <d3d9.h>
#include <ddraw.h>
#include <d3d11.h>
#include <GL/gl.h>

static Result d3d9Caps() {
    CP<IDirect3D9> d3d(Direct3DCreate9(D3D_SDK_VERSION));
    if (!d3d) return res(ST_FAIL, "Direct3DCreate9 failed");
    D3DADAPTER_IDENTIFIER9 id = {};
    d3d->GetAdapterIdentifier(0, 0, &id);
    D3DCAPS9 caps = {};
    HRESULT hr = d3d->GetDeviceCaps(0, D3DDEVTYPE_HAL, &caps);
    D3DDISPLAYMODE mode; d3d->GetAdapterDisplayMode(0, &mode);
    struct { D3DFORMAT f; const char* n; } fmts[] = {
        {D3DFMT_A8R8G8B8, "A8R8G8B8"}, {D3DFMT_X8R8G8B8, "X8R8G8B8"}, {D3DFMT_R5G6B5, "R5G6B5"}, {D3DFMT_A1R5G5B5, "A1R5G5B5"},
        {D3DFMT_A4R4G4B4, "A4R4G4B4"}, {D3DFMT_A8, "A8"}, {D3DFMT_L8, "L8"}, {D3DFMT_A8L8, "A8L8"}, {D3DFMT_P8, "P8"},
        {D3DFMT_DXT1, "DXT1"}, {D3DFMT_DXT3, "DXT3"}, {D3DFMT_DXT5, "DXT5"}, {D3DFMT_A8B8G8R8, "A8B8G8R8"},
        {D3DFMT_A16B16G16R16F, "RGBA16F"}};
    std::string missing;
    for (auto& f : fmts)
        if (FAILED(d3d->CheckDeviceFormat(0, D3DDEVTYPE_HAL, mode.Format, 0, D3DRTYPE_TEXTURE, f.f))) missing += std::string(f.n) + " ";
    UINT modes = d3d->GetAdapterModeCount(0, D3DFMT_X8R8G8B8);
    return res(SUCCEEDED(hr) ? ST_INFO : ST_FAIL, "'%s' (driver %s, %04lx:%04lx) VS %lu.%lu PS %lu.%lu maxTex=%lux%lu NPOT=%s modes=%u missing tex formats: %s",
               id.Description, id.Driver, id.VendorId, id.DeviceId, (caps.VertexShaderVersion >> 8) & 255, caps.VertexShaderVersion & 255,
               (caps.PixelShaderVersion >> 8) & 255, caps.PixelShaderVersion & 255, caps.MaxTextureWidth, caps.MaxTextureHeight,
               (caps.TextureCaps & D3DPTEXTURECAPS_POW2) ? ((caps.TextureCaps & D3DPTEXTURECAPS_NONPOW2CONDITIONAL) ? "conditional" : "no") : "yes",
               modes, missing.empty() ? "none" : missing.c_str());
}

struct TexV { float x, y, z, rhw, u, v; };

static HRESULT d3d9Draw(IDirect3DDevice9* dev, int w, int h, IDirect3DTexture9* tex) {
    dev->Clear(0, NULL, D3DCLEAR_TARGET, D3DCOLOR_XRGB(32, 48, 64), 1, 0);
    HRESULT hr = dev->BeginScene();
    if (FAILED(hr)) return hr;
    float x0 = w / 4.f, y0 = h / 4.f, x1 = w * 3 / 4.f, y1 = h * 3 / 4.f;
    TexV q[4] = {{x0, y0, 0, 1, 0, 0}, {x1, y0, 0, 1, 1, 0}, {x0, y1, 0, 1, 0, 1}, {x1, y1, 0, 1, 1, 1}};
    dev->SetRenderState(D3DRS_LIGHTING, FALSE);
    dev->SetRenderState(D3DRS_CULLMODE, D3DCULL_NONE);
    dev->SetRenderState(D3DRS_ALPHABLENDENABLE, TRUE);
    dev->SetRenderState(D3DRS_SRCBLEND, D3DBLEND_SRCALPHA);
    dev->SetRenderState(D3DRS_DESTBLEND, D3DBLEND_INVSRCALPHA);
    dev->SetTexture(0, tex);
    dev->SetFVF(D3DFVF_XYZRHW | D3DFVF_TEX1);
    hr = dev->DrawPrimitiveUP(D3DPT_TRIANGLESTRIP, 2, q, sizeof(TexV));
    dev->EndScene();
    return hr;
}

static bool readRT(IDirect3DDevice9* dev, int w, int h, int& r, int& g, int& b, HRESULT& hr) {
    r = g = b = -1;
    CP<IDirect3DSurface9> bb, sys;
    if (FAILED(hr = dev->GetBackBuffer(0, 0, D3DBACKBUFFER_TYPE_MONO, &bb))) return false;
    D3DSURFACE_DESC d; bb->GetDesc(&d);
    if (FAILED(hr = dev->CreateOffscreenPlainSurface(d.Width, d.Height, d.Format, D3DPOOL_SYSTEMMEM, &sys, NULL))) return false;
    if (FAILED(hr = dev->GetRenderTargetData(bb, sys))) return false;
    D3DLOCKED_RECT lr;
    if (FAILED(hr = sys->LockRect(&lr, NULL, D3DLOCK_READONLY))) return false;
    const BYTE* p = (const BYTE*)lr.pBits + (h / 2) * lr.Pitch + (w / 2) * 4;
    b = p[0]; g = p[1]; r = p[2];
    sys->UnlockRect();
    return true;
}

static Result d3d9Window(bool child) {
    const int W = 640, H = 360;
    HWND top = makeWindow(child ? "VNprobe D3D9 child" : "VNprobe D3D9", W, H), target = top;
    if (child) {
        // Movie players and some engines render with D3D into a child window (Wine renders
        // those offscreen and copies them into the toplevel).
        target = CreateWindowA("VNprobeWnd", "", WS_CHILD | WS_VISIBLE | WS_CLIPSIBLINGS, 0, 0, W, H, top, NULL, GetModuleHandleW(NULL), NULL);
        pump(30);
    }
    CP<IDirect3D9> d3d(Direct3DCreate9(D3D_SDK_VERSION));
    D3DPRESENT_PARAMETERS pp = {};
    pp.Windowed = TRUE; pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.BackBufferWidth = W; pp.BackBufferHeight = H;
    pp.BackBufferFormat = D3DFMT_X8R8G8B8; pp.hDeviceWindow = target; pp.PresentationInterval = D3DPRESENT_INTERVAL_ONE;
    CP<IDirect3DDevice9> dev;
    HRESULT hr = d3d->CreateDevice(0, D3DDEVTYPE_HAL, target, D3DCREATE_HARDWARE_VERTEXPROCESSING | D3DCREATE_FPU_PRESERVE | D3DCREATE_MULTITHREADED, &pp, &dev);
    if (FAILED(hr)) hr = d3d->CreateDevice(0, D3DDEVTYPE_HAL, target, D3DCREATE_SOFTWARE_VERTEXPROCESSING, &pp, &dev);
    if (FAILED(hr)) { closeWindow(top); return res(ST_FAIL, "CreateDevice %s", hrs(hr).c_str()); }
    CP<IDirect3DTexture9> tex;
    hr = dev->CreateTexture(64, 64, 1, 0, D3DFMT_A8R8G8B8, D3DPOOL_MANAGED, &tex, NULL);
    D3DLOCKED_RECT lr;
    if (SUCCEEDED(hr) && SUCCEEDED(tex->LockRect(0, &lr, NULL, 0))) {
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) ((DWORD*)((BYTE*)lr.pBits + y * lr.Pitch))[x] = 0xff000000 | (EXP_R << 16) | (EXP_G << 8) | EXP_B;
        tex->UnlockRect(0);
    }
    hr = d3d9Draw(dev, W, H, tex);
    int r, g, b; HRESULT rhr = S_OK;
    readRT(dev, W, H, r, g, b, rhr);
    dev->Present(NULL, NULL, NULL, NULL);
    // Present rate with vsync (shows the compositor's pacing).
    double t0 = nowMs(); int n = 0;
    while (nowMs() - t0 < 1000) { d3d9Draw(dev, W, H, tex); if (FAILED(dev->Present(NULL, NULL, NULL, NULL))) break; n++; MSG m; while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) DispatchMessageW(&m); }
    double fps = n * 1000.0 / (nowMs() - t0);
    pump(150);
    std::string scr = screenInfo(target);
    // Reset (window resize / mode change)
    pp.BackBufferWidth = 800; pp.BackBufferHeight = 600;
    HRESULT reset = dev->Reset(&pp);
    dev.reset(); tex.reset();
    closeWindow(top);
    const char* j = judgeColor(r, g, b);
    Status st = strcmp(j, "ok") ? ST_FAIL : FAILED(reset) ? ST_WARN : ST_PASS;
    return res(st, "textured quad readback=%s(%s)%s present=%.0f fps(vsync) reset=%s %s", rgbStr(r, g, b).c_str(), j,
               FAILED(rhr) ? (" readHr=" + hrs(rhr)).c_str() : "", fps, hrs(reset).c_str(), scr.c_str());
}

static Result d3d9Ex() {
    typedef HRESULT (WINAPI *PEx)(UINT, IDirect3D9Ex**);
    PEx create = (PEx)GetProcAddress(GetModuleHandleA("d3d9.dll"), "Direct3DCreate9Ex");
    if (!create) return res(ST_INFO, "no Direct3DCreate9Ex");
    CP<IDirect3D9Ex> d3d;
    HRESULT hr = create(D3D_SDK_VERSION, &d3d);
    if (FAILED(hr)) return res(ST_FAIL, "Direct3DCreate9Ex %s", hrs(hr).c_str());
    HWND h = makeWindow("VNprobe D3D9Ex", 320, 240);
    D3DPRESENT_PARAMETERS pp = {};
    pp.Windowed = TRUE; pp.SwapEffect = D3DSWAPEFFECT_FLIPEX; pp.BackBufferCount = 2; pp.BackBufferWidth = 320; pp.BackBufferHeight = 240;
    pp.BackBufferFormat = D3DFMT_X8R8G8B8; pp.hDeviceWindow = h;
    CP<IDirect3DDevice9Ex> dev;
    hr = d3d->CreateDeviceEx(0, D3DDEVTYPE_HAL, h, D3DCREATE_HARDWARE_VERTEXPROCESSING, &pp, NULL, &dev);
    if (SUCCEEDED(hr)) {
        dev->Clear(0, NULL, D3DCLEAR_TARGET, D3DCOLOR_XRGB(EXP_R, EXP_G, EXP_B), 1, 0);
        hr = dev->PresentEx(NULL, NULL, NULL, NULL, 0);
        pump(150);
    }
    std::string scr = screenInfo(h);
    dev.reset();
    closeWindow(h);
    return res(SUCCEEDED(hr) ? ST_PASS : ST_FAIL, "FLIPEX device + PresentEx %s %s", hrs(hr).c_str(), scr.c_str());
}

// ---- DirectDraw ----
static DWORD packColor(const DDPIXELFORMAT& pf, int r, int g, int b) {
    auto put = [](DWORD mask, int v) -> DWORD {
        if (!mask) return 0;
        int shift = 0; while (!((mask >> shift) & 1)) shift++;
        int bits = 0; while ((mask >> (shift + bits)) & 1) bits++;
        return ((DWORD)(v >> (8 - bits)) << shift) & mask;
    };
    return put(pf.dwRBitMask, r) | put(pf.dwGBitMask, g) | put(pf.dwBBitMask, b);
}
static int unpack(DWORD mask, DWORD v) {
    if (!mask) return 0;
    int shift = 0; while (!((mask >> shift) & 1)) shift++;
    int bits = 0; while ((mask >> (shift + bits)) & 1) bits++;
    return (int)(((v & mask) >> shift) * 255 / ((1u << bits) - 1));
}

static HRESULT WINAPI countMode(LPDDSURFACEDESC2, LPVOID c) { ++*(int*)c; return DDENUMRET_OK; }

static Result ddraw() {
    typedef HRESULT (WINAPI *PCreate)(GUID*, LPVOID*, REFIID, IUnknown*);
    HMODULE m = LoadLibraryA("ddraw.dll");
    PCreate create = m ? (PCreate)GetProcAddress(m, "DirectDrawCreateEx") : NULL;
    if (!create) return res(ST_FAIL, "ddraw.dll / DirectDrawCreateEx missing");
    CP<IDirectDraw7> dd;
    HRESULT hr = create(NULL, PPV(dd), IID_IDirectDraw7, NULL);
    if (FAILED(hr)) return res(ST_FAIL, "DirectDrawCreateEx %s", hrs(hr).c_str());
    HWND h = makeWindow("VNprobe DirectDraw", 320, 240);
    hr = dd->SetCooperativeLevel(h, DDSCL_NORMAL);
    DDSURFACEDESC2 sd = {}; sd.dwSize = sizeof sd; sd.dwFlags = DDSD_CAPS; sd.ddsCaps.dwCaps = DDSCAPS_PRIMARYSURFACE;
    CP<IDirectDrawSurface7> prim, off;
    HRESULT hp = dd->CreateSurface(&sd, &prim, NULL);
    CP<IDirectDrawClipper> clip;
    if (SUCCEEDED(hp) && SUCCEEDED(dd->CreateClipper(0, &clip, NULL))) { clip->SetHWnd(0, h); prim->SetClipper(clip); }
    sd = {}; sd.dwSize = sizeof sd; sd.dwFlags = DDSD_CAPS | DDSD_WIDTH | DDSD_HEIGHT; sd.dwWidth = 64; sd.dwHeight = 64;
    sd.ddsCaps.dwCaps = DDSCAPS_OFFSCREENPLAIN;
    HRESULT ho = dd->CreateSurface(&sd, &off, NULL);
    int r = -1, g = -1, b = -1; HRESULT hb = E_FAIL, hdc = E_FAIL, hblt = E_FAIL; DWORD bpp = 0;
    if (SUCCEEDED(ho)) {
        DDPIXELFORMAT pf = {}; pf.dwSize = sizeof pf; off->GetPixelFormat(&pf); bpp = pf.dwRGBBitCount;
        DDBLTFX fx = {}; fx.dwSize = sizeof fx; fx.dwFillColor = packColor(pf, EXP_R, EXP_G, EXP_B);
        hb = off->Blt(NULL, NULL, NULL, DDBLT_COLORFILL | DDBLT_WAIT, &fx);
        DDSURFACEDESC2 ld = {}; ld.dwSize = sizeof ld;
        if (SUCCEEDED(off->Lock(NULL, &ld, DDLOCK_WAIT | DDLOCK_READONLY, NULL))) {
            const BYTE* p = (const BYTE*)ld.lpSurface + 32 * ld.lPitch + 32 * (bpp / 8);
            DWORD v = bpp == 32 ? *(const DWORD*)p : bpp == 16 ? *(const WORD*)p : (p[0] | (p[1] << 8) | (p[2] << 16));
            r = unpack(pf.dwRBitMask, v); g = unpack(pf.dwGBitMask, v); b = unpack(pf.dwBBitMask, v);
            off->Unlock(NULL);
        }
        HDC sdc; hdc = off->GetDC(&sdc);   // engines draw text on surfaces with GDI
        if (SUCCEEDED(hdc)) { SetBkMode(sdc, TRANSPARENT); TextOutA(sdc, 2, 2, "VN", 2); off->ReleaseDC(sdc); }
        if (SUCCEEDED(hp)) {
            RECT rc; GetClientRect(h, &rc);
            POINT p0 = {0, 0}; ClientToScreen(h, &p0); OffsetRect(&rc, p0.x, p0.y);
            hblt = prim->Blt(&rc, off, NULL, DDBLT_WAIT, NULL);
        }
    }
    pump(150);
    std::string scr = screenInfo(h);
    int modes = 0;
    dd->EnumDisplayModes(0, NULL, &modes, countMode);
    off.reset(); prim.reset(); clip.reset(); dd.reset();
    closeWindow(h);
    const char* j = judgeColor(r, g, b);
    Status st = FAILED(hp) || FAILED(ho) || strcmp(j, "ok") || FAILED(hblt) ? ST_FAIL : FAILED(hdc) ? ST_WARN : ST_PASS;
    return res(st, "coop=%s primary=%s offscreen(%lubpp)=%s fill=%s read=%s(%s) GetDC=%s blt-to-window=%s modes=%d %s",
               hrs(hr).c_str(), hrs(hp).c_str(), bpp, hrs(ho).c_str(), hrs(hb).c_str(), rgbStr(r, g, b).c_str(), j,
               hrs(hdc).c_str(), hrs(hblt).c_str(), modes, scr.c_str());
}

// ---- OpenGL ----
static Result opengl() {
    HWND h = makeWindow("VNprobe OpenGL", 320, 240);
    HDC dc = GetDC(h);
    PIXELFORMATDESCRIPTOR pfd = {sizeof pfd, 1, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER, PFD_TYPE_RGBA, 32};
    pfd.cDepthBits = 24;
    int pf = ChoosePixelFormat(dc, &pfd);
    BOOL set = pf && SetPixelFormat(dc, pf, &pfd);
    HGLRC rc = set ? wglCreateContext(dc) : NULL;
    if (!rc || !wglMakeCurrent(dc, rc)) { ReleaseDC(h, dc); closeWindow(h); return res(ST_FAIL, "no GL context (pf=%d set=%d)", pf, set); }
    std::string info = fmt("'%s' / '%s' / %s", (const char*)glGetString(GL_VENDOR), (const char*)glGetString(GL_RENDERER), (const char*)glGetString(GL_VERSION));
    glClearColor(EXP_R / 255.f, EXP_G / 255.f, EXP_B / 255.f, 1);
    glClear(GL_COLOR_BUFFER_BIT);
    BYTE px[4] = {};
    glReadBuffer(GL_BACK);
    glReadPixels(160, 120, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
    BYTE bgra[4] = {};
    glReadPixels(160, 120, 1, 1, 0x80E1 /* GL_BGRA */, GL_UNSIGNED_BYTE, bgra);
    // Texture upload + draw + read: what engines that render through GL and read back see.
    GLuint tex = 0; BYTE texel[4] = {EXP_R, EXP_G, EXP_B, 255}, px2[4] = {};
    glGenTextures(1, &tex); glBindTexture(GL_TEXTURE_2D, tex);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, texel);
    glClearColor(0, 0, 0, 1); glClear(GL_COLOR_BUFFER_BIT);
    glEnable(GL_TEXTURE_2D);
    glBegin(GL_QUADS); glTexCoord2f(0, 0); glVertex2f(-1, -1); glTexCoord2f(1, 0); glVertex2f(1, -1); glTexCoord2f(1, 1); glVertex2f(1, 1); glTexCoord2f(0, 1); glVertex2f(-1, 1); glEnd();
    glReadPixels(160, 120, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px2);
    glDisable(GL_TEXTURE_2D); glDeleteTextures(1, &tex);
    std::string extra = fmt(" BGRA-read=%02x%02x%02x(as RGB) texture-draw-read=%s(%s)", bgra[2], bgra[1], bgra[0], rgbStr(px2[0], px2[1], px2[2]).c_str(), judgeColor(px2[0], px2[1], px2[2]));
    glClearColor(EXP_R / 255.f, EXP_G / 255.f, EXP_B / 255.f, 1);
    SwapBuffers(dc);
    double t0 = nowMs(); int n = 0;
    while (nowMs() - t0 < 700) { glClear(GL_COLOR_BUFFER_BIT); SwapBuffers(dc); n++; }
    double fps = n * 1000.0 / (nowMs() - t0);
    pump(150);
    std::string scr = screenInfo(h);
    wglMakeCurrent(NULL, NULL); wglDeleteContext(rc); ReleaseDC(h, dc);
    closeWindow(h);
    const char* j = judgeColor(px[0], px[1], px[2]);
    return res(strcmp(j, "ok") ? ST_FAIL : ST_PASS, "%s glReadPixels(clear)=%s(%s)%s swap=%.0f fps %s", info.c_str(), rgbStr(px[0], px[1], px[2]).c_str(), j, extra.c_str(), fps, scr.c_str());
}

// ---- Direct3D 11 ----
static Result d3d11() {
    HMODULE m = LoadLibraryA("d3d11.dll");
    auto create = m ? (PFN_D3D11_CREATE_DEVICE_AND_SWAP_CHAIN)GetProcAddress(m, "D3D11CreateDeviceAndSwapChain") : NULL;
    if (!create) return res(ST_FAIL, "d3d11.dll missing");
    HWND h = makeWindow("VNprobe D3D11", 320, 240);
    DXGI_SWAP_CHAIN_DESC sd = {};
    sd.BufferDesc.Width = 320; sd.BufferDesc.Height = 240; sd.BufferDesc.Format = DXGI_FORMAT_R8G8B8A8_UNORM;
    sd.SampleDesc.Count = 1; sd.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT; sd.BufferCount = 1; sd.OutputWindow = h; sd.Windowed = TRUE;
    CP<IDXGISwapChain> sc; CP<ID3D11Device> dev; CP<ID3D11DeviceContext> ctx; D3D_FEATURE_LEVEL fl;
    HRESULT hr = create(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL, 0, NULL, 0, D3D11_SDK_VERSION, &sd, &sc, &dev, &fl, &ctx);
    if (FAILED(hr)) { closeWindow(h); return res(ST_FAIL, "D3D11CreateDeviceAndSwapChain %s", hrs(hr).c_str()); }
    CP<ID3D11Texture2D> bb, st;
    sc->GetBuffer(0, __uuidof(ID3D11Texture2D), PPV(bb));
    CP<ID3D11RenderTargetView> rtv;
    dev->CreateRenderTargetView(bb, NULL, &rtv);
    float col[4] = {EXP_R / 255.f, EXP_G / 255.f, EXP_B / 255.f, 1};
    ctx->ClearRenderTargetView(rtv, col);
    D3D11_TEXTURE2D_DESC d; bb->GetDesc(&d);
    d.Usage = D3D11_USAGE_STAGING; d.BindFlags = 0; d.CPUAccessFlags = D3D11_CPU_ACCESS_READ; d.MiscFlags = 0;
    int r = -1, g = -1, b = -1;
    if (SUCCEEDED(dev->CreateTexture2D(&d, NULL, &st))) {
        ctx->CopyResource(st, bb);
        D3D11_MAPPED_SUBRESOURCE ms;
        if (SUCCEEDED(ctx->Map(st, 0, D3D11_MAP_READ, 0, &ms))) {
            const BYTE* p = (const BYTE*)ms.pData + 120 * ms.RowPitch + 160 * 4;
            r = p[0]; g = p[1]; b = p[2];
            ctx->Unmap(st, 0);
        }
    }
    hr = sc->Present(1, 0);
    pump(150);
    std::string scr = screenInfo(h);
    rtv.reset(); st.reset(); bb.reset(); ctx.reset(); sc.reset(); dev.reset();
    closeWindow(h);
    const char* j = judgeColor(r, g, b);
    return res(strcmp(j, "ok") || FAILED(hr) ? ST_FAIL : ST_PASS, "feature level %x.%x readback=%s(%s) present=%s %s",
               (fl >> 12) & 15, (fl >> 8) & 15, rgbStr(r, g, b).c_str(), j, hrs(hr).c_str(), scr.c_str());
}

void registerGraphicsTests() {
    addTest("d3d9.caps", NULL, 10000, d3d9Caps);
    addTest("d3d9.window", "KiriKiri, CatSystem2, Siglus, most engines", 20000, [] { return d3d9Window(false); });
    addTest("d3d9.child_window", "movie players drawing into a child window (krmovie)", 20000, [] { return d3d9Window(true); });
    addTest("d3d9.ex", "newer engines using D3D9Ex", 15000, d3d9Ex);
    addTest("ddraw.window", "older engines, VMR7 movies", 15000, ddraw);
    addTest("gl.window", "OpenGL engines", 15000, opengl);
    addTest("d3d11.window", "newer engines", 15000, d3d11);
}
