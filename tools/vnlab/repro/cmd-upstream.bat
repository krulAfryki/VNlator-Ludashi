@echo off
rem 32-bit cmd with cmd/0003: every line says OK or survived. Wine 11.9: pipe-redirect and type-wildcard FAIL, the last line is missing.
mkdir "sp ace" 2>nul
echo| echo hello > "sp ace\a.txt"
if exist "sp ace\a.txt" (echo pipe-redirect OK) else (echo pipe-redirect FAIL)
echo y| findstr y > "sp ace\b.txt"
if exist "sp ace\b.txt" (echo pipe-redirect2 OK) else (echo pipe-redirect2 FAIL)
echo one> t1.txt
echo two> t2.txt
type t*.txt > all.out 2>&1
findstr two all.out >nul && (echo type-wildcard OK) || (echo type-wildcard FAIL)
"C:\xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx arg" 2>nul
echo long-command survived
set "PATH=C:\pppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppppp;%PATH%"
nosuchprog 2>nul
echo long-path survived
