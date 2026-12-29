#define _WIN32_WINNT 0x0a00
#include <windows.h>
#include <stdio.h>
static DWORD WINAPI t(void *a){ return 0; }
int main(void){ BYTE b[4096]; DWORD n=sizeof(b),i; SYSTEM_LOGICAL_PROCESSOR_INFORMATION_EX *e=(void*)b; char buf[256]; SIZE_T sz; LPPROC_THREAD_ATTRIBUTE_LIST l=(void*)buf; GROUP_AFFINITY g, c;
 if(GetLogicalProcessorInformationEx(RelationGroup,e,&n)) printf("groups %d active %d cpus %d mask %Ix size %lu\n",e->Group.MaximumGroupCount,e->Group.ActiveGroupCount,e->Group.GroupInfo[0].ActiveProcessorCount,e->Group.GroupInfo[0].ActiveProcessorMask,e->Size); else printf("err %lu\n",GetLastError());
 for(i=0;i<6;i++){ HANDLE h; const char *names[]={"mask 0","mask 1","reserved set","group 1 mask 0","group 1 mask 1","mask too large"}; memset(&g,0,sizeof(g)); if(i==1||i==2||i==4) g.Mask=1; if(i==2) g.Reserved[1]=5; if(i==3||i==4) g.Group=1; if(i==5) g.Mask=~(KAFFINITY)0;
  sz=sizeof(buf); InitializeProcThreadAttributeList(l,1,0,&sz); UpdateProcThreadAttribute(l,0,0x30003,&g,sizeof(g),0,0); SetLastError(0); h=CreateRemoteThreadEx(GetCurrentProcess(),0,0,t,0,CREATE_SUSPENDED,l,0); printf("%-16s CreateRemoteThreadEx %s %lu",names[i],h?"ok":"FAILED",h?0:GetLastError()); memset(&c,0,sizeof(c)); if(h){ GetThreadGroupAffinity(h,&c); printf(", affinity %Ix group %d",c.Mask,c.Group); ResumeThread(h);} 
  h=CreateThread(0,0,t,0,CREATE_SUSPENDED,0); SetLastError(0); { BOOL r=SetThreadGroupAffinity(h,&g,0); printf("; SetThreadGroupAffinity %d %lu\n",r,r?0:GetLastError()); } ResumeThread(h); }
 return 0; }
