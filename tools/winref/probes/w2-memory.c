#include "w2.h"
#include <malloc.h>
/* Allocation patterns of engines and old runtimes. */
static void vq(const char *l, const void *p, const char *base)
{
    MEMORY_BASIC_INFORMATION m;
    VirtualQuery(p, &m, sizeof(m));
    P("%s: base+%ld alloc+%ld size=%lx state=%lx prot=%lx aprot=%lx type=%lx", l, (long)((char *)m.BaseAddress - base), m.AllocationBase ? (long)((char *)m.AllocationBase - base) : -1, (unsigned long)m.RegionSize, m.State, m.Protect, m.AllocationProtect, m.Type);
}

int main(void)
{
    char *p, *q; DWORD old, e; HANDLE h; HGLOBAL g, g2; void *m; SIZE_T s; MEMORYSTATUS ms; MEMORYSTATUSEX mx = { sizeof(mx) }; int i;
    p = VirtualAlloc(NULL, 0x40000, MEM_RESERVE, PAGE_READWRITE); P("reserve ok=%d aligned=%d", p != NULL, !((UINT_PTR)p & 0xffff)); vq("reserved", p, p);
    VirtualAlloc(p + 0x1000, 0x2000, MEM_COMMIT, PAGE_READWRITE); vq("first", p, p); vq("committed", p + 0x1000, p); vq("mid", p + 0x2800, p);
    P("commit again=%d", VirtualAlloc(p + 0x1000, 0x1000, MEM_COMMIT, PAGE_READONLY) != NULL); vq("recommitted ro", p + 0x1000, p);
    SetLastError(0); q = VirtualAlloc(p, 0x1000, MEM_RESERVE, PAGE_READWRITE); P("reserve again=%d err=%lu", q != NULL, GetLastError());
    SetLastError(0); e = VirtualProtect(p, 0x1000, PAGE_READWRITE, &old); P("protect reserved=%lu err=%lu", e, GetLastError());
    e = VirtualProtect(p + 0x1000, 0x2000, PAGE_EXECUTE_READ, &old); P("protect=%lu old=%lx", e, old);
    SetLastError(0); e = VirtualFree(p + 0x1000, 0, MEM_RELEASE); P("release middle=%lu err=%lu", e, GetLastError());
    SetLastError(0); e = VirtualFree(p, 0x40000, MEM_RELEASE); P("release with size=%lu err=%lu", e, GetLastError());
    P("decommit=%d", VirtualFree(p + 0x1000, 0x1000, MEM_DECOMMIT)); vq("decommitted", p + 0x1000, p);
    P("release=%d", VirtualFree(p, 0, MEM_RELEASE)); vq("free", p, p);
    SetLastError(0); m = VirtualAlloc(NULL, 0x90000000u, MEM_RESERVE, PAGE_NOACCESS); P("huge reserve=%d err=%lu", m != NULL, GetLastError()); if (m) VirtualFree(m, 0, MEM_RELEASE);
    SetLastError(0); m = VirtualAlloc(NULL, 0, MEM_RESERVE, PAGE_NOACCESS); P("zero=%d err=%lu", m != NULL, GetLastError());
    h = GetProcessHeap();
    m = HeapAlloc(h, 0, 0); P("heapalloc0=%d size=%ld aligned8=%d", m != NULL, (long)HeapSize(h, 0, m), !((UINT_PTR)m & 7)); HeapFree(h, 0, m);
    m = HeapAlloc(h, HEAP_ZERO_MEMORY, 100); P("size=%ld zero=%d", (long)HeapSize(h, 0, m), !((char *)m)[99]);
    P("inplace shrink=%d grow huge=%d", HeapReAlloc(h, HEAP_REALLOC_IN_PLACE_ONLY, m, 50) == m, HeapReAlloc(h, HEAP_REALLOC_IN_PLACE_ONLY, m, 0x100000) != NULL);
    P("realloc0=%d", HeapReAlloc(h, 0, m, 0) != NULL);
    P("validate=%d free null=%d", HeapValidate(h, 0, NULL), HeapFree(h, 0, NULL));
    SetLastError(0); m = HeapAlloc(h, 0, 0xfff00000u); P("alloc 4g=%d", m != NULL);
    g = GlobalAlloc(GMEM_MOVEABLE | GMEM_ZEROINIT, 100); m = GlobalLock(g); P("moveable handle!=ptr=%d size=%ld flags=%x", (void *)g != m, (long)GlobalSize(g), GlobalFlags(g)); GlobalLock(g); P("lockcount=%x", GlobalFlags(g));
    e = GlobalUnlock(g); P("unlock=%lu", e); SetLastError(0); e = GlobalUnlock(g); P("unlock last=%lu err=%lu", e, GetLastError()); SetLastError(0); e = GlobalUnlock(g); P("unlock extra=%lu err=%lu", e, GetLastError());
    P("handle of ptr=%d", GlobalHandle(m) == g);
    g2 = GlobalReAlloc(g, 0x10000, GMEM_MOVEABLE); P("realloc same handle=%d size=%ld", g2 == g, (long)GlobalSize(g2)); P("free=%d", GlobalFree(g2) == NULL);
    g = GlobalAlloc(GMEM_FIXED, 10); P("fixed lock same=%d flags=%x size=%ld", GlobalLock(g) == (void *)g, GlobalFlags(g), (long)GlobalSize(g)); GlobalFree(g);
    g = GlobalAlloc(GMEM_MOVEABLE, 0); P("moveable 0: ok=%d flags=%x", g != NULL, GlobalFlags(g)); SetLastError(0); m = GlobalLock(g); P(" lock=%d err=%lu size=%ld", m != NULL, GetLastError(), (long)GlobalSize(g)); GlobalFree(g);
    s = 100; m = malloc(s); P("msize=%ld", (long)_msize(m)); free(m); P("malloc0=%d", malloc(0) != NULL);
    p = VirtualAlloc(NULL, 0x2000, MEM_COMMIT, PAGE_READWRITE); VirtualProtect(p + 0x1000, 0x1000, PAGE_NOACCESS, &old);
    P("badread ok=%d cross=%d null=%d zero=%d", IsBadReadPtr(p, 0x1000), IsBadReadPtr(p, 0x1001), IsBadReadPtr(NULL, 1), IsBadReadPtr(NULL, 0));
    P("badwrite ro=%d code=%d badstr=%d", IsBadWritePtr((void *)"x", 1), IsBadCodePtr((FARPROC)main), IsBadStringPtrA(p + 0x1000, 10));
    VirtualProtect(p, 0x1000, PAGE_READWRITE | PAGE_GUARD, &old); P("guard badread=%d", IsBadReadPtr(p, 1)); P("again=%d", IsBadReadPtr(p, 1)); vq("after guard", p, p);
    GlobalMemoryStatus(&ms); GlobalMemoryStatusEx(&mx);
    P("status len=%lu load<100=%d totalphys=%s virtual=%08lx availvirtual>1g=%d pagefile>=phys=%d", ms.dwLength, ms.dwMemoryLoad <= 100, ms.dwTotalPhys >= 0x7fff0000u ? ">=2g" : "<2g", (unsigned long)ms.dwTotalVirtual, ms.dwAvailVirtual > 0x40000000u, ms.dwTotalPageFile >= ms.dwTotalPhys);
    P("ex totalvirtual=%I64x", mx.ullTotalVirtual);
    for (i = 0; i < 4000; i++) if (!HeapAlloc(h, 0, 0x10000)) break;
    P("256 MB in 64k blocks: %d", i);
    return 0;
}
