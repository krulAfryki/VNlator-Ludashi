import json,re,os,glob,collections,pickle,sys
BASE='/opt/labns/out/matrix'; W='/opt/vnlab/build/wine'
facts=json.load(open(BASE+'/data/facts.json'))
EXTRA={'AdvHD_Willplus':'AdvHD','BGI_Ethornell':'BGI','FVP_Favorite':'FVP','KiriKiri_2':'KiriKiri2','KiriKiri_2_SDK':'KiriKiri2','KiriKiriZ':'KiriKiriZ','KiriKiri':'KiriKiri2','codeX_RScript':'codeX RScript','Unity_CatSystem_for_Unity':'Unity','ONScripter_RU':'ONScripter','ONScripter_family':'ONScripter','PONScripter':'ONScripter'}
SKIPNAME=re.compile(r'(?i)^(d3dx.*|d3dcompiler.*|msvc[rp].*|vcruntime.*|ucrtbase.*|api-ms.*|mfc.*|xinput.*|x3daudio.*|xaudio.*|dxsetup|vc_?redist.*|dsetup.*|unins.*|concrt.*|vcomp.*|dbghelp|mscorlib|system\..*|dotnet.*)\.(dll|exe)$')
def engine(p):
    top=p.split('/')[0]; return EXTRA.get(top,top)
usable={}
for p,v in facts.items():
    if 'error' in v: continue
    n=os.path.basename(p)
    if SKIPNAME.match(n) or 'Microsoft' in v.get('company','') or '/_vcredist' in p.lower() or '.Net/' in p: continue
    if p.startswith('Unity') and ('/Managed/' in p or 'Mono' in p): 
        if not n.lower().startswith(('unityplayer','mono')) and '.exe' not in n: continue
    usable[p]=v
# local dlls per title
local=collections.defaultdict(set)
for p in facts: local['/'.join(p.split('/')[:2])].add(os.path.basename(p).lower())
specs={}
for sp in glob.glob(W+'/dlls/*/*.spec'):
    d=os.path.basename(os.path.dirname(sp))
    if not re.search(r'\.(drv|exe|sys|acm|ds|ocx|tlb|cpl|vxd|com|msstyles|ax)$',d): d+='.dll'
    ent={}; byord={}
    for line in open(sp,errors='replace'):
        s=line.split('#')[0].strip()
        m=re.match(r'(@|\d+)\s+(\w+)\s+((?:-[\w=,]+\s+)*)([^\s(]+)\s*(\([^)]*\))?\s*(\S+)?',s)
        if not m: continue
        o,kind,flags,name,args,target=m.groups()
        ent[name]=(kind,target)
        if o!='@': byord[int(o)]=name
    specs[d]=(ent,byord)
json.dump({k:sorted(v[0]) for k,v in specs.items()},open(BASE+'/data/specnames.json','w'))
# ---- source functions
FUNC=re.compile(r'^(?:[A-Za-z_][\w \*\(\)]*?[\s\*])??(\w+)\s*\(([^;{}]*?)\)\s*\n?\{',re.M)
def bodies(text):
    out={}
    for m in re.finditer(r'^\{',text,re.M):
        head=text[max(0,m.start()-600):m.start()]
        h=re.search(r'(?:^|\n)((?:[A-Za-z_][^\n;{}#=]*?)?\b(\w+)\s*\((?:[^;{}])*\))\s*$',head)
        if not h: continue
        end=text.find('\n}',m.start())
        if end<0: continue
        out.setdefault(h.group(2),text[m.start():end+2])
    return out
src={}; vtbls={}
for d in glob.glob(W+'/dlls/*'):
    n=os.path.basename(d); dll=n if re.search(r'\.(drv|exe|sys|acm|ds|ocx|tlb|cpl|vxd|com|msstyles|ax)$',n) else n+'.dll'
    fb={}
    for c in glob.glob(d+'/**/*.c',recursive=True):
        if '/tests/' in c: continue
        t=open(c,errors='replace').read()
        t=re.sub(r'/\*.*?\*/',' ',t,flags=re.S)
        b=bodies(t)
        for k,v in b.items(): fb.setdefault(k,v)
        for m in re.finditer(r'const\s+(?:struct\s+)?(\w+?)Vtbl\s+\w+\s*=\s*\{(.*?)\n\s*\};',t,re.S):
            meth=[x.strip().lstrip('&') for x in re.split(r',',re.sub(r'\([^()]*\*\s*\)','',m.group(2))) if x.strip()]
            vtbls.setdefault(m.group(1),[]).append((dll,os.path.basename(c),meth,b))
    src[dll]=fb
NOISE=re.compile(r'^(TRACE|WARN|FIXME|ERR|FIXME_\(\w+\)|WARN_\(\w+\)|TRACE_\(\w+\)|SetLastError|RtlSetLastWin32Error|debugstr\w*|wine_dbgstr\w*|return|if|sizeof|memset|impl_from_\w+|once|RtlSetLastWin32ErrorAndNtStatusFromNtStatus|__WINE_MAKE_STRING)$')
def classify(body):
    if body is None: return None
    notimpl=re.search(r'E_NOTIMPL|ERROR_CALL_NOT_IMPLEMENTED|STATUS_NOT_IMPLEMENTED|MMSYSERR_NOTSUPPORTED|DRAWERR_NOTIMPL|DDERR_UNSUPPORTED|NotImplemented',body)
    fix=re.search(r'\bFIXME(_ONCE|_\(\w+\))?\s*\(|\bFIXME\b\s*\(|WARN_ONCE|"stub|stub!|semi-stub|semistub',body)
    if not fix and not notimpl: return 'ok'
    calls=[c for c in re.findall(r'\b([A-Za-z_]\w*)\s*\(',body) if not NOISE.match(c)]
    lines=len([l for l in body.split('\n') if l.strip() not in ('{','}','')])
    if not calls and lines<=14: return 'STUB' 
    if re.search(r'stub',body,re.I) and len(calls)<=2 and lines<=20: return 'STUB'
    if re.search(r'semi-?stub',body): return 'semi'
    return 'partial'
