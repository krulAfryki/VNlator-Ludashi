# Code review of everything we ship (agent `review`, 2026-12-24)

## Fixed (in this branch)

| # | Bug | Proof | Fix / test |
|---|---|---|---|
| 1 | **Deadlock, regression of `mciqtz32/0001`**: `play` again while `play ... repeat` had stopped the graph for its loop waited forever for the notify thread. HSP and other MCI loops | [tested] with a `Sleep(300)` added at the loop point to widen the window: stuck after 1 play; with fix 60 plays, pass | `mciqtz32/0004`; `repro/rv-mci-replay.c` |
| 2 | **WM ASF reader seek**: (a) upstream Wine sends BeginFlush/EndFlush only to the seeked pin's peer, never to the other renderer; (b) with our delivery threads (`qasf/0001`) a queued sample could arrive after EndFlush | [tested] new Wine test `test_seek_flush`: 3 failures before, 0 after (1 older, documented todo-success line stays) | `qasf/0002`. White Album 2 and other WMV games |
| 3 | **Japanese auto locale overrode a Chinese or Korean container locale** when the exe has Japanese resources (normal for translation patches), so their own text would be garbled | [source] `XServerDisplayActivity.setupXEnvironment` | condition skips `zh_`/`ko_`. A Japanese original in a zh/ko container now needs the locale set in the shortcut. Not compiled locally |

## Found, not changed (ranked)

1. [source] `quartz/0002`: cross-thread `put_Visible`/`put_WindowState` are asynchronous; `get_Visible` right after can return the
   old value (Windows is synchronous). No game seen doing this.
2. [source] `DDrawWatch`: 30 `err:ddraw` lines raise the popup even with a good picture (a unit test says this is meant). A long
   idle black screen with a little text (more than half one black rectangle, CPU under 2 % for 24 s) in a GDI game with
   `ddraw.dll` loaded can raise the "hang" popup. Both only ask.
3. [source] `noteWindow` and `GuestScheduler` treat programs named `start.exe`, `services*`, `explorer*`, `wfm*` as Wine helpers: a
   game launcher with such a name gets "no window after 45 s" although it runs.
4. [source] `VnUpdates.source`: an APK built while the published set could not be fetched gets set number 1, so an older downloaded
   set wins over its newer patches. Rare.
5. [source] `PatchDlls` forces "native" for proxy DLLs: a broken old hook left in a game folder (AIR had one in `WINMM.dll`) is loaded
   again if it carries Microsoft's version text. Test 8 of the test list.
6. [source] `gdi32/0001` with a font scale set: `GetObject` divides the height of **every** font by the scale, also fonts it never
   scaled (stock fonts). Only with the per-game scale.

## Second round (all fixed in this branch unless noted)
Findings 1, 2, 4 and 6 above are fixed: `quartz/0029`, DDrawWatch (needs ignored input for a hang), helper names only by path,
patch sets ordered by commit time, `gdi32/0004`. Missed upstream fixes added: `mf/0004`, `mfplat/0003`. Unit tests 23 pass.
The `dmusic`, `dsound`, `amstream`, FAudio and `gdiplus` backports equal upstream master (besides our own changes).
Reviewed media `quartz/0025-0028`, `evr/0006`: ok; new "failures" in vmr7/vmr9/videorenderer tests are todo_wine that now pass.
Audio: new modules were missing from the arm64ec reference.

## Checked, no problem found
`ntdll.so` mprotect byte patch (disassembled: same logic plus retry without exec), `WinePatchOverlay` (backup, restore, chained
binary patches), `VnUpdates` zip checks, `FontRegistry` escaping, `ddraw/0001`, `gdi32/0002`, `user32/0001-0002`,
`msrle32/0001` (depth conversion bounds), `msvfw32/0001`, `strmbase/0001`, `winegstreamer/0004-0005`, `quartz/0021`, `StartHelp`,
`ScreenAdvisor`, `MissingRuntime`.

Not reviewed in depth: the X++ sweep.

## Owner
Phone tests: `test-list.md` in this folder.
