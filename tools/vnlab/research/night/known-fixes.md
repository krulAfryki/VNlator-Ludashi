# Known per-title fixes for the VNDB top 300

Table: `known-fixes.tsv` (25 rows). Result in one line: **almost all per-title fixes known for Linux are workarounds for Proton's media stack
or are already covered here.** Nothing found calls for a new automatic setting; two small gaps were closed.

## Changed here
- `PatchDlls.kt`: a `d2d1.dll` or `dwrite.dll` next to the game that claims to be Microsoft now loads (translation patch of one top-300 title,
  [reported] https://www.protondb.com/app/3682050). Unit test `GameStartTest`.
- `VnEngine.kt`: FLOWERS (Innocent Grey) brings its font as `font/overlock_mod_font_installer.exe`, which the store normally runs. Without the
  font the text leaves its box ([source] umu-protonfixes 452440). The game page now says so. It is a hint only: we do not run programs unasked.
  Unit test `VnEngineTest`. Both test classes pass (`testDebugUnitTest`).

## General fixes used elsewhere, and where we stand
| Fix | Games | Here |
|---|---|---|
| Native wmp/quartz/directshow/lavfilters for movies | many KiriKiri, AdvHD, NeXAS [reported] | Our Wine plays WMV/WMA through GStreamer; the Proton problem does not apply. Only a phone run proves a title. |
| `-vomstyle=layer` (KiriKiri Z) | Senren, Parquet, Angelic Chaos, LimeLight [source] | Not added: Senren plays without it on the phone, and it changes how the game draws video. |
| Japanese locale | Memoria, Maitetsu, WA2 | Automatic (`JapaneseGame`). Maitetsu depends on detection: check. |
| Patch DLL "native first" | several | `PatchDlls.kt`. |
| 60 fps cap | MAGES games [source: DXVK profile] | Already done. Of 263 DXVK profiles only STEINS;GATE ELITE is a VN here. |
| Fonts (fakejapanese, corefonts) | WA2, Subahibi | Ume fonts bundled; corefonts not (the owner can install a font zip). |

## Missing here
1. **Large address aware for 32-bit games** (Proton turns it on for every game [source: proton script, `forcelgadd`]). Vanilla 11.9 gives 2 GB to a
   program without the flag, and `WINE_LARGE_ADDRESS_AWARE` (offered in our env editor) does nothing on our runtime [source: no such string in
   the aarch64 `ntdll.so`]. Unix side only. **Owned by agent `unix`, see `research/night/unix.md`.**
2. Delayed heap free for Witch on the Holy Night [source]: needs `ntdll.dll`, which we cannot rebuild.
3. Wine gdiplus draws KiriKiri flowcharts slightly off (Riddle Joker [reported]). We only show a hint.
4. Mashiroiro Symphony HD (Musica) crash with DXVK D3D11 [reported]; Baldr Sky save screen crash with DXVK d3d9 [reported]. Check on the phone.

## Sources and limits
umu-protonfixes, Proton's `proton` script, Proton Wine `SteamGameId` checks, DXVK `config.cpp`, ProtonDB dump of 2026-11-01 (3122 reports for the
276 top-300 VNs with a Steam id, keyword search, so fixes written in other words are missed), Lutris API (12 titles searched, two with useful
scripts), winetricks (no VN verbs found by text search). Not checked: PCGamingWiki (API refused), WineHQ AppDB/bugzilla, vkd3d-proton profiles
(Direct3D 12 VNs here are RE Engine only), GOG/itch-only releases.
