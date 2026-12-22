// Repeats the GDI+ calls of KiriKiri's layerExDraw.dll and dumps the bitmaps.
// Also: nested metafile record/replay is checked by gm-gdiplus-nest.cpp.
// i686-w64-mingw32-g++ -O1 -static -municode gm-gdiplus-layerex.cpp -lgdiplus -lgdi32 -lole32 -o gm.exe
// usage: gm.exe <output dir>
#include <windows.h>
#include <objidl.h>
#include <gdiplus.h>
#include <stdio.h>
#include <string>
#include <vector>
using namespace Gdiplus;

#define W 640
#define H 480
static std::wstring out;
static FILE *lf;

static void savebmp(const wchar_t *name, unsigned char *top, int pitch)
{
    std::wstring path = out + L"\\" + name + L".bmp";
    FILE *f = _wfopen(path.c_str(), L"wb");
    BITMAPFILEHEADER fh = { 0x4d42, 54 + W*H*4, 0, 0, 54 };
    BITMAPINFOHEADER ih = { 40, W, -H, 1, 32 };
    fwrite(&fh, sizeof(fh), 1, f); fwrite(&ih, sizeof(ih), 1, f);
    for (int y = 0; y < H; y++) fwrite(top + y * pitch, 4, W, f);
    fclose(f);
}

struct Layer {
    std::vector<unsigned char> mem;
    unsigned char *top;
    int pitch;
    Bitmap *bmp;
    Graphics *g;
    Matrix transform, view, calc;
    Layer() : mem(W*H*4, 0) {
        pitch = -W*4; top = &mem[(H-1)*W*4];   // KiriKiri layers are bottom-up
        bmp = new Bitmap(W, H, pitch, PixelFormat32bppARGB, top);
        g = new Graphics(bmp);
        g->SetCompositingMode(CompositingModeSourceOver);
        g->SetTransform(&calc);
        Region clip(Rect(0,0,W,H));
        g->SetClip(&clip);
    }
    ~Layer() { delete g; delete bmp; }
};

struct DrawInfo { int type; float ox, oy; Pen *pen; Brush *brush; };

static void rectlog(const char *what, const RectF &r)
{
    fprintf(lf, "%s: %.2f %.2f %.2f %.2f\n", what, r.X, r.Y, r.Width, r.Height);
}

// layerExDraw::_drawPath
static void drawPath(Layer &l, Graphics *meta, const std::vector<DrawInfo> &app, const GraphicsPath &path, const char *label)
{
    RectF rect; bool first = true;
    for (size_t i = 0; i < app.size(); i++) {
        const DrawInfo &d = app[i];
        Matrix matrix(1,0,0,1,d.ox,d.oy);
        Graphics *targets[2] = { l.g, meta };
        for (int t = 0; t < 2; t++) {
            Graphics *g = targets[t];
            if (!g) continue;
            GraphicsContainer c = g->BeginContainer();
            g->MultiplyTransform(&matrix);
            g->SetSmoothingMode(SmoothingModeAntiAlias);
            Status s = d.type == 0 ? g->DrawPath(d.pen, &path) : g->FillPath(d.brush, &path);
            if (s != Ok) fprintf(lf, "%s: draw status %d (target %d)\n", label, s, t);
            g->EndContainer(c);
        }
        matrix.Multiply(&l.calc, MatrixOrderAppend);
        RectF r;
        path.GetBounds(&r, &matrix, d.type == 0 ? d.pen : NULL);
        if (first) { rect = r; first = false; } else RectF::Union(rect, rect, r);
    }
    rectlog(label, rect);
}

static std::vector<DrawInfo> penApp(Pen *p) { std::vector<DrawInfo> v; DrawInfo d = {0,0,0,p,0}; v.push_back(d); return v; }
static std::vector<DrawInfo> boxApp(Brush *b, Pen *p)
{
    std::vector<DrawInfo> v;
    DrawInfo s = {1,4,4,0,new SolidBrush(Color(0x80000000))}; v.push_back(s);   // shadow with offset
    DrawInfo f = {1,0,0,0,b}; v.push_back(f);
    DrawInfo o = {0,0,0,p,0}; v.push_back(o);
    return v;
}

