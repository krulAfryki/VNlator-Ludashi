import json, subprocess, re, os, sys, concurrent.futures as cf
base='/opt/wt/matrix/tools/vnlab'
items=[]
for f in ['catalog.json','research/03-new-trials.json']:
    for e in json.load(open(base+'/'+f)):
        url=e.get('url','').split(' ')[0].rstrip(',')
        ref=e.get('referer_if_needed') or e.get('referer') or ''
        m=re.search(r'needs Referer (\S+?)\)',e.get('url',''))
        if m: ref=m.group(1)
        items.append((e['engine'],e['title'],url,ref))
def slug(s): return re.sub(r'[^A-Za-z0-9]+','_',s).strip('_')[:40]
def run(it):
    eng,title,url,ref=it
    if not url.lower().split('?')[0].endswith('.zip'): return (eng,title,url,'NOTZIP')
    d='/opt/labns/out/matrix/bin/%s/%s'%(slug(eng.split('(')[0]),slug(title))
    if os.path.exists(d+'/.done'): return (eng,title,url,'done before')
    try:
        p=subprocess.run([sys.executable,'-I','rzip.py',d,url,ref],capture_output=True,text=True,timeout=900)
    except subprocess.TimeoutExpired: return (eng,title,url,'TIMEOUT')
    if p.returncode==0: open(d+'/.done','w').write(url+'\n'+eng+'\n'+title+'\n')
    return (eng,title,url,(p.stdout+p.stderr).strip().split('\n')[-1][:200])
with cf.ThreadPoolExecutor(6) as ex:
    for r in ex.map(run,items): print(r[0][:30],'|',r[1][:30],'|',r[3],flush=True)
json.dump(items,open('items.json','w'))
