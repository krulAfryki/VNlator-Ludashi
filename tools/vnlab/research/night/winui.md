# Windows, dialogs and controls (agent winui, night of 2026-12-24)

Lab only, i386. Nothing ran on a phone. Labels: [tested], [source], [guess].

## Fixed

1. **Japanese/Chinese text was not wrapped at all in many lines** [tested]. `user32/0003`.
   - `DrawText(DT_WORDBREAK)`: if the first character that did not fit may not start a line (`。`, `」`, small kana) or the
     one before it may not end a line (`「`), Wine walked back to the last space only. Japanese has none, so the whole
     text stayed on one line and was cut off.
   - Who hits it [source]: every caller of DrawText: static labels, multiline buttons, message boxes ("Do you want to quit?"
     style texts), tooltips, config and save dialogs, engines that draw menu or backlog text with DrawText [guess which].
   - Test `tools/vnlab/repro/ui-drawtext-cjk.c`: before 4 of 6 fail, after 0. Latin text breaks as before.
2. **ANSI edit box limit counted characters, not bytes** [tested]. `user32/0004`.
   - Microsoft's EM_SETLIMITTEXT page: "For ANSI text, this is the number of bytes". Wine let a box limited to 10 take 10
     kanji (20 bytes). Name-entry dialogs of old Japanese games then cut the name mid-character or overflow [guess].
   - Only ANSI controls on a double-byte code page (ja/zh/ko locale). comctl32 v6 edits (Unicode) are unchanged.
   - Test `tools/vnlab/repro/ui-edit-ansi-limit.c`: before 3 of 4 fail, after 0.

Wine tests in `--windows` mode, before and after (same numbers): user32 text 0 failures, static 0, edit 3, listbox 6,
combo 25, dialog 211; menu 17 before, 16 after (that unit varies). No new failures.

## Compared, nothing worth a patch

`--windows` runs (todo_wine counted as failures), 11.9 + our patches:

| Unit | Failures | What they are | VN relevance |
|---|---|---|---|
| user32 msg/input/win/monitor | 154/467/194/38 | message order, activation, focus, minimised positions | almost all in win32u/winex11 (unix, cannot rebuild); not triaged one by one |
| user32 dialog | 211 | one extra style bit on system-modal message boxes, A/W title through a subclassed dialog proc | none seen |
| user32 combo/listbox/menu/cursoricon/class | 25/6/16/30/10 | drop-down heights, type-ahead, GetMenuBarInfo, CopyImage resize colours | cosmetic |
| comctl32 (20 units) | 457 | notification order (tab, trackbar, updown), toolbar/listview layout, imagelist alpha | cosmetic; no config-dialog breakage seen |
| riched20 | 70 | RTF insert counts, word break procs | none seen. Text without spaces still wraps (at the fit point, no kinsoku) |
| comdlg32 filedlg | 11 | `lpstrFile = NULL` rejected (0x3003), custom control resize | rare |
| imm32 | 6 of 5627 (normal mode) | not a real crash: the whole unit runs in normal mode; the `--windows` crash is a NULL-pointer case the test skips on Wine | none |

Upstream after 11.9 [source]: nothing for these DLLs that a VN plausibly hits. Candidates if ever needed: `d1737538`/`2f66b17d`
(listbox top item), `e478c1ab` (file dialog hook), `cd3e9ba0` (64-bit dialog results), `6c11b196` (capture state).
`ANSI` CharUpper/CharLower/CharPrev/CharNext in kernelbase handle Shift-JIS correctly [source].

## Left

- `DrawText` with a CJK run that has no break point at all still keeps the old "whole word" behaviour, but now stops at the
  next CJK break.
- Window management (SetWindowPos, styles, display modes, timers, GetAsyncKeyState, menus, wheel) lives in `win32u.so`
  and `winex11.so`: nothing can be fixed there from a PE DLL.

## Phone check

- A Japanese game's quit/overwrite message box and config dialog (Japanese locale): long lines wrap, nothing cut at the right.
- A game with a name-entry dialog (Japanese locale): the box stops at the game's own length.

## Second round (after the merge)

3. **Long list items crashed** [tested]. `user32/0005`. `LB_GETTEXT`/`CB_GETLBTEXT` translated between ANSI and Unicode (a
   program that subclasses a list box with the other kind of window procedure) used a 512 character stack buffer. Test
   `tools/vnlab/repro/ui-listbox-long.c`: unpatched Wine dies, patched 0 failures. Games with such items are unlikely [guess].

Checked, already right [source]:
- Multiline edit control: it breaks lines with `ScriptBreak`, so Japanese wraps with kinsoku. My earlier "no kinsoku" note was wrong.
- comctl32 (tooltips, list view labels, static, button), MessageBox, uxtheme: they draw through `DrawTextW`, so `0003` covers them.
- ANSI `GetOpenFileName`: `nFileOffset`/`nFileExtension` count bytes, also with Japanese folders.
- ANSI `CharUpper`/`CharLower`/`CharPrev`/`CharNext`, `TabbedTextOutA`, `GrayStringA`.

Seen, not changed:
- riched20 wraps only at white space, else at the fit point (no kinsoku). "1 " + long Japanese text gives a short first line.
  riched20 is not in the patch set; installers and readme viewers use it more than games. Not worth a new DLL.
- `DrawTextExA` returns `uiLengthDrawn` in characters, not bytes. What Windows returns for Japanese text is not known to me.
- ANSI edit `EM_GETSEL`/`EM_SETSEL`/`EM_LINELENGTH` use character positions; Windows' ANSI edit uses bytes. Rarely used by games.

## Window behaviour (win32u, winex11)

The msg/win/input/monitor differences were read again for what engines do (full screen switch, activation, capture, timers,
cursor). They are message order details, Windows cursor quirks, pointer API gaps and lab screen modes: no case with a
clear effect on a game, so no patch of our own. Four upstream fixes for focus and repaint after 11.9 are in
`wine-patches-unix/` (see its README); they compile but were not behaviour-tested and cannot ship yet.