def impl(dll,name,depth=0):
    ent=specs[dll][0]
    if name not in ent: return 'MISSING',None
    kind,target=ent[name]
    if kind=='stub': return 'STUB',None
    if kind in ('variable','extern','equate'): return 'ok',None
    fn=name
    if target and re.match(r'^[\w.\-]+$',target):
        if '.' in target:
            mod,fn2=target.rsplit('.',1); mod=mod.lower(); mod+= '' if re.search(r'\.(drv|acm)$',mod) else '.dll'
            if mod in specs and depth<4: return impl(mod,fn2,depth+1)
        else: fn=target
    for d in (dll,'kernelbase.dll' if dll=='kernel32.dll' else dll, 'ntdll.dll' if dll in('kernel32.dll','kernelbase.dll') else dll):
        b=src.get(d,{}).get(fn)
        if b is not None:
            c=classify(b)
            return c,b
    if dll in('kernel32.dll','advapi32.dll'):
        if name in specs.get('kernelbase.dll',({},))[0]: return impl('kernelbase.dll',name,depth+1) if depth<4 else ('ok',None)
    return 'ok?',None
def fixmes(b):
    return [s[:90] for s in re.findall(r'(?:FIXME\w*(?:\(\w+\))?)\s*\(\s*"((?:[^"\\]|\\.)*)"',b or '')][:3]
# ---- usage
use=collections.defaultdict(lambda:collections.defaultdict(set))  # (dll,func)->engine->how
dllabsent=collections.defaultdict(set)
for p,v in usable.items():
    e=engine(p); title='/'.join(p.split('/')[:2]); imps={}
    for k in ('imports','delay'):
        for d,names in v.get(k,{}).items(): imps.setdefault(d,[]).extend(names)
    for d,names in imps.items():
        dl=d if '.' in d else d+'.dll'
        if dl.startswith(('api-ms','ext-ms')): continue
        if dl not in specs:
            if dl not in local[title]: dllabsent[dl].add(e)
            continue
        if dl in local[title] and not dl.startswith(('kernel32','user32')) and dl in ('d3d9.dll','version.dll','winmm.dll','dinput8.dll'): pass
        for n in names:
            if n.startswith('#'):
                n=specs[dl][1].get(int(n[1:]),n)
            use[(dl,n)][e].add('imp' if k else 'imp')
    seen={x if '.' in x else x+'.dll' for x in imps}|set(v.get('dllstrings',[]))|{'kernel32.dll','user32.dll','ntdll.dll','advapi32.dll'}
    for g in v.get('gpa',[]):
        cands=[d for d in seen if d in specs and g in specs[d][0]]
        if not cands: continue
        for pref in ('kernel32.dll','user32.dll','advapi32.dll','gdi32.dll'):
            if pref in cands: cands=[pref]; break
        use[(cands[0],g)][e].add('gpa')
res=[]
for (dll,fn),es in use.items():
    if dll in ('msvcrt.dll','msvcr100.dll') : pass
    st,b=impl(dll,fn) if not fn.startswith('#') else ('ord-unknown',None)
    if st in ('ok','ok?'): continue
    res.append({'dll':dll,'func':fn,'state':st,'engines':sorted(es),'how':sorted({h for s in es.values() for h in s}),'fixme':fixmes(b)})
W_={'MISSING':3,'STUB':3,'semi':2,'partial':1,'ord-unknown':0}
res.sort(key=lambda r:(-len(r['engines'])*W_[r['state']],r['dll'],r['func']))
json.dump(res,open(BASE+'/data/funcs.json','w'))
# ---- COM
guse=collections.defaultdict(set)
for p,v in usable.items():
    if len(v.get('guids',{}))>200: continue  # links a whole GUID library
    for g,h in v.get('guids',{}).items():
        if g.startswith(('CLSID_','IID_')): guse[g].add(engine(p))
reg=''
for f in glob.glob('/opt/vnlab/var/prefixes/default/system.reg'):
    reg=open(f,errors='replace').read().lower()
import uuid
allfacts_guid={}
com=[]
for g,es in guse.items():
    rec={'guid':g,'engines':sorted(es)}
    if g.startswith('IID_'):
        iface=g[4:]
        impls=vtbls.get(iface,[])
        rec['impls']=[]
        for dll,cf,meth,b in impls:
            bad={}
            for m in meth:
                body=b.get(m) or src.get(dll,{}).get(m)
                c=classify(body)
                if c in ('STUB','semi','partial'): bad[m]=c
            rec['impls'].append({'dll':dll,'file':cf,'n':len(meth),'bad':bad})
    com.append(rec)
json.dump(com,open(BASE+'/data/com.json','w'))
json.dump({k:sorted(v) for k,v in dllabsent.items()},open(BASE+'/data/absent.json','w'))
json.dump({'n_engines':len({engine(p) for p in usable}),'engines':sorted({engine(p) for p in usable}),'n_files':len(usable),'n_funcs':len(use)},open(BASE+'/data/meta.json','w'))
print(open(BASE+'/data/meta.json').read()); print(len(res),'non-ok funcs;',len(com),'guids;', len(reg),'reg bytes')
