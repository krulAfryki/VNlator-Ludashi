#!/usr/bin/env bash
# Compiles the player of the compatibility test mode (app sources, unchanged) with the lab harness into testlab.jar.
# Usage: build.sh [out.jar]. KOTLIN_LIB: a directory with kotlin-compiler-embeddable and its libraries (Gradle's lib).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
src="$here/../../../app/src/main/java/com/winlator/cmod/testlab"
out="${1:-/tmp/testlab.jar}"
lib="${KOTLIN_LIB:-$(dirname "$(ls /opt/gradle*/lib/kotlin-compiler-embeddable-*.jar | head -1)")}"
stdlib="$(ls "$lib"/kotlin-stdlib-[0-9]*.jar | head -1)"
extra="${TESTLAB_CP:-}"
# Only the files without Android imports belong to the lab (the app's glue is left out).
# The text reader is compiled in when ONNX Runtime is given (TESTLAB_CP). TESTLAB_OCR: a directory with the reader's
# sources, for a tree that does not have them yet.
if [ -n "$extra" ]; then
    mapfile -t files < <(grep -L '^import android' "$src"/*.kt || true)
    [ -f "$src/OcrReader.kt" ] || mapfile -t -O "${#files[@]}" files < <(grep -L '^import android' "${TESTLAB_OCR:?}"/Ocr*.kt)
    files+=("$here/reader/OcrLabReader.kt")
else
    mapfile -t files < <(grep -L '^import android\|^import ai\.onnx' "$src"/*.kt || true)
    files+=("$here/reader/NoReader.kt")
fi
files+=("$here"/*.kt)
JAVA_TOOL_OPTIONS= _JAVA_OPTIONS= java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -classpath "$stdlib${extra:+:$extra}" -jvm-target 17 -d "$out" "${files[@]}" 2>&1 | grep -v '^warning:' || true
[ -s "$out" ] && echo "built $out"
