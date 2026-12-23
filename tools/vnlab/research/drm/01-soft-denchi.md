# 01: Soft-Denchi (Paltio Soft) runtime on Wine 11.9

Labels: **[tested]** lab (Wine 11.9 + our patches, x86_64 Linux, no phone), **[source]**, **[reported]**, **[guess]**.
Status: work in progress.

## Result so far
- **[tested]** `SdMeter.exe` (the runtime's own tool) now opens its window. Before: exit 66, `LoadComm41(1) failed`, `c0000142`.
- **[tested]** Needed: the i386 `imagehlp` fix (ships like any of our DLLs) and the 32-bit COM registration of `UCManSvc.exe`
  (the Wine `msi` bug puts it in the 64-bit view).
- **[tested]** The InstallShield wizard works with mouse and keyboard, also without any fix (licence page, Alt+A, Next).

## Sources
- Runtime (vendor, free): https://acf.paltio.co.jp/sdrt/sdrt5090_x64.exe
  sha256 b29f5e2a374bbfd07d723563989655ea9efec2c8878c0ef479bbf20ff075fa89
- Public write-up with three general Wine fixes [reported]: https://fitudao.work/posts/832
  patch https://github.com/fitudao3788/wine-patches (branch wine-11.0), LGPL Wine code. Applies to 11.9 without changes.
  None of the three special-cases the protection (checked by reading the whole diff). The author says an earlier
  "ignore int3" hack was removed; it is not in the file.

## The three fixes
| Fix | What differs from Windows | Ship? |
|---|---|---|
| `imagehlp` ImageGetDigestStream | stream was incomplete/wrong, so signature checks of signed files failed (`NTE_BAD_SIGNATURE`) | yes, i386 PE, add `imagehlp` to MODULES |
| `crypt32` CryptBinaryToStringA CRYPT_STRING_HEX | not implemented | yes, i386 PE, not needed for SdMeter |
| `msi` COM class registry view | 32-bit components of an x64 package registered in the 64-bit view | no: needs the 64-bit `msi.dll` (arm64ec); workaround below |

Workaround for the msi bug: run the vendor's own `UCManSvc.exe /RegServer` once after install (standard COM self-registration).

## Runs (fresh prefix each, wizard installed)
| Wine DLLs | Install | SdMeter |
|---|---|---|
| ours today (no new fix) | error box "UCX.ocx failed to register" (x86 and x64) | exit 66 (LoadComm41, c0000142) |
| + 3 fixes, i386 only | one error box, only x64 UCX.ocx; then "installed successfully" | exit 3 |
| + 3 fixes, i386 only, + `/RegServer` | same | **window opens** |
| + 3 fixes, i386 and x64 | no error box | **window opens** |

Same installed prefix (i386 fixes + /RegServer), one DLL set at a time:
| imagehlp | crypt32 | SdMeter |
|---|---|---|
| old | old | exit 66 |
| new | old | window stays 60 s |
| old | new | exit 66 |
| new | new | window stays 60 s |

The log line `LoadComm41(1) failed.(0)` still appears once in some working runs.
