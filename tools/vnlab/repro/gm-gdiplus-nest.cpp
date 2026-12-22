// Metafile recorded, replayed into a new one four times: red must stay 20,30..620,430 (Wine 11.9 shrinks it).
// i686-w64-mingw32-g++ -O1 -static gm-gdiplus-nest.cpp -lgdiplus -lgdi32 -lole32
#include <windows.h>
#include <objidl.h>
#include <gdiplus.h>
#include <stdio.h>
using namespace Gdiplus;
static HGLOBAL buf; static IStream *st; static Metafile *mf; static Graphics *mg;
static void create(){ buf=GlobalAlloc(GMEM_MOVEABLE,0); CreateStreamOnHGlobal(buf,FALSE,&st);
 mf=new Metafile(st,CreateCompatibleDC(0),EmfTypeEmfPlusOnly); mg=new Graphics(mf);}
int main(){ GdiplusStartupInput in; ULONG_PTR t; GdiplusStartup(&t,&in,NULL);
 create(); SolidBrush b(Color(0xffff0000)); mg->FillRectangle(&b,20,30,600,400);
 GraphicsPath p; p.AddRectangle(RectF(100,100,50,50)); SolidBrush g(Color(0xff00ff00)); mg->FillPath(&g,&p);
 for(int gen=0;gen<4;gen++){
  delete mg; delete mf; st->Release(); HGLOBAL old=buf; create();
  IStream *s; CreateStreamOnHGlobal(old,FALSE,&s); Image *img=Image::FromStream(s,FALSE);
  RectF r; Unit u; img->GetBounds(&r,&u);
  MetafileHeader h; ((Metafile*)img)->GetMetafileHeader(&h);
  printf("gen%d bounds %.2f %.2f %.2f %.2f dpi %.2f hres %.2f W %u H %u hdr %d %d %d %d\n",gen,r.X,r.Y,r.Width,r.Height,h.DpiX,img->GetHorizontalResolution(),img->GetWidth(),img->GetHeight(),h.X,h.Y,h.Width,h.Height);
  Bitmap bm(640,480,PixelFormat32bppARGB); Graphics bg(&bm); bg.DrawImage(img,r.X,r.Y,r.Width,r.Height);
  int x0=999,y0=999,x1=0,y1=0,gx0=999,gx1=0;
  for(int y=0;y<480;y++)for(int x=0;x<640;x++){Color c;bm.GetPixel(x,y,&c);if(c.GetA()>128){if(x<x0)x0=x;if(x>x1)x1=x;if(y<y0)y0=y;if(y>y1)y1=y; if(c.GetG()>200){if(x<gx0)gx0=x;if(x>gx1)gx1=x;}}}
  printf(" red %d %d %d %d green x %d..%d\n",x0,y0,x1+1,y1+1,gx0,gx1+1);
  mg->DrawImage(img,r.X,r.Y,r.Width,r.Height);
  delete img; s->Release();
 }
 return 0; }
