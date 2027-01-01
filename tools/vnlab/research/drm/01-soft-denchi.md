# 01: Soft-Denchi (Paltio Soft) runtime on Wine 11.9

Labels: **[tested]** lab (Wine 11.9 + our patches, x86_64 Linux, no phone), **[source]**, **[reported]**, **[guess]**.

**Status: the fixes are NOT shipped. The owner decides.** Nothing of them is in `wine-patches/` or `MODULES`, and no draft
patch was put in the repo. Lab work stopped here on the coordinator's instruction (auto mode refused the shipping step).

## Result
- **[tested]** With one Wine fix (`imagehlp`) and one extra registration step, the vendor's own runtime starts:
  `SdMeter.exe` opens, its menus work, and the "enter purchased charge number" dialog (from `UCOpgDlg.dll`) opens.
  Before: exit 66, `LoadComm41(1) failed`, `c0000142`.
- **[tested]** The InstallShield wizard can be used with mouse and keyboard, with no new fix (licence radio, Next, Install, Finish).
- **Not proven:** that any protected game starts or activates. No code was entered and nothing was bought.
- Only the vendor's unchanged files were run. No protection file was patched, unpacked or faked.

## Sources
- Runtime (vendor, free): https://acf.paltio.co.jp/sdrt/sdrt5090_x64.exe
  sha256 `b29f5e2a374bbfd07d723563989655ea9efec2c8878c0ef479bbf20ff075fa89`
- Download page: https://www.paltio.co.jp/home_contents/paltiosoft/userpages/basicforuse/download/
- Public write-up with three Wine fixes **[reported]**: https://fitudao.work/posts/832
  patch: https://github.com/fitudao3788/wine-patches (branch `wine-11.0`). It is Wine (LGPL) code and applied to our 11.9 tree.
  I read the whole diff: none of the three checks for or special-cases the protection. The author writes that an earlier
  "ignore int3" hack was removed; it is not in the file.

## The three fixes (not shipped, owner decides)
| Fix | What differs from Windows | Needed for the result? | Can it ship? |
|---|---|---|---|
| `imagehlp` `ImageGetDigestStream` | incomplete byte stream, so signature checks of signed files fail | **yes** | i386 PE, a new module for `MODULES` |
| `crypt32` `CryptBinaryToStringA` `CRYPT_STRING_HEX` | not implemented | no, in all runs here | i386 PE |
| `msi` COM class registry view | 32-bit parts of an x64 package get registered in the 64-bit view | only instead of the manual registration | needs a 64-bit (arm64ec) `msi.dll` |

Without the `msi` fix: run the vendor's own `UCManSvc.exe /RegServer` once after install (normal COM self-registration).

## Tests [tested]
Fresh prefix each, wizard installed:
| New Wine DLLs | Install | SdMeter |
|---|---|---|
| none | error box "UCX.ocx failed to register" | exit 66 |
| 3 fixes, i386 only | one error box (64-bit `UCX.ocx` only), then "installed successfully" | exit 3 |
| 3 fixes, i386 only, then `/RegServer` | same | window opens |
| 3 fixes, i386 and x64 | no error box | window opens (no `/RegServer`) |
| `imagehlp` i386 only | one error box (64-bit `UCX.ocx`) | exit 3 |
| `imagehlp` i386 only, then `/RegServer` | same | **window opens, charge number dialog opens** |

One installed prefix (i386 fixes + `/RegServer`), DLLs swapped at run time:
| imagehlp | crypt32 | SdMeter |
|---|---|---|
| old | old | exit 66 |
| old | new | exit 66 |
| new | old | window still open after 60 s |
| new | new | window still open after 60 s |

Dialog path reached (no purchase):
- File > charge with purchased number: five-box number dialog, "needs an internet connection". Nothing typed.
- File > offline charge: two entries (make PC information file; enter offline charge data). Not opened.
- Toolbar "guide": nothing appeared (the lab has no HTML engine enabled). "Member tools" (web) not tried.

Notes: `LoadComm41(1) failed.(0)` was still logged once in some runs where the window opened.

## What a user would have to do (only if the owner ships it) - untested on the phone
1. Use an app build with the `imagehlp` fix.
2. In the game's container (64-bit capable), run `sdrt5090_x64.exe` from the vendor.
3. Accept the Visual C++ items, Next, accept the licence, Install, Finish.
   If a box says the 64-bit `UCX.ocx` failed to register, press OK (seen in the lab without the x64 fixes).
4. Without an arm64ec `msi` fix: run `C:\Program Files (x86)\SoftDenchi\UCManSvc.exe /RegServer` once.
   The app has no tested one-tap way to do this; it would need one.
5. Close the container and start it again **[guess, the write-up stops wineserver here]**.
6. Start `SdMeter.exe` to check, then the game. Activation needs the internet and the user's own number.

## 32-bit package (`sdrt5090_win32.exe`)
- Earlier report (`../top300/05`): its MSI refuses 64-bit Windows (error 1603, `NOT VersionNT64`). Use the x64 package.
- A 32-bit-only (win32-style) install was **not tested**.

## Trial or free title
Not searched in this pass. No protected game, trial or sample was run.

## App message (`core/Protection.kt`, `vn_protect_softdenchi`)
While nothing ships, the current text is still true ("Its runtime does not work under Wine yet"). Keep it.
If the owner ships the fixes, proposed text (also for `values-en`):
> This copy seems to use %1$s. It needs the Soft-Denchi runtime from its maker (Paltio Soft) in this container.
> Activation has not been tested here, so the game may still not start.

pt-BR:
> Esta cópia parece usar %1$s. Ela precisa do componente Soft-Denchi do fabricante (Paltio Soft) neste contêiner.
> A ativação ainda não foi testada aqui, então o jogo pode não abrir.

`../top300/05` still says the main DLL refuses to start. That is true for what ships today.

## Unproven on the phone
- Everything above ran on native x86 with x86_64 Wine. The phone runs arm64ec Wine with WoWBox64 or FEXCore.
  Stock WoWBox64 0.4.4 mishandles exceptions that programs raise themselves (docs/FINDINGS.md), which protections often do.
  Which emulator works is unknown.
- 64-bit `msi`/`imagehlp` as arm64ec builds: not built or tried.
- The `UCManSvc` service, activation over the network, and any binding to hardware IDs on Android.
- Wine conformance tests for `imagehlp`, `crypt32`, `msi`: **not run**. Run them before shipping
  (the `imagehlp` patch also changes two expected results in its test file).
- Whether other installers that use these three APIs behave differently after the change.

## Lab cleanup
Private Wine clone, build tree, prefixes and downloads removed. Screenshots and logs: `/opt/vnlab/var/results/sd*`.
