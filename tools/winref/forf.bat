@echo off
rem cmd FOR /F on Japanese text (wine-patches/cmd/0001): every line must end in the same word.
rem sj.txt is written by the probe writeforf.exe (Shift-JIS), u8.txt as UTF-8.
chcp 932 >nul
for /f "delims=" %%l in (sj.txt) do echo A=%%l
for /f "delims=" %%l in ('type sj.txt') do echo B=%%l
chcp 65001 >nul
for /f "delims=" %%l in (u8.txt) do echo F=%%l