static void roundRect(GraphicsPath &p, float x, float y, float w, float h, float r)
{
    p.AddArc(x, y, r*2, r*2, 180, 90);
    p.AddArc(x+w-r*2, y, r*2, r*2, 270, 90);
    p.AddArc(x+w-r*2, y+h-r*2, r*2, r*2, 0, 90);
    p.AddArc(x, y+h-r*2, r*2, r*2, 90, 90);
    p.CloseFigure();
}

// the flow chart: boxes, connectors, arrows, labels
static void scene(Layer &l, Graphics *meta)
{
    FontFamily fam(L"Tahoma");
    FontFamily jp(L"MS Gothic");
    for (int i = 0; i < 3; i++) {
        float x = 30 + i * 210.f, y = 40;
        LinearGradientBrush grad(RectF(x, y, 160, 60), Color(0xff4060c0), Color(0xff102040), LinearGradientModeVertical);
        Pen edge(Color(0xffffffff), 2);
        GraphicsPath box; roundRect(box, x, y, 160, 60, 10);
        drawPath(l, meta, boxApp(&grad, &edge), box, "box");
        // drawPathString
        GraphicsPath text;
        text.AddString(L"Chapter 1", -1, &fam, FontStyleRegular, 22, PointF(x+10, y+6), StringFormat::GenericDefault());
        SolidBrush white(Color(0xffffffff)); Pen rim(Color(0xff000000), 3);
        std::vector<DrawInfo> ta; DrawInfo a = {0,0,0,&rim,0}, b = {1,0,0,0,&white}; ta.push_back(a); ta.push_back(b);
        drawPath(l, meta, ta, text, "pathstring");
        // drawString
        Font f(&jp, 16, FontStyleRegular, UnitPixel);
        SolidBrush yellow(Color(0xffffff00));
        l.g->SetTextRenderingHint(TextRenderingHintAntiAlias);
        l.g->DrawString(L"\x5171\x901A\x30EB\x30FC\x30C8 ABC", -1, &f, PointF(x+10, y+36), StringFormat::GenericDefault(), &yellow);
        if (meta) { meta->SetTextRenderingHint(TextRenderingHintAntiAlias);
            meta->DrawString(L"\x5171\x901A\x30EB\x30FC\x30C8 ABC", -1, &f, PointF(x+10, y+36), StringFormat::GenericDefault(), &yellow); }
        RectF r; l.g->MeasureString(L"\x5171\x901A\x30EB\x30FC\x30C8 ABC", -1, &f, PointF(x+10, y+36), StringFormat::GenericDefault(), &r);
        rectlog("measure", r);
        // measureStringInternal
        CharacterRange cr(0, 10); StringFormat sf(StringFormat::GenericDefault()); sf.SetMeasurableCharacterRanges(1, &cr);
        Region reg; l.g->MeasureCharacterRanges(L"\x5171\x901A\x30EB\x30FC\x30C8 ABC", -1, &f, r, &sf, 1, &reg);
        RectF rb; reg.GetBounds(&rb, l.g); rectlog("charrange", rb);
    }
    // connectors with AdjustableArrowCap like Appearance::getLineCap(height,width,filled)
    AdjustableArrowCap filled(10, 8, TRUE), open(10, 8, FALSE), inset(12, 10, TRUE);
    inset.SetMiddleInset(4);
    AdjustableArrowCap *caps[3] = { &filled, &open, &inset };
    for (int i = 0; i < 3; i++) {
        float x = 110 + i * 210.f;
        Pen p(Color(0xff20e020), 3);
        p.SetCustomEndCap(caps[i]);
        GraphicsPath path; PointF pts[4] = { PointF(x, 100), PointF(x, 140), PointF(x+50, 140), PointF(x+50, 190) };
        path.AddLines(pts, 4);
        drawPath(l, meta, penApp(&p), path, "arrowline");
        Pen d(Color(0xffff8000), 2);
        float dashes[2] = { 4, 3 }; d.SetDashStyle(DashStyleCustom); d.SetDashPattern(dashes, 2);
        d.SetStartCap(LineCapRoundAnchor); d.SetEndCap(LineCapArrowAnchor); d.SetLineJoin(LineJoinRound);
        GraphicsPath path2; path2.AddBezier(x-60.f, 100.f, x-60.f, 160.f, x-10.f, 130.f, x-10.f, 190.f);
        drawPath(l, meta, penApp(&d), path2, "bezier");
        Pen q(Color(0xff00c0ff), 6);
        q.SetCustomStartCap(caps[i]);
        GraphicsPath path3; path3.AddLine(x-80, 220.f, x+60, 250.f);
        drawPath(l, meta, penApp(&q), path3, "diagcap");
    }
    // other primitives of the plugin
    {
        Pen p(Color(0xffff40ff), 4); p.SetLineJoin(LineJoinMiter); p.SetMiterLimit(4);
        p.SetAlignment(PenAlignmentInset);
        GraphicsPath a; a.AddPie(30.f, 280.f, 80.f, 80.f, 30.f, 270.f); drawPath(l, meta, penApp(&p), a, "pie");
        GraphicsPath c; PointF pts[4] = { PointF(140,300), PointF(200,290), PointF(230,350), PointF(150,360) };
        c.AddClosedCurve(pts, 4, 0.5f); drawPath(l, meta, penApp(&p), c, "curve");
        PathGradientBrush pg(pts, 4); pg.SetCenterColor(Color(0xffffffff)); int n = 1; Color sc(0xff800000); pg.SetSurroundColors(&sc, &n);
        GraphicsPath d; d.AddEllipse(260.f, 280.f, 100.f, 80.f);
        std::vector<DrawInfo> v; DrawInfo di = {1,0,0,0,&pg}; v.push_back(di); drawPath(l, meta, v, d, "pathgrad");
        HatchBrush hb(HatchStyleForwardDiagonal, Color(0xffffffff), Color(0xff004000));
        GraphicsPath e; e.AddRectangle(RectF(380, 280, 90, 70));
        std::vector<DrawInfo> v2; DrawInfo di2 = {1,0,0,0,&hb}; v2.push_back(di2); drawPath(l, meta, v2, e, "hatch");
    }
    // drawImage / drawImageAffine of a sub rectangle
    static Bitmap *img;
    if (!img) {
        img = new Bitmap(64, 64, PixelFormat32bppARGB);
        for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++)
            img->SetPixel(x, y, Color(255, x*4, y*4, ((x/8 + y/8) & 1) ? 255 : 0));
    }
    PointF dst[3] = { PointF(30, 390), PointF(94, 390), PointF(30, 454) };
    l.g->DrawImage(img, dst, 3, 0, 0, 64, 64, UnitPixel, NULL, NULL, NULL);
    if (meta) meta->DrawImage(img, dst, 3, 0, 0, 64, 64, UnitPixel, NULL, NULL, NULL);
    PointF dst2[3] = { PointF(120, 390), PointF(248, 400), PointF(130, 454) };
    l.g->DrawImage(img, dst2, 3, 16, 16, 32, 32, UnitPixel, NULL, NULL, NULL);
    if (meta) meta->DrawImage(img, dst2, 3, 16, 16, 32, 32, UnitPixel, NULL, NULL, NULL);
}

