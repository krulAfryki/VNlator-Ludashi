# Japanese, Chinese and Korean text without the user's Windows fonts
2026-12-22. Method: hmtx/OS2 comparison with fontTools; a GDI program in the lab (Wine 11.9 + our patches, ja_JP locale, fontconfig
isolated); reference for real MS Gothic/UI Gothic/PGothic Latin and symbol widths: the data tables of the third-party project
https://github.com/laplaces-agent/mrgoth (claims to be extracted from MS Gothic 5.31; **[reported]**, not checked against a real MS file;
it has no kana or kanji).

## Summary
1. Our IPA substitutes are **not** metric-compatible with MS PGothic / MS UI Gothic. Only 3 of 94 ASCII widths match, lines are taller
   (GDI tmHeight 17 instead of 16 at 16 px) and `lfHeight>0` text comes out about 8% smaller. docs/FINDINGS.md and `WineFontManager.kt`
   say the opposite. **[tested]**
2. The free **Ume fonts** match the reference: MS Gothic, MS UI Gothic and MS PGothic Latin/symbol widths and the 220/36 of 256
   ascent/descent. Valve's Proton already ships them renamed to the MS names. **[tested + source]**
3. With IPA a 100x100 DLU dialog is 175x163 px; Windows-like values are about 150x150. **[tested]** (Ume value: see Findings.)
4. Ume draws U+005C as a backslash; MS Gothic and IPA draw a yen sign. A renamed Ume must remap it. **[tested]**

## Findings

### F1. IPA vs MS metrics (all MS-font GDI games)
**[tested]** fontTools, advance widths against the mrgoth tables, units of 1/256 em:

| Pair | ASCII exact | symbols U+2000-27FF exact | CJK symbols + full width exact |
|---|---|---|---|
| IPAGothic vs MS Gothic | 94/94 | 313/315 | 131/131 |
| Ume Gothic (`ume-tgo4`) vs MS Gothic | 94/94 | 1186/1186 | 135/135 |
| IPAPGothic vs MS PGothic or MS UI Gothic | 3/94 (mean error 22) | 233/315 | 16/131 |
| Ume P Gothic (`ume-pgo4`) vs MS PGothic | 94/94 | 1167/1186 | 135/135 |
| Ume UI Gothic (`ume-ugo4`) vs MS UI Gothic | 94/94 | 1167/1186 | 135/135 |
| VL PGothic / Ume-plus P vs MS PGothic | 1-2/94 | | |

Vertical metrics (usWinAscent/Descent per em): Ume 0.859/0.141 (= MS 220/36 of 256, **[reported]** by mrgoth data and font-list sites);
IPA Gothic 0.880/0.196; IPA Mincho 0.880/0.222; Noto CJK ~1.45 total.

