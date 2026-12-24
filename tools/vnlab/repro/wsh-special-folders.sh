#!/usr/bin/env bash
# WScript.Shell.SpecialFolders: every documented name gives a path (wine-patches/wshom/0001).
# Before the patch cscript stops at the second name with "Not implemented".
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
dir="$(mktemp -d)"
cat > "$dir/t.vbs" <<'VBS'
Set sh = CreateObject("WScript.Shell")
For Each n In Array("Desktop", "MyDocuments", "AppData", "AllUsersDesktop", "AllUsersPrograms", "AllUsersStartMenu", _
        "AllUsersStartup", "Favorites", "Fonts", "NetHood", "PrintHood", "Programs", "Recent", "SendTo", _
        "StartMenu", "Startup", "Templates")
    WScript.Echo n & "=" & sh.SpecialFolders(n)
Next
WScript.Echo "done"
VBS
"$here/run.sh" --prefix wsh --timeout 40 --shot-every 0 'C:\windows\syswow64\cscript.exe' //nologo "$dir/t.vbs" || true
