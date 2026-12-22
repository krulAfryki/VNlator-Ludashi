# Top 300, part 4: Unity, MAGES./KID, console ports and other engines

2026-12-22. Lab (no Adreno, no FEX/Box64, x86 Wine 11.9), source, ProtonDB dump of 2026-11-01. Nothing ran on a phone.
Builds on `../swarm/01-console-ports.md` and `../swarm/02-unity.md`; their advice is not repeated in full.

## Summary
1. **Black Unity video reproduced with a real Unity 2022.3 game and fixed by one setting**: `DXVK_CONFIG="dxgi.customVendorId = 1002"`,
   with the app's own DXVK 2.3.1. Video then plays at 30 fps. Draft app patch: `../../repro/k4-unity-video-vendor.patch`.
2. WineD3D is black too (same Unity code path). There the same trick is registry `VideoPciVendorID = 0x1002`, also tested.
3. Apollo Justice Trilogy and AA Investigations Collection need **DirectX 12** (VKD3D is "None" by default) and use Enigma Protector.
4. Most other ports are expected to work. Unknown: WitH, Danganronpa V3 opening movie, Hundred Line after its April 2026 update.
5. Steam copies with SteamStub or a "restart through Steam" check cannot start (no client, no bypass). DRM-free editions are the answer.

## Unity VideoPlayer on our stack

**Test game** [tested]: official free trial of Kyokukou no Marriage (Ensemble; `catalog.json`), Unity 2022.3.26f1, **32-bit**, D3D11,
CatSystem for Unity. It starts, shows Japanese text, menu and click advance work. Its opening movie (1280x720, 30 fps, in the asset
bundle `CatSystem/movie`) plays only after the prologue, so a small probe DLL (`../../repro/k4-unity-videoprobe.cs`) played that clip
with Unity's own `VideoPlayer` inside the running game and read back 49 pixels every 3 s.

| setup | Unity sees | result |
|---|---|---|
| wined3d | NVIDIA | black, `WindowsVideoMedia error 0x80004001 ... Failed getting shared handle` repeated |
| wined3d, registry VideoPciVendorID 0x1002 | AMD | **plays**, about 30 frames/s |
| DXVK 2.3.1 (app asset), default | llvmpipe 0x10005 | black, `Got null handle from IDXGIResource::GetSharedHandle.` repeated |
| DXVK 2.3.1, `DXVK_CONFIG=dxgi.customVendorId = 1002` | AMD | **plays**, 55 s without error, picture checked by screenshot |

- Why [source + tested]: Unity asks for a shared texture only on AMD/Parallels, after testing that sharing works. DXVK 2.x cannot
  share on vanilla Wine (32-bit: no external memory; 64-bit: handle cannot be opened), the test fails and Unity decodes in software.
  Other vendors (Adreno) skip the test and get a NULL handle for every frame.
- Also expected [guess]: with DXVK 3.x in a 64-bit game the test succeeds and the hardware path works (`02-unity.md` finding 3).
- Not covered: a real 64-bit Unity game, Unity 2019/2021/6 (same strings, logic not read), Turnip itself, frame rate under FEX.
  Software decoding of 1080p costs CPU.
- Where to set it [source]: `XServerDisplayActivity.prepareGameFiles` already knows `engine.id == "unity"` and runs after
  `DXVKConfigDialog.setEnvVars` and the shortcut's env vars, so appending keeps both. The patch adds a `unityVideoFix=0` opt-out.
- DXVK versions offered [source]: bundled 2.3.1 (Adreno default) and 1.10.3 (Mali default); downloadable from
  `StevenMXZ/Winlator-Contents`: 1.5.5 to 2.7.1 variants, 3.1, 3.2.1-arm64ec. 1.10.3 has no `DXVK_CONFIG` variable, so the fix
  does nothing there.
- Check on a phone: `AppData\LocalLow\<company>\<game>\Player.log`: "Got null handle" before the fix, `Vendor: ATI` after.
- Videos in `.webm`/VP8 and AVPro plugins do not use this path [guess].

## Engines and families

