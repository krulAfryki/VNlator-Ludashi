# Games through WoWBox64 in the lab (2026-12-25)

Setup: ARM64 Wine 11.9 under qemu-aarch64, `tools/vnlab/wowbox64/game.sh`. qemu is slow, so no speed statement.
"Old 0.4.5-vn" is the build without patch 0006 (sha256 0b166c19...). "0006" is the test build with patch 0006
(memory order through LDAPUR/STLUR, sha256 6dbcb9ca...).

## Not a fault: the 0006 build died at start because of qemu 8.2

With `BOX64_DYNAREC_STRONGMEM=1` every 32-bit program died at start under qemu 8.2.2 with an LRCPC2 CPU. That qemu
writes STLUR with a negative offset to a wrong address (`ldapur-check.c`: 33 of 33 failures are such stores). With
qemu 10.0.13 (Debian trixie `qemu-user`) the check, `seh-first.exe` and the VNprobe fault tests pass, and so did
every run on real ARM64 machines. Use `QEMU_A64=<newer qemu-aarch64>` for builds with patch 0006.

## Titles

All runs: preset "Performance (TSO)" as the app sends it, Japanese locale.

| Title (all ages) | Engine | 0.4.4 | old 0.4.5-vn | 0006 | native x86 | Cause |
|---|---|---|---|---|---|---|
| Midori no Uroko (freem 21737) | NScripter | story text (1) | story text (1) | not run | story text | - |
| Heiwa na Nichijou (freem 9671) | RealLive | title menu | title menu | dies at start | title menu | qemu 8.2, above |
| UNLUCKY POTION (freem 16077) | YU-RIS | not run | title menu after about 140 s | not run | title menu | - |
| Shizen-Tetsugaku Quest (freem 34013) | KiriKiri Z | not run | not run | not run | not run | 64-bit exe, not a WoWBox64 case |
| Nukumori ni Shizumu (freem 34804) | Artemis | not run | not run | not run | not run | downloaded only |
| Hitoribocchi no Tentai Kansoku (freem 22390) | YU-RIS | not run | not run | not run | not run | downloaded only |

(1) Run with the older settings (`STRONGMEM=1`, no `ALIGNMENT`).

No translator fault was found in the games with 0.4.4 or old 0.4.5-vn. Story text was only reached for Midori.
No patch was made, so `bench.c` was not run.

## Other observations

- Stock 0.4.4: `seh-first.exe` and a program calling `lstrlenA` on a bad pointer 20 times hang without output.
  Old 0.4.5-vn runs both. Not narrowed down.
- `BOX64_DYNAREC=0` ends with a stack overflow on the small fault tests (old and 0006 builds).
- A run sometimes fails with "The explorer process failed to start" (black or no window). A rerun works.

## Builds with patches 0006 and 0007, memory order on (2026-12-25, qemu 10)

- Midori no Uroko: story text with full order and with ordered loads only (final patch 0007).
- Heiwa na Nichijou: title menu with full order.
- UNLUCKY POTION (loads only), Hitoribocchi no Tentai Kansoku (loads only), both YU-RIS, and Nukumori ni Shizumu (Artemis, full): story text.
  Nukumori shows the same pictures as native x86. Under qemu engines miss the 150 ms `click`; use `hold` (2 s) of `run.sh`.
- No crash lines in the logs, all still running at the end (280-420 s). qemu on x86 shows nothing about speed or about ordering faults.
