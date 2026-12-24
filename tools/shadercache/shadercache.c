/*
 * Disk cache for HLSL compilation: a stand-in for d3dcompiler_43/46/47.dll which answers D3DCompile and D3DCompile2
 * from an earlier run and forwards everything else to the real DLL, renamed to d3dcompiler_NN_ms.dll beside it.
 * d3dx9_42 and d3dx9_43 compile through d3dcompiler, so D3DXCompileShader and effects are covered too.
 *
 * On only when VN_SHADER_CACHE names a folder. Every failure of the cache itself falls back to the real compiler.
 */
#define COBJMACROS
#include <windows.h>
#include <d3dcompiler.h>
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "sha256.h"

#define MAGIC           0x31534e56u /* "VNS1" */
#define MAX_ENTRY       (8u * 1024 * 1024)
#define DEFAULT_LIMIT   (256ull * 1024 * 1024)

/* The app looks for this to tell the stand-in from the real DLL. */
__declspec(dllexport) const char VNShaderCacheProxy[] = "VNShaderCacheProxy 1";

typedef HRESULT (WINAPI *compile2_t)(const void *, SIZE_T, const char *, const D3D_SHADER_MACRO *, ID3DInclude *,
        const char *, const char *, UINT, UINT, UINT, const void *, SIZE_T, ID3DBlob **, ID3DBlob **);
typedef HRESULT (WINAPI *compile_t)(const void *, SIZE_T, const char *, const D3D_SHADER_MACRO *, ID3DInclude *,
        const char *, const char *, UINT, UINT, ID3DBlob **, ID3DBlob **);
typedef HRESULT (WINAPI *preprocess_t)(const void *, SIZE_T, const char *, const D3D_SHADER_MACRO *, ID3DInclude *,
        ID3DBlob **, ID3DBlob **);
typedef HRESULT (WINAPI *createblob_t)(SIZE_T, ID3DBlob **);

struct header
{
    uint32_t magic;
    int32_t hr;
    uint32_t code_size;
    uint32_t error_size;
};

static HINSTANCE self;
static INIT_ONCE once = INIT_ONCE_STATIC_INIT;
static compile_t real_compile;
static compile2_t real_compile2;
static preprocess_t real_preprocess;
static createblob_t real_create_blob;
static uint32_t compiler_id[2];
static WCHAR cache_dir[MAX_PATH];

static void prune(void)
{
    struct entry { WCHAR name[80]; uint64_t size, time; } *entries = NULL, *new_entries;
    unsigned int count = 0, capacity = 0, i, oldest;
    uint64_t total = 0, limit = DEFAULT_LIMIT;
    WCHAR path[MAX_PATH + 100], value[32];
    WIN32_FIND_DATAW data;
    HANDLE find;

    if (GetEnvironmentVariableW(L"VN_SHADER_CACHE_MB", value, ARRAYSIZE(value)) - 1 < ARRAYSIZE(value) - 1)
        limit = (uint64_t)wcstoul(value, NULL, 10) * 1024 * 1024;

    _snwprintf(path, ARRAYSIZE(path), L"%ls\\*", cache_dir);
    if ((find = FindFirstFileW(path, &data)) == INVALID_HANDLE_VALUE) return;
    do
    {
        const WCHAR *ext = wcsrchr(data.cFileName, '.');

        if ((data.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) || !ext || wcslen(data.cFileName) >= 80) continue;
        if (!wcscmp(ext, L".tmp")) /* left behind by a killed process */
        {
            _snwprintf(path, ARRAYSIZE(path), L"%ls\\%ls", cache_dir, data.cFileName);
            DeleteFileW(path);
            continue;
        }
        if (wcscmp(ext, L".vsc")) continue;
        if (count == capacity)
        {
            capacity = capacity ? capacity * 2 : 256;
            if (!(new_entries = realloc(entries, capacity * sizeof(*entries)))) break;
            entries = new_entries;
        }
        wcscpy(entries[count].name, data.cFileName);
        entries[count].size = (uint64_t)data.nFileSizeHigh << 32 | data.nFileSizeLow;
        entries[count].time = (uint64_t)data.ftLastWriteTime.dwHighDateTime << 32 | data.ftLastWriteTime.dwLowDateTime;
        total += entries[count++].size;
    } while (FindNextFileW(find, &data));
    FindClose(find);

    while (total > limit && count)
    {
        for (i = 1, oldest = 0; i < count; ++i)
            if (entries[i].time < entries[oldest].time) oldest = i;
        _snwprintf(path, ARRAYSIZE(path), L"%ls\\%ls", cache_dir, entries[oldest].name);
        DeleteFileW(path);
        total -= entries[oldest].size;
        entries[oldest] = entries[--count];
    }
    free(entries);
}

