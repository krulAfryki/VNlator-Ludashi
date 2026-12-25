// VNprobe: tests the Windows APIs that visual novel engines use (movies, audio, graphics,
// fonts, locale, display) and writes one log file. Each test is self-contained and runs in
// its own thread with a timeout, so one hang or crash does not stop the run.
#pragma once
#ifndef _WIN32_WINNT
#define _WIN32_WINNT 0x0601
#endif
#include <windows.h>
#include <string>
#include <vector>
#include <functional>

enum Status { ST_PASS, ST_WARN, ST_FAIL, ST_INFO, ST_SKIP };
struct Result { Status st = ST_INFO; std::string msg; };

std::string fmt(const char* f, ...) __attribute__((format(gnu_printf, 1, 2)));
Result res(Status st, const char* f, ...) __attribute__((format(gnu_printf, 2, 3)));
void logf(const char* f, ...) __attribute__((format(gnu_printf, 1, 2)));
std::string hrs(long hr);
std::string utf8(const std::wstring& w);
std::string utf8(const wchar_t* w);

// Message pumping for the calling (test) thread.
void pump(DWORD ms);
bool pumpUntil(const std::function<bool()>& cond, DWORD timeoutMs);
double nowMs();

// A visible top-level window with the given client size.
HWND makeWindow(const char* title, int w, int h);
void closeWindow(HWND h);

std::wstring exeDir();
std::wstring mediaPath(const char* name);
bool fileExists(const std::wstring& p);
bool readFile(const std::wstring& p, std::vector<BYTE>& out);

// Every test video has a solid box of this colour in the centre of the frame.
const int EXP_R = 200, EXP_G = 60, EXP_B = 40;
const char* judgeColor(int r, int g, int b);   // "ok", "black", "white", "R/B swapped", "wrong"
bool colorOk(int r, int g, int b);
std::string rgbStr(int r, int g, int b);
// Centre of a window's client area read back from the screen DC (what the X server shows).
bool screenPixel(HWND h, int& r, int& g, int& b);
std::string screenInfo(HWND h);
// Centre pixel of a packed or split DIB (32/24/16 bpp).
bool dibCenter(const BITMAPINFOHEADER* bih, const BYTE* bits, int& r, int& g, int& b);
const BYTE* dibBits(const BITMAPINFOHEADER* bih);

template<class T> struct CP {
    T* p = nullptr;
    CP() {}
    explicit CP(T* v) : p(v) {}
    CP(const CP&) = delete;
    CP& operator=(const CP&) = delete;
    ~CP() { reset(); }
    T** operator&() { reset(); return &p; }
    T* operator->() const { return p; }
    operator T*() const { return p; }
    void reset() { if (p) { p->Release(); p = nullptr; } }
};
template<class T> void** PPV(CP<T>& c) { return reinterpret_cast<void**>(&c); }

struct Clip {
    const char* file;
    const char* desc;
    bool video, audio;
    double seconds;
    bool mfNative;   // stock Windows Media Foundation can open it
};
extern const Clip CLIPS[];
extern const int NCLIPS;
const Clip& clip(const char* file);

void addTest(const char* id, const char* usedBy, DWORD timeoutMs, std::function<Result()> fn);

void registerSystemTests();
void registerCpuTests();   // cpu_tests.cpp: seh.*, cpu.*
void registerX87Tests();   // cpu_x87_tests.cpp: cpu.x87_*, more cpu.* and seh.*
void registerGraphicsTests();
void registerD3D8Tests();
void registerAudioTests();
void registerDirectShowTests();
void registerMFTests();
void registerOtherMediaTests();
void registerTimingTests();
void registerDisplayModeTests();
void registerEngineTests();
void registerKiriKiriTests();