static void getBounds(Image *image, RectF &b)
{
    RectF src; Unit u; image->GetBounds(&src, &u);
    float dpix = image->GetHorizontalResolution(), dpiy = image->GetVerticalResolution();
    b = src;
    fprintf(lf, "image unit %d dpi %.2f %.2f type %d\n", u, dpix, dpiy, image->GetType());
}

static HGLOBAL mbuf; static IStream *mstream; static Metafile *mf; static Graphics *mg; static HDC mhdc;
static void createRecord(Layer &l)
{
    mbuf = GlobalAlloc(GMEM_MOVEABLE, 0);
    CreateStreamOnHGlobal(mbuf, FALSE, &mstream);
    mf = new Metafile(mstream, mhdc, EmfTypeEmfPlusOnly);
    mg = new Graphics(mf);
    fprintf(lf, "metafile status %d graphics %d\n", mf->GetLastStatus(), mg->GetLastStatus());
    mg->SetCompositingMode(CompositingModeSourceOver);
    mg->SetTransform(&l.transform);
}
// getRecordImage + redraw
static void redrawRecord(Layer &l, const wchar_t *name)
{
    delete mg; mg = NULL;
    HGLOBAL old = mbuf; mbuf = NULL;
    delete mf; mf = NULL; mstream->Release();
    fprintf(lf, "record %ls: %u bytes\n", name, (unsigned)GlobalSize(old));
    createRecord(l);
    IStream *s;
    CreateStreamOnHGlobal(old, FALSE, &s);
    Image *image = Image::FromStream(s, FALSE);
    if (!image || image->GetLastStatus() != Ok) fprintf(lf, "FromStream failed %d\n", image ? image->GetLastStatus() : -1);
    else {
        RectF b; getBounds(image, b); rectlog("record bounds", b);
        Status st;
        mg->Clear(Color(0)); mg->ResetTransform();
        st = mg->DrawImage(image, b.X, b.Y, b.Width, b.Height); if (st) fprintf(lf, "meta DrawImage(metafile) %d\n", st);
        mg->SetTransform(&l.transform);
        l.g->Clear(Color(0));
        l.g->SetTransform(&l.view);
        st = l.g->DrawImage(image, b.X, b.Y, b.Width, b.Height); if (st) fprintf(lf, "DrawImage(metafile) %d\n", st);
        l.g->SetTransform(&l.calc);
    }
    delete image; s->Release(); GlobalFree(old);
}