/* Creates every missing folder of the path. */
static BOOL create_path(WCHAR *path)
{
    DWORD attributes;
    WCHAR *p;

    for (p = path + 3; *p; ++p)
    {
        if (*p != '\\') continue;
        *p = 0;
        CreateDirectoryW(path, NULL);
        *p = '\\';
    }
    CreateDirectoryW(path, NULL);
    attributes = GetFileAttributesW(path);
    return attributes != INVALID_FILE_ATTRIBUTES && (attributes & FILE_ATTRIBUTE_DIRECTORY);
}

static BOOL WINAPI init(INIT_ONCE *o, void *param, void **context)
{
    WCHAR path[MAX_PATH], *dot;
    const IMAGE_DOS_HEADER *dos;
    const IMAGE_NT_HEADERS *nt;
    HMODULE real;
    DWORD len;

    /* "...\d3dcompiler_43.dll" -> "...\d3dcompiler_43_ms.dll" */
    len = GetModuleFileNameW(self, path, ARRAYSIZE(path));
    if (!len || len + 4 >= ARRAYSIZE(path) || !(dot = wcsrchr(path, '.'))) return TRUE;
    wcscpy(dot, L"_ms.dll");
    if (!(real = LoadLibraryW(path))) return TRUE;

    real_compile = (void *)GetProcAddress(real, "D3DCompile");
    real_compile2 = (void *)GetProcAddress(real, "D3DCompile2");
    real_preprocess = (void *)GetProcAddress(real, "D3DPreprocess");
    real_create_blob = (void *)GetProcAddress(real, "D3DCreateBlob");
    dos = (const IMAGE_DOS_HEADER *)real;
    nt = (const IMAGE_NT_HEADERS *)((const char *)real + dos->e_lfanew);
    compiler_id[0] = nt->FileHeader.TimeDateStamp;
    compiler_id[1] = nt->OptionalHeader.SizeOfImage;

    len = GetEnvironmentVariableW(L"VN_SHADER_CACHE", cache_dir, ARRAYSIZE(cache_dir));
    while (len && len < ARRAYSIZE(cache_dir) && (cache_dir[len - 1] == '\\' || cache_dir[len - 1] == '/'))
        cache_dir[--len] = 0;
    if (!len || len >= ARRAYSIZE(cache_dir) || !real_create_blob || !create_path(cache_dir))
        cache_dir[0] = 0;
    else
        prune();
    return TRUE;
}

static void hash_string(struct sha256 *sha, const char *string)
{
    unsigned char present = !!string;

    sha256_update(sha, &present, 1);
    if (string) sha256_update(sha, string, strlen(string) + 1);
}

static BOOL has_include(const char *data, SIZE_T size)
{
    SIZE_T i;

    for (i = 0; i + 7 <= size; ++i)
        if (data[i] == 'i' && !memcmp(data + i, "include", 7)) return TRUE;
    return FALSE;
}

static BOOL compute_key(const void *data, SIZE_T size, const char *name, const D3D_SHADER_MACRO *defines,
        ID3DInclude *include, const char *entry, const char *target, UINT flags, UINT effect_flags, char key[65])
{
    ID3DBlob *text = NULL, *errors = NULL;
    unsigned char digest[32];
    struct sha256 sha;
    uint64_t length;
    unsigned int i;

    sha256_init(&sha);
    sha256_update(&sha, compiler_id, sizeof(compiler_id));
    sha256_update(&sha, &flags, sizeof(flags));
    sha256_update(&sha, &effect_flags, sizeof(effect_flags));
    hash_string(&sha, entry);
    hash_string(&sha, target);
    /* The name is part of the output only with debug information. */
    if (flags & D3DCOMPILE_DEBUG) hash_string(&sha, name);
    for (i = 0; defines && defines[i].Name; ++i)
    {
        hash_string(&sha, defines[i].Name);
        hash_string(&sha, defines[i].Definition);
    }

    length = size;
    sha256_update(&sha, &length, sizeof(length));
    sha256_update(&sha, data, size);
    if (has_include(data, size))
    {
        /* The included files are part of the input: the preprocessed text has them all. */
        if (!real_preprocess || FAILED(real_preprocess(data, size, name, defines, include, &text, &errors)) || !text)
        {
            if (errors) ID3D10Blob_Release(errors);
            if (text) ID3D10Blob_Release(text);
            return FALSE;
        }
        sha256_update(&sha, ID3D10Blob_GetBufferPointer(text), ID3D10Blob_GetBufferSize(text));
        ID3D10Blob_Release(text);
        if (errors) ID3D10Blob_Release(errors);
    }
    sha256_final(&sha, digest);
    for (i = 0; i < 32; ++i) sprintf(key + 2 * i, "%02x", digest[i]);
    return TRUE;
}

