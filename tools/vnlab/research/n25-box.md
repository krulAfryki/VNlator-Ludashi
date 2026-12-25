# WoWBox64 work (night of 2026-12-25) - state: done on branch n25/box, not run on a phone

Findings (ARM64 Wine 11.9 under qemu-aarch64, 32-bit tests, truth checked on x86; lab in
`tools/vnlab/wowbox64/`, patches and reasons in `wowbox64-patches/README.md`):

1. WoWBox64 <= 0.4.4 did not end environment values with NUL: most preset values never applied.
   The app now ends each `BOX64_` number with a dot.
2. `X87DOUBLE=0` gives endless float timer loops (QLIE hang pattern). Performance presets use 1.
3. 0.4.5-vn = box64 37a6acf7 + 5 patches, built by the CI script (tried here).

## Open
- x87 value in a loop lost after a handled fault inside the loop (`seh.guard_in_loop`, all builds).
- `FASTROUND=1` edge cases (`cpu.cvt`, `cpu.x87_tbyte`); `FASTROUND=0` is several times slower
  in x87 loops under qemu.
- `BOX64_X87FIP` (off) is needed by code that finds itself with `fnstenv`; no test yet.
- Real ARM cost of `STRONGMEM=1` unmeasured.
