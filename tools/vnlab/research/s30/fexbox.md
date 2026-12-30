# FEXCore or WoWBox64 for 32-bit games

The app ships FEXCore **2611** (`assets/fexcore/fexcore-2611.tzst`, `libwow64fex.dll`) next to WoWBox64. New containers
use WoWBox64 0.4.4 with "Performance (TSO)"; the FEX preset of a new container is Intermediate. There were no numbers
for choosing. Claims: [tested] here (qemu, ARM64 Wine 11.9), [source] FEX-2611 / app code, [arm] GitHub ARM64 machines.

## What the lab runs (`tools/vnlab/fexbox`, workflow `fexbox-lab.yml`)

Same ARM64 Wine 11.9 and the same 32-bit programs for every setting, with exactly the variables the app sends
(`env.sh`): FEX Stability, Compatibility, Intermediate, Performance, Extreme, an editor-made custom preset; WoWBox64
0.4.5-vn without ordering, with ordered loads, with loads and stores; 0.4.5-vn plus the x87 trial patch (`vn-x87`);
stock 0.4.4.

- Speed (4 machines, 3 rounds): `vnk.c` and `x87k.c` against the same source built natively, `bench.c`, start of a
  hello program, first and second run of 4000 functions (1 MB of x86 code: a game start is mostly cold code),
  peak memory, and `x87seq.c` (ARM code in the shape Box64 emits for FISTP, and variants).
- Correctness (2 runs per setting): VNprobe `cpu.*`/`seh.*`, exceptions, register state at faults, self-modifying
  code, stopping threads, system calls into code pages, string instructions, unaligned access, memory order litmus,
  fixed x86 outputs, 6000 random x86 programs against the PC (`fuzz-ref/`).

## Checked before the ARM run

- [tested] The FEX variables arrive: `FEX_HIDEHYPERVISORBIT`, `FEX_X87REDUCEDPRECISION` and `FEX_SMCCHECKS` change what
  a program sees (`probe.c`). The shipped DLL contains every `FEX_` name the app uses. FEX parses switches as numbers
  ("0"/"1", which is what the app sends) [source]. No repeat of WoWBox64's unterminated values was found.
- [source] `FEX_SMCCHECKS` takes any unknown word as "none"; the app only offers none/mtrack/full.
  `FEX_HOSTFEATURES=off` is skipped as unknown: off, as meant.
- [tested] `FEX_SMCCHECKS=none` (the Extreme preset) runs stale code after a program rewrites itself. Packed programs
  and script engines with their own code generator need the check.
- **Fixed**: the preset editor's defaults for `FEX_DISABLEL2CACHE` and `FEX_DYNAMICL1CACHE` were "0"; FEX-2611's own are
  1 [source]. A new custom preset therefore switched the second code cache on and the dynamic first one off, which no
  built-in preset does. Now "1" (`tests/test_fex_env_defaults.py` fails without it). Presets already saved keep their
  values. What the two settings cost was not measured by themselves. (Performance sends `DYNAMICL1CACHE=1
  DISABLEL2CACHE=0` on purpose; left as it is.)

## x87 (in the same run)

Run 28 showed `vnk.c` zoom (float maths and `fistp` per pixel) at 5.0-5.6x of native with only 2.9x the instructions.
`x87k.c` times the loops of compilers of the time one by one: MSVC 6 `_ftol` (fnstcw, fldcw, fistp qword, fldcw),
`fistp` with truncation or rounding, `fild`, fld/fmul/fadd/fstp, `fcomp`+`fnstsw`, a running sum.

- [source] Box64's `fistp` reads the control word, takes three branches to the rounding case, rounds with `FRINTZ` and
  then rounds again with `FRINT32Z`/`FRINT64Z` (CPUs with FRINTTS). `FLDCW` itself is only a store: no FPCR access, so
  that suspect is out.
- Trial patch `wowbox64/trial/x87-truncate-first.patch`: tests "toward zero" first and rounds once. Same values for
  every input; ARM flags untouched. [tested] `fist.c` (16/32/64 bit, 4 rounding modes, halves, limits, NaN, flags
  alive across the store): published and patched build give the x86 PC's 128 lines; x87 group of the random tests,
  2000 programs: both builds give identical results.
- `x87seq.c` tells on real hardware what each part of the sequence costs; `vn-x87` against `vn-none` what the patch
  gives. qemu says nothing about speed.

## WoWBox64 0035 (locked instructions)

[arm] Run 28: `locklit.c` without a violation on six machines, per locked add 9.5 -> 5.3 ns. Not published: about 0.2 %
of a core in a game, too little for a change of memory order. The patch now lies in `wowbox64/trial/`, which the publish
workflow does not read.

## Results

Waiting for the ARM run.

## Recommendation

Waiting for the ARM run. Limits that will stay: Neoverse server cores, not the phone's; no GPU, no DXVK, no game; FEX's
optional Android libraries are not used (FEX runs without them).
