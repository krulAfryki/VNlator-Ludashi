# 02: copy protections other than Steam and Soft-Denchi

Labels: **[tested]** lab (x86 Linux, Wine 11.9 + our patches, no phone, no purchased title), **[source]**, **[reported]** (URL), **[guess]**.
Soft-Denchi: see `01-soft-denchi.md`. Nothing here ran on the phone. No protection was patched, unpacked or answered for.

## Summary
| Protection (releases in the top 300 list) | State here | What the player can do |
|---|---|---|
| PlayDRM, DLsite (58) | not proven; its parts mostly exist in Wine | try it; see 1 (locale) |
| DMM GAME PLAYER (8) | current installer needs one Wine fix; then login page shows; login needs a browser | use another edition |
| Johren (15) | not tested (account) | code at first start, max 3 devices |
| Disc check, volume label/file (8) | works with the virtual CD drive | mount the disc |
| CD music / MCI track checks | works (`mcicda/0001`, `0002`) | - |
| SafeDisc (5), StarForce (4), ProtectDisc, SecuROM | need a driver or special disc sectors: cannot | newer or download edition, maker's official patch |
| Alpha-ROM (4), Ring (3) | disc features an image does not have: cannot | same |
| Buddy (6) | nothing known | - |

Best next steps: (1) owner starts one bought PlayDRM title; (2) take `wine-patches/powershell/0001`; (3) marker changes in 6.

## 1. PlayDRM (DLsite)
### What the original launcher needs
From a 2017 analysis of one title **[reported]** https://redvice.org/2017/dlsite-playdrm-explained/ (may differ today: DLsite
changed it late 2024 https://info.eisys.co.jp/dlsite/59a19eb11cf6ba92 ):

| Part | Need | Our Wine |
|---|---|---|
| launcher takes the game's name; real files in `data/` | NW.js (Chromium) | see test below |
| `Phdid.exe` (packed with Enigma) makes a 20 character hardware ID | unknown Windows calls | not testable without a title |
| POST `https://play.dlsite.com/api/playdrm/registration` (key, hardware ID, host name, OS, memory, CPU, drives, screen) | TLS, internet | Chromium `fetch` of the host: 200 [tested] |
| key saved in the registry or `%APPDATA%\PlayDRM\key\...` | - | fine |
| game exe packed with Enigma, checks the saved key | self-handled exceptions | on the phone stock WoWBox64 0.4.4 can hang on such code (docs/FINDINGS.md); 0.4.4-vn or FEXCore |
| only some titles re-check online at each start | - | - |
| 16 character key from the DLsite download page; device limit https://erobench.com/dlsite-auth.html | - | - |

