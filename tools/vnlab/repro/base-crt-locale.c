/* Prints what setlocale / _mbs* / isleadbyte / fopen do with Japanese names in every CRT (msvcrt ... ucrtbase).
 * Build: i686-w64-mingw32-gcc -O1 -finput-charset=utf-8 base-crt-locale.c -o crt.exe -static ; run with and without ja_JP. */
#include <windows.h>
#include <stdio.h>
#include <string.h>
#include <locale.h>
typedef char*(__cdecl*setl_t)(int,const char*);
int main(void){
    static const char*crts[]={"msvcrt","msvcr71","msvcr80","msvcr90","msvcr100","msvcr110","msvcr120","ucrtbase"};
    static const char*locs[]={"","japanese",".932","ja-JP","jpn","Japanese_Japan.932","ja_JP","Japanese_Japan","japan",".ACP",".OCP","ja","ja-JP.UTF-8",".utf8","C"};
    unsigned i,j; setvbuf(stdout,0,_IONBF,0);
    printf("ACP=%u lcid=%04lx\n",GetACP(),GetUserDefaultLCID());
    for(i=0;i<sizeof(crts)/sizeof(crts[0]);i++){
        HMODULE m=LoadLibraryA(crts[i]); if(!m){printf("%s: not loaded\n",crts[i]);continue;}
#define G(r,n,args) r(__cdecl*n)args=(void*)GetProcAddress(m,#n)
        G(char*,setlocale,(int,const char*));G(int,_getmbcp,(void));G(int,_setmbcp,(int));G(size_t,mbstowcs,(wchar_t*,const char*,size_t));G(size_t,wcstombs,(char*,const wchar_t*,size_t));
        G(int,isleadbyte,(int));G(int,_ismbblead,(unsigned));G(unsigned char*,_mbschr,(const unsigned char*,unsigned));G(unsigned char*,_mbsrchr,(const unsigned char*,unsigned));
        G(unsigned char*,_mbslwr,(unsigned char*));G(unsigned char*,_mbsupr,(unsigned char*));G(int,_mbsicmp,(const unsigned char*,const unsigned char*));G(size_t,_mbslen,(const unsigned char*));
        G(int,_stricmp,(const char*,const char*));G(char*,_strlwr,(char*));G(int,toupper,(int));G(FILE*,fopen,(const char*,const char*));G(int,fclose,(FILE*));G(int,_mbtowc_l,(void));G(int,mbtowc,(wchar_t*,const char*,size_t));G(int,wctomb,(char*,wchar_t));
        {const char*s="\x93\xfa\x96\x7b\x95\x5c" "a";wchar_t w[16]={0};char b[16]={0};size_t n;
        printf("%s: start mbcp=%d lead(81)=%d/%d",crts[i],_getmbcp?_getmbcp():-1,isleadbyte?!!isleadbyte(0x81):-1,_ismbblead?!!_ismbblead(0x81):-1);
        n=mbstowcs(w,s,16);printf(" mbstowcs(C)=%d",(int)n);
        if(_mbsrchr){const unsigned char*p=_mbsrchr((const unsigned char*)"a\\\x95\x5c",'\\');printf(" mbsrchr=%d",p?(int)(p-(unsigned char*)0):0);p=_mbsrchr((const unsigned char*)"a\\\x95\x5c",'\\');}
        {static const unsigned char path[]="a\\\x95\x5c";const unsigned char*p=_mbsrchr?_mbsrchr(path,'\\'):0;printf(" rchr_off=%d",p?(int)(p-path):-1);}
        printf("\n");}
        for(j=0;j<sizeof(locs)/sizeof(locs[0]);j++){
            char*r; wchar_t w[16]={0}; char b[16]={0}; int n=-9,n2=-9;
            setlocale(LC_ALL,"C"); r=setlocale(LC_ALL,locs[j]);
            if(r){n=mbstowcs(w,"\x93\xfa\x96\x7b",16);n2=wcstombs(b,L"日本",16);}
            printf("  '%s' -> %s  mbstowcs=%d %04x wcstombs=%d mbcp=%d lead=%d",locs[j],r?r:"NULL",n,w[0],n2,_getmbcp?_getmbcp():-1,isleadbyte?!!isleadbyte(0x81):-1);
            printf(" lconv_dot=%c\n",'.');
        }
        setlocale(LC_ALL,"japanese");
        if(_mbslwr){unsigned char t[]="AB\x83\x41\x82\x60";_mbslwr(t);printf("  mbslwr: ");{unsigned k;for(k=0;t[k];k++)printf("%02x ",t[k]);}
            printf(" mbsicmp(kana)=%d mbslen=%d stricmp(83 41,83 61)=%d toupper(e9)=%d\n",_mbsicmp((unsigned char*)"\x83\x41",(unsigned char*)"\x83\x61")!=0,(int)_mbslen(t),_stricmp("\x83\x41","\x83\x61")!=0,toupper(0xe9));}
        {FILE*f;char p[MAX_PATH];GetTempPathA(MAX_PATH,p);strcat(p,"\x93\xfa\x96\x7b\x95\x5c.txt");f=fopen(p,"wb");
         if(f){fclose(f);printf("  fopen sjis ok attr=%lx\n",GetFileAttributesA(p));{WIN32_FIND_DATAW fd;wchar_t wp[MAX_PATH];HANDLE h;GetTempPathW(MAX_PATH,wp);wcscat(wp,L"*.txt");h=FindFirstFileW(wp,&fd);if(h!=INVALID_HANDLE_VALUE){printf("  name:");{int k;for(k=0;fd.cFileName[k];k++)printf(" %04x",fd.cFileName[k]);}printf("\n");FindClose(h);}}DeleteFileA(p);}else printf("  fopen sjis FAILED\n");}
    }
    return 0;
}
