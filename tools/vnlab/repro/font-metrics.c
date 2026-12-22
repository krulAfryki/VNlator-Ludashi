#define UNICODE
#define _UNICODE
#include <windows.h>
#include <stdio.h>
static FILE *out;
static const char *u8(const WCHAR *w){static char b[8][256];static int i;char*p=b[i++&7];WideCharToMultiByte(CP_UTF8,0,w,-1,p,256,0,0);return p;}
static const struct{const char*tag;const WCHAR*s;} strs[]={
 {"kana",L"\x3042\x3044\x3046\x3048\x304a\x304b\x304d\x304f\x3051\x3053"},
 {"kata",L"\x30a2\x30a4\x30a6\x30a8\x30aa\x30ab\x30ad\x30af\x30b1\x30b3"},
 {"kanji",L"\x6f22\x5b57\x65e5\x672c\x8a9e\x8a2d\x5b9a\x4fdd\x5b58\x8aad"},
 {"lat",L"The quick brown fox 0123456789"},
 {"hk",L"\xff71\xff72\xff73\xff74\xff75\xff76\xff77\xff78\xff79\xff7a"},
 {"punc",L"\x300c\x3002\x3001\xff01\xff1f\x300d"}};
static HFONT mk(const WCHAR*face,int h,int w,BOOL it){return CreateFontW(h,0,0,0,w,it,0,0,SHIFTJIS_CHARSET,0,0,0,0,face);}
static void line(HDC dc,const WCHAR*face,int h){
 HFONT f=mk(face,h,400,0);SelectObject(dc,f);TEXTMETRICW t;GetTextMetricsW(dc,&t);WCHAR got[64];GetTextFaceW(dc,64,got);
 SIZE s;GetTextExtentPoint32W(dc,L"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz",52,&s);
 fprintf(out,"M %s h=%d got=%s H=%ld A=%ld D=%ld IL=%ld EL=%ld Ave=%ld Max=%ld pf=%02x dlgX=%ld",u8(face),h,u8(got),t.tmHeight,t.tmAscent,t.tmDescent,t.tmInternalLeading,t.tmExternalLeading,t.tmAveCharWidth,t.tmMaxCharWidth,t.tmPitchAndFamily,(s.cx/26+1)/2);
 for(int i=0;i<6;i++){GetTextExtentPoint32W(dc,strs[i].s,lstrlenW(strs[i].s),&s);fprintf(out," %s=%ld",strs[i].tag,s.cx);}
 fprintf(out,"\n");DeleteObject(f);}
static void glyph(HDC dc,const WCHAR*face,int h,int w,BOOL it){
 HFONT f=mk(face,h,w,it);SelectObject(dc,f);MAT2 m={{0,1},{0,0},{0,0},{0,1}};GLYPHMETRICS g;fprintf(out,"G %s h=%d w=%d it=%d",u8(face),h,w,it);
 WCHAR c[]={0x3042,0x6f22,L'A',L'\\',0x3002,0x30fc};
 for(int i=0;i<6;i++){DWORD n=GetGlyphOutlineW(dc,c[i],GGO_GRAY8_BITMAP,&g,0,0,&m);fprintf(out," %04x:%ux%u@%ld,%ld inc=%d n=%ld",c[i],g.gmBlackBoxX,g.gmBlackBoxY,g.gmptGlyphOrigin.x,g.gmptGlyphOrigin.y,g.gmCellIncX,(long)n);}
 /* grey levels in TextOut */
 BITMAPINFO bi={{sizeof(BITMAPINFOHEADER),256,-64,1,32,0}};void*bits;HBITMAP b=CreateDIBSection(dc,&bi,0,&bits,0,0);HGDIOBJ ob=SelectObject(dc,b);
 PatBlt(dc,0,0,256,64,WHITENESS);TextOutW(dc,2,2,L"\x3042\x6f22" L"Ab\\",5);GdiFlush();
 char seen[256]={0};int lv=0;DWORD*p=bits;for(int i=0;i<256*64;i++){int v=p[i]&255;if(!seen[v]){seen[v]=1;lv++;}}
 fprintf(out," levels=%d\n",lv);SelectObject(dc,ob);DeleteObject(b);DeleteObject(f);}
