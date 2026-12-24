# Real Windows next to our patched Wine (2026-12-24)

GitHub's Windows Server 2022 and 2025 runners ran 281 of Wine's own test units, our small probes and VNprobe
(`tools/winref/` on branch `experimental`). The runners have no sound card, no GPU and few codecs, so sound, D3D speed
and movies cannot be judged there. With the manifest `ja.manifest` a program gets code page 932 on Server 2025.

**Wine test units:** none of the failures on Windows contradicts one of our patches; the tests we added pass there.

| Difference | State |
|---|---|
| Missing or western font with the Shift-JIS character set: Windows takes MS PGothic (MS Gothic for fixed pitch); ours took 07YasashisaGothic, 21 instead of 16 px high | fixed (`WineFontManager.FALLBACKS`); with the phone's font set 154 of 217 cases now have the height of Windows, before 70 |
| `cmd`: text written to a file after `chcp` | fixed (`cmd/0002`) |
| Same for the Chinese and Korean character sets: Windows SimSun/Gulim at 16 px, ours is a taller font | open: we ship no such font |
| Segoe UI, Meiryo UI, Consolas are installed on Windows | open, not free; the owner's font pack has them |
| Roman family + Shift-JIS: Windows (English) takes PMingLiU, ours Ume P Mincho | on purpose: PMingLiU is Chinese |
| `tmMaxCharWidth` of MS Gothic is twice the cell on Windows (32 at 16 px), Ume 17; family bits of PGothic differ | open, no game known |
| Smoothing starts at 23 px on Windows, at 21 px (Ume) here | fine |
| `fscanf(NULL)` returns EOF on Windows, crashes here | patch `msvcrt/0001` exists, not in `MODULES`: `msvcrt.dll` was not compared with the runtime's own build yet |
| GDI+ metafile bounds move by up to 0.2 px per copy | open, invisible |
| First audio time of a WMV in the synchronous reader: 46 ms on Windows, 0 here | open, cannot be heard |
| DrawText, edit and list box limits, Media Foundation seek after the end | the same |

Lab notes: `wine cmd` starts the unpatched 64-bit `cmd.exe` (use `C:\windows\syswow64\cmd.exe`), and `chcp` only works with
a console (`wine start /wait`). The lab view must have the patches applied (`apply-patches.sh`), or stock Wine is measured.
