# Patched WoWBox64 (0.4.5-vn)

`.github/scripts/build-wowbox64.sh` builds box64 commit
`37a6acf7ad84c411861ce776d7dd145f2c53784d` (main, calls itself 0.4.5) plus the patches here.
The app offers it as **0.4.5-vn** next to the stock 0.4.4, which stays the default.

## Patches

| Patch | What it fixes | VNprobe test that fails without it |
|---|---|---|
| 0001 guard page state | A guard page hit gets registers, flags, x87 and SSE written back like an access violation | `seh.guard_in_loop` (address, SSE value) |
| 0002 Windows exception codes | Privileged instruction, INT3, INT n, divide by zero reach the program's handler and can be continued; divide-by-zero checks on | `seh.priv`, `seh.int3`, `seh.div0` |
| 0003 RDTSC shift | RDTSC runs at 2 GHz or more instead of the raw ARM timer | `cpu.rdtsc_rate` |
| 0004 banner | The log names the patched build | - |
| 0005 leave self-modified block | A block that writes into itself does not run its old translation | `cpu.selfmod_same_page` |
| 0006 LRCPC order | x86 memory order (STRONGMEM) through the CPU's ordered loads and stores (LDAPUR/STLUR) instead of barriers; an access that crosses 16 bytes is patched to the plain form | `litmus.c`, `bench.c`, `cpu.unaligned*` |

## Patches of 0.4.4-vn that upstream made unnecessary

| Old patch | Upstream now |
|---|---|
| only retry DynaRec write faults | retries only protected DynaRec or writable pages (3266f6c4) and publishes guest state on faults (a489cfe7). `seh.write_fault`, `seh.read_fault`, `seh.commit_on_write`, `seh.badptr`, `seh.unwind_deep` pass unpatched |
| restore preloaded XMM registers | preloaded registers are no longer skipped on loop back edges (fb0b267f, a46caf3b). `seh.commit_on_write` passes unpatched |

## Settings that reach the DLL

WoWBox64 up to 0.4.4 does not terminate the values it reads from the environment, so most
preset values were silently dropped (upstream fixed it in 8851be92). The app ends every
`BOX64_` number with a dot, which both old and new builds read correctly
(`box64/WowBox64Env.java`).

## If a game still misbehaves with threads (hangs, locks with no owner)

Speed on real ARM hardware (GitHub ARM runner, Neoverse-N2, workflow "ARM lab" on `experimental`; ms, lower is faster):

| | blit | unpack | unaligned copy | interpreter | order violations |
|---|---|---|---|---|---|
| 0.4.4, STRONGMEM=0 | 12.0 | 10.4 | 1.9 | 6.2 | 53,528 |
| 0.4.4, STRONGMEM=1 | 28.8 | 27.5 | 15.9 | 9.9 | 3,506 |
| 0.4.5-vn, STRONGMEM=1, ALIGNMENT=0 | 13.1 | 10.4 | 1.9 | 7.7 | 0 |

So "Performance (TSO)" sends `BOX64_DYNAREC_STRONGMEM=1` only to 0.4.5 and newer (`WowBox64Env.preset`); on 0.4.4 it
runs without, as it always did. Not measured on a phone. A CPU without LRCPC2 falls back to barriers. Next steps, each
slower, as environment variables of the shortcut:

1. `BOX64_DYNAREC_STRONGMEM=2`, then `3` (both builds); `4` copies full x86 ordering (0.4.5-vn only).
2. On 0.4.4 and before: `BOX64_DYNAREC_WEAKBARRIER=0` (stronger barriers; the variable is gone in 0.4.5).
3. FEXCore.

## Still wrong in every build (rare)

- `seh.guard_in_loop`: an x87 value held across loop turns is lost when the program handles a
  fault raised inside the loop.
- `cpu.cvt`, `cpu.x87_tbyte` with `FASTROUND=1` (Performance presets): an out-of-range float to
  integer conversion saturates instead of giving `0x80000000`, and an 80-bit value kept over a
  jump loses precision. `FASTROUND=0` fixes both and costs a lot of x87 speed.
- `cpu.x87_float24`: with 24-bit FPU precision the result is computed in double
  (`X87DOUBLE=1`), slightly more precise than a PC.

Tests are in `tools/vnprobe/cpu_tests.cpp` and `cpu_x87_tests.cpp`, the speed loops in
`tools/vnlab/wowbox64/bench.c`.
