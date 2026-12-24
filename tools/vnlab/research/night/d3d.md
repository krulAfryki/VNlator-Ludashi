# Graphics helper DLLs, DirectDraw, DXVK (agent d3d, 2026-12-24)

Labels: [tested] ran it here, [source] read code, [guess].

## Most important finding
**d3dx9, d3dx10/11 and d3dcompiler are Microsoft's own DLLs on the phone by default** [source]: the Windows component `direct3d=1`
is in `Container.DEFAULT_WINCOMPONENTS` and `wincomponents/direct3d.tzst` holds 50 native DLLs for each of 32 and 64 bit. Wine's
builtin d3dx9/vkd3d compiler only runs when a user turns that component off. So patching Wine's d3dx9 or d3dcompiler helps almost
nobody; I did not audit them. DirectDraw (wined3d) is Wine's, and D3D8-11 are DXVK/d8vk.

## Fixed
| # | Commit / patch | Who is helped | Test (before -> after) |
|---|---|---|---|
| 1 | `ddraw/0002` WaitForVerticalBlank was a stub returning at once | DirectDraw games pacing text, wipes or animation with it: too fast, one core busy | `repro/ddraw-vblank.c`: 60 waits 0 ms -> 988 ms [tested] |
| 2 | `wined3d/0001` (upstream 1a091257, bug 59395) colour key state stuck to the next texture | DirectDraw/D3D7 engines with keyed sprites: holes in the next picture | `repro/ddraw-ckey-switch.c`: unkeyed texture lost its black pixels -> drawn [tested] |
| 3 | App: with DXVK 1.x the archive's own d3d8 is kept | Direct3D 8 games on Mali phones (default DXVK 1.10.3) and users who pick 1.x | not run on a device |

On 3: the 1.10.3 archive has a d3d8-to-d3d9 d3d8.dll; the app then overwrote it with d8vk 1.0, which is a complete DXVK 2 build and
needs what DXVK 2 needs (the reason Mali gets 1.10.3). [source]; that it really fails on Mali is [guess].

Wine ddraw tests with `--windows`: d3d, ddraw1/2/4, ddrawmodes, dsurface, refcount, visual identical before and after; ddraw7 one more
failure in `test_map_synchronisation` (timing). [tested] All "failures" there are known todo_wine items.

**`wined3d` is new in `MODULES`**: run `build-wine-patches-arm64ec.sh --update-reference` once, or CI fails.

## Looked at, not changed (ddraw)
- Wine vs Windows items left, all judged rare for VNs: DDBLT_KEYDEST takes the key from the wrong surface; non-keyed 8-bit -> RGB
  blit writes zeros (some Windows drivers do too); Lock with an empty/inverted rect fails on system memory; window styles are changed
  in exclusive full screen; DuplicateSurface makes an empty new surface instead of sharing pixels; YUY2 colour fill fails.
- wined3d fixes upstream after 11.9 that look important (frame latency hangs/corruption, texture partial update) fix regressions that
  are not in 11.9. `7c1a2f86` (command queue ordering) only matters for native ARM64 code.
- The KiriKiri 2 full screen hang (Akatsuki no Goei) was not retried; earlier agents could not reproduce it.

## Shader compile time (Steins;Gate 75 s) [tested, x86 lab, ms per compile, `repro/d3dcompiler-bench.c`]
| shader | Wine builtin | native 43 | native 47 |
|---|---|---|---|
| blur ps_2_0 | 10 | 57 | 52 |
| transition ps_2_0 | 2 | 19 | 9 |
| loop ps_3_0 | fails (no HLSL loops) | 276 | 133 |
| unrolled ps_3_0 | 150 (10.7 KB of code) | 227 | 38 |
| vertex vs_2_0 | 6 | 9 | 5 |
Wine's compiler is faster but cannot compile loops and makes much bigger code: do not switch to it. Native 47 is 1.1-6x faster than
43. Forwarding 43 to 47 could shorten such starts, but D3DReflect differs between them: an experiment for the owner, not shipped.
The larger factor on the phone was probably FEX with full SMC checks.

## DXVK 2.3.1: upstream fixes worth having (ranked, none built) [source]
d3d9, by tag that first has it:
1. `9c5551cb` (3.2) YUV conversion integer divisions (wrong movie colours; we work around it in evr/quartz).
2. `903f1af1` (2.4.1) PresentGDI: back buffer always lockable (CatSystem2 partial presents take the GDI path).
3. `9c898bd2`, `64b35c5c` (2.4, 2.5) present without a window returns instead of crashing.
4. `21eb344f` (3.0), `b2c2622c` (3.2) full screen: focus window activated; device reset with a new window handle.
5. `91cde7f9` (2.6) no double present with interval > 1; `4282829f` (2.6) race when freeing unmapped texture memory (32-bit);
   `1eb0c687` (2.5.3) dirty texture bits; `1e1551e5` (2.7.1) crash with system memory textures.
6. d3d8: everything since 2.4 (11+ fix commits, e.g. `4fad20d7` viewport one pixel too large in windowed mode). d8vk 1.0 is from
   before the merge. A newer d3d8.dll alone cannot be mixed in (d8vk 1.0 is standalone, so a newer standalone d8vk is not published;
   DXVK's d3d8.dll needs the matching d3d9) [guess]; for a broken d3d8 game choose DXVK 2.7.1.
Updating the default to 3.x needs newer Vulkan features than 2.3.1; not judged here.

## Owner: check on the phone
- An old DirectDraw game without a wrapper: transitions and text now at normal speed (and less heat).
- Mali only: a Direct3D 8 game starts.
