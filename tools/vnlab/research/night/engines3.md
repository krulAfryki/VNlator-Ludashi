# Engines pass 3: free games and engine samples (2026-12-29)

Lab: Wine 11.9 wow64 with our i386 patches of this branch (all `MODULES` rebuilt), Xvfb, llvmpipe, null PulseAudio.
No Box64/FEX, phone GPU or X++: nothing here says anything about emulation or speed. 64-bit programs run the lab's
unpatched 64-bit DLLs.

**No Wine bug found.** One thing the app should say and did not (RPG Maker RTP), one gap of the lab (fixed).

| Game (all-ages) | Engine | From | Result |
|---|---|---|---|
| WOLF RPG Editor 3.740 sample game | Wolf RPG 3 | silversecond.com | start, window title, Japanese title and text, menu, `Config.exe`: pass. Some labels of `Config.exe` are clipped (below) |
| Midnight Puppeteer 1.08 (English) | Wolf RPG 2 | vgperson.com | title, new game, dialogue: pass |
| Light.vn sample "LVstyle" 12.10.1 (64-bit, Qt + ANGLE) | Light.vn | lightvn.net download page | title, Japanese text with ruby, save, load: pass. No movie is reached from the script |
| Test page of our own in NW.js 0.29.4 and 0.123.0 (32-bit) | NW.js (RPG Maker MV, Tyrano) | dl.nwjs.io | Japanese text, WebGL, WebM video, Ogg, localStorage, file save: pass; 0.29.4 also on DXVK 2.3.1. H.264 does not play, as with these builds on Windows |
| Select Kiss 1.11 (64-bit Electron 24) | TyranoBuilder | vgperson.com | language choice and Japanese title: pass (about 25 s to appear). The GPU process exits three times (code 34) and Chromium goes on in software, same on plain Wine 11.9, not on DXVK |
| Standstill Girl | RPG Maker 2000 | vgperson.com | windowed and full screen (DirectDraw): start, dialogue, map: pass. MIDI not judged (no synth) |
| The Witch's House 1.09a | RPG Maker VX (RTP built in) | vgperson.com | title, game: pass |
| Hello? Hell... o? | RPG Maker VX Ace (needs RTP) | vgperson.com | without RTP: "RPGVXAce RTP is required to run this game." and exit. After the maker's `RPGVXAce_RTP.zip` installer (`/VERYSILENT`, 21 s): starts |
| The Question (Ren'Py 7.4.11 SDK, 32-bit) | Ren'Py 7 | renpy.org | main menu: pass |

Not done: save and load except Light.vn, quit, sound by ear.

## RPG Maker without its RTP (app, fixed)

XP, VX and VX Ace games often ship without the maker's run time package. The game shows a box and closes. The app
did not know the text and offered other emulator settings, which cannot help. `GameMessage` now has `Kind.RTP`:
it quotes the message and says to install the RTP from rpgmakerweb.com in the container. Messages seen: "RPGVXAce
RTP is required to run this game." (VX Ace) and "RPGVX RTP is not found." (VX, forced with `RTP=RPGVX` in
`Game.ini`). The Japanese pattern is not checked against a real message. `GameMessageTest` has the cases (run here
with `kotlinc` and stubs, not with Gradle).

## Lab: DirectWrite saw no Japanese font (fixed)

`prefix.sh` did not list the fonts in `HKLM\...\Fonts` as `FontRegistry.kt` does, so NW.js showed boxes for all
Japanese text. With the list it is correct. The app was right; `Wow6432Node` is a link, so 32-bit programs see it too.

## Open: clipped labels with "Yu Gothic UI" / "Meiryo UI"

Wolf's `Config.exe` asks for "Yu Gothic UI" 9 pt. We map it to Noto Sans CJK, whose kana are full width; the Windows
UI face has narrower kana (not measured here), so long labels are cut off at the right. Not changed: Ume UI Gothic
is narrower but much lower, so the whole dialog would shrink. A Windows font pack with the real face avoids it.

## Not found

No all-ages download from the maker for QLIE, FVP, NeXAS, Softpal, RealLive, EntisGLS, ExHibit, Majiro, Yuka,
Malie or AGES: the trials found are from 18+ brands. Key's old Rewrite and Little Busters! trials are gone from the
official server. Those engines still have no new run.

## Lab notes

- `/opt/labns/run` separates only the file system; the game still has the network. Run it under `unshare -n` (bring
  `lo` up for a debug port). Here the first runs (Wolf, Light.vn, the Witch's House, NW.js, the first Electron runs)
  had the network, the later ones did not.
- `dxvk.sh` only finds prefixes under `/opt/vnlab/var`; a link there to a prefix elsewhere works.
