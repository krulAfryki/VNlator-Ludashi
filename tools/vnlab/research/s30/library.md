# Outside the running game: library, files, import, install (2026-12-30, branch s30/library)

Round one (409 unit tests passed then).

## Fixed (worst first)

1. **File manager deleted the wrong things** [source; new tests `FileOpsTest`]
   - Delete and "Replace" followed links. A Wine prefix links `d:` to Download and `z:` to the root: deleting `.wine` or `dosdevices`
     from the file manager would delete what they point to.
   - "Replace" deleted the target **before** copying. Pasting a file or game folder where it already is deleted it for good; so did
     pasting `Game/Game` over `Game` (the usual double folder after unpacking). Cancel or a full disk lost the old target.
   - Pasting a folder into itself copied until the disk was full.
   - Now `core/FileOps.kt`: links are never followed, those three cases are refused or renamed, the old target goes only after the new
     copy is complete. Delete runs off the UI thread.
2. **Copies over 2 GB were cut off silently** [tested: one `transferTo` of a 2200 MB file returned 2147479552]. `FileUtils.copy`
   (container duplicate, content install) now loops. No unit test: it needs a 2 GB file.
3. **A game installed to a path with spaces got a broken entry** (`Program Files`): the `.lnk` to `.desktop` conversion dropped every
   space [tested: `C:\Program Files (x86)\...` read back as `C:\ProgramFiles(x86)\...`; test `DesktopPathTest`]. Entries made by
   older builds stay broken: remove and add them again.
4. **Archives** (tests in `GameArchiveImportTest`): split `.zip.001`/`.7z.001` are unpacked; zips with unmarked UTF-8 names get UTF-8
   offered instead of Japanese; BCJ2 (7-Zip "Ultra" for programs, level 9 in 7-Zip 23.01, not the default 5) and PPMd say what is
   wrong; a dictionary that does not fit in memory no longer crashes the app; hidden half-unpacked folders are cleaned up.
5. **System install** [source]: a Wine archive that failed to unpack (full disk) still wrote the "installed" version file, so it was
   never retried. No test.
6. Removing a game on its page left the `.lnk`, so it came back (test `ShortcutRemoveTest`). The scanner no longer offers
   `UNWISE`, `wmfdist`, activation/registration tools, manuals and readme programs.

## Round two (2026-12-30): all 430 unit tests pass after merging s30/batch, `test_locales.py` OK. Nothing run on a phone.

7. **RAR and BCJ2/PPMd 7z are unpacked** by the 7-Zip the APK already ships (`lib7zz.so`), not by libarchive as first planned:
   no APK growth, no new source or licence, solid RAR4 works [tested: over libarchive's 139 test archives the files equal 7-Zip's
   own extraction, except one zip with links, which is read by the old zip path; 7-Zip run under qemu]. The app still writes every
   file itself (path checks, names, progress, cancel, cleanup); links refused; encrypted, damaged and missing-part archives get a
   message. Limits: zstd inside 7z is "not supported"; a 7z with encrypted headers ended 7-Zip under qemu with any password
   (reported as a failure; phone not checked). The libarchive version is in commit f0e87bf if it is wanted after all.
8. **Import picks** [tested: file lists of 79 trial trees, 217 exes]: games were picked right; more helper programs are skipped,
   engine found one folder down, trial marks leave no fragments in search names, releases whose own exe is kana-named get the
   Japanese locale.
9. **A container copy or removal killed half way** was listed as a container: now built and removed under hidden names
   (`ContainerCopyTest`, failed before: `xuser-2` existed during the copy).
10. **VNDB** (`VndbMatchTest`, fails on the old code): "Title 2" was a "sure" fit (ticked, or linked by "Match covers") for
    "Title" when the sequel was not among the results; "Match covers" took VNDB's first close result over the exact one;
    "Log by ID" read the number in any text (`Steins;Gate 0`, a release link `r123`) as an id.

Audited, nothing proven wrong [source]: updater (digest, signer, package, version checked; delta falls back), component installer
(session gate, undo journal), component downloads (length checked, partial file removed), disc import (ISO/cue reading, killed
imports cleaned), patch updates (hashes, staging).

## Not fixed
- A zip using LZMA or PPMd is still "not supported" (not routed to 7-Zip).
- The shortcut editor reads every shortcut (with icons) on the UI thread; not measured.
- Newer SiglusEngine programs with several resource languages are not judged Japanese; no evidence they fail without it.

## Round three (2026-12-30): 440 unit tests pass after merging s30/batch. Nothing run on a phone.

Review of the app code merged on 29-30 December (read; each fix has a test that failed before):
- A long desktop session in which a program crashed was reported as "The desktop closed after 1800 seconds ... probably failed
  to start" (`DesktopSessionEndTest`).

Library with 300 games in 20 containers [measured: Robolectric on the PC, 600 px icons as "VNDB cover" makes them]:
- Icons held in memory 411 MB -> 102 MB (decoded at >= 192 px), list load 0.84-1.04 s -> 0.68-0.86 s (`ShortcutIconTest`).
- The list loads off the main thread and again at every return to the library. Not measurable here: phone time, scrolling.

"Run program" (read end to end): working folder is the program's (`/dir`), locale follows the game or the program, the
emulator, presets and environment are the game's, a program outside every drive is refused, names with spaces and Japanese
names pass through unchanged (same path as games). Fixed: each run counted as playing a game called after the program, in play
time, play count and the reading statistics, and could make a save backup under that name (`HelperRunPlaytimeTest`).

Seen, not fixed (no test):
- Shortcut editor, "copy settings from game": loads every shortcut on the UI thread (about 0.7 s for 300 games on the PC).
- Tapping "Update Wine patches, WoWBox64" twice runs two downloads into the same staging folders [source].
- A setting a helper run stores (screen size offer, emulator that worked) goes into its temporary entry and is lost [source].
- Picking a second program for a game while the first still runs returns to the first one without a word [source].

## Owner check
Unpack a RAR (and a .part1.rar set) with Japanese names; duplicate a container. File manager: paste into the same folder, Replace, move, delete a folder. Install something from a disc into Program Files and start
the entry it creates.
