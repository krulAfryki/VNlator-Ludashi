# Outside the running game: library, files, import, install (2026-12-30, branch s30/library)

Host unit tests: all 409 pass (`:app:testDebugUnitTest`), `test_locales.py` OK. Nothing run on a phone.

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

## Not fixed
- **RAR** cannot be unpacked (common for Japanese downloads); it needs a new library (licence choice). No menu entry, no message.
- **BCJ2 7z** would need an own 7z reader (commons-compress has no multi-stream coders).
- A container duplicate killed half way looks like a finished container.
- The shortcut editor reads every shortcut (with icons) on the UI thread; not measured.
- Looked at and found sound: save backup/restore, font import, `.reg` path fix, container/shortcut settings writes. Only read, not
  run. Not looked at: VNDB, updater, disc import beyond reading the code, component installer beyond its downloads.

## Owner check
File manager: paste into the same folder, Replace, move, delete a folder. Install something from a disc into Program Files and start
the entry it creates.
