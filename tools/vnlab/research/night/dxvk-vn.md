# Shader compile cache and DXVK 2.3.1-vn (branch night/expdxvk)

Labels: [tested] = run in the lab (x86, Wine 11.9, lavapipe), [source] = read in code, [guess].

## A. Shader compile cache

`tools/shadercache/`: our own stand-in for `d3dcompiler_43/46/47` (i386 and x86_64). `D3DCompile` and
`D3DCompile2` are cached, every other export is forwarded to the real DLL, kept as `d3dcompiler_NN_ms.dll`
in the same folder. `d3dx9_42/43` load `d3dcompiler_42/43` themselves, so `D3DXCompileShader` of 43 is
cached too [tested]. `d3dx9_24..41` have their own compiler inside: not cacheable. A game with its own
d3dcompiler next to the exe does not use the cache.

Key: SHA-256 of compiler version (PE time stamp and size), flags, entry, target, defines, source, and the
preprocessed text when the source includes files. One file per result, checksummed, written to .tmp and
renamed; a damaged file is a miss. Stored: success, E_FAIL and compile errors. Limit 256 MB (VN_SHADER_CACHE_MB).

App: shortcut switch "Keep compiled shaders", off by default (`core/ShaderCache.kt`). On: the real DLL is
renamed and the stand-in copied over it (only over Microsoft's, never over Wine's builtin, so the direct3d
component must be on), `VN_SHADER_CACHE=C:\vnshadercache\<shortcut>`, log line `[shadercache]`. Off or
another shortcut: originals are put back. CI builds the DLLs into `assets/shadercache/`.

Lab, ms per compile, first run -> second run [tested] (`tools/vnlab/repro/shadercache-test.c`: 0 failures
for hit, miss, includes, defines, damaged files, 4 threads, D3DX; bench = d3dcompiler-bench.c of night/d3d):

| shader | 43 first | 43 second | 47 first | 47 second |
|---|---|---|---|---|
| blur | 317 | 160 | 88 | 43 |
| transition | 29 | 0.6 | 7.5 | 2.2 |
| loop (ps_3_0) | 238 | 0.7 | 81 | 0.8 |
| unrolled | 219 | 0.7 | 17 | 11 |
| vertex | 12 | 0.9 | 4 | 0.6 |

The first row includes loading the DLL and reading the cache folder once per process [guess].
On the phone the compiler runs under an emulator, so a hit saves much more [guess]; Steins;Gate is the test.

Not covered [guess]: how much of Steins;Gate's 75 s is compiling (not measured on the phone; its log
showed one thread in d3dcompiler_43). DXVK has its own state cache for the pipeline step.

## B. DXVK 2.3.1-vn
