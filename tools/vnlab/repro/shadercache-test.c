/* The shader cache stand-in (tools/shadercache): same results as the real compiler, on a miss and on a hit.
 * Put the built d3dcompiler_43.dll, the real one as d3dcompiler_43_ms.dll (and d3dx9_43.dll) next to the exe,
 * set VN_SHADER_CACHE to an empty folder, WINEDLLOVERRIDES=d3dcompiler_43,d3dx9_43=n.
 * i686-w64-mingw32-gcc -O2 shadercache-test.c -o shadercache-test.exe          (exit code 0 = ok) */
#define COBJMACROS
#include <windows.h>
#include <d3dcompiler.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef HRESULT (WINAPI *compile_t)(const void *, SIZE_T, const char *, const D3D_SHADER_MACRO *, ID3DInclude *,
        const char *, const char *, UINT, UINT, ID3DBlob **, ID3DBlob **);
typedef HRESULT (WINAPI *d3dx_compile_t)(const char *, UINT, const void *, void *, const char *, const char *,
        DWORD, ID3DBlob **, ID3DBlob **, void **);

static compile_t proxy, real;
static unsigned int failures;
static char cache[MAX_PATH];
static const char *include_text;

#define check(x) do { if (!(x)) { printf("FAILED line %d: %s\n", __LINE__, #x); ++failures; } } while (0)

static HRESULT STDMETHODCALLTYPE inc_open(ID3DInclude *iface, D3D_INCLUDE_TYPE type, const char *name,
        const void *parent, const void **data, UINT *size)
{
    *data = include_text;
    *size = strlen(include_text);
    return S_OK;
}
static HRESULT STDMETHODCALLTYPE inc_close(ID3DInclude *iface, const void *data) { return S_OK; }
static ID3DIncludeVtbl inc_vtbl = {inc_open, inc_close};
static ID3DInclude include = {&inc_vtbl};

static unsigned int count_entries(void)
{
    WIN32_FIND_DATAA data;
    unsigned int count = 0;
    char path[MAX_PATH];
    HANDLE find;

    sprintf(path, "%s\\*.vsc", cache);
    if ((find = FindFirstFileA(path, &data)) == INVALID_HANDLE_VALUE) return 0;
    do ++count; while (FindNextFileA(find, &data));
    FindClose(find);
    return count;
}

static void corrupt_entries(void)
{
    char path[MAX_PATH + 300];
    WIN32_FIND_DATAA data;
    HANDLE find, file;
    DWORD written;

    sprintf(path, "%s\\*.vsc", cache);
    if ((find = FindFirstFileA(path, &data)) == INVALID_HANDLE_VALUE) return;
    do
    {
        sprintf(path, "%s\\%s", cache, data.cFileName);
        file = CreateFileA(path, GENERIC_WRITE, 0, NULL, OPEN_EXISTING, 0, NULL);
        SetFilePointer(file, 20, NULL, FILE_BEGIN);
        WriteFile(file, "garbage!", 8, &written, NULL);
        CloseHandle(file);
    } while (FindNextFileA(find, &data));
    FindClose(find);
}

/* Compiles with the stand-in and the real DLL and compares result, code and messages. */
static BOOL same(const char *source, const D3D_SHADER_MACRO *defines, ID3DInclude *inc, const char *target)
{
    ID3DBlob *a = NULL, *ae = NULL, *b = NULL, *be = NULL;
    HRESULT ha, hb;
    BOOL ok;

    ha = proxy(source, strlen(source), "s", defines, inc, "main", target, 0, 0, &a, &ae);
    hb = real(source, strlen(source), "s", defines, inc, "main", target, 0, 0, &b, &be);
    ok = ha == hb && !a == !b && !ae == !be;
    if (ok && a)
        ok = ID3D10Blob_GetBufferSize(a) == ID3D10Blob_GetBufferSize(b)
                && !memcmp(ID3D10Blob_GetBufferPointer(a), ID3D10Blob_GetBufferPointer(b), ID3D10Blob_GetBufferSize(a));
    if (ok && ae) ok = !strcmp(ID3D10Blob_GetBufferPointer(ae), ID3D10Blob_GetBufferPointer(be));
    if (a) ID3D10Blob_Release(a);
    if (b) ID3D10Blob_Release(b);
    if (ae) ID3D10Blob_Release(ae);
    if (be) ID3D10Blob_Release(be);
    return ok;
}

