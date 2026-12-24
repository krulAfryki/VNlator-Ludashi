# matrix: which Windows functions real VN engines use, and which Wine does not fully do

## Done so far (WIP)
- [tested] Pulled only exe/dll files from trial zips with HTTP range reads (`matrix/rzip.py`): 625 PE files, 27 engines.
- [source] Ranking: `matrix/ranking.md` (imports + GetProcAddress names + COM IIDs against Wine 11.9 + patches). A referenced function is not always called.
- [tested] 9 trials run with `fixme+all` (chinkamo, Tenmon/Malie, Anebu, C,system, KiriKiri, BSF/minori, QLIE, Artemis, YU-RIS): 7 reach title or story. The other 2 stop with the game's own
  messages: QLIE asks for 1024x768 (desktop is 1280x720), Anebu wants to be installed first. No stubbed function in the ranking was seen to matter.
  Lines seen: WINNLSEnableIME (KiriKiri, QLIE, Malie, minori; returns success), HtmlHelpW HH_INITIALIZE (BSF), Direct3DShaderValidatorCreate9 (Malie).

## Scripts (in `matrix/`, data kept outside git in /opt/labns/out/matrix)
rzip.py -> fetch_all.py -> extract.py -> classify.py -> comrel.py -> rank.py. extract/classify need `pip install pefile` and a built Wine tree.
