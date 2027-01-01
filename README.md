<p align="center">
  <img src="branding/vnlator-icon.svg" alt="VNlator" width="140">
</p>

# VNlator

Windows visual novels on Android. VNlator is a fork of
[Winlator Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) by StevenMXZ, set up so that visual novels run with as
little per-game work as possible: one Wine version for everything, movies that play, Japanese text that shows.

## Install

Builds come from GitHub Actions: open the newest green **Build debug APK** run and download the artifact
`VNnlator-debug-<number>`. New versions install over the old one; containers and saves stay. The app can also find new
builds itself (Settings → App updates).

The Wine patches and the test program *VN Probe* update separately, without a new APK: Settings → Update Wine patches &
VN Probe.

## First game

1. Start the app and let it install its system files. Create a container (the defaults are made for visual novels).
2. Open the file manager, go to the folder with your games and choose **Add all games**, or open one game's `.exe`.
   `.zip` and `.7z` archives can be unpacked there; Japanese file names are kept.
3. Tap the game in the library.

## What it does for visual novels

- **Wine 11.9 with patches** for the movie paths visual novels use (DirectShow, WM reader, VMR7/VMR9, EVR, Media
  Foundation, MCI). They are listed in [`wine-patches/README.md`](wine-patches/README.md).
- **Japanese games** start with the Japanese locale on their own. MS Gothic, MS Mincho, Meiryo and Yu Gothic are mapped
  to matching fonts; your own fonts (`.ttf`, `.otf`, `.ttc` or a `.zip`) are installed in Settings → Fonts.
- **Library**: covers and data from [VNDB](https://vndb.org), playtime, the detected engine with hints, save backups.
- **While playing** (swipe in the sidebar, or press Back): direct touch or trackpad, a *Visual Novel* button layout
  (skip, log, hide, menu), text entry with the phone's keyboard, screenshots, fit to the game window, virtual CD drives
  for disc images.
- **Missing runtimes** (Visual C++, MFC and so on) are named and can be installed in the game's settings.
- **`.reg` files** can be imported; paths of the old PC are changed to the game's folder here.

## When a game does not work

1. Try the other emulator (FEXCore or Box64) in the game's settings, then another DirectX or DirectDraw wrapper.
2. Turn on Settings → Logs → **VN full debug**, start the game once, then use **Share logs** on the same page.
   Turn the debug log off again afterwards: it slows games down.

## For developers / agents

Start with [`AGENTS.md`](AGENTS.md) (rules, workflow, repo map). The technical docs are split into
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md), [`docs/FINDINGS.md`](docs/FINDINGS.md),
[`docs/STATUS.md`](docs/STATUS.md), [`docs/VERIFICATION.md`](docs/VERIFICATION.md),
[`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md) and [`docs/GIT_WORKFLOW.md`](docs/GIT_WORKFLOW.md).
`tools/vnprobe` is the Windows test program, `tools/vnlab` runs our Wine on a Linux PC, and the
native X server is tested with `app/src/main/cpp/ludashix11/tests`.
Compatibility data lives in [VNlator-Compatibility-list](https://github.com/krulAfryki/VNlator-Compatibility-list)
and the automatic test mode in [VNlator-Test-Suite](https://github.com/krulAfryki/VNlator-Test-Suite).

# Credits and Third-party apps

  - **Winlator Ludashi** by [StevenMXZ](https://github.com/StevenMXZ/Winlator-Ludashi), the direct base of this app
  - **Original Winlator** by [brunodev85](https://github.com/brunodev85/winlator)
  - **Original Winlator Bionic** by [Pipetto-crypto](https://github.com/Pipetto-crypto/winlator)
  - **Winlator (coffincolors fork)** by [coffincolors](https://github.com/coffincolors/winlator)
  - Ubuntu RootFs (Bionic Beaver): [releases.ubuntu.com/bionic](https://releases.ubuntu.com/bionic)
  - Bundled Wine 11.9 (arm64ec) build: [WinNative-Components](https://github.com/WinNative-Emu/WinNative)
  - Wine: [winehq.org](https://www.winehq.org/)
  - Box86/Box64 by [ptitseb](https://github.com/ptitSeb)
  - FEX-Emu by [FEX-Emu](https://github.com/FEX-Emu/FEX)
  - PRoot: [proot-me.github.io](https://proot-me.github.io)
  - Mesa (Turnip/Zink/VirGL): [mesa3d.org](https://www.mesa3d.org)
  - DXVK: [github.com/doitsujin/dxvk](https://github.com/doitsujin/dxvk)
  - VKD3D: [gitlab.winehq.org/wine/vkd3d](https://gitlab.winehq.org/wine/vkd3d)
  - D8VK: [github.com/AlpyneDreams/d8vk](https://github.com/AlpyneDreams/d8vk)
  - CNC DDraw: [github.com/FunkyFr3sh/cnc-ddraw](https://github.com/FunkyFr3sh/cnc-ddraw)
  - [ptitseb](https://github.com/ptitSeb) (Box86/Box64), [Danylo](https://blogs.igalia.com/dpiliaiev/tags/mesa/) (Turnip), [alexvorxx](https://github.com/alexvorxx) (Mods/Tips) and others.
  - Frame Generation (LSFG): adapted from [Eden’s LSFG implementation](https://git.eden-emu.dev/eden-emu/eden/src/branch/master/src/video_core/frame_gen).
  - **KGSL GPU load monitoring**: adapted from [Bannerlator](https://github.com/The412Banner/Bannerlator), commit [`0ab0473`](https://github.com/The412Banner/Bannerlator/commit/0ab047311ccc55b2911d984727d2d57ac6c0ebf7), originally ported from [DroidDeck](https://github.com/Droid-Deck/DroidDeck) PRs [#1969](https://github.com/Droid-Deck/DroidDeck/pull/1969) and [#1981](https://github.com/Droid-Deck/DroidDeck/pull/1981). Ludashi uses the read-only GPU load fallback, without the GPU clock reader.
  - **BLDP incremental APK updates**: original implementation by [The412Banner](https://github.com/The412Banner) in Bannerlator, commits [`89960a5`](https://github.com/The412Banner/Bannerlator/commit/89960a5c65343e8b75c00e9755a7b8a3b6abc91f) and [`82399dc`](https://github.com/The412Banner/Bannerlator/commit/82399dc898f089dc9a0d85db32bf960980fd4fa7). Ludashi retains BLDP compatibility alongside its new LDU1 format.

# License

Winlator Ludashi is licensed under the [GNU General Public License v3.0](LICENSE). Third-party licenses and the original Winlator MIT notice are preserved in [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt).