static DWORD WINAPI thread_proc(void *source)
{
    unsigned int i;

    for (i = 0; i < 20; ++i)
        if (!same(source, NULL, NULL, "ps_2_0")) return 1;
    return 0;
}

int main(void)
{
    static const char plain[] = "float4 c; float4 main() : COLOR { return c * 0.5; }";
    static const char with_include[] = "#include \"a.h\"\nfloat4 main() : COLOR { return VALUE; }";
    static const char with_define[] = "float4 main() : COLOR { return VALUE; }";
    static const char broken[] = "float4 main() : COLOR { return nothing; }";
    static char threaded[] = "float4 d; float4 main() : COLOR { return d + 0.25; }";
    D3D_SHADER_MACRO one[] = {{"VALUE", "0.25"}, {NULL, NULL}}, two[] = {{"VALUE", "0.75"}, {NULL, NULL}};
    ID3DBlob *code = NULL, *errors = NULL;
    HMODULE module, ms, d3dx;
    d3dx_compile_t d3dx_compile;
    HANDLE threads[4];
    unsigned int i, n;
    DWORD result;

    if (!GetEnvironmentVariableA("VN_SHADER_CACHE", cache, sizeof(cache))) return 2;
    module = LoadLibraryA("d3dcompiler_43.dll");
    ms = LoadLibraryA("d3dcompiler_43_ms.dll");
    if (!module || !ms || !GetProcAddress(module, "VNShaderCacheProxy")) return 2;
    proxy = (void *)GetProcAddress(module, "D3DCompile");
    real = (void *)GetProcAddress(ms, "D3DCompile");
    check(GetProcAddress(module, "D3DReflect") && GetProcAddress(module, "D3DPreprocess"));

    check(same(plain, NULL, NULL, "ps_2_0"));       /* miss */
    check(count_entries() == 1);
    check(same(plain, NULL, NULL, "ps_2_0"));       /* hit */
    check(count_entries() == 1);
    check(same(plain, NULL, NULL, "ps_3_0"));
    check(count_entries() == 2);
    check(same(with_define, one, NULL, "ps_2_0"));
    check(same(with_define, two, NULL, "ps_2_0"));
    check(count_entries() == 4);
    include_text = "#define VALUE 0.25\n";
    check(same(with_include, NULL, &include, "ps_2_0"));
    include_text = "#define VALUE 0.75\n";
    check(same(with_include, NULL, &include, "ps_2_0"));
    check(count_entries() == 6);
    check(same(with_include, NULL, &include, "ps_2_0"));
    check(count_entries() == 6);
    check(same(broken, NULL, NULL, "ps_2_0"));
    check(same(broken, NULL, NULL, "ps_2_0"));
    check(count_entries() == 7);
    corrupt_entries();
    check(same(plain, NULL, NULL, "ps_2_0"));
    check(same(broken, NULL, NULL, "ps_2_0"));
    /* without an error output */
    check(proxy(plain, strlen(plain), "s", NULL, NULL, "main", "ps_2_0", 0, 0, &code, NULL) == S_OK && code);
    if (code) ID3D10Blob_Release(code);

    for (i = 0; i < 4; ++i) threads[i] = CreateThread(NULL, 0, thread_proc, threaded, 0, NULL);
    for (i = 0; i < 4; ++i)
    {
        WaitForSingleObject(threads[i], INFINITE);
        GetExitCodeThread(threads[i], &result);
        check(!result);
    }

    if ((d3dx = LoadLibraryA("d3dx9_43.dll")))
    {
        d3dx_compile = (void *)GetProcAddress(d3dx, "D3DXCompileShader");
        n = count_entries();
        for (i = 0; i < 2; ++i)
        {
            code = errors = NULL;
            check(d3dx_compile("float4 e; float4 main() : COLOR { return e.zyxw; }", 50, NULL, NULL, "main",
                    "ps_2_0", 0, &code, &errors, NULL) == S_OK && code);
            if (code) ID3D10Blob_Release(code);
            if (errors) ID3D10Blob_Release(errors);
        }
        printf("D3DXCompileShader: %u new cache entries\n", count_entries() - n);
        check(count_entries() == n + 1);
    }

    printf("%u failures\n", failures);
    return !!failures;
}