static void setView(Layer &l, float scale, float dx, float dy)
{
    l.view.Reset(); l.view.Scale(scale, scale, MatrixOrderAppend); l.view.Translate(dx, dy, MatrixOrderAppend);
    l.calc.Reset(); l.calc.Multiply(&l.transform, MatrixOrderAppend); l.calc.Multiply(&l.view, MatrixOrderAppend);
    l.g->SetTransform(&l.calc);
    if (mg) mg->SetTransform(&l.transform);
}

int wmain(int argc, wchar_t **argv)
{
    out = argc > 1 ? argv[1] : L".";
    lf = _wfopen((out + L"\\log.txt").c_str(), L"w");
    GdiplusStartupInput in; ULONG_PTR tok; GdiplusStartup(&tok, &in, NULL);
    mhdc = CreateCompatibleDC(NULL);
    { Layer l; l.g->Clear(Color(0xff202020)); scene(l, NULL); savebmp(L"direct", l.top, l.pitch); }
    { Layer l; setView(l, 0.75f, 40, 30); l.g->Clear(Color(0xff202020)); scene(l, NULL); savebmp(L"direct_view", l.top, l.pitch); }
    {   // record = true, then scroll/zoom like the flow chart screen
        Layer l; createRecord(l);
        l.g->Clear(Color(0xff202020)); mg->Clear(Color(0xff202020));
        scene(l, mg); savebmp(L"rec_first", l.top, l.pitch);
        setView(l, 0.75f, 40, 30); redrawRecord(l, L"view1"); savebmp(L"rec_view1", l.top, l.pitch);
        setView(l, 1.0f, -100, -20); redrawRecord(l, L"view2"); savebmp(L"rec_view2", l.top, l.pitch);
        setView(l, 1.0f, 0, 0); redrawRecord(l, L"view3"); savebmp(L"rec_view3", l.top, l.pitch);
        delete mg; delete mf; mstream->Release(); GlobalFree(mbuf); mg = NULL;
    }
    fclose(lf);
    return 0;
}