- One title (Rewrite+) also required a Japanese system and time zone (the maker's check, not PlayDRM) [reported, same article].
  The app sets no `TZ`; what time zone Wine reports on the phone was not checked.
- Hardware ID on a phone **[guess]**: Wine gives fixed or made-up disk and machine serials, Android hides the MAC address.
  Two containers may get the same or different IDs; recreating a container may use one activation.
- Reports say PlayDRM works under Wine **[reported]** https://lemmy.imagisphe.re/post/119096/419403 ,
  https://www.codeweavers.com/compatibility/crossover/tips/aki-uso-the-only-neat-thing-to-do/dlsite-playdrm-is-compatible .
  Not seen by us: no free PlayDRM title without an account was found.

### NW.js test [tested]
Own small app on the official 32-bit NW.js 0.50.1 (the launcher's real version is not known).
- Node runs, `child_process` works, `wmic diskdrive get serialnumber` answers `WINEHDISK`, Chromium `fetch` gets 200.
  (Node's own `https` rejects the lab proxy's certificate: lab only.)
- `en` locale, or a plain lab prefix in `ja`: the window and Japanese text draw correctly.
- **Lab prefix set up like the app + `ja_JP` + Japanese text in the page: NW.js exits at once**
  (`FATAL:font_cache.cc(472)`), repeated many times. Cause not found. Still crashes without our font replacements,
  without the Japanese fonts, without font smoothing and with a fresh profile. The plain prefix differs at least in
  having the Linux host's fonts registered, which a phone does not have.
  Phone: unknown. If a PlayDRM window flashes and disappears, set the shortcut's locale to English once and report it.

### Player advice (proposed text)
"This game uses DLsite's PlayDRM. At the first start it asks for the 16-character key from your DLsite purchase page and
needs the internet. If no window appears or it closes at once, try the other emulator setting that start help offers."

## 2. DMM GAME PLAYER (tested, one Wine fix drafted)
- **[tested]** Official installer from DMM's own host: `https://dlapp-dmmgameplayer.games.dmm.com/DMMGamePlayer-Setup-<ver>.exe`
  (newest found 2026-12-22: 5.5.30; the download page itself needs a DMM login).
- **[tested]** Electron app. 5.4.21 installs and starts, then says "version too old" (DMM server answer), so network and TLS work.
- **[tested]** 5.5.30 **cannot be installed** on stock Wine 11.9: the installer loops on "DMMGamePlayer is running".
  Cause (traced): electron-builder's NSIS check runs `powershell.exe`; Wine's stub returns 0 to every command, which reads
  as "yes, running". OK just repeats.
- **[tested]** Fix: `wine-patches/powershell/0001` (stub answers 1 to `Get-Command ...` probes; the installer then uses
  `tasklist`). With it 5.5.30 installs, starts and shows its login page (screenshot checked). Also works with
  `WINEDLLOVERRIDES=powershell.exe=d` as a no-build workaround. Affects every current electron-builder installer, not only DMM.
- To ship it: `build-wine-patches.sh` builds only `dlls/`; it needs one extra step for
  `programs/powershell/i386-windows/powershell.exe` (the overlay copies any file). Test used a mingw build of the patched
  `main.c` placed in the prefix, not Wine's own build. Only 32-bit callers get the fix.
  Risk: a script that asks `Get-Command` now hears "no". No winetest exists for it.
- **[tested]** Login button opens an **external web browser** (`winebrowser https://accounts.dmm.com/...`). The answer comes back
  through the `dmmgameplayer://` URL registered inside the prefix. An Android browser cannot call back into Wine, so login on the
  phone needs a browser installed inside the container **[guess]**; none ships. Not tried.
- After start the app calls `powershell -Command ... Get-CimInstance` repeatedly (hardware info; 17 times in 170 s); the stub
  returns nothing. Effect on login or device authentication: not known.
- **[reported]** DMM requires "device authentication" by mail, max 5 devices: https://support.dmm.com/games/article/44799
- DMM download titles without the player use Soft-Denchi with the DMM account **[reported]** https://support.dmm.com/dlsoft/article/43365

## 3. Johren (account needed, not tested)
- **[reported]** Two things: the Johren Launcher (downloads and starts games; Windows 10 64-bit; "virtual machines not
  supported") https://www.johren.net/support/faq/11002/ , and per-game "Johren Activation Code" DRM on some premium titles:
  code typed at first start, online once, then offline, max 3 devices, never reissued
  https://www.johren.net/support/faq/03010/ https://www.johren.net/support/faq/03011/
- Whether a game has DRM is written in its "System Requirements" https://www.johren.net/support/faq/03009/
- **[tested]** The launcher and games need a logged-in account to download. Nothing was run.
- Each activation on a new container may use one of the 3 devices **[guess]**: warn before recreating containers.

## 4. CD checks with our virtual CD drive (tested in the lab, `repro/pd-cdcheck.c`)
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
- SCSI, raw and subchannel reads are what protected discs use. An image in a folder cannot answer them; not pursued.

## 5. Write protection idea: not worth doing now
- Idea: after unpacking a disc, the app removes write permission from its files and folders.
- [source] Wine turns EACCES and EROFS into "access denied" (error 5). A real CD answers "write protected" (19).
  Creating a file would fail, which is what a simple check looks for. Files would show the read-only attribute, as on CD.
- Costs: `VirtualDiscs.delete`, import cleanup and container removal must give the permission back first, or the folders
  stay on the phone. Files an installer copies keep the read-only flag (Windows does that too).
- Not tested (the lab runs as root, which ignores permissions). No game is known to need it. Do it only on a report.

## 6. Proposed markers and player text for `core/Protection.kt` (not edited)
Sources: `BinaryObjectScanner/Protection/` of https://github.com/SabreTools/BinaryObjectScanner **[source]**, and the PlayDRM
analysis above. None of the markers was checked against a protected game.

| Entry | Markers to add | Confidence |
|---|---|---|
| `PLAY_DRM` (new) | `phdid.exe` in the game folder or in `data/`, or the text `phdid.exe` in the launcher exe (NW.js zip names are stored as plain text); or `nw.dll`/`package.nw` **and** `data/<same name>.exe` | low: from one 2017 title |
| `SECUROM` (new) | sections `.securom`, `.dsstext`, `.cms_t`, `.cmd_d`; files `cms16.dll`, `cms_95.dll`, `cms_nt.dll`, `cms32_95.dll`, `cms32_nt.dll` | good |
| `PROTECTDISC` (new) | section `.vob.pcd`; file `vob-pcd.key` | good for old VOB versions only |
| `STARFORCE` | also files `protect.x86`, `protect.x64` | fair |
| `ALPHA_ROM`, `RING`, `SAFEDISC` | unchanged | - |

Do not add: `nw.dll`/`package.nw` alone (RPG Maker), `protect.dll` alone (too common). Johren and DMM activation: no marker known.
PlayDRM is not "known not to work", so the class comment and the `[protect]` message need a "may work" case.

Strings (English; also needed in `values-en` and `values-pt-rBR`):
- `vn_protect_playdrm`: "This copy seems to use %1$s. It asks for the license key from your DLsite purchase page at the first start and needs the internet. It may work here. If no window appears, try the other emulator setting."
- `vn_protect_disc` (replacement): "This copy seems to use the disc protection %1$s. It needs a Windows driver or the original disc, so it cannot work here. Look for a download version, a newer edition, or an official patch from the maker."
- DMM player games (if a marker is ever found): "This game starts through DMM GAME PLAYER. Its login needs a web browser inside Windows, so it will probably not work here."

## 7. Per protection: advice for the player
| Protection | Advice |
|---|---|
| PlayDRM | text above |
| DMM | buy an edition without DMM GAME PLAYER |
| Johren code | type the code once, online. Each new container may use one of 3 devices [guess] |
| Disc check | mount every disc in the sidebar (Disc drive); re-add discs made before 2026-12-22 for CD music |
| SafeDisc, SecuROM, ProtectDisc, StarForce | does not work here. SafeDisc also fails on today's Windows (https://support.microsoft.com/kb/3086255 ) |
| Alpha-ROM, Ring | does not work from a disc image; use a download or newer edition |
| Online key activation of a maker | needs internet; old servers may be gone. Ask the maker. Some makers publish their own disc-less patch (Giga, reported: https://note.com/minisemisub/n/n93a660fb1023 ) |

## Not done
- No purchased title, no PlayDRM launcher, no `Phdid.exe`, no Johren launcher, no DMM login or DMM game.
- SafeDisc, StarForce, SecuROM, ProtectDisc, Alpha-ROM, Ring, Buddy: no sample run. "Cannot" is from how they work [source/reported], not from a test.
- Maker key + web activation: none tried. Buddy: no source found.
- NW.js font crash: solved 2026-12-23. DirectWrite only knew the fonts named in the registry; `core/FontRegistry.kt` adds the prefix's fonts. The same page then runs in ja, also on the phone's DXVK 2.3.1 (WebGL and a WebM movie play; MP4 needs an `ffmpeg.dll` with H.264, which games with MP4 movies bring along) **[tested]**.

## Files
`repro/pd-cdcheck.c` (disc checks), `wine-patches/powershell/0001`; the data-CD fix is now `wine-patches/mcicda/0002`.
