# WoWBox64 work (night of 2026-12-25) - state

## Findings so far (tested: ARM64 Wine 11.9 under qemu-aarch64, 32-bit tests; truth checked on x86)
1. Stock WoWBox64 0.4.4 and 0.4.4-vn do not end environment values with NUL (upstream fix 8851be92,
   not in v0.4.4). Values read after FORWARD=128/512 keep its tail ("2" reads as "228") and fall
   back to the default. So SAFEFLAGS, STRONGMEM, X87DOUBLE, CALLRET and AVX of the presets were never
   applied on these two builds.
2. X87DOUBLE=0: float operands stay float, although x86 computes at 53/64 bit. A loop
   "t := t + step until t >= limit" can then never end (QLIE hang pattern).
3. Harness: ARM64 Wine of an earlier night at /opt/labns/out/perf/a64/wine, run in a user namespace
   with its own binfmt_misc; start programs by their C:\ path (a Unix path crashes without wineboot).

## Next
Preset values for 0.4.5-vn, rebased patches, quirk tests, app side.
