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
# TESTLAB_OCR: directory with the text reader's sources (when it is not in this tree), TESTLAB_CP: onnxruntime.
ocr="${TESTLAB_OCR:-}"
[ -n "$ocr" ] && [ ! -f "$src/OcrReader.kt" ] && extra_src="$(grep -L "^import android" "$ocr"/Ocr*.kt)" || extra_src=""
skip='^import android'
[ -n "$extra" ] || skip='^import android\|^import ai\.onnx'
mapfile -t files < <(grep -L "$skip" "$src"/*.kt || true; ls "$here"/*.kt; [ -n "$extra_src" ] && echo "$extra_src")
JAVA_TOOL_OPTIONS= _JAVA_OPTIONS= java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -classpath "$stdlib${extra:+:$extra}" -jvm-target 17 -d "$out" "${files[@]}" 2>&1 | grep -v '^warning:' || true
[ -s "$out" ] && echo "built $out"