static void note(const char *what, const char *key, const char *target, const char *entry, DWORD ms)
{
    WCHAR path[MAX_PATH + 100];
    char line[256];
    DWORD written;
    HANDLE file;
    int len;

    _snwprintf(path, ARRAYSIZE(path), L"%ls\\shadercache.log", cache_dir);
    file = CreateFileW(path, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_ALWAYS, 0, NULL);
    if (file == INVALID_HANDLE_VALUE) return;
    len = _snprintf(line, sizeof(line), "%s %.16s %.16s %.64s %lu ms\r\n", what, key,
            target ? target : "-", entry ? entry : "-", ms);
    if (len > 0 && GetFileSize(file, NULL) < 1024 * 1024) WriteFile(file, line, len, &written, NULL);
    CloseHandle(file);
}

static HRESULT make_blob(const void *data, SIZE_T size, ID3DBlob **blob)
{
    HRESULT hr;

    if (FAILED(hr = real_create_blob(size, blob))) return hr;
    memcpy(ID3D10Blob_GetBufferPointer(*blob), data, size);
    return S_OK;
}

static BOOL load_entry(const char *key, HRESULT *hr, ID3DBlob **code, ID3DBlob **errors)
{
    ID3DBlob *code_blob = NULL, *error_blob = NULL;
    unsigned char digest[32], *buffer = NULL;
    WCHAR path[MAX_PATH + 100];
    const struct header *header;
    LARGE_INTEGER size;
    struct sha256 sha;
    BOOL ret = FALSE;
    DWORD read;
    HANDLE file;

    _snwprintf(path, ARRAYSIZE(path), L"%ls\\%hs.vsc", cache_dir, key);
    file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, 0, NULL);
    if (file == INVALID_HANDLE_VALUE) return FALSE;
    if (!GetFileSizeEx(file, &size) || size.QuadPart < sizeof(*header) + 32 || size.QuadPart > MAX_ENTRY) goto done;
    if (!(buffer = malloc(size.LowPart))) goto done;
    if (!ReadFile(file, buffer, size.LowPart, &read, NULL) || read != size.LowPart) goto done;

    header = (const struct header *)buffer;
    if (header->magic != MAGIC || header->code_size > MAX_ENTRY || header->error_size > MAX_ENTRY
            || sizeof(*header) + header->code_size + header->error_size + 32 != size.LowPart)
        goto done;
    sha256_init(&sha);
    sha256_update(&sha, buffer, size.LowPart - 32);
    sha256_final(&sha, digest);
    if (memcmp(digest, buffer + size.LowPart - 32, 32)) goto done;

    if (header->code_size && FAILED(make_blob(buffer + sizeof(*header), header->code_size, &code_blob))) goto done;
    if (header->error_size && errors
            && FAILED(make_blob(buffer + sizeof(*header) + header->code_size, header->error_size, &error_blob)))
    {
        if (code_blob) ID3D10Blob_Release(code_blob);
        goto done;
    }
    *hr = header->hr;
    *code = code_blob;
    if (errors) *errors = error_blob;
    ret = TRUE;
done:
    CloseHandle(file);
    free(buffer);
    return ret;
}

