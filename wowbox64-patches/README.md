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
| 0007 loads only | `BOX64_DYNAREC_ORDER=1`: order loads (LDAPUR), not stores | `litmus.c`, `bench.c` |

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

Real ARM hardware (GitHub ARM runners, workflow "ARM lab", runs on pushes to `experimental`, 16 machines, 2026-12-25). Times in ms, lower is
faster; the last column is how many rounds of a message between two threads arrived in the wrong order (average).

| Neoverse N2 (13 machines) | blit | unpack | ftol | interpreter | wrong order |
|---|---|---|---|---|---|
| 0.4.4, STRONGMEM=0 | 12.2 | 10.4 | 25.8 | 6.1 | 32 % |
| 0.4.4, STRONGMEM=1 (barriers) | 28.6 | 27.5 | 27.9 | 9.8 | 5 % |
| 0.4.5-vn, STRONGMEM=0 | 12.4 | 10.4 | 4.2 | 6.1 | 28 % |
| 0.4.5-vn, STRONGMEM=1, ORDER=1 (loads) | 12.6 | 10.4 | 4.2 | 5.8 | 0.04 % |
| 0.4.5-vn, STRONGMEM=1 (all) | 13.3 | 10.4 | 9.3 | 7.7 | 0 |

| Neoverse V3 (part 0xd84, 3 machines) | blit | unpack | ftol | interpreter | wrong order |
|---|---|---|---|---|---|
| 0.4.4, STRONGMEM=0 | 9.1 | 7.2 | 27.7 | 5.0 | 63 % |
| 0.4.4, STRONGMEM=1 (barriers) | 29.9 | 29.3 | 30.6 | 10.3 | 8 % |
| 0.4.5-vn, STRONGMEM=0 | 9.1 | 7.3 | 3.0 | 5.0 | 68 % |
| 0.4.5-vn, STRONGMEM=1, ORDER=1 (loads) | 9.3 | 7.4 | 5.1 | 10.9 | 9 % |
| 0.4.5-vn, STRONGMEM=1 (all) | 49.8 | 59.8 | 20.4 | 16.8 | 0 |

**It depends on the CPU**: on V3 an ordered load waits for all earlier ordered stores. So the app times plain copies, copies
with ordered loads and fully ordered copies on the phone's own cores (`MemoryOrder.java`, `winlator/memory_order_cost.c`,
some ms once per app start). "Performance (TSO)" on 0.4.5-vn gets full order where it takes at most twice as long, else
ordered loads (`WowBox64Env.preset`); other versions run it without order. The log says which: `[vndebug] x86 memory order:`
and `memoryOrder=` in the perf log's `config:`. Presets Stability and Compatibility always order everything.

Tried and dropped: ordering only stores (9-23 % wrong, slower than loads), ordered loads with barriers for stores (no
faults, copies 2.5-4 times slower). Locked instructions were right in every mode, version and machine.
qemu 8.2 executes STLUR wrongly, every program dies at start there (`tools/vnlab/wowbox64/README.md`).

Cost of the other settings (V3, ms): `FASTROUND=0` x87 math 10.5 -> 99 (fixes `cpu.cvt`, `x87_tbyte`,
`x87_round_arith`), `FASTNAN=0` x87 10.5 -> 62 and SSE 10.3 -> 41 (fixes no test), `CALLRET=1/2` calls 14.5 -> 15.7,
`X87DOUBLE=2` free but breaks `cpu.x87_float`, `SAFEFLAGS=0` no gain and breaks `cpu.flags_call`, `cpu.rep_overlap`,
`SAFEFLAGS=2`, `BIGBLOCK=2`, `FORWARD=1024` no difference. So the Performance presets stay as they are.

Next steps, each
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
