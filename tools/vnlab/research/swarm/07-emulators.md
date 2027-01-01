# x86 emulation (WoWBox64, FEXCore, Box64) as a cause of VN problems

2026-12-22. Method: app source, the bundled `wowbox64.dll` (llvm-objdump), box64 and FEX git history, one x86 Wine run of a small
test. No ARM device and no emulator was run: nothing below about WoWBox64 or FEX behaviour is **[tested]**.

## Summary
1. WoWBox64 0.4.4 (our default 32-bit emulator) retries every failing write to a bad address forever: hang at 100% instead of an
   exception. Upstream fixed it on 2026-12-21, after the last tag. We can build our own DLL.
2. WoWBox64 0.4.4 reports CPU exceptions wrongly (privileged instruction, INT3, continuable flag, registers). This hits packed and
   protected exes. FEXCore is the better choice for them, and probably the better 32-bit default.
3. The default FEX preset (Intermediate) turns on reduced x87 precision, which changes 64-bit integers copied with FILD/FISTP.
4. Nothing in the app reacts to a hang or crash at start. A short troubleshooting ladder and a packer rule would cover most cases.
5. Newer WoWBox64 builds do not fix finding 1 by themselves; FEX 2612 is not worth bundling yet.

## Findings

### 1. WoWBox64 0.4.4 loops forever on a guest write to a bad address
- Breaks: any 32-bit VN under WoWBox64 that writes to a read-only, no-access, reserved or unmapped page (address != 0): a real game
  bug (hang instead of a crash box), `IsBadWritePtr` on a bad pointer, commit-on-fault allocators, protectors with write traps.
- **[source]** box64 `v0.4.4:wine/wow64/wowbox64.c`, `BTCpuResetToConsistentState`: on a write access violation it calls
  `unprotectDB(addr)` then `NtContinue(ctx)`, without checking that the dynarec had protected that page. The bundled
  `wowbox64.dll` ("v0.4.4 564a07d", RVA 0x25e0) does the same (`cbz x0` on the address, `bl unprotectDB`, `blr NtContinue`).
  The store runs again, faults again. The hook runs before Wine's dispatcher (`ntdll/signal_arm64.c` KiUserExceptionDispatcher),
  so `+seh` logs stay silent.
- Also in tag `v0.4.5-2`. Fixed on main by 3266f6c4 "Added arch state recovery support": retries only when the page has
  `PROT_DYNAREC` (or is writable again), else raises a guest exception.
