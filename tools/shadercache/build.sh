#!/usr/bin/env bash
# Builds the shader cache stand-ins: <out>/{x86_64,i386}/d3dcompiler_{43,46,47}.dll
# Needs mingw-w64 (i686 and x86_64 gcc). Every export of the real DLL which is not cached is forwarded to it.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:?usage: $0 <output dir>}"
tmp="$(mktemp -d)"; trap 'rm -rf -- "$tmp"' EXIT

# Export names in ordinal order, as the real DLLs have them.
exports_43="D3DAssemble DebugSetMute D3DCompile D3DCompressShaders D3DCreateBlob D3DDecompressShaders \
D3DDisassemble10Effect D3DDisassemble D3DGetBlobPart D3DGetDebugInfo D3DGetInputAndOutputSignatureBlob \
D3DGetInputSignatureBlob D3DGetOutputSignatureBlob D3DPreprocess D3DReflect D3DReturnFailure1 D3DStripShader"
exports_46="D3DAssemble DebugSetMute D3DCompile2 D3DCompile D3DCompileFromFile D3DCompressShaders D3DCreateBlob \
D3DDecompressShaders D3DDisassemble10Effect D3DDisassemble11Trace D3DDisassemble D3DDisassembleRegion D3DGetBlobPart \
D3DGetDebugInfo D3DGetInputAndOutputSignatureBlob D3DGetInputSignatureBlob D3DGetOutputSignatureBlob \
D3DGetTraceInstructionOffsets D3DPreprocess D3DReadFileToBlob D3DReflect D3DReturnFailure1 D3DSetBlobPart \
D3DStripShader D3DWriteBlobToFile"
exports_47="D3DAssemble DebugSetMute D3DCompile2 D3DCompile D3DCompileFromFile D3DCompressShaders D3DCreateBlob \
D3DCreateFunctionLinkingGraph D3DCreateLinker D3DDecompressShaders D3DDisassemble10Effect D3DDisassemble11Trace \
D3DDisassemble D3DDisassembleRegion D3DGetBlobPart D3DGetDebugInfo D3DGetInputAndOutputSignatureBlob \
D3DGetInputSignatureBlob D3DGetOutputSignatureBlob D3DGetTraceInstructionOffsets D3DLoadModule D3DPreprocess \
D3DReadFileToBlob D3DReflect D3DReflectLibrary D3DReturnFailure1 D3DSetBlobPart D3DStripShader D3DWriteBlobToFile"

for arch in x86_64:x86_64 i386:i686; do
    dir=${arch%:*}; cc=${arch#*:}-w64-mingw32-gcc
    mkdir -p "$out/$dir"
    for v in 43 46 47; do
        var=exports_$v
        def="$tmp/d3dcompiler_$v.def"
        { echo "LIBRARY d3dcompiler_$v.dll"; echo EXPORTS; n=0
          for name in ${!var}; do
              n=$((n + 1))
              case "$name" in
                  D3DCompile) [ $dir = i386 ] && echo "D3DCompile=proxy_D3DCompile@44 @$n" || echo "D3DCompile=proxy_D3DCompile @$n" ;;
                  D3DCompile2) [ $dir = i386 ] && echo "D3DCompile2=proxy_D3DCompile2@56 @$n" || echo "D3DCompile2=proxy_D3DCompile2 @$n" ;;
                  *) echo "$name=d3dcompiler_${v}_ms.$name @$n" ;;
              esac
          done
          echo "VNShaderCacheProxy DATA"; } > "$def"
        "$cc" -shared -Os -s -Wall -Werror -static-libgcc -o "$out/$dir/d3dcompiler_$v.dll" \
            "$here/shadercache.c" "$def" -Wl,--enable-stdcall-fixup -Wl,--no-insert-timestamp
    done
done
ls -l "$out"/*/*.dll
