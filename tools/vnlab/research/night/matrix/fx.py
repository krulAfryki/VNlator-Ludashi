import re,sys,collections
c=collections.Counter()
for l in open(sys.argv[1],errors='replace'):
    m=re.search(r'\b(fixme|err):([\w]+:\w+) (.*)',l)
    if m: c[(m.group(1),m.group(2),re.sub(r'0x[0-9a-fA-F]+|\b[0-9a-fA-F]{6,16}\b','X',m.group(3))[:90])]+=1
seen=collections.Counter()
for (k,f,t),n in c.most_common():
    seen[f]+=1
    if seen[f]<=2: print(k,f,n,t)
