# Regression pass of the patch set in APK build 109

Lab: Wine 11.9 + every `wine-patches/*/*.patch` of this branch (113 patches, rebuilt with `apply-patches.sh`,
all 70 `MODULES` byte-identical to the build output; `msvcrt/0001` is not in `MODULES`, as on the phone).
No GPU (llvmpipe), Xvfb, null PulseAudio: media and API behaviour only. All-ages titles only (VNDB
release age checked), downloaded to RAM and deleted after use.

| Title | Engine | Steps passed | Movie | Sound | Problem | Cause or patch |
|---|---|---|---|---|---|---|
| If My Heart Had Wings demo (MoeNovel, English) | AdvHD | installer, settings, title, text, config page, skip, quit | title background loop (MPEG `.dat`) plays; opening PV not reached | BGM and voice stream | white band on the config page; `quartz: send_buffer Failed to get a sample` while skipping | both the same on plain Wine 11.9: not ours |
| Prima Doll trial (Key, ja) | SiglusEngine | title, episode and chapter select, text, skip to the trial's end card, config, quit | `prima01_op.wmv` (1080p, 29 s) played through a small DirectShow player: ends at 29217 ms; stopped at 6 s and opened again: ok. Not reached inside the game | BGM stream | 690 GStreamer "Failed to push qos event" lines at the end of the movie | same count on plain Wine |
| Tri Anthology trial (07th, ja) | NScripter + wcmpg.dll | title, opening movie, skip by click, text, menu, save page, quit | MPEG-1 intro, title loop and opening play; a click skips | streams all the way | one `quartz: Failed to release semaphore` in the first run | not seen again in 4 runs each, patched and plain |
| Kudan no Folklore trial (ja, age 15) | BGI | installer, title, config, text, skip, quit dialog | logo movie graph runs to its end (black on llvmpipe, known) | BGM stream | `RtlpWaitForCriticalSection` time-outs | same on plain Wine |
| Harmonica no Yoru (freeware, ja) | Artemis | title, text, options page, quit | none | streams | none | - |
| KiriKiri 2 SDK 2.32r2 + krmovie.dll (own TJS script, VNprobe clips) | KiriKiri | overlay, layer and mixer mode with WMV, MPEG-1 and XviD AVI (9 cases), played to the end and stopped mid-play | all 9 pass | stream | `send_buffer` / `Decommit Waiting` lines when stopped mid-play | plain Wine is worse (lost samples, hang; mixer + XviD crashes with an access violation) |
| YU-RIS 0.495 SDK demo (ja) | YU-RIS | title, config, start menu, back to title, quit dialog | gallery locked, no movie seen | BGM stream | none | - |
| Ren'Py 8.6.2 SDK, The Question | Ren'Py | main menu, three lines of text, save page, quit dialog | none | BGM stream | 104 `err:ole` class-not-registered pairs (Ren'Py probing) | not compared |

## VNprobe (`ds. mf. mci audio engine.`, ja locale)

134 pass, 4 warn, 0 fail (521 s). Warnings: `audio.midi` and `mci.midi` (the lab has no MIDI device),
`engine.ds.seekapi.*` (known stubs `AddSourceFilter`, `IVideoFrameStep::CanStep`).

## Not run

- Opening movies from inside IMHHW (end of the trial not reached) and Prima Doll (skip mode jumps over it or
  the trial path has none); the YU-RIS movie gallery needs a finished scene.
- Prima Doll, IMHHW: no save slot was written. Only Tri Anthology and Ren'Py opened the save page.
- DXVK (`dxvk.sh`), X++ (`xpp.sh`), `winetest.sh`, and VNprobe groups other than the ones above.
- The 64-bit (ARM64X) builds of the patches: the lab runs the i386 DLLs only.
- Audio was checked as "a stream exists and is not silent"; underruns and sound quality were not measured.
- CatSystem2, Unity, AliceSoft, FVP, QLIE, Softpal, CMVS: no all-ages trial under 1 GB at hand.

## Result

No regression found and no patch written. Every error line or oddity seen also appears on plain Wine 11.9
(or plain Wine is worse), except two seen once or not compared (Tri Anthology semaphore line, Ren'Py `err:ole`).

Better than earlier lab notes: the Ren'Py sample now advances its text (it did not on 2026-12-20).

## Notes for the next run

- Trials can live in `/dev/shm` (`VNLAB_VAR` there too): the disk has under 4 GB free, a prefix is 450 MB.
- A run started right after another on the same prefix can fail with "prefix is in use": wait for the lock
  (`flock -w 90 <prefix>/.vnlab-run.lock true`).
