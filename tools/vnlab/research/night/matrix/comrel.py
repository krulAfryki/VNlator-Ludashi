import json
B='/opt/labns/out/matrix/data/'
REL={'quartz.dll','qasf.dll','dsound.dll','dmusic.dll','dmime.dll','dmsynth.dll','dmloader.dll','evr.dll','mfplat.dll','mf.dll','amstream.dll','ddraw.dll','windowscodecs.dll','wmvcore.dll','wmp.dll','winmm.dll','mmdevapi.dll','dwrite.dll','d2d1.dll','gdiplus.dll','dinput.dll','dinput8.dll','devenum.dll','qcap.dll','qedit.dll','msxml3.dll','comctl32.dll','shell32.dll','ole32.dll','combase.dll','sapi.dll','xaudio2_7.dll','msctf.dll','oleaut32.dll','mfreadwrite.dll','mfmediaengine.dll','winegstreamer.dll'}
with open(B+'com_rel.txt','w') as out:
    for r in sorted(json.load(open(B+'com.json')),key=lambda r:(-len(r['engines']),r['guid'])):
        if len(r['engines'])<3 or not r['guid'].startswith('IID_'): continue
        for i in r.get('impls',[]):
            if i['dll'] not in REL or not i['bad']: continue
            s=[k.split('_')[-1]+('' if v=='STUB' else '*') for k,v in i['bad'].items() if not k.endswith('QueryInterface')]
            ns=sum(1 for k,v in i['bad'].items() if v=='STUB')
            if s: out.write(f"{r['guid'][4:]}|{len(r['engines'])}|{i['dll'][:-4]}|{i['file']}|stub {ns}/{i['n']}|{' '.join(s)}\n")