static void store_entry(const char *key, HRESULT hr, ID3DBlob *code, ID3DBlob *errors)
{
    SIZE_T code_size = code ? ID3D10Blob_GetBufferSize(code) : 0;
    SIZE_T error_size = errors ? ID3D10Blob_GetBufferSize(errors) : 0;
    WCHAR path[MAX_PATH + 100], tmp[MAX_PATH + 120];
    unsigned char *buffer;
    struct header *header;
    struct sha256 sha;
    DWORD size, written;
    HANDLE file;
    BOOL ok;

    if (code_size > MAX_ENTRY / 2 || error_size > MAX_ENTRY / 4) return;
    size = sizeof(*header) + code_size + error_size + 32;
    if (!(buffer = malloc(size))) return;
    header = (struct header *)buffer;
    header->magic = MAGIC;
    header->hr = hr;
    header->code_size = code_size;
    header->error_size = error_size;
    if (code_size) memcpy(buffer + sizeof(*header), ID3D10Blob_GetBufferPointer(code), code_size);
    if (error_size) memcpy(buffer + sizeof(*header) + code_size, ID3D10Blob_GetBufferPointer(errors), error_size);
    sha256_init(&sha);
    sha256_update(&sha, buffer, size - 32);
    sha256_final(&sha, buffer + size - 32);

    /* Written aside and renamed, so that a reader never sees half an entry. */
    _snwprintf(path, ARRAYSIZE(path), L"%ls\\%hs.vsc", cache_dir, key);
    _snwprintf(tmp, ARRAYSIZE(tmp), L"%ls\\%hs.%lu.%lu.tmp", cache_dir, key,
            GetCurrentProcessId(), GetCurrentThreadId());
    file = CreateFileW(tmp, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    if (file != INVALID_HANDLE_VALUE)
    {
        ok = WriteFile(file, buffer, size, &written, NULL) && written == size;
        CloseHandle(file);
        if (!ok || !MoveFileExW(tmp, path, MOVEFILE_REPLACE_EXISTING)) DeleteFileW(tmp);
    }
    free(buffer);
}

static HRESULT compile(const void *data, SIZE_T size, const char *name, const D3D_SHADER_MACRO *defines,
        ID3DInclude *include, const char *entry, const char *target, UINT flags, UINT effect_flags,
        ID3DBlob **code, ID3DBlob **errors, BOOL version2)
{
    ID3DBlob *code_blob = NULL, *error_blob = NULL;
    char key[65];
    DWORD start;
    HRESULT hr;

    InitOnceExecuteOnce(&once, init, NULL, NULL);
    if (version2 ? !real_compile2 : !real_compile) return E_FAIL;

    if (!cache_dir[0] || !data || !size || !code
            || !compute_key(data, size, name, defines, include, entry, target, flags, effect_flags, key))
    {
        if (version2)
            return real_compile2(data, size, name, defines, include, entry, target, flags, effect_flags,
                    0, NULL, 0, code, errors);
        return real_compile(data, size, name, defines, include, entry, target, flags, effect_flags, code, errors);
    }

    start = GetTickCount();
    if (load_entry(key, &hr, code, errors))
    {
        note("hit ", key, target, entry, GetTickCount() - start);
        return hr;
    }

    if (version2)
        hr = real_compile2(data, size, name, defines, include, entry, target, flags, effect_flags,
                0, NULL, 0, &code_blob, &error_blob);
    else
        hr = real_compile(data, size, name, defines, include, entry, target, flags, effect_flags,
                &code_blob, &error_blob);

    /* Results and compile errors repeat; running out of memory and the like must not be remembered. */
    if ((SUCCEEDED(hr) && code_blob) || hr == E_FAIL || hr == (HRESULT)0x88760b59 /* D3DXERR_INVALIDDATA */)
        store_entry(key, hr, code_blob, error_blob);
    note("miss", key, target, entry, GetTickCount() - start);

    *code = code_blob;
    if (errors) *errors = error_blob;
    else if (error_blob) ID3D10Blob_Release(error_blob);
    return hr;
}

HRESULT WINAPI proxy_D3DCompile(const void *data, SIZE_T size, const char *name, const D3D_SHADER_MACRO *defines,
        ID3DInclude *include, const char *entry, const char *target, UINT flags, UINT effect_flags,
        ID3DBlob **code, ID3DBlob **errors)
{
    return compile(data, size, name, defines, include, entry, target, flags, effect_flags, code, errors, FALSE);
}

HRESULT WINAPI proxy_D3DCompile2(const void *data, SIZE_T size, const char *name, const D3D_SHADER_MACRO *defines,
        ID3DInclude *include, const char *entry, const char *target, UINT flags, UINT effect_flags,
        UINT secondary_flags, const void *secondary, SIZE_T secondary_size, ID3DBlob **code, ID3DBlob **errors)
{
    InitOnceExecuteOnce(&once, init, NULL, NULL);
    if (secondary || secondary_size || secondary_flags)
    {
        if (!real_compile2) return E_FAIL;
        return real_compile2(data, size, name, defines, include, entry, target, flags, effect_flags,
                secondary_flags, secondary, secondary_size, code, errors);
    }
    return compile(data, size, name, defines, include, entry, target, flags, effect_flags, code, errors, TRUE);
}

BOOL WINAPI DllMain(HINSTANCE instance, DWORD reason, void *reserved)
{
    if (reason == DLL_PROCESS_ATTACH)
    {
        self = instance;
        DisableThreadLibraryCalls(instance);
    }
    return TRUE;
}