Kana: no MS data. Two independent sources agree for MS PGothic: Monapo (an IPA-based font made to keep MS PGothic widths for text
art, https://sources.debian.org/src/fonts-monapo/20170722-2/README **[reported]**) and Ume P Gothic differ by at most 8/256 em on all
173 kana **[tested]**. IPAPGothic differs from them by more than 8/256 on about 45% of kana, up to 82/256 (single glyphs).
MS UI Gothic kana: only Ume UI Gothic is a model (hiragana mean 198/256 vs 232 in P); IPAPGothic (228) is about 15% wider than
it. That Ume UI kana equal MS UI Gothic kana is **[guess]** (the font's design goal; no MS data found).

GDI in the lab **[tested]**, `lfHeight=-16` / `+24`, current app setup (IPA) vs renamed Ume:

| | IPA | Ume |
|---|---|---|
| tmHeight/tmAscent at -16 | 17/14 | 16/14 |
| tmHeight at +24 (cell height), PGothic ten kana width | 23, 188 px | 24, 208 px |
| "The quick brown fox 0123456789", PGothic -16 | 257 px | 219 px |
| same, UI Gothic: ten hiragana | 138 px | 119 px |
| Mincho tmHeight at -12 | 14 | 12 |

Cause: the choice of IPA assumed identical metrics; only the fixed-pitch gothic matches, and only horizontally.
Effect: every GDI-text VN that names an MS P/UI font or any MS font by cell height; config dialogs (Grisaia and other CatSystem2 games:
the text is 15-18% wider in an unchanged dialog width, so labels clip). The link to that particular overflow is **[guess]** until seen
on the phone.

### F2. Proposed substitute: Ume fonts (all games above)
Files (Debian `fonts-horai-umefont` 670, https://osdn.net/projects/ume-font/): `ume-tgo4`, `ume-pgo4`, `ume-ugo4`, `ume-tmo3`,
`ume-pmo3`, 4.1-5.5 MB each. Licence: use, copy, modify and redistribute, also commercially, no warranty (Debian copyright file).
No renaming duty. **[source]** Proton builds its `msgothic.ttc` from the first three by editing only the name table
(https://github.com/ValveSoftware/Proton `Makefile.in` ~1042-1100, `fonts/patches/Ume*-nametable.patch`).

Prototype built and measured (`gen.py`, fontTools): for each face set family/full/PostScript names (en and ja), then point cmap U+005C
at the U+00A5 glyph. Nothing else is changed; widths and heights already match. **[tested]** results:

| | IPA (today) | Ume prototype | MS reference |
|---|---|---|---|
| 100x100 DLU, MS UI Gothic / MS Shell Dlg 9 pt | 175x163 | 175x150 | 175x150 (computed from the 12 px bitmap widths in mrgoth data, base X 7) |
| 100x100 DLU, MS Gothic 9 pt | 150x163 | 150x150 | |
| sentence width, UI/PGothic, 12 px em (from hmtx) | | 168 px | 168 px (MS bitmap strike) |
| sentence width at 16 px | 257 | 219 | 220 (strike) |
| tmHeight at -12 / -16 / cell 24 | 13 / 17 / 23 | 12 / 16 / 24 | 12 / 16 / 24 (em = height) |

So docs/FINDINGS.md's "Windows ~150x150" should read 175x150.

Two ways to install, both **[tested]** and both give the same metrics:
- **Recommended:** keep the family names "Ume ..." (or rename to our own) and keep using `HKCU\Software\Wine\Fonts\Replacements`.
  Enumeration still lists all the MS names, English, full-width and half-width. DirectWrite applies Replacements too
  (`dwrite/font.c:4618-4660`, `4847` **[source]**). No Microsoft names go into font files.
- Proton style (rename to MS names): under ja locale enumeration lists only the Japanese names plus "MS UI Gothic", as Windows does.

Fix (app code and assets, small to medium):
1. `.github/scripts/fetch-ipa-fonts.sh`: fetch and hash-pin the Ume package; run a ~30-line fontTools step for the U+005C remap; ship
   the Ume licence text.
2. `WineFontManager.kt`: **give MS UI Gothic its own entry** (it is in `MS_PGOTHIC` today; with that left in place it gets PGothic
   kana, 137 px instead of 119 px for ten hiragana at 16 px **[tested]**). Keep the IPA family names in `OUR_FAMILIES` so old registry
   values are replaced; delete the old `ip*.ttf` from prefixes, or keep IPA as a selectable per-game font so saved choices do not break.
3. `tools/vnlab/prefix.sh`: same mapping.
Risk: games that currently look right change spacing and glyph shapes. Ume's Mincho widths are unverified against MS. APK grows by
little if IPA is removed (not measured). Phone check: Grisaia settings page, one KiriKiri and one BGI text box, a yen price.

### F3. Embedded bitmaps and smoothing (small text, cosmetic)
MS Gothic draws 10-22 px from 1-bit bitmaps and its `gasp` asks for no grey up to 20 px (mrgoth `data/face0.ttx`: 9→9, 20→5,
above→11) **[reported]**. TextOut in the lab is already 1-bit with IPA at 16 px (IPA `gasp` 8→2, 16→1) and with Ume up to 24 px (Ume
`gasp` 24→1) **[tested]**. Copying the MS `gasp` values into the generated font gives grey at 24 px (16 levels) and keeps 16 px 1-bit
**[tested]**; this is optional (`gen.py --gasp`). Hand-drawn bitmaps cannot be copied legally. The exact look was not compared.

### F4. Chinese and Korean fan patches (CP936/949/950)
**[tested]** `GulimChe`, `DotumChe`, `BatangChe` are not mapped at all (`vnfont: missing` in our gdi32 report); add them, plus
`Gungsuh`, `FangSong`, `KaiTi`, `DFKai-SB` (**[source]**: absent from `SANS_REPLACES`/`SERIF_REPLACES`, not run).
`Gulim`/`SimSun` map to Noto CJK: at -16 px tmHeight 23-24 and tmAveCharWidth 16 (a full cell, where a half/full-width face gives 8),
the same symptom IPA was introduced to fix for Japanese. **[tested]** Not run in a real patched game.
Candidates: Baekmuk gulim/dotum/batang (line height 1.0 em, permissive licence, proportional Latin) **[tested: metrics only]**;
NanumGothicCoding (OFL, 1.0 em, half/full) for GulimChe, but it has no Hanja **[tested: metrics only]**. For SimSun no candidate
was measured. Real SimSun/Gulim metrics were not obtained. Keep Noto as glyph fallback.

### F5. Vertical `@` fonts, bold, italic
**[tested]** `@MS Gothic` works with IPA and Ume (ideographic full stop moves to the vertical position). Fake bold adds 1 px of advance
and italic widens the box, with both. No action.

### F6. Gaiji, PUA, EUDC, Hangul in a Japanese face
**[tested]** `GetGlyphIndices` with the MS names: U+AC00 and U+E000 missing with IPA and with Ume; U+2665, U+266A, U+2460, U+9AD9,
U+FA11 present. **[source]** no `eudc` string in `dlls/win32u/*.c`, so Windows EUDC gaiji (`EUDC.TTE`) are not supported; no VN that
needs it is known to us. Fixing it would need win32u's unix library, which we cannot rebuild. Wine's built-in font links are keyed by
Windows file names (`gulim.ttc`, `simsun.ttc`; `win32u/font.c:1696`, `1997-2016`), so they likely do not attach to our files
**[guess]**. A `HKLM ...\FontLink\SystemLink` value for the MS names pointing at the Noto file may restore Hangul/Chinese fallback
(untested).

## Checked and fine
- With Replacements, `EnumFontFamiliesEx(SHIFTJIS_CHARSET)` lists `MS Gothic`, `ＭＳ ゴシック`, `MS ゴシック`, P and Mincho variants, and
  `GetTextFace` returns the requested name. **[tested]**
- DirectWrite has a system fallback that names `Noto Sans CJK JP/SC/TC/KR` (`dwrite/analyzer.c:233-575`), which our Noto `.ttc`
  provides. **[source]**
- IPA already draws U+005C as a yen sign, like MS Gothic. **[tested]**
- IPAGothic horizontal widths equal MS Gothic (only its height differs). **[tested]**

## Open questions
- Real MS UI Gothic kana widths, MS Mincho/PMincho widths, SimSun/Gulim metrics: the owner could run a small metrics program once on
  a Windows PC (or with the imported Windows font pack in a container); that gives an exact reference.
- Is mrgoth's data faithful? Ume's match on thousands of glyphs, made independently years earlier, suggests yes **[guess]**. Do not
  bundle mrgoth itself: it is traced from renders of Microsoft's font and has no kana/kanji, so its OFL claim is legally doubtful.
- Which fonts do people with the user's Windows font pack get? Real fonts win over Replacements today; unchanged by this proposal.
- Nothing was run on the phone, under X++ or with Android's Noto files.

## Recipe to reproduce
`apt-get download fonts-horai-umefont`; with fontTools, per face: drop name IDs 1,4,6,16,17, add new ones (Windows 3/1, 0x409 and
0x411), set `cmap[0x5C] = cmap[0xA5]`, optionally `gasp = {9:9, 20:5, 65535:11}`, save. Ume's original `gasp` table has trailing
bytes that fontTools cannot decompile; replace it or leave it raw.

Tools kept: `tools/vnlab/repro/font-metrics.c` (GDI metrics, also usable on a real Windows PC), `tools/vnlab/repro/font-ume-remap.py`.
