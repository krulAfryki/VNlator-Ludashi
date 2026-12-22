// Runs android_alsa_prepare of the real Alsa-Oboe plugin (from app/src/main/assets/alsa.tzst) under qemu:
//   aarch64-linux-gnu-gcc -O1 -static au-alsa-plugin-harness.c -o h; qemu-aarch64-static ./h <plugin.so> nostream|both|twice
#include <elf.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <fcntl.h>
#include <unistd.h>
#include <signal.h>
#include <sys/mman.h>
#include <sys/stat.h>
static int closes, opens;
static int stub0(void){ return 0; }
static int stublog(void){ return 0; }
static int openFail(void){ opens++; return -889; }
static long clk(void){ return 1000000000; }
static int fakeClose(void*s){ closes++; return 0; }
static void unresolved(void){ puts("unresolved import called"); _exit(9); }
static uint8_t *base;
static void *load(const char *p){
  int fd=open(p,O_RDONLY); struct stat st; fstat(fd,&st); uint8_t *f=mmap(0,st.st_size,PROT_READ,MAP_PRIVATE,fd,0);
  Elf64_Ehdr *eh=(void*)f; Elf64_Phdr *ph=(void*)(f+eh->e_phoff); size_t max=0;
  for(int i=0;i<eh->e_phnum;i++) if(ph[i].p_type==PT_LOAD && ph[i].p_vaddr+ph[i].p_memsz>max) max=ph[i].p_vaddr+ph[i].p_memsz;
  base=mmap(0,max+65536,PROT_READ|PROT_WRITE|PROT_EXEC,MAP_PRIVATE|MAP_ANON,-1,0);
  Elf64_Dyn *dyn=0;
  for(int i=0;i<eh->e_phnum;i++){ if(ph[i].p_type==PT_LOAD) memcpy(base+ph[i].p_vaddr,f+ph[i].p_offset,ph[i].p_filesz);
     if(ph[i].p_type==PT_DYNAMIC) dyn=(void*)(base+ph[i].p_vaddr);}
  Elf64_Sym *sym=0; const char *str=0; Elf64_Rela *r[2]={0}; size_t n[2]={0};
  for(Elf64_Dyn *d=dyn; d->d_tag; d++) switch(d->d_tag){
    case DT_SYMTAB: sym=(void*)(base+d->d_un.d_ptr); break; case DT_STRTAB: str=(void*)(base+d->d_un.d_ptr); break;
    case DT_RELA: r[0]=(void*)(base+d->d_un.d_ptr); break; case DT_RELASZ: n[0]=d->d_un.d_val/24; break;
    case DT_JMPREL: r[1]=(void*)(base+d->d_un.d_ptr); break; case DT_PLTRELSZ: n[1]=d->d_un.d_val/24; break; }
  for(int k=0;k<2;k++) for(size_t i=0;i<n[k];i++){
    Elf64_Rela *x=&r[k][i]; uint64_t *slot=(void*)(base+x->r_offset); int t=ELF64_R_TYPE(x->r_info), s=ELF64_R_SYM(x->r_info);
    if(t==R_AARCH64_RELATIVE){ *slot=(uint64_t)base+x->r_addend; continue; }
    const char *nm=str+sym[s].st_name; uint64_t v;
    if(strstr(nm,"openStream")) v=(uint64_t)openFail;
    else if(strstr(nm,"mutex")) v=(uint64_t)stub0;
    else if(strstr(nm,"android_log")) v=(uint64_t)stublog;
    else if(strstr(nm,"steady_clock")) v=(uint64_t)clk;
    else if(sym[s].st_shndx!=SHN_UNDEF) v=(uint64_t)base+sym[s].st_value+x->r_addend;
    else if(!strcmp(nm,"memset")) v=(uint64_t)memset; else if(!strcmp(nm,"memcpy")) v=(uint64_t)memcpy;
    else if(!strcmp(nm,"memmove")) v=(uint64_t)memmove; else if(!strcmp(nm,"free")) v=(uint64_t)free;
    else if(!strcmp(nm,"_ZdlPvm")||!strcmp(nm,"_ZdlPv")) v=(uint64_t)free;
    else v=(uint64_t)unresolved;
    *slot=v; }
  __builtin___clear_cache((char*)base,(char*)base+max);
  return base;
}
static void segv(int s){ printf("  -> CRASH (SIGSEGV), closes=%d opens=%d\n",closes,opens); fflush(stdout); _exit(2); }
int main(int argc,char**argv){
  setvbuf(stdout,0,_IONBF,0); signal(SIGSEGV,segv); load(argv[1]);
  int (*prepare)(void*)=(void*)(base+0x2a4ec);
  static uint8_t io[512], obj[512]; static void *vt[64], *fake[2];
  *(void**)(io+0x28)=obj; *(int*)(io+0x58)=2; *(int*)(io+0x5c)=2; *(int*)(io+0x60)=48000; *(long*)(io+0x68)=480; *(long*)(io+0x70)=1920;
  for(int i=0;i<64;i++) vt[i]=(void*)unresolved; vt[0x88/8]=(void*)fakeClose; fake[0]=vt;
  if(!strcmp(argv[2],"nostream")){ obj[0xd9]=1; puts("case: stall flag set, no stream"); }
  else if(!strcmp(argv[2],"both")){ obj[0xd9]=1; obj[0xd8]=1; *(void**)(obj+0x18)=fake; puts("case: disconnect + stall flags, stream open"); }
  else { obj[0xd9]=1; *(void**)(obj+0x18)=fake; puts("case: stall, re-open fails, then prepare again"); }
  int r=prepare(io); printf("  first prepare = %d, closes=%d opens=%d\n",r,closes,opens);
  if(!strcmp(argv[2],"twice")){ r=prepare(io); printf("  second prepare = %d, closes=%d opens=%d\n",r,closes,opens); }
  return 0;
}
