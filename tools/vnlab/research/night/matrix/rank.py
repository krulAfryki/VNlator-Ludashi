import json
B='/opt/labns/out/matrix/data/'
f=json.load(open(B+'funcs.json')); meta=json.load(open(B+'meta.json'))
# harmless/expected by design (checked by hand) are kept but marked
NOTE={'GetCurrentPackageId':'ok: unpackaged app answer','RegisterTouchWindow':'harmless (no touch)','UnregisterTouchWindow':'harmless','GetTouchInputInfo':'harmless','CloseTouchInputHandle':'harmless','GetGestureInfo':'harmless','CloseGestureInfoHandle':'harmless',
'RtlLookupFunctionEntry':'false positive (64-bit only export)','RtlVirtualUnwind':'false positive (64-bit only)','RtlUnwindEx':'false positive (64-bit only)','__C_specific_handler':'false positive (64-bit only)'}
W={'MISSING':3,'STUB':3,'semi':2,'partial':1}
L=['# Ranking: Windows functions VN engines use that Wine 11.9 (+ patches) does not fully implement','',
'Static data: %d PE files, %d engines (import tables + GetProcAddress name strings; Microsoft/redist DLLs skipped). Kind: STUB = body only FIXME/error, MISSING = not exported, semi = semi-stub, partial = FIXME for some flags. A name in the list means the engine *references* it, not that it calls it.'%(meta['n_files'],meta['n_engines']),'',
'| dll!function | engines | kind | note / Wine FIXME |','|---|---|---|---|']
rows=[x for x in f if x['state'] in W and x['func'] not in ('RtlLookupFunctionEntry','RtlVirtualUnwind','RtlUnwindEx','__C_specific_handler') and x['dll'] not in ('vulkan-1.dll',)]
rows.sort(key=lambda r:(-len(r['engines'])*W[r['state']],r['dll'],r['func']))
for r in rows:
    if len(r['engines'])*W[r['state']]<5: continue
    L.append('| %s!%s | %d | %s | %s |'%(r['dll'][:-4],r['func'],len(r['engines']),r['state'],NOTE.get(r['func'],(r['fixme'][0].replace('|','/').replace('\\n','') if r['fixme'] else ''))))
L+=['','## COM interfaces with stub methods (IIDs found in engine binaries, >=3 engines; binaries that link a whole GUID library ignored)','','Format: interface | engines | wine dll/file | stub methods/total | methods (* = partial)','```']
for line in open(B+'com_rel.txt'):
    p=line.rstrip().split('|')
    if p[0] in ('IUnknown','IClassFactory') or p[4].startswith('stub 0/'): continue
    if p[2] in ('quartz','amstream','dsound','evr','mfplat','dmusic','dmime','ddraw','dinput','wmp','qasf','winegstreamer','qedit') and p[0] not in ('IStream','IPersistStream','IDataObject','IDirectPlay8Peer'):
        L.append('%s | %s | %s %s | %s | %s'%(p[0],p[1],p[2],p[3],p[4][5:],p[5][:150]))
L.append('```')
open('/opt/labns/out/matrix/ranking.md','w').write('\n'.join(L)+'\n')
