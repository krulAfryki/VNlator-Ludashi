#!/usr/bin/env python3
"""extract.py : static facts of every PE under ../bin -> ../data/facts.json (headers/strings only, nothing is executed)."""
import os, re, json, sys, uuid, glob
import pefile
BASE='/opt/labns/out/matrix'; W='/opt/vnlab/build/wine'
# export names known to Wine (any spec)
specs={}
for sp in glob.glob(W+'/dlls/*/*.spec'):
    dll=os.path.basename(os.path.dirname(sp))
    if not dll.endswith(('.drv','.exe','.sys','.acm','.ds','.ocx','.tlb','.cpl','.vxd','.com','.msstyles','.ax')) : dll+='.dll'
    d={}
    for line in open(sp,errors='replace'):
        s=line.split('#')[0].strip()
        if not s: continue
        m=re.match(r'(@|\d+)\s+(\w+)\s+((?:-\S+\s+)*)([^\s(]+)(.*)',s)
        if not m: continue
        kind,name=m.group(2),m.group(4)
        d[name]={'kind':kind,'flags':m.group(3),'rest':m.group(5).strip()}
    specs[dll]=d
allnames=set()
for d in specs.values(): allnames.update(d)
# GUID database
guids={}
def add(b,name,src):
    if b not in guids: guids[b]=(name,src)
files=glob.glob(W+'/include/**/*.[ih]*',recursive=True)+glob.glob(W+'/dlls/*/*.idl')
for f in files:
    if not f.endswith(('.h','.idl')): continue
    t=open(f,errors='replace').read()
    base=os.path.basename(f)
    for m in re.finditer(r'uuid\s*\(\s*"?([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})"?\s*\)',t):
        rest=t[m.end():m.end()+600]
        n=re.search(r'\b(interface|coclass|dispinterface|library)\s+(\w+)',rest)
        if n and n.group(1)!='library': add(uuid.UUID(m.group(1)).bytes_le,('CLSID_' if n.group(1)=='coclass' else 'IID_')+n.group(2),base)
    H=r'\s*(0x[0-9a-fA-F]+|\d+)[uUlL]*\s*'
    for m in re.finditer(r'(?:DEFINE_GUID|DEFINE_OLEGUID|DEFINE_MEDIATYPE_GUID)\s*\(\s*(\w+)\s*,'+r'((?:\s*(?:0x[0-9a-fA-F]+|\d+)[uUlL]*\s*,?){3,11})',t):
        v=[int(x.rstrip('uUlL'),0) for x in re.findall(r'(0x[0-9a-fA-F]+[uUlL]*|\d+[uUlL]*)',m.group(2))]
        if len(v)==11:
            try: add(uuid.UUID(fields=(v[0],v[1],v[2],v[3],v[4],int(''.join('%02x'%x for x in v[5:]),16))).bytes_le,m.group(1),base)
            except ValueError: pass
        elif len(v)==3 and 'OLEGUID' in m.group(0):
            add(uuid.UUID(fields=(v[0],v[1],v[2],0xc0,0,0x46)).bytes_le,m.group(1),base)
# well known media subtypes by fourcc are matched by their base pattern
MEDIA_TAIL=bytes.fromhex('0000100080 0000aa00389b71'.replace(' ',''))
def strings(data):
    for m in re.finditer(rb'[\x20-\x7e]{4,200}',data): yield m.group().decode()
    for m in re.finditer(rb'(?:[\x20-\x7e]\x00){4,200}',data): yield m.group().decode('utf-16le')
def analyse(path):
    pe=pefile.PE(path,fast_load=True)
    pe.parse_data_directories(directories=[pefile.DIRECTORY_ENTRY['IMAGE_DIRECTORY_ENTRY_IMPORT'],pefile.DIRECTORY_ENTRY['IMAGE_DIRECTORY_ENTRY_DELAY_IMPORT'],pefile.DIRECTORY_ENTRY['IMAGE_DIRECTORY_ENTRY_RESOURCE']])
    r={'machine':hex(pe.FILE_HEADER.Machine),'imports':{},'delay':{}}
    company=''
    try:
        for fi in getattr(pe,'FileInfo',[]):
            for e in fi:
                for st in getattr(e,'StringTable',[]):
                    company=st.entries.get(b'CompanyName',b'').decode('latin1') or company
    except Exception: pass
    r['company']=company
    for attr,key in (('DIRECTORY_ENTRY_IMPORT','imports'),('DIRECTORY_ENTRY_DELAY_IMPORT','delay')):
        for e in getattr(pe,attr,[]):
            dll=e.dll.decode('latin1').lower()
            r[key][dll]=[i.name.decode('latin1') if i.name else '#%d'%i.ordinal for i in e.imports]
    data=open(path,'rb').read()
    r['sections']=[s.Name.rstrip(b'\0').decode('latin1') for s in pe.sections]
    imported={n for k in ('imports','delay') for l in r[k].values() for n in l}
    dlls=set(); gpa=set(); reg=set(); flags=set()
    for s in strings(data):
        if s in allnames and s not in imported and len(s)>5 and not s.islower(): gpa.add(s)
        m=re.fullmatch(r'[\w\-.\\:]*?([\w\-]+\.(?:dll|drv|ax|acm|ocx))',s,re.I)
        if m: dlls.add(m.group(1).lower())
        if re.match(r'(?i)(software|system|control panel)\\',s) and len(s)<150: reg.add(s)
        if 'requestedExecutionLevel' in s or 'dpiAware' in s: flags.add(s.strip()[:120])
    r['dllstrings']=sorted(dlls); r['gpa']=sorted(gpa); r['reg']=sorted(reg); r['manifest']=sorted(flags)
    found={}
    # every offset (GUIDs are dword aligned in compilers, check alignment 4)
    for s in pe.sections:
        d=s.get_data()
        for off in range(0,len(d)-15,4):
            g=d[off:off+16]
            x=guids.get(g)
            if x: found[x[0]]=x[1]
    r['guids']=found
    return r
def main():
    out={}
    for root,_,fs in os.walk(BASE+'/bin'):
        for f in fs:
            p=os.path.join(root,f)
            try:
                with open(p,'rb') as fh:
                    if fh.read(2)!=b'MZ': continue
                out[os.path.relpath(p,BASE+'/bin')]=analyse(p)
            except Exception as ex:
                out[os.path.relpath(p,BASE+'/bin')]={'error':str(ex)}
    json.dump(out,open(BASE+'/data/facts.json','w'))
    json.dump({k:sorted(v) for k,v in specs.items()},open(BASE+'/data/specnames.json','w'))
    print(len(out),'PE files;',len(guids),'GUIDs known;',len(specs),'spec dlls')
main()