static int CALLBACK ef(const LOGFONTA*lf,const TEXTMETRICA*tm,DWORD type,LPARAM p){
 WCHAR w[64];MultiByteToWideChar(932,0,lf->lfFaceName,-1,w,64);fprintf(out,"E %s cs=%d pitch=%02x type=%lu\n",u8(w),lf->lfCharSet,lf->lfPitchAndFamily,type);return 1;}
static INT_PTR CALLBACK dp(HWND h,UINT m,WPARAM w,LPARAM l){return 0;}
static void dialog(const WCHAR*face,int pt){
 static WORD buf[512];memset(buf,0,sizeof buf);DLGTEMPLATE*d=(void*)buf;d->style=DS_SETFONT|WS_POPUP|WS_CAPTION;d->cx=100;d->cy=100;
 WORD*p=(WORD*)(d+1);*p++=0;*p++=0;*p++=0;*p++=pt;lstrcpyW((WCHAR*)p,face);
 HWND h=CreateDialogIndirectParamW(0,d,0,dp,0);RECT r={0,0,100,100};if(!h){fprintf(out,"D %s FAILED err=%lu\n",u8(face),GetLastError());return;}MapDialogRect(h,&r);
 fprintf(out,"D %s %dpt 100x100DLU=%ldx%ld\n",u8(face),pt,r.right,r.bottom);DestroyWindow(h);}
int main(int argc,char**argv){
 out=fopen(argv[1],"wb");HDC dc=CreateCompatibleDC(0);
 fprintf(out,"acp=%u dpi=%d base=%08lx\n",GetACP(),GetDeviceCaps(dc,LOGPIXELSY),GetDialogBaseUnits());
 const WCHAR*faces[]={L"MS Gothic",L"MS PGothic",L"MS UI Gothic",L"MS Mincho",L"MS PMincho",L"\xff2d\xff33 \x30b4\x30b7\x30c3\x30af",L"MS Shell Dlg",L"Meiryo",L"GulimChe",L"Gulim",L"SimSun",L"NSimSun",L"BatangChe",L"DotumChe",L"Arial"};
 int hs[]={-9,-12,-16,-20,-24,24};
 for(int i=0;i<15;i++)for(int j=0;j<6;j++)line(dc,faces[i],hs[j]);
 for(int i=0;i<3;i++){glyph(dc,faces[i],-16,400,0);glyph(dc,faces[i],-24,400,0);}
 glyph(dc,L"MS Gothic",-16,700,0);glyph(dc,L"MS Gothic",-16,400,1);glyph(dc,L"@MS Gothic",-16,400,0);
 line(dc,L"@MS Gothic",-16);line(dc,L"@\xff2d\xff33 \x30b4\x30b7\x30c3\x30af",-16);line(dc,L"@MS Mincho",-16);
 const WCHAR*dl[]={L"MS UI Gothic",L"MS Shell Dlg",L"MS PGothic",L"MS Gothic"};for(int i=0;i<4;i++)dialog(dl[i],9);
 LOGFONTA lf={0};lf.lfCharSet=SHIFTJIS_CHARSET;EnumFontFamiliesExA(dc,&lf,ef,0,0);
 lf.lfCharSet=HANGEUL_CHARSET;fprintf(out,"-- hangeul\n");EnumFontFamiliesExA(dc,&lf,ef,0,0);
 lf.lfCharSet=GB2312_CHARSET;fprintf(out,"-- gb\n");EnumFontFamiliesExA(dc,&lf,ef,0,0);
 const WCHAR*chk[]={L"MS Gothic",L"MS PGothic",L"MS UI Gothic",L"MS Mincho"};
 for(int i=0;i<4;i++){HFONT f=mk(chk[i],-16,400,0);SelectObject(dc,f);WCHAR t[]={0xac00,0x4f60,0xe000,0x2665,0x266a,0x2460,0x9ad9,0xfa11,0x5c,0};WORD gi[10];GetGlyphIndicesW(dc,t,9,gi,GGI_MARK_NONEXISTING_GLYPHS);
  fprintf(out,"N %s",u8(chk[i]));for(int j=0;j<9;j++)fprintf(out," %04x=%d",t[j],gi[j]!=0xffff);fprintf(out,"\n");DeleteObject(f);}
 fclose(out);return 0;}
