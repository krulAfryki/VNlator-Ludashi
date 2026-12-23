# 02: copy protections other than Steam and Soft-Denchi

Labels: **[tested]** lab (x86 Linux, Wine 11.9 + our patches, no phone), **[source]**, **[reported]** (URL), **[guess]**.
Status: work in progress. Nothing here ran on the phone.

## 1. DMM GAME PLAYER (tested, one Wine fix drafted)
- **[tested]** Official installer from DMM's own host: `https://dlapp-dmmgameplayer.games.dmm.com/DMMGamePlayer-Setup-<ver>.exe`
  (newest found 2026-12-22: 5.5.30; the download page itself needs a DMM login).
- **[tested]** Electron app. 5.4.21 installs and starts, then says "version too old" (DMM server answer), so network and TLS work.
- **[tested]** 5.5.30 **cannot be installed** on stock Wine 11.9: the installer loops on "DMMGamePlayer is running".
  Cause (traced): electron-builder's NSIS check runs `powershell.exe`; Wine's stub returns 0 to every command, which reads
  as "yes, running". OK just repeats.
- **[tested]** Fix: `repro/pd-powershell-probe.patch` (stub answers 1 to `Get-Command ...` probes; the installer then uses
  `tasklist`). With it 5.5.30 installs, starts and shows its login page (screenshot checked). Also works with
  `WINEDLLOVERRIDES=powershell.exe=d` as a no-build workaround. Affects every current electron-builder installer, not only DMM.
- **[tested]** Login button opens an **external web browser** (`winebrowser https://accounts.dmm.com/...`). The answer comes back
  through the `dmmgameplayer://` URL registered inside the prefix. An Android browser cannot call back into Wine, so login on the
  phone needs a browser installed inside the container **[guess]**; none ships. Not tried.
- After start the app calls `powershell -Command ... Get-CimInstance` repeatedly (hardware info; 17 times in 170 s); the stub
  returns nothing. Effect on login or device authentication: not known.
- **[reported]** DMM requires "device authentication" by mail, max 5 devices: https://support.dmm.com/games/article/44799
- DMM download titles without the player use Soft-Denchi with the DMM account **[reported]** https://support.dmm.com/dlsoft/article/43365

## 2. Johren (account needed, not tested)
- **[reported]** Two things: the Johren Launcher (downloads and starts games; Windows 10 64-bit; "virtual machines not
  supported") https://www.johren.net/support/faq/11002/ , and per-game "Johren Activation Code" DRM on some premium titles:
  code typed at first start, online once, then offline, max 3 devices, never reissued
  https://www.johren.net/support/faq/03010/ https://www.johren.net/support/faq/03011/
- Whether a game has DRM is written in its "System Requirements" https://www.johren.net/support/faq/03009/
- **[tested]** The launcher and games need a logged-in account to download. Nothing was run.
- Each activation on a new container may use one of the 3 devices **[guess]**: warn before recreating containers.

## 3. CD checks with our virtual CD drive (tested in the lab, `repro/pd-cdcheck.c`)
Folder drive with `cdrom` type, `.windows-label`/`.windows-serial` as `VirtualDiscs` sets it up. Wine 11.9 [tested]:

| Check | Result | Real CD |
|---|---|---|
| GetDriveType | 5 (CD-ROM) | same |
| GetVolumeInformation | label and serial from the files, `CDFS`, read-only flag | same |
| file checks on the root, CD drive letter search | work (also lists `.windows-label`, `.windows-serial`) | no such files |
| GetDiskFreeSpace(Ex) | total 0, free 0 | total = disc size, free 0 |
| creating a file on the disc | **succeeds** | write protected |
| MCI `open cdaudio`, media present, device type | work | same |
| MCI mode / number of tracks / type / length / identity on a **data** disc | fail ("driver problem", mode "not ready") | stopped, 1 track |
| same with `wine-patches/mcicda/0002` | stopped, 1, other, identity | same (length is a nominal 60 min) |
| IOCTL_STORAGE_CHECK_VERIFY, CDROM_CHECK_VERIFY | fail (50) | succeed |
| IOCTL_CDROM_READ_TOC from the game itself (also with `.vncdda`) | fail (1) | succeeds |
| SCSI pass-through (INQUIRY, TEST UNIT READY, READ TOC, CAPACITY) | fail (5) | succeed |
| `\\.\E:` open | works; reading sector 16 fails (66), RAW_READ fails (50) | reads |
| STORAGE_GET_DEVICE_NUMBER, DISK_GET_DRIVE_GEOMETRY | succeed with zeros | real values |

- Fix: `wine-patches/mcicda/0002` (on top of `wine-patches/mcicda/0001`; only for CD drives whose TOC ioctl answers
  ERROR_INVALID_FUNCTION, i.e. folder drives). `repro/cdda-test.c` output identical with and without it except playback
  position by 3 frames.
- Plain checks that stay broken (they live in the 64-bit `mountmgr.sys` / unix ntdll, not rebuilt in CI): check-verify ioctls,
  the game's own TOC read, raw sector reads, free/total size, write protection.
- Write protection could be imitated by the app (make the unpacked disc folder read-only; restore before delete). Not tried.
- SCSI, raw and subchannel reads are what protected discs use. An image in a folder cannot answer them; not pursued.
