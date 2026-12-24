// The Windows Media Player control used without a window, as old engines play movies and music:
// settings (mute, balance, loop, playCount), pause, the end of the movie and playing it again.
//   media-wmp.exe <movie about 2 s long>
//   i686-w64-mingw32-g++ -O1 -static -o media-wmp.exe media-wmp.cpp -lole32 -loleaut32 -luuid
#include <windows.h>
#include <wmp.h>
#include <cstdio>

static const GUID clsid_player = {0x6bf52a52,0x394a,0x11d3,{0xb1,0x53,0x00,0xc0,0x4f,0x79,0xfa,0xa6}};
static const GUID iid_player4 = {0x6c497d62,0x8919,0x413c,{0x82,0xdb,0xe9,0x35,0xfb,0x3e,0xc5,0x84}};
static int failures;

static void check(bool ok, const char *what)
{
    printf("%s %s\n", ok ? "ok  " : "FAIL", what);
    failures += !ok;
}

static void pump(DWORD ms)
{
    DWORD end = GetTickCount() + ms;
    MSG msg;
    do
    {
        while (PeekMessageW(&msg, 0, 0, 0, PM_REMOVE)) DispatchMessageW(&msg);
        Sleep(10);
    } while (GetTickCount() < end);
}

int main(int argc, char **argv)
{
    IWMPPlayer4 *player = NULL;
    IWMPSettings *settings = NULL;
    IWMPControls *controls = NULL;
    WMPPlayState state = wmppsUndefined;
    VARIANT_BOOL flag = VARIANT_TRUE;
    WCHAR name[MAX_PATH], full[MAX_PATH];
    long value = 0;
    double pos = 0;
    HRESULT hr;

    setvbuf(stdout, NULL, _IONBF, 0);
    MultiByteToWideChar(CP_ACP, 0, argv[1], -1, name, MAX_PATH);
    GetFullPathNameW(name, MAX_PATH, full, NULL);
    CoInitialize(NULL);
    hr = CoCreateInstance(clsid_player, NULL, CLSCTX_INPROC_SERVER, iid_player4, (void **)&player);
    if (FAILED(hr)) { printf("FAIL create %#lx\n", hr); return 1; }
    player->get_settings(&settings);
    player->get_controls(&controls);

    BSTR loop = SysAllocString(L"loop"), rewind = SysAllocString(L"autoRewind"), url = SysAllocString(full);
    check(settings->put_volume(50) == S_OK, "put_volume");
    check(settings->put_mute(VARIANT_TRUE) == S_OK && settings->get_mute(&flag) == S_OK && flag == VARIANT_TRUE, "mute");
    check(settings->put_balance(-50) == S_OK && settings->get_balance(&value) == S_OK && value == -50, "balance");
    check(settings->get_playCount(&value) == S_OK && value == 1, "default playCount 1");
    check(settings->getMode(loop, &flag) == S_OK && flag == VARIANT_FALSE, "loop off by default");
    check(settings->getMode(rewind, &flag) == S_OK && flag == VARIANT_TRUE, "autoRewind on by default");

    check(settings->put_playCount(2) == S_OK, "put_playCount 2");
    player->put_URL(url);
    pump(1000);
    player->get_playState(&state);
    check(state == wmppsPlaying, "playing");
    check(controls->pause() == S_OK, "pause");
    player->get_playState(&state);
    controls->get_currentPosition(&pos);
    pump(500);
    double later = 0;
    controls->get_currentPosition(&later);
    check(state == wmppsPaused && later - pos < 0.2 && pos - later < 0.2, "paused and standing still");
    controls->play();
    pump(1800);   /* past the end of the first run */
    player->get_playState(&state);
    check(state == wmppsPlaying, "still playing in the second run");
    pump(3000);
    player->get_playState(&state);
    check(state == wmppsStopped, "stopped after two runs");

    controls->play();
    pump(700);
    player->get_playState(&state);
    controls->get_currentPosition(&pos);
    check(state == wmppsPlaying && pos > 0.1 && pos < 1.5, "plays again from the start");

    check(settings->put_playCount(1) == S_OK && settings->setMode(loop, VARIANT_TRUE) == S_OK, "loop on");
    int wraps = 0;
    for (int i = 0; i < 20; ++i)
    {
        double now = 0;
        pump(250);
        controls->get_currentPosition(&now);
        wraps += now < pos - 0.5;
        pos = now;
    }
    player->get_playState(&state);
    check(state == wmppsPlaying && wraps >= 2, "loops");

    controls->stop();
    player->close();
    printf("%s %d failures\n", failures ? "FAIL" : "PASS", failures);
    TerminateProcess(GetCurrentProcess(), 0);
}