- **[guess]** May explain IMHHW "spun at 100%" and the BGI crack spinning under WoWBox64. Neither is proven.
- Fix: build `wowbox64.dll` in CI (llvm-mingw, box64 `wine/wow64` CMake; box64's release.yml does this) from v0.4.4 plus a backport
  of that check (about 15 lines). Safer than main (900+ commits after 0.4.4). A byte patch of the DLL is the fallback. Medium size,
  needs a device test.
- Phone check: add VNprobe `seh.write_fault` (below). Prediction: WoWBox64 0.4.4 hangs, FEXCore passes.

### 2. WoWBox64 0.4.4 gives wrong CPU exceptions (packed/protected exes, engines that use SEH)
- **[source]** `v0.4.4:src/os/emit_signal_wine.c`: a privileged instruction (`native_priv` -> SIGSEGV) becomes
  STATUS_ACCESS_VIOLATION, NONCONTINUABLE, no parameters. Illegal instruction and divide by zero are NONCONTINUABLE too, so a
  handler that returns "continue execution" fails.
- **[source]** `v0.4.4:src/dynarec/arm64/dynarec_arm64_00.c` case 0xCC: in 32-bit code INT3 raises nothing unless an x86 SIGTRAP
  handler is registered (never under Wine). Execution just goes on.
- **[source]** Faults inside JIT code do not copy the live registers to the guest context (the handler sees those of the last
  system call). Upstream a489cfe7 (in v0.4.5-2) fixes this and a 32-bit truncation of the host PC.
- **[tested, x86 Wine baseline only]** what a game expects: write to read-only page `c0000005`, `hlt` `c0000096`, `int3`
  `80000003`, all flags 0, EAX preserved, `IsBadWritePtr` = TRUE.
- Main still gives no PRIVILEGED_INSTRUCTION on Android (only on its new Windows-on-ARM build). FEXCore delivered it correctly in
  the owner's BGI log.
- Fix: rule in the app (finding 4): packed exe -> FEXCore. Optional: add the exception codes to the backport of finding 1.
- Phone check: VNprobe `seh.priv`, `seh.int3` on both emulators.

Test core for `seh.*` (32-bit mingw, vectored handler records code/flags/EAX, advances Eip, continues):
```c
char *ro = VirtualAlloc(0, 4096, MEM_COMMIT|MEM_RESERVE, PAGE_READONLY);
__asm__ volatile("movl $0x11223344,%%eax\n\t.byte 0xc6,0x01,0x00" :: "c"(ro) : "eax","memory"); /* skip 3 */
__asm__ volatile("movl $0x22,%%eax\n\thlt" ::: "eax");   /* skip 1 */
__asm__ volatile("movl $0x33,%%eax\n\tint3" ::: "eax");  /* skip 1 */
```

### 3. Default FEX preset reduces x87 precision: FILD/FISTP copies change data
- **[source]** `fexcore/FEXCorePresetManager.java`: INTERMEDIATE (container default) and PERFORMANCE set
  `FEX_X87REDUCEDPRECISION=1`. FEX's own default is 0 ("may result in rendering bugs", `Config.json.in`).
- **[source]** FEX `OpcodeDispatcher/X87F64.cpp` `FILDF64` converts the int64 to a double, so `FILD qword` + `FISTP qword` (an old
  8-byte copy trick in some blitters and memcpy routines) loses the low bits of values above 2^53. Box64 keeps the integer aside
  (`fpu_ll`), so WoWBox64 is not affected. **[tested]** real x86 behaviour: `0xff123456ff654321` comes back exact.
- How many VNs do this is unknown **[guess: few, older engines]**; symptom would be wrong pixels or corrupt data only under FEX.
  Also affects x87 timing/colour maths that needs 64-bit mantissa (rare: D3D9 games already run x87 in low precision).
- Fix: do not change the default blindly (full x87 is much slower in emulation). Make "x87 full precision" a ladder step and a
  one-line advice for FEX glitches. Phone check: VNprobe `cpu.fild_copy` (two instructions, compare).

### 4. No help after a crash or hang at start; presets are not adapted to the exe
- **[source]** `core/VnDebugInfo.peSummary` already flags unusual section names; `core/VnEngine.kt` changes nothing; emulator and
  preset are per shortcut (`emulator`, `fexcorePreset`, `box64Preset` extras).
- **[source]** WoWBox64 gets `BOX64_DYNAREC_CALLRET=1, BIGBLOCK=3, FORWARD=512, SAFEFLAGS=1, STRONGMEM=1` for every program,
  installers included. box64 docs: CALLRET=2 (handles returns into modified code) does not work on WowBox64. Upstream's safe
  settings for `*setup*`/`*install*` never apply: wowbox64 loads no built-in rc on Windows, only `%HOME%\.box64rc`, and we set
  `BOX64_NORCFILES=1`. So a self-modifying packer or odd installer gets our fastest settings.
- Upstream `box64.box64rc` and FEX `Data/AppConfig` have **no entry for any VN or VN engine** (rc: `[cs2]` is Counter-Strike).
- Fix (app only, small to medium):
  a) Packer rule, cheap (PE header only). Treat as protected: section names such as `.aspack`/`.adata`, `.themida`/`.winlice`,
     `.enigma*`, `.securom`, `.sforce`, `stxt371`/`stxt774`, blank or random names with the entry point in the last section
     (**[guess]** list from general knowledge, verify on samples). UPX alone is ordinary; leave it. Do not switch silently: ask once
     ("this program is packed; FEXCore handles that better"), like the DirectDraw advisor.
  b) Installers (`*setup*`, `*install*`): Box64 preset Stability for that run. Very small.
  c) Ladder after "no window in 30 s" or exit within 10 s, one step per try, remembered per shortcut:
     1. the other emulator (WoWBox64 <-> FEXCore);
     2. FEXCore preset Compatibility (TSO incl. vector/memcpy, full x87);
     3. FEXCore custom `FEX_SMCCHECKS=full` (never "Extreme": it sets SMC checks off);
     4. WoWBox64 preset Stability (STRONGMEM=2, CALLRET=0, BIGBLOCK=0, SAFEFLAGS=2);
     5. offer VN full debug and Share logs.
     For a hang in mid-game (heap lock, audio/movie deadlock): step 1, then 4 or FEX Compatibility.
