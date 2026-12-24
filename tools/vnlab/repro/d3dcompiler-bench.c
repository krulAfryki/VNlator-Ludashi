/* Times D3DCompile of five typical VN shaders. Arguments: compiler DLL name, repeats.
 * i686-w64-mingw32-gcc -O2 d3dcompiler-bench.c -o d3dcompiler-bench.exe
 * Put a native d3dcompiler next to the exe and use WINEDLLOVERRIDES=d3dcompiler_43=n to compare. */
#include <windows.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <d3dcompiler.h>
typedef HRESULT (WINAPI *compile_t)(const void*, SIZE_T, const char*, const D3D_SHADER_MACRO*, ID3DInclude*, const char*, const char*, UINT, UINT, ID3DBlob**, ID3DBlob**);
static const char *shaders[][3] = {
 {"blur","ps_2_0","sampler s; float2 ofs; float w[8]; float4 main(float2 uv:TEXCOORD0):COLOR { float4 c=0; for(int i=0;i<8;i++) c+=tex2D(s,uv+ofs*(i-4))*w[i]; return c; }"},
 {"trans","ps_2_0","sampler a:register(s0); sampler b:register(s1); sampler r:register(s2); float t; float range; float4 main(float2 uv:TEXCOORD0):COLOR { float k=tex2D(r,uv).r; float v=saturate((t*(1+range)-k)/range); return lerp(tex2D(a,uv),tex2D(b,uv),v); }"},
 {"big","ps_3_0","sampler s; float4 p[16]; float4 main(float2 uv:TEXCOORD0):COLOR0 { float4 c=0; [loop] for(int i=0;i<16;i++){ float2 d=uv+p[i].xy*p[i].z; float4 x=tex2D(s,d); float g=dot(x.rgb,float3(0.299,0.587,0.114)); x.rgb=lerp(x.rgb,g.xxx,p[i].w); x.rgb=pow(abs(x.rgb),1.2); x.rgb+=sin(d.xyx*40)*0.01; c+=x/16; } if(c.a<0.5) c.rgb*=c.a; return c; }"},
 {"unroll","ps_3_0","sampler s; float2 px; float4 main(float2 uv:TEXCOORD0):COLOR0 { float4 c=0; float n=0; for(int y=-4;y<=4;y++) for(int x=-4;x<=4;x++){ float w=exp(-(x*x+y*y)/8.0); c+=tex2Dlod(s,float4(uv+px*float2(x,y),0,0))*w; n+=w;} return c/n; }"},
 {"vs","vs_2_0","float4x4 wvp; float4 col; struct V{float4 p:POSITION; float2 t:TEXCOORD0; float4 c:COLOR0;}; V main(V i){ V o; o.p=mul(i.p,wvp); o.t=i.t; o.c=i.c*col; return o; }"},
};
int main(int argc,char**argv){
  HMODULE m=LoadLibraryA(argc>1?argv[1]:"d3dcompiler_43.dll"); if(!m){printf("load fail %lu\n",GetLastError());return 1;}
  char path[MAX_PATH]; GetModuleFileNameA(m,path,sizeof path); printf("dll %s\n",path);
  compile_t f=(compile_t)GetProcAddress(m,"D3DCompile");
  LARGE_INTEGER fr,a,b; QueryPerformanceFrequency(&fr);
  int n=argc>2?atoi(argv[2]):10;
  for(int i=0;i<5;i++){ ID3DBlob *code=0,*err=0; HRESULT hr=0; QueryPerformanceCounter(&a);
    for(int k=0;k<n;k++){ if(code)code->lpVtbl->Release(code); code=0; if(err)err->lpVtbl->Release(err); err=0;
      hr=f(shaders[i][2],strlen(shaders[i][2]),shaders[i][0],0,0,"main",shaders[i][1],0,0,&code,&err); }
    QueryPerformanceCounter(&b);
    printf("%-7s hr=%08lx size=%lu ms/compile=%.2f %s\n",shaders[i][0],hr,code?(unsigned long)code->lpVtbl->GetBufferSize(code):0,(b.QuadPart-a.QuadPart)*1000.0/fr.QuadPart/n,FAILED(hr)&&err?(char*)err->lpVtbl->GetBufferPointer(err):""); }
  return 0;
}
