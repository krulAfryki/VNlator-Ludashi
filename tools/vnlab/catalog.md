# Free / official-trial VNs and engine SDKs for the lab

Collected 2026-12-14/15. All URLs re-checked with `curl -sIL` on 2026-12-15 (HTTP 200, Content-Length = size below,
zip/7z/lzh content type). Engine identified from the remote zip listing (HTTP Range read of the central directory) or
the unpacked files. Sources: publisher sites, their official distribution CDNs (VisualArt's `va-trialdist`, Willplus
`willplus-download.com`, DLsite `trial.dlsite.com`, feng `nyanta.jp`), and `suezou.dyndns.org`, a long-running volunteer
trial mirror that the publisher pages themselves link (marked *mirror*). Several are 18+ brands; the all-ages "web" trial
was chosen where both exist. No DMM pages (age gate).

Most titles are Japanese only, Shift-JIS/ANSI programs: run with the Japanese locale (`LC_ALL=ja_JP.UTF-8`).
Zip entry names are cp932 without the UTF-8 flag: `unzip -O cp932`; names that still come out as `#Uxxxx` or raw cp932
bytes were converted with a small python rename pass (see "Downloaded" below).

## Catalog

| Engine (evidence) | Title | URL | Size (bytes) | Movies | Downloaded |
|---|---|---|---|---|---|
| KiriKiri 2 SDK (krkr.eXe, krmovie.dll, KAG3 template, movieplayer) | KiriKiri 2.32r2 SDK | https://krkrz.github.io/download/kr2_232r2.zip | 6622114 | krmovie (DirectShow; user supplies .mpg/.wmv) | yes |
| KiriKiri Z (tvpwin32/64.exe) | krkrz 1.4.0r2 | https://github.com/krkrz/krkrz/releases/download/1.4.0r2/krkrz_20171225r2.7z | 4330388 | plugin-based | yes |
| KiriKiri 2 (data.xp3) | Sharin no Kuni trial (akabeesoft2) *mirror* | http://suezou.dyndns.org/dr/himawari/syarin_trial.zip | 384689915 | DirectDraw-era game | yes |
| KiriKiri 2 (data.xp3) | Namaiki Delation web trial (Madosoft) *mirror* | http://suezou.dyndns.org/dl2013/madosoft/namadere/namadere_trial_web.zip | 399282974 | ? | no |
| KiriKiri 2 (arc/*.xp3, movie.xp3, krmovie) | Yakimochi Stream web trial (Madosoft) *mirror* | http://suezou.dyndns.org/dl2014/madosoft/yakimochi/yakimochistream_trial_web.zip | 536922408 | yes, krmovie | no |
| KiriKiri (krkrsteam, krmovie, AlphaMovie) | Yume to Iro de Dekite Iru trial (feng) | http://feng11.nyanta.jp/yumeiro_trial.zip | 917975392 | krmovie + AlphaMovie | no |
| CatSystem2 (cs2.exe, *.int, movie.int) | Ikinari Anata ni Koishite Iru trial (Makura) *mirror* | http://suezou.dyndns.org/dl2011/makura/ikikoi/ikikoi_trial.zip | 679546164 | yes (movie.int) | yes |
| Unity + CatSystem for Unity | Kyokukou no Marriage trial (Ensemble) | https://www.willplus-download.com/ensemble/kyokumari/kyokumari_trial.zip | 853892414 | CatSystem/movie | no |
| SiglusEngine (Gameexe.dat, g00, mov/) | anemoi trial 1.1 (Key) | https://va-trialdist.azureedge.net/trial-anemoi-ver1.1.zip | 2363467213 | mov/anemoi_op.wmv + .omv (Theora) | no (space) |
| SiglusEngine | Summer Pockets Sunnyside Stories trial | https://va-trialdist.azureedge.net/trial-SummerPocketsSS.zip | 1426762144 | .omv | no |
| SiglusEngine | LOOPERS PLUS trial | https://va-trialdist.azureedge.net/trial-loopers-plus.zip | 2577562464 | ? | no |
| SiglusEngine | Kousai Toshi trial | https://va-trialdist.azureedge.net/trial-kousaitoshi.zip | 1766458706 | ? | no |
| AdvHD / Willplus (AdvHD.exe, *.arc) | Sakurairo, Mau Koro ni trial (Pulltop) | http://www.willplus-download.com/PULLTOP/maukoro/maukoro_trial.zip | 664803354 | OP.dat, OP_TRIAL.dat (MPEG, DirectShow like IMHHW) | yes |
| AdvHD | same, DLsite copy | https://trial.dlsite.com/professional/VJ013000/VJ012270_ana_trial.zip | 652728511 | same | no |
| AdvHD (DX11Effect.arc) | Tengoku no Vinea trial (Ensemble) | https://www.willplus-download.com/ensemble/tengoku/TengokunoVinea_trial.zip | 952892818 | yes | no |
| AdvHD | Otome no Ken to Himegoto Concerto trial (Ensemble) | https://www.willplus-download.com/ensemble/otohime/otohime_trial.zip | 1230900560 | OP.dat | no |
| AdvHD | Hana wa Mijikashi, Odoreyo Otome trial (Ensemble) | https://www.willplus-download.com/ensemble/hanaoto/hanaoto_trial.zip | 927385061 | yes | no |
| NScripter (nscript.dat, *.ns2, dll/wcmpg.dll) | Tri Anthology trial (07th Expansion) | https://07th-expansion.net/trt/trt_trial.zip | 819803630 | sys2/MOV000_OP.mpg etc. via wcmpg.dll (MPEG-1) | yes |
| PONScripter (pscript.dat, arc.nsa) | Higurashi no Naku Koro ni trial (07th) | https://07th-expansion.net/z6ZT4qQp.zip | 1029518201 | ? | no |
| ONScripter-RU (arc*.nsa, lib64/) | Ciconia Phase 1 trial (07th) | https://07th-expansion.net/cico/cicoxN2qT.zip | 2807693535 | engine-internal | no |
| ONScripter-family (arc.nsa) | Umineko Saku trial (07th) | https://07th-expansion.net/umi_saku/saku_trial.zip | 610674895 | ? | no |
| unknown (zip -> self-extracting exe) | Higanbana no Saku Yoru ni trial (07th) | https://07th-expansion.net/rose/higanbana_otameshi.zip | 341633538 | ? | no |
| unknown (zip -> exe) | Rose Guns Days S2 / S3 trials (07th) | https://07th-expansion.net/rose/RGD_Season2_otameshi_v1.zip, .../RGD_Season3_otameshi_v1.zip | 1346883744 / 1490396738 | ? | no |
| BGI / Ethornell (BGI.exe, data*.arc) | Daitoshokan no Hitsujikai web trial (August) *mirror* | http://suezou.dyndns.org/dl2012/august/daitosho/daitosho_webtrial.zip | 1789951784 | ? | no |
| BGI (August house engine; listing not checked) | Sen no Hatou, Tsukisome no Kouki trial (August) *mirror* | http://suezou.dyndns.org/dl2016/august/hatou/senmomo_trial.zip | 1753364806 | ? | no |
| FVP / Favorite (Memoria.exe, *.hcb, *.bin) | Hoshizora no Memoria prologue trial | http://www.favo-soft.jp/soft/download/trial/Hoshimemo_Trial.zip | 624695090 | movie/01.mpg (MPEG) | yes |
| FVP | Sakura, Moyu. trial v1.01 | http://www.favo-soft.jp/soft/download/trial/Sakuramoyu_trial_v101.zip | 2109622226 | movie/01.wmv | no |
| minori engine (*.paz) | BSF trial (minori) | https://www.minori.ph/download/files/BSF_TRIAL.zip | 96414784 | mov.paz (86 MB) | yes |
| minori engine | Haruoto web trial | https://www.minori.ph/download/files/HaruotoWebTrial.zip | 113234820 | ? | no |
| minori engine | Wind -a breath of heart- RP trial | https://www.minori.ph/download/files/WindRP_TRIAL.zip | 125247429 | ? | no |
| minori engine | Haruoto FD (sakusaku) trial | https://www.minori.ph/download/files/sakusaku_trial.zip | 112126374 | none (mov.paz empty) | no |
| Liar-soft engine (*.xfl, vorbis.acm) | Mizuchi no Miko trial | https://www.liar.co.jp/mizuti/download/Mizuchi_Trial.zip | 691308855 | mov/0002.mpg, mov/0003.mpg (MPEG) | yes |
| Liar-soft engine | Taso Kare no Shapeshifter trial | https://www.liar.co.jp/tasogare/download/Shapeshifter_Trial.zip | 1107211816 | mov/*.mpg | no |
| Liar-soft engine | Ever Maiden trial | https://liar.co.jp/ever-maiden/img/special/EverMaiden_Trial.zip | 1129767697 | mov/0001.mpg | no |
| System 3 (AliceSoft free-distribution declaration, system3.exe) | AmbivalenZ (Windows CD version) | http://retropc.net/alice/files/AMBI_CD.ZIP (needs Referer http://retropc.net/alice/21.html) | 5093618 | none | yes |
| System 3 | ALICE no Yakata 3 (Windows CD version) | http://retropc.net/alice/files/YAKATA3_CD.ZIP (Referer .../24.html) | 9476522 | none | yes |
| System 3.x (AliceSoft free) | Kichikuou Rance (Windows 95), Rance 4.1 / Gakuen KING / DPS All (multi-platform CD) | http://retropc.net/alice/files/KICHIKU_WIN.RAR, RANCE41_CD.RAR, GKING_CD.RAR, DPSALL_CD.RAR | 479050169 / 457973661 / 481416090 / 168856651 | CD audio likely | no |
| YU-RIS (SDK, yu-ris.exe) | YU-RIS 0.495 SDK | https://yu-ris.net/download/yu-ris_0495_032.zip | 25895825 | E-mote sample | yes |
| YU-RIS (scripts) | YU-RIS 0.276 samples | https://yu-ris.net/download/yu-ris_0276_sample.lzh | 1916594 | ? | yes |
| TyranoScript (HTML/NW.js) | TyranoScript v6.03b | https://tyrano.jp/download/studio/tyranoscript_v603b.zip | 13420269 | HTML5 video in NW.js/Chromium | no |
| Ren'Py | Ren'Py 8.6.2 SDK (renpy.exe, The Question, tutorial) | https://www.renpy.org/dl/8.6.2/renpy-8.6.2-sdk.zip | 164555105 | own FFmpeg (no Windows media API) | no |
| WOLF RPG Editor 3 (sample game) | WOLF RPG Editor 3.740 | https://www.silversecond.com/WolfRPGEditor/Data/WolfRPGEditor_3.740.zip | 32927872 | none | 2026-12-29, deleted |
| Wolf RPG 2 | Midnight Puppeteer 1.08 (vgperson, English) | https://vgperson.com/games/MidnightPuppeteer108.zip | ? | none seen | 2026-12-29, deleted |
| RPG Maker 2000 | Standstill Girl (vgperson) | https://vgperson.com/games/StandstillGirl.zip | 8479965 | none | 2026-12-29, deleted |
| RPG Maker VX (RTP built in) | The Witch's House 1.09a (vgperson) | https://vgperson.com/games/TheWitchsHouse109a.zip | 40523160 | none | 2026-12-29, deleted |
| RPG Maker VX Ace (needs RTP) | Hello? Hell... o? (vgperson); RTP https://assets.rpgmakerweb.com/RPGVXAce_RTP.zip (194690591) | https://vgperson.com/games/HelloHellO.zip | 26032421 | none | 2026-12-29, deleted |
| TyranoBuilder (Electron 24) | Select Kiss 1.11 (vgperson) | https://vgperson.com/games/SelectKiss111.zip | 130918679 | none seen | 2026-12-29, deleted |
| Light.vn (Qt, 64-bit) | LVstyle 12.10.1 sample (linked from https://www.lightvn.net/download/) | https://drive.google.com/file/d/10qcyVCf7-ofUTADY3zLwQNKygGiXj7HK/view | 295443468 | Movies/*.mpg | 2026-12-29, deleted |
| NW.js runtime (own test page) | NW.js 0.29.4 / 0.123.0 win-ia32 | https://dl.nwjs.io/v0.29.4/nwjs-v0.29.4-win-ia32.zip | 64361317 | own clips | 2026-12-29, deleted |
| Ren'Py 7 | Ren'Py 7.4.11 SDK, The Question (run lib/windows-i686/pythonw.exe renpy.py the_question) | https://www.renpy.org/dl/7.4.11/renpy-7.4.11-sdk.zip | 117767561 | none | 2026-12-29, deleted |

Not useful: escude gurenka_demo (only a .wmv), AliceSoft tsumashibori_v101 (.ain patch only), Yuzusoft's
"trial" link on the Riddle Joker page (a v1.14a patch; the trial section is commented out), minori ef trial (403/404).
Not found / sites unreachable from here: Giga (NeXAs), Navel, Saga Planets, Frontwing (CatSystem2 is covered by Makura),
Circus, Purple software (CMVS), QLIE, Malie (light's trials are on the dead storage.distribution.ne.jp), Majiro, Softpal,
Artemis, Light.vn, LiveMaker.

## Downloaded (/opt/vnlab/dl, archives deleted after unpacking, ~4.5 GB)

Untrusted data, nothing executed. Each title in its own directory. Main executable per title:

| Directory | Run |
|---|---|
| kirikiri2/kr2_sdk_232r2 | `kr2_232r2/kirikiri2/krkr.eXe` (pick `kr2_232r2/kag3/template` as project; krmovie.dll next to it) |
| kirikiriz/krkrz_1.4.0r2 | `krkrz_20171225/tvpwin32.exe` (also tvpwin64.exe) |
| kirikiri2/sharin_no_kuni_trial | `syarin_trial/syarin_trial.exe` |
| catsystem2/ikikoi_trial | `ikikoi_trial/cs2.exe` (bootmenu.exe = launcher) |
| advhd/maukoro_trial | `さくらいろ、舞うころに体験版/AdvHD.exe` |
| nscripter/tri_anthology_trial | `trt_trial/トライアンソロジー～三面鏡の国のアリス～.exe` (movies `sys2/MOV*.mpg`, `dll/wcmpg.dll`) |
| yuris/yuris_sdk_0495 | `yu-ris_0495_032/システム/yu-ris.exe` |
| yuris/yuris_sample_0276 | script-only samples (`sample_001..011`): copy into the SDK `システム` folder and run yu-ris.exe |
| system3/ambivalenz_cd | `ambi_cd/gamedata/system3.exe` |
| system3/alice_yakata3_cd | `yakata3_cd/gamedata/system3.exe` |
| minori/bsf_trial | `BSF_TRIAL/BSF.exe` |
| liarsoft/mizuchi_trial | `蛟の巫女・体験版/蛟の巫女・体験版.exe` |
| fvp/hoshimemo_trial | `星空のメモリア　プロローグ体験版/Memoria.exe` |

## Extracting on Linux

- zip: `unzip -O cp932 x.zip` (Japanese names), 7z: `7z x`, rar: `unrar x`, lzh: `lha x` (package `lhasa`).
- Self-extracting/installer exes (07th Higanbana/RGD): try `7z x` first; Inno Setup → `innoextract`; InstallShield → `unshield`;
  otherwise run the installer under Wine.
- KiriKiri .xp3 / CatSystem2 .int / Siglus .pck need no extraction: the engines read them directly.
