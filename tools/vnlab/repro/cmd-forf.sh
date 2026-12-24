#!/bin/sh
# cmd FOR /F on Japanese text (wine-patches/cmd/0001). Run in a ja_JP prefix; every line must end in
# "hello 世界" (Shift-JIS for A-E, UTF-8 for F). Unpatched: A, B, D and F are garbled.
#   VNLAB_WINE=/opt/vnlab/wine WINEPREFIX=... LC_ALL=ja_JP.UTF-8 cmd-forf.sh
set -e
d=$(mktemp -d); cd "$d"
printf '@echo off\r\nchcp 932 >nul\r\nfor /f "delims=" %%%%l in (sj.txt) do echo A=%%%%l\r\nfor /f "delims=" %%%%l in (%s) do echo B=%%%%l\r\nfor /f "delims=" %%%%l in (%s) do echo D=%%%%l\r\nchcp 65001 >nul\r\nfor /f "delims=" %%%%l in (u8.txt) do echo F=%%%%l\r\n' "'type sj.txt'" "'type sj.txt'" > t.bat
printf 'hello \220\242\212E\r\n' > sj.txt
printf 'hello \344\270\226\347\225\214\r\n' > u8.txt
timeout 100 "${VNLAB_WINE:-/opt/vnlab/wine}/bin/wine" 'C:\windows\syswow64\cmd.exe' /c t.bat
rm -rf "$d"
