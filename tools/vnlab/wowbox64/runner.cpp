// Console runner for the CPU part of VNprobe (kernel32 + msvcrt only), one test per process.
#include "common.h"
#include <cstdarg>
#include <cstdio>
#include <cstring>

struct T { std::string id; std::function<Result()> fn; };
static std::vector<T>& tests() { static std::vector<T> v; return v; }
void addTest(const char* id, const char*, DWORD, std::function<Result()> fn) { tests().push_back({id, fn}); }
static std::string vfmt(const char* f, va_list a) { char b[1024]; vsnprintf(b, sizeof b, f, a); return b; }
std::string fmt(const char* f, ...) { va_list a; va_start(a, f); std::string s = vfmt(f, a); va_end(a); return s; }
Result res(Status st, const char* f, ...) { va_list a; va_start(a, f); Result r; r.st = st; r.msg = vfmt(f, a); va_end(a); return r; }
double nowMs() { LARGE_INTEGER f, c; QueryPerformanceFrequency(&f); QueryPerformanceCounter(&c); return c.QuadPart * 1000.0 / f.QuadPart; }

int main(int argc, char** argv) {
    registerCpuTests();
    if (argc < 2) { for (auto& t : tests()) puts(t.id.c_str()); return 0; }
    for (auto& t : tests()) if (t.id == argv[1]) {
        static const char* st[] = {"PASS", "WARN", "FAIL", "INFO", "SKIP"};
        Result r = t.fn();
        printf("[%s] %s %s\n", st[r.st], t.id.c_str(), r.msg.c_str());
        fflush(stdout);
        ExitProcess(r.st == ST_FAIL);
    }
    puts("unknown test"); return 2;
}
