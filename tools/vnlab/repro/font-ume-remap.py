import sys,os
# Needs fontTools on PYTHONPATH (pip install fonttools) and the Ume font tree below.
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables._g_a_s_p import table__g_a_s_p
U='../fonts/x/fonts-horai-umefont/usr/share/fonts/truetype/horai-umefont/'
FACES={'msgothic':('ume-tgo4','MS Gothic','\uff2d\uff33 \u30b4\u30b7\u30c3\u30af'),
 'mspgothic':('ume-pgo4','MS PGothic','\uff2d\uff33 \uff30\u30b4\u30b7\u30c3\u30af'),
 'msuigothic':('ume-ugo4','MS UI Gothic','MS UI Gothic'),
 'msmincho':('ume-tmo3','MS Mincho','\uff2d\uff33 \u660e\u671d'),
 'mspmincho':('ume-pmo3','MS PMincho','\uff2d\uff33 \uff30\u660e\u671d')}
out=sys.argv[1]; gasp='--gasp' in sys.argv; os.makedirs(out,exist_ok=True)
for n,(src,en,ja) in FACES.items():
    f=TTFont(U+src+'.ttf')
    name=f['name']
    name.names=[r for r in name.names if r.nameID not in (1,4,6,16,17)]
    for lang,val in ((0x409,en),(0x411,ja)):
        for nid in (1,4): name.setName(val,nid,3,1,lang)
    name.setName(en.replace(' ','-'),6,3,1,0x409)
    name.setName(en,1,1,0,0); name.setName(en,4,1,0,0)
    # MS Japanese fonts draw U+005C as the yen sign
    for t in f['cmap'].tables:
        if t.isUnicode() and 0x5c in t.cmap and 0xa5 in t.cmap: t.cmap[0x5c]=t.cmap[0xa5]
    if gasp:
        g=table__g_a_s_p(); g.version=1; g.gaspRange={9:9,20:5,65535:11}; f['gasp']=g
    f.save(f'{out}/{n}.ttf')
    print(n,os.path.getsize(f'{out}/{n}.ttf'),'fpgm' in f)
