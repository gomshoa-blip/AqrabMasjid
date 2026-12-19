# Builds site/quran/riwaya/{warsh,qalun,duri}.json from quran-ws/quran-text (KFGQPC text, pages, lines).
# Usage: python3 build.py <quran-text clone> <out dir> warsh qalun duri
import json,sys,bisect,os
src,outdir=sys.argv[1],sys.argv[2]
D='٠١٢٣٤٥٦٧٨٩'
ar=lambda n:''.join(D[int(c)] for c in str(n))
for k in sys.argv[3:]:
    d=json.load(open(f'{src}/data/mushaf/{k}.json'))
    W=list(d['words']); mt=d['mark_types']
    before={}; after={}
    for pos,t in d['marks']:
        m=mt[t]
        if m['side']=='before': before.setdefault(pos,'');before[pos]+=m['sign']+' '
        else: after.setdefault(pos,''); after[pos]+=m['sign']
    # ayah end positions -> number in its surah
    A=d['ayah_starts']; S=d['surahs']; endnum={}
    for si,s in enumerate(S):
        f=s['first_ayah']
        for n in range(s['ayah_count']):
            a=f+n; end=(A[a+1] if a+1<len(A) else len(W))-1
            # last ayah of surah ends before next surah's first word
            if n==s['ayah_count']-1 and si+1<len(S): end=d['surah_starts'][si+1]-1
            endnum[end]=n+1
    tok=[]
    for i,w in enumerate(W):
        x=before.get(i,'')+w+after.get(i,'')
        if i in endnum: x+=' ۝'+ar(endnum[i])
        tok.append(x)
    L=d['line_starts']+[len(W)]; P=d['page_starts']
    sstart={p:i+1 for i,p in enumerate(d['surah_starts'])}
    pages=[[] for _ in P]
    for li in range(len(L)-1):
        a,b=L[li],L[li+1]; pg=bisect.bisect_right(P,a)-1
        if a in sstart:
            sn=sstart[a]; pages[pg].append(['h',sn])
            if S[sn-1]['has_basmalah'] and sn!=1: pages[pg].append(['b'])
        # a surah may start mid-line? check
        for x in range(a+1,b):
            if x in sstart: print('MIDLINE surah',k,sstart[x],file=sys.stderr)
        pages[pg].append(' '.join(tok[a:b]))
    pg_of=lambda pos: bisect.bisect_right(P,pos)+0
    out={'k':k,'n':d['mushaf']['name_ar'],'q':d['mushaf']['qiraah_ar'],'f':d['font']['family'],
         's':[[s['name_ar'],pg_of(d['surah_starts'][i]),1 if s['revelation']=='makki' else 0,s['ayah_count']] for i,s in enumerate(S)],
         'j':[pg_of(x) for x in d.get('juz_starts',[])],'h':[pg_of(x) for x in d.get('hizb_starts',[])],'bs':' '.join(W[:4]),'p':pages}
    os.makedirs(outdir,exist_ok=True)
    json.dump(out,open(f'{outdir}/{k}.json','w'),ensure_ascii=False,separators=(',',':'))
    print(k,len(pages),sum(len(p) for p in pages),os.path.getsize(f'{outdir}/{k}.json'),'ayahs',len(endnum))