- Never advise FEX "Performance" (TSO off) for a game that crashes or hangs randomly; it stays a speed setting (AIR).

### 5. Default emulator and newer builds
- **[reported, owner logs in docs/FINDINGS.md]** IMHHW starts reliably on FEXCore and hung on WoWBox64; ef crashed only on WoWBox64; AIR
  is fine on FEX. With findings 1-2 this supports **FEXCore as the 32-bit default** for new containers. Owner decision; compare a
  few working games for speed and movies first. (The IMHHW heap lock also fits STRONGMEM=1 being weaker than FEX TSO **[guess]**.)
- WoWBox64: newest package in Winlator-Contents `contents.json` is 0.4.4; box64 releases page ends at v0.4.4 (2026-08-02).
  v0.4.5-2 (2026-12-03) has SMC fixes that matter to packers (935b6d09, d74ec762: stale or endlessly restarting blocks) but not the
  fix for finding 1. Recommendation: our own pinned build (finding 1); cherry-pick those two only if a test needs them.
- FEXCore: bundled 2611; 2612 (2026-12-10) is already installable from the app's components (`FEXCore/2612.wcp`). **[source]** It
  adds AVX for 32-bit programs (5009290f7), a new fault-free path for synchronous exceptions (5b5ac681f) and frees 8 MB of 32-bit
  address space (503968891). Both CPU changes are risky for old games: keep 2611 bundled, try 2612 per game when something fails.

### 6. Smaller: RDTSC is slow under WoWBox64
- **[source]** `wine/wow64/wowbox64.c` leaves `box64_rdtsc_shift = 0` (Linux box64 and Box64EC scale to >= 2 GHz), so a 32-bit
  game reads the raw ARM counter (19.2 MHz on many Snapdragons **[guess]** for the owner's SoC); CPUID MHz uses the same value.
  FEX scales by default (`SmallTSCScale`).
- **[guess]** Matters only to old code that measures CPU speed or assumes a GHz clock. Fix: compute the shift as box64ec does,
  in the same custom build. Trivial.

## Checked and fine
- WoWBox64 gets no AVX (`BOX64_AVX=0` from every preset), so games will not take AVX paths there.
- The app's `BOX64_*` and `FEX_*` variables are the way to configure both; no hidden per-program rc entry overrides them.
- FEX presets Stability/Compatibility/Intermediate all keep scalar TSO on; `FEX_SMCCHECKS` stays `mtrack` except in Extreme.
- 64-bit games are not touched by the emulator switch (`HODLL` picks only the 32-bit DLL); they always use FEX arm64ec.
- Large address awareness and 2/4 GB limits: already covered in `02-windows-vs-wine.md`, not re-examined.

## Open questions
- Do findings 1 and 2 reproduce on the phone? (VNprobe `seh.*`; highest value test of this report.)
- Was the IMHHW or BGI spin a write-fault loop? A run with `BOX64_LOG=2` would show repeated `BTCpuResetToConsistentState`.
- Code caching: box64's DynaCache file mapping is in the Linux ELF path, so WoWBox64 most likely recompiles at every start
  (not verified); FEX code caching for WoW64 not examined.
- 3DNow/MMX blitters and segment register use: no concrete defect found or searched in depth.
- An x86 or qemu run of the emulators was not practical (needs ARM64 Wine); the Box64 interpreter alone would not exercise the
  Wine glue where findings 1 and 2 live.

## Newer upstream, looked at 2026-12-29 (commit lists and release notes; most commits not opened)
- **box64** after our base 37a6acf7 (35 commits, 23-27 Dec): only `2c5b66a` (FISTTP at exactly 2^63, interpreter) and `e273803` (a store that
  faults inside POP/MOVS restarts with unchanged registers; 9 files, conflicts with our 0010-0012 and 0016) concern 32-bit Windows code. Take
  `e273803` with the next base update, not as a patch.
- **Wine** after 12.0-rc3: no rc4 found. `ca78b38` (wined3d: swapchain waits on a condition variable) and `e232649` (windowscodecs: setjmp order) are
  small, but no game is known to need them. CharPrev stays as it is (06, F4).
- **FEX 2612 / 2612.1** (we bundle 2611): fixes in instruction decoding, `int 0x81`, reserve-only memory and wow64 system calls for 32-bit programs,
  CPU count off by one. Candidate for the next bundled version; needs a comparison on the phone first.
