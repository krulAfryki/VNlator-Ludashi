#!/usr/bin/env python3
# Usage: pe-dwarf-compare.py SRC119 DLL... : which source files of the runtime PE DLLs (they carry DWARF) differ from
# upstream Wine; a real edit shows as many lines shifted by the same positive delta (SRC119 = git archive wine-11.9).
import subprocess, sys, re, os, collections
DD='/opt/android/ndk/29.0.14206865/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-dwarfdump'
ROOT='/home/runner/work/wine/wine/'
src=sys.argv[1]; cache={}
def lines(f):
    if f not in cache:
        p=os.path.join(src,f)
        cache[f]=open(p,errors='replace').read().split('\n') if os.path.isfile(p) else None
    return cache[f]
tagre=re.compile(r'DW_TAG_(\w+)')
for dll in sys.argv[2:]:
    p=subprocess.Popen([DD,'--debug-info',dll],stdout=subprocess.PIPE,text=True,errors='replace')
    res=collections.defaultdict(lambda: {'ok':0,'bad':set()})
    tag=name=file=line=None
    def flush():
        if tag in ('subprogram','variable','formal_parameter','label') and name and file and line and file.startswith(ROOT) and not name.startswith(('__wine_dbch','__dbc','__wine_dbg')):
            f=os.path.normpath(file[len(ROOT):]); l=lines(f)
            if l is None or f.startswith(('include/','libs/winecrt0')): return
            ok=any(re.search(r'\b'+re.escape(name)+r'\b',l[i]) for i in (line-1,) if 0<=i<len(l))
            if ok: res[f]['ok']+=1
            else:
                inside=re.search(r'\b'+re.escape(name)+r'\b','\n'.join(l))
                res[f]['bad'].add((line,name,tag,bool(inside)))
                if inside:
                    occ=[i+1 for i,x in enumerate(l) if re.search(r'\b'+re.escape(name)+r'\b',x)]
                    d=min((line-o for o in occ),key=abs)
                    res[f].setdefault('d',collections.Counter())[d]+=1
    for s in p.stdout:
        m=tagre.search(s)
        if m: flush(); tag=m.group(1); name=file=line=None; continue
        t=s.strip()
        if t.startswith('DW_AT_name'): name=t.split('("',1)[-1].rstrip('")')
        elif t.startswith('DW_AT_decl_file'): file=t.split('("',1)[-1].rstrip('")')
        elif t.startswith('DW_AT_decl_line'): line=int(t.split('(')[1].rstrip(')'))
    flush(); p.wait()
    tot=sum(r['ok'] for r in res.values())
    bad={f:r for f,r in res.items() if r['bad']}
    print('DLL',dll.split('/lib/wine/')[-1],'checked',tot,'files',len(res),'mismatch_files',len(bad))
    for f,r in sorted(bad.items()):
        b=sorted(r['bad'],key=lambda x:(x[0]))
        print('  ',f,'ok=%d shifted=%d new=%d'%(r['ok'],sum(x[3] for x in b),sum(not x[3] for x in b)),'deltas',dict(r.get('d',collections.Counter()).most_common(4)),' '.join('%d:%s%s'%(x[0],x[1],'' if x[3] else '(new)') for x in b[:6]))
    sys.stdout.flush()