| family | path | expected on our app | risks |
|---|---|---|---|
| Unity (mostly 64-bit D3D11) | D3D11/DXVK, own audio, VideoPlayer = Media Foundation, saves in AppData/registry | works; video needs the fix above | very old Unity (MovieTexture) unaffected; 32-bit IL2CPP hangs: Box64 Compatibility or FEXCore [guess] |
| MAGES. Engine (32-bit D3D9/11) | own renderer, WMV/MP4 movies, XAudio2 | works | runs too fast above 60 fps: cap 60 [reported]; CoZ patch is `dinput8.dll`, now loaded as `n,b` by `PatchDlls` [source]; CoZ wants VC++ 2015-2022 (builtin in Wine) |
| KID Engine (32-bit, 800x600 era) | DirectDraw/D3D, MPEG-1 via DirectShow | works (Ever17 works on the owner's phone) | Remember11 lists 1024x768: full screen needs a screen that tall; the app's larger-screen offer covers it [source, not tested] |
| AQUAPLUS (PC remasters, 64-bit D3D11) | D3D11, 720p | works [reported] | original disc Utawarerumono used SafeDisc: cannot run (needs a kernel driver); use the Steam/DLsite editions |
| HuneX (WitH, 64-bit D3D11) | see `01-console-ports.md` F4 | unknown | error loop and skipped videos on Proton [reported] |
| Capcom RE Engine (GS4-6 collections) | **D3D12**, Enigma Protector [Steam store data] | unknown | set VKD3D 2.14.1; D3D12 on Turnip and the protector under FEX are untested |
| Capcom Unity collections (GS1-3, AAI) | GS1-3 D3D11; AAI collection D3D12 | GS1-3 works [reported]; AAI needs VKD3D | AAI also Enigma |
| Spike (DR1/2 32-bit D3D9, V3 64-bit D3D11) | own engine, pre-rendered movies | DR1/2 work (need `direct3d` component, default on) | V3: opening movie freeze or green bar on Proton 10/11 [reported]; unknown with plain GStreamer |
| Yeti/Regista, Luca System, Kachina (428, D3D9) | D3D9, WMV-type movies | works [reported or guess] | none known |
| Media.Vision (Hundred Line, 64-bit D3D11) | D3D11 | unknown | April 2026 update crashed on Proton 10, fine on Proton 9 [reported] |
| Zero Escape | DirectShow (WMV) | works | see `01-console-ports.md` F5 |
| GameMaker (VA-11 Hall-A, 32-bit) | D3D9/11, no movies | works [reported] | none |
| Aksys / Idea Factory / Otomate ports | none of the owned list uses these engine names | - | the otome titles here (Ken ga Kimi, even if TEMPEST) are Unity ports |
| FLOWERS | InnocentGrey's own | works [reported, ProtonDB] | not run in the lab |
| Godot | listed only next to KiriKiri (Yosuga no Sora) | see 08-web-doujin | - |

## Runtime components (64-bit arm64ec and 32-bit)
- [source/tested] Wine 11.9 builtins exist for x64: vcruntime140(_1), msvcp140(_1, _2), concrt140, vcomp140, xaudio2_7/2_9,
  xinput1_3/1_4/9_1_0, mfplat, mfreadwrite, mfmediaengine. No separate VC++ 2015-2022 install is needed to start; mfc140 is not in
  Wine (`MissingRuntime` handles it).
- [tested] The app's `direct3d` component (default on) has native d3dcompiler_47 and d3dx9/10/11 for both system32 (x86-64) and
  syswow64. x86-64 DLLs run emulated inside an arm64ec process.
- ANONYMOUS;CODE voices: XAudio 2.9 redistributable next to the exe (`01-console-ports.md` F3); our `xaudio` component stops at 2.7.

## Steam copies without a Steam client [guess, no title tested here]
- Starts: games that only call `SteamAPI_Init` and go on when it fails (common for small Unity VNs).
- Does not start: exe wrapped by SteamStub (VNDB "Steam DRM/CEG"), or `SteamAPI_RestartAppIfNecessary` without `steam_appid.txt`
  (the game quits at once or asks for Steam). Affects the rows marked S below; which of the two each one does is unknown.
- We add no bypass. Use GOG, JAST, MangaGamer, DLsite or Denpasoft editions where they exist.

## Titles
State: **W** works (report or lab), **Wv** works, video may need the Unity fix, **?** unknown, **X** cannot as sold.
S = VNDB lists Steam DRM. "n" = no report found. ProtonDB = user reports from x86 Linux, not Android.
"Unity" rows where VNDB also lists an older engine: the original PC release may use that engine (other reports cover it).

| rank | title | engine | state | needs / note |
|---|---|---|---|---|
| 3 | Steins;Gate | MAGES. | W | cap 60 fps; CoZ patch works (dinput8 rule) |
| 4 | Doki Doki Literature Club | Ren'Py/Unity | W | Plus (Unity) ProtonDB fine |
| 10 | Danganronpa 1 | Spike (VNDB: Unity port) | W | Steam PC edition is D3D9 |
| 14 | Utawarerumono: Mask of Truth | AQUAPLUS | W | ProtonDB fine |
| 18 | Subarashiki Hibi | BGI/Unity | W | owner confirmed BGI; 1280x960 full screen needs a taller screen |
| 21, 28 | Higurashi (Answer, Question) | Unity (Hou) | Wv | ProtonDB fine |
| 29, 70 | Fata Morgana, Requiem | KiriKiri/Unity | Wv | black screen reports are Wayland only |
| 31, 56, 61 | Ace Attorney 1-3 | Unity (trilogy) | W | ProtonDB fine |
| 34, 58, 270 | Aokana + EXTRA | BGI/Unity | Wv | videos skipped on Valve Proton only (codec) |
| 40 | Ever17 | KID | W | owner confirmed |
| 52 | Steins;Gate 0 | MAGES. | W | cap 60 fps |
| 54 | BLACK SHEEP TOWN | Unity | Wv | n |
| 55 | of the Devil | Unity | Wv | crash on app switch reported; WineD3D helps slowdowns |
| 57 | Sharin no Kuni | KiriKiri | W | lab trial works (not this part) |
| 59 | Witch on the Holy Night | HuneX | ? | see F4 |
| 71 | Utawarerumono (2002) | AQUAPLUS | X / W | SafeDisc disc: X; Steam remake W |
| 74 | Zero Escape VLR | Nonary Games | W | S |
| 77, 310 | 25th Ward, Silver Case | Unity | Wv | S (25th Ward); mostly fine |
| 79, 191 | Ace Attorney Investigations 1, 2 | Unity (collection) | ? | D3D12, Enigma |
| 83 | Kara no Shoujo 2 | Luca/InnocentGrey | W | Artemis/own engine, not this part |
| 84 | Chaos;Child | MAGES. | W | S; small text on a phone |
| 85 | My Merry Maybe | MAGES. (KID) | ? | n |
| 86 | VA-11 Hall-A | GameMaker | W | S |
| 95 | Noctuary | Unity | Wv | ProtonDB fine |
| 97 | Cross†Channel | Yeti/others | W | S edition fine on ProtonDB |
| 103 | School Days | own/Unity | W | original works on the owner's phone |
| 107 | Hashihime | KiriKiri/Unity | Wv | S |
| 110 | Chaos;Head Noah | MAGES. | W | cap 60 fps |
| 114 | Needy Streamer Overload | Unity | Wv | ProtonDB fine; uses many videos |
| 116 | Apollo Justice | RE Engine | ? | D3D12, Enigma, S |
| 119, 476 | Ken ga Kimi, Momoyo | Unity | Wv | 476 n |
| 122, 331 | AI: Somnium Files 1, 2 | Unity | Wv | S; rare crashes also reported on Windows |
| 123 | Making*Lovers | smee | W | owner confirmed |
| 126 | Shuffle! | various | ? | n for a Unity release |
| 132 | Kinkoi | Siglus/Unity | W | ProtonDB fine |
| 135 | 428 | Kachina | W | ProtonDB fine |
| 142 | Raging Loop | Unity | Wv | S |
| 147 | Magical Girl Witch Trials | Unity | Wv | n |
| 151 | Corpse Party | Unity (2021) | Wv | ProtonDB fine |
| 160 | Utawarerumono: Mask of Deception | AQUAPLUS | W | ProtonDB fine |
| 167, 190, 332, 489 | Flowers (4 volumes) | own | W | ProtonDB fine where reported; hiver n |
| 168 | Cartagra | Luca/Unity | Wv | n for the Unity remake |
| 171 | Remember11 | KID | ? | 1024x768 |
| 180 | Koichoco | BGI/Unity | Wv | ProtonDB fine, video ok |
| 182 | Suzerain | Unity | Wv | black screen with DXVK reported once: try WineD3D |
| 207 | Saiaku Naru Saiyaku... | Unity | Wv | n |
| 204, 298 | Ace Attorney 5, 6 | RE Engine | ? | D3D12, Enigma, S |
| 221 | Yosuga no Sora | KiriKiri | W | [guess] |
| 225 | ChuSinGura 46+1 | KiriKiri/Unity | Wv | n |
| 248 | YU-NO | MAGES. | W | [guess] |
| 253 | Root Double | Yeti/Regista | W | videos ok with WMV decoders |
| 264 | VenusBlood:Lagoon | Unity | Wv | n |
| 283 | Clockwork Ley-Line | KiriKiri | W | [guess], not this part |
| 302 | Robotics;Notes | MAGES. | W | DaSH crashes: try WineD3D |
| 309 | Rose Guns Days | Unity | Wv | n |
| 312 | even if TEMPEST | Unity | Wv | n |
| 313 | Hatoful Boyfriend | Unity | Wv | ProtonDB fine |
| 315, 324, 342 | Psycho-Sleuth, Tasokare Hotel, Holy Knight Ricca | Unity | Wv | n |
| 339 | Higurashi Rei | NScripter/Unity | Wv | S |
| 351 | SeaBed | KiriKiri/Unity | W | one report: black until full screen is toggled |
| 379 | Never7 | MAGES. | W | [guess] |
| 381 | Go! Go! Nippon! | BGI/Unity | W | ProtonDB fine |
| 401, 410, 412, 423 | Club Suicide, Sweet Home, Schrödinger's Call, Bunny's Mama | Unity | Wv | n except Schrödinger's Call (fine) |
| 415 | Steins;Gate Darling | MAGES. | W | cap 60 fps |
| 429, 430 | Hoshizora Tetsudou, Aselia | Unity | Wv | Aselia ProtonDB fine |
| 450, 451 | ONE., Akai Ito | Unity (remakes) | Wv | ProtonDB fine |
| 452 | Clover Day's | KiriKiri/Unity | W | Plus: try WineD3D if it does not start |
| 480, 482 | Unravel trigger, Kemono Teatime | Unity | Wv | Teatime fine |
| 492 | Hundred Line | Media.Vision | ? | see table above |
| 497, 502 | Paranormasight, ghostpia | Unity | Wv | ProtonDB fine |
| 512 | Tsuki ni Yorisou Otome no Sahou | QLIE/Unity | W | QLIE release needs a 1024x768+ screen |

Anonymous;Code (MAGES.) is not in this list's filter but has reports: voices and videos, see `01-console-ports.md` F3.

## Screen size
Unity games scale to the screen; none of them needs a mode above 1280x720. Larger modes matter only for: Remember11 (1024x768),
QLIE releases (1024x768+), 1280x960 originals (Subahibi, Cross†Channel, Rose Guns Days NScripter/old). Without the mode, full
screen is not offered and the app proposes a larger screen.

## Proposed fixes, ranked
| # | fix | size | risk |
|---|---|---|---|
| 1 | Apply `k4-unity-video-vendor.patch` (Unity + DXVK: report AMD; opt-out `unityVideoFix=0`) | ~10 lines | low-medium: game may pick AMD shader settings; software decode CPU |
| 2 | Same for WineD3D: set `VideoPciVendorID` for Unity games | small | low; rarely needed |
| 3 | Unity shortcut editor switch for no. 1 | small | none |
| 4 | Engine hint / offer VKD3D 2.14.1 when a Unity or RE Engine exe needs D3D12 (imports d3d12, or `D3D12Core.dll` in the folder) | small | unknown on Turnip |
| 5 | Advice text: 60 fps cap for MAGES. games | tiny | none |
| 6 | Say clearly that a Steam-only copy needs Steam (SteamStub section `.bind` in the exe) | small | none |

## Phone tests for the owner (most useful first)
1. Kyokukou no Marriage trial (free): finish the prologue, or any owned Unity VN with a movie. With and without the DXVK_CONFIG
   line. Proves the fix on Turnip and shows decode speed.
2. A 64-bit Unity VN with a movie (AI: Somnium Files, Needy Streamer Overload). Proves the 64-bit path.
3. Ace Attorney Trilogy (GS1-3), then one D3D12 collection with VKD3D 2.14.1. Proves D3D12 and Enigma under FEX.
4. A MAGES. game with the CoZ patch. Proves the patch DLL loads with no setting.
5. Witch on the Holy Night or Danganronpa V3: opening movie. Both are open risks.

## Not done
No 64-bit Unity game and no other family was run in the lab (no free legal build fetched). Steam behaviour per title was not checked.
The otome/Aksys/Idea Factory engines have no title in this list under those names. Title states marked "n" are guesses from the
engine only.
