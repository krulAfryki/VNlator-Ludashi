#!/usr/bin/env bash
# On an x86 PC: the values fexbox.sh compares fuzz.exe with. Usage: gen-ref.sh <fuzz.exe> [wine]
here="$(cd "$(dirname "$0")" && pwd)"; mkdir -p "$here/fuzz-ref"
for k in 8 15; do for g in 27 4 32; do
  WINEDEBUG=-all "${2:-wine}" "$1" run 1 1000 $g $k | tr -d '\r' | grep -v '^done' | awk '{print $2}' > "$here/fuzz-ref/k$k-g$g.txt"
  echo "k$k g$g $(wc -l < "$here/fuzz-ref/k$k-g$g.txt")"
done; done
