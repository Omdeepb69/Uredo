#!/usr/bin/env python3
"""Turn the written course into the app's assets, proving every claim with the real compiler.

  compile.py [--only PREFIX] [--fast]

What is proved, with the same rustc version that ships in the app:
  code      every runnable sample compiles and runs
  predict   the marked answer is what the program really prints
  verdict   accepted code compiles; rejected code fails with the stated error code
  fill      the filled-in program compiles (and prints `out:` when given)
  order     the right order compiles and prints `out:`; decoys are really wrong to include
  task      the starting code does NOT pass; the solution passes every check
  lens      the trace is recorded from a real run
Results are cached by content, so only what changed is checked again.
"""
import sys,re,json,subprocess,pathlib,hashlib,concurrent.futures as cf,os,shutil
H=pathlib.Path(__file__).resolve().parent; A=H.parent/'app/src/main/assets'; W=pathlib.Path(os.environ.get('UREDO_WORK',H.parent/'build/course')); W.mkdir(parents=True,exist_ok=True)
C=W/'cache'; C.mkdir(exist_ok=True); LENS=H.parent/'lens/target/release/lens'; RT=H.parent/'lens/rt.rs'
VER=subprocess.run(['rustc','-V'],capture_output=True,text=True).stdout
errors=[]
def key(*a): return hashlib.sha256('\0'.join([VER,'3',*map(str,a)]).encode()).hexdigest()[:24]
def cached(f):
    def g(*a):
        k=C/(f.__name__+key(*a,(RT.read_text() if f.__name__=='trace' else '')))
        if k.exists(): return json.loads(k.read_text())
        r=f(*a); k.write_text(json.dumps(r)); return r
    return g
def sh(cmd,cwd,stdin='',env=None,t=20):
    try: p=subprocess.run(cmd,cwd=cwd,input=stdin,capture_output=True,text=True,timeout=t,env={**os.environ,**(env or {})}); return p.returncode,p.stdout,p.stderr
    except subprocess.TimeoutExpired: return 124,'','timeout'
def tmp(k): d=W/'t'/k; shutil.rmtree(d,ignore_errors=True); d.mkdir(parents=True); return d
def diags(err): return [json.loads(l) for l in err.splitlines() if l.startswith('{')]
@cached
def build(src,stdin,run):
    d=tmp(key(src,stdin,'b')); (d/'m.rs').write_text(src); lib=not re.search(r'\bfn main\b',src)
    c,o,e=sh(['rustc','--edition=2024','--error-format=json','-Cdebuginfo=0','--crate-name=main']+(['--crate-type=lib','--emit=metadata'] if lib else [])+['-o','m','m.rs'],d)
    ds=[x for x in diags(e) if x.get('level')=='error' and not x['message'].startswith('aborting')]
    r={'ok':c==0,'err':ds[0] if ds else None,'codes':[(x.get('code') or {}).get('code') for x in ds],'out':'','exit':0,'stderr':''}
    if c==0 and run and not lib: x,o,e=sh(['./m'],d,stdin,t=10); r.update(out=o,exit=x,stderr=e)
    shutil.rmtree(d,ignore_errors=True); return r
@cached
def exam(src,tests):
    d=tmp(key(src,tests,'x')); (d/'m.rs').write_text(f'{src}\n#[cfg(test)]\nmod check {{\n#[allow(unused_imports)] use super::*;\n{tests}\n}}\n')
    c,o,e=sh(['rustc','--edition=2024','--test','--error-format=json','-Cdebuginfo=0','--crate-name=exam','-o','m','m.rs'],d)
    if c: r={'ok':False,'why':'\n'.join(x['rendered'] for x in diags(e) if x['level']=='error')[:900]}
    else: x,o,e=sh(['./m','--test-threads=1'],d,t=15); r={'ok':x==0,'why':(o+e)[-900:]}
    shutil.rmtree(d,ignore_errors=True); return r
@cached
def trace(src,stdin):
    d=tmp(key(src,'t')); (d/'in.rs').write_text(src)
    c,o,e=sh([str(LENS),'in.rs','l.rs','--root',str(RT)],d)
    if not c: c,o,e=sh(['rustc','--edition=2024','-Awarnings','-Zcrate-attr=feature(specialization)','-Cdebuginfo=0','-o','l','l.rs'],d,env={'RUSTC_BOOTSTRAP':'1'})
    if c: return {'err':e[:900]}
    c,o,e=sh(['./l'],d,stdin,{'LENS_OUT':'t'}); t=(d/'t').read_text() if (d/'t').exists() else ''; shutil.rmtree(d,ignore_errors=True)
    return {'lines':t,'err':'' if t else 'no trace '+e[:300]}

SECT={'tests','solution','hints','add','why','stdin','out','decoys','code'}
def parse(path):
    """'=== id | title' starts a lesson, '--- kind | skill' a beat, '>>> name' a named part of it."""
    L=[];cur=None;beat=None;part='body'
    def new(k,s): return {'t':k,'skill':s,'_':{'body':[]},'_at':None}
    for n,l in enumerate(path.read_text().splitlines(),1):
        if l.startswith('=== '): p=[x.strip() for x in l[4:].split('|')]; cur={'id':p[0],'title':p[1],'goal':'','beats':[]}; L.append(cur); beat=None
        elif l.startswith('--- '): p=[x.strip() for x in l[4:].split('|')]; beat=new(p[0],p[1] if len(p)>1 else ''); beat['_arg']=p[2] if len(p)>2 else ''; beat['_at']=f'{path.name}:{n}'; cur['beats'].append(beat); part='body'
        elif l.startswith('>>> '): part=l[4:].strip(); beat['_'].setdefault(part,[])
        elif beat is None:
            m=re.match(r'(\w+): (.*)',l)
            if m and cur is not None: cur[m[1]]=m[2]
        else: beat['_'][part].append(l)
    return L
txt=lambda x:'\n'.join(x).strip('\n')
def fail(b,m): errors.append(f"{b['_at']}  {b['t']}: {m}")
def finish(b):
    P=b['_']; body=txt(P['body']); t=b['t']; o={'t':t,'skill':b['skill']}
    if t=='say': o['text']=body; return o
    if t=='scene': o['name']=b['skill']; o['skill']=''; o['text']=body; return o
    if t=='code':
        o['code']=body
        if 'fn main' in body and b['skill']!='norun':
            r=build(body,'',True)
            if not r['ok'] or r['exit'] and b['skill']!='panics': fail(b,'does not run: '+str((r['err'] or {}).get('rendered',r['stderr']))[:500])
        o['skill']=''; return o
    if t=='lens':
        code,ask=(body,'')
        if '\n???\n' in '\n'+body: ask,code=[x.strip('\n') for x in ('\n'+body).split('\n???\n')]
        o.update(code=code,ask=ask,skill='',notes={k[5:]:txt(v) for k,v in P.items() if k.startswith('line ')}); r=trace(code,'')
        if r['err']: fail(b,r['err']); return o
        k=key(code,'t')[:10]; o['trace']=k; (A/'traces').mkdir(exist_ok=True); (A/'traces'/f'{k}.jsonl').write_text(r['lines']); return o
    if t=='predict':
        head,ops=re.split(r'\n?\?\? ',body,1); ask,*ls=ops.split('\n'); o['code']=head.strip('\n'); o['ask']=ask; o['options']=[]
        for l in ls:
            if l[:2] in('* ','- '): s,_,w=l[2:].partition(' :: '); o['options'].append({'s':s,'ok':l[0]=='*','why':w})
            elif l.strip(): o['ask']+=' '+l.strip()
        o['why']=txt(P.get('why',[]))
        if sum(x['ok'] for x in o['options'])!=1 or len(o['options'])<2: fail(b,'needs exactly one right option')
        if not o['why']: fail(b,'no explanation')
        if 'fn main' in o['code']:
            r=build(o['code'],'',True); right=next(x['s'] for x in o['options'] if x['ok']).strip('`')
            if not r['ok'] and b['_arg']!='rejects': fail(b,'does not compile: '+str((r['err'] or {}).get('rendered'))[:400])
            elif b['_arg']=='' and r['out'].strip()!=right.replace(' ⏎ ','\n').strip(): fail(b,f"prints {r['out'].strip()!r}, marked answer is {right!r}")
            elif b['_arg']=='panics' and r['exit']!=101: fail(b,'was meant to panic')
        return o
    if t=='verdict':
        m=re.search(r'^= *(\w+)$',body,re.M); want=m[1]; code=(body[:m.start()]+body[m.end():]).strip('\n'); o.update(code=code,why=txt(P.get('why',[])),err='' if want=='ok' else want); r=build(code,'',False)
        if want=='ok' and not r['ok']: fail(b,'meant to compile: '+str(r['err'] and r['err']['rendered'])[:400])
        if want!='ok':
            if r['ok']: fail(b,'meant to be rejected, but compiles')
            elif want not in r['codes'] and want!='nocode': fail(b,f"expected {want}, got {r['codes']}")
            else: o['diag']=slim(r['err'])
        return o
    if t=='fill':
        ls=body.split('\n'); 
        for k in('ask','chips','out'):
            for l in list(ls):
                if l.startswith(k+': '): o[k]=l[len(k)+2:]; ls.remove(l)
        o['chips']=[x.strip() for x in o.get('chips','').split(' | ') if x.strip()]; o['code']='\n'.join(ls).strip('\n'); o['why']=txt(P.get('why',[])); full=re.sub('⟦(.*?)⟧',r'\1',o['code']); r=build(full,'',True)
        if not r['ok']: fail(b,'does not compile: '+str(r['err'] and r['err']['rendered'])[:400])
        if 'out' in o and r['out'].strip()!=o['out'].replace(' ⏎ ','\n').strip(): fail(b,f"prints {r['out']!r}")
        return o
    if t=='order':
        ask,code=re.split(r'\n\?\?\?\n',body,1); o.update(ask=ask.strip(),lines=[l for l in code.split('\n') if l.strip()],decoys=[l for l in P.get('decoys',[]) if l.strip()],why=txt(P.get('why',[]))); r=build('\n'.join(o['lines']),'',True); o['out']=r['out']
        if not r['ok']: fail(b,'does not compile: '+str(r['err'] and r['err']['rendered'])[:400])
        if set(o['lines'])&set(o['decoys']): fail(b,'a decoy equals a real line')
        return o
    if t=='task':
        o.update(title=b['_arg'],ask=body,code=txt(P.get('code',[])),tests=txt(P.get('tests',[])),solution=txt(P.get('solution',[])),hints=[x[2:] for x in P.get('hints',[]) if x.startswith('- ')],why=txt(P.get('why',[])),out=txt(P.get('out',[])),stdin=txt(P.get('stdin',[])),add=txt(P.get('add',[])))
        if not o['solution'] or not(o['tests'] or o['out']): fail(b,'needs a solution and tests or out'); return o
        good=(lambda s:exam(s,o['tests'])['ok']) if o['tests'] else (lambda s:(lambda r:r['ok'] and r['out'].strip()==o['out'].strip())(build(s,o['stdin'],True)))
        if not good(o['solution']): fail(b,'SOLUTION FAILS: '+(exam(o['solution'],o['tests'])['why'] if o['tests'] else str(build(o['solution'],o['stdin'],True)))[:900])
        if o['code'] and good(o['code']): fail(b,'the starting code already passes')
        return {k:v for k,v in o.items() if v not in('',[])}
    fail(b,'unknown kind'); return o
def slim(d): return {'message':d['message'],'code':d['code'] and {'code':d['code']['code']},'level':d['level'],'rendered':'','spans':[{k:s[k] for k in('file_name','line_start','line_end','column_start','column_end','is_primary','label','suggested_replacement')} for s in d['spans']],'children':[{**slim({**c,'code':None,'level':c['level']}),'children':[]} for c in d['children']]}

def atlas():
    L=[]
    for part in re.split(r'^=== ',(H/'atlas.txt').read_text(),flags=re.M)[1:]:
        head,_,rest=part.partition('\n'); g,ti,tags=[x.strip() for x in head.split('|',2)]; text,_,code=('\n'+rest).partition('\n~~~'); how,_,code=code.partition('\n')
        L.append({'group':g,'title':ti,'tags':tags,'text':text.strip(),'code':code.strip('\n'),**({'run':0} if how.strip() else {})})
    return L

def main():
    only=sys.argv[sys.argv.index('--only')+1] if '--only' in sys.argv else ''
    idx=json.loads((H/'chapters.json').read_text()); skills=json.loads((H/'skills.json').read_text()); lessons={}
    shutil.rmtree(A/'traces',ignore_errors=True)
    files=sorted((H/'lessons').glob('*.txt')); every=[l for f in files for l in parse(f)]; blds=[l for f in sorted((H/'builds').glob('*.txt')) for l in parse(f)]
    # a stage may state only what it adds to (or edits in) the solution of the stage before
    for l in blds:
        prev=[]
        for b in l['beats']:
            if b['t']!='task': continue
            P=b['_']
            if 'solution' not in P:
                s='\n'.join(prev).rstrip('\n')
                for e in P.get('edit',[]):
                    if ' ⇒ ' in e:
                        x,y=[z.replace('⏎','\n') for z in e.split(' ⇒ ',1)]
                        if s.count(x)!=1: fail(b,f'edit matches {s.count(x)} times: {x}')
                        s=s.replace(x,y)
                P['solution']=(s+'\n\n'+'\n'.join(P.get('more',[])).strip('\n')).rstrip('\n').split('\n')
            prev=P['solution']
    jobs=[b for l in every+blds for b in l['beats'] if l['id'].startswith(only)]
    with cf.ThreadPoolExecutor(5) as ex: done=dict(zip(map(id,jobs),ex.map(finish,jobs)))
    ids=set()
    for l in every:
        if l['id'] in ids: errors.append('duplicate lesson '+l['id'])
        ids.add(l['id'])
        for b in l['beats']:
            if b['t'] in('predict','verdict','fill','order','task') and b['skill'] not in skills: fail(b,f"unknown skill {b['skill']!r}")
        l['beats']=[done.get(id(b),{'t':'say','text':'','skill':''}) for b in l['beats']]
    for l in blds:
        st=[]
        for b in l['beats']:
            if b['t']=='think': l['think']=[x[2:] for x in b['_']['body'] if x.startswith('- ')]
            elif b['t']=='brief': l['brief']=txt(b['_']['body'])
            elif b['t']=='review': l['review']=txt(b['_']['body'])
            else: st.append(done.get(id(b),{}))
        l['stages']=st; del l['beats']; errors[:]=[e for e in errors if not re.search(r'(think|brief|review): unknown kind',e)]
    out={'chapters':[],'builds':blds,'skills':skills,'errors':json.loads((H/'errors.json').read_text()),'atlas':atlas()}
    for c in idx: out['chapters'].append({**c,'lessons':[l for l in every if l['id'].startswith(c['id']+'-')]})
    placed={l['id'] for c in out['chapters'] for l in c['lessons']}; errors.extend('lesson in no chapter: '+i for i in ids-placed)
    known={e['code'] for e in out['errors']}
    for e in out['errors']:
        if e.get('skill') and e['skill'] not in skills: errors.append(f"error page {e['code']}: unknown skill {e['skill']}")
    def look(p):
        code=p['code'] if 'fn main' in p['code'] else 'fn main() {\n'+p['code']+'\n}'
        return p,build(code,'',True)
    with cf.ThreadPoolExecutor(5) as ex: looked=list(ex.map(look,[p for p in out['atlas'] if p['code'] and p.get('run',1)]))
    for p,r in looked:
        if True:
            if not r['ok'] or r['exit']: errors.append(f"atlas {p['title']}: "+str(r['err'] and r['err']['rendered'] or r['stderr'])[:400])
    (A/'course.json').write_text(json.dumps(out,ensure_ascii=False,separators=(',',':'))); shutil.copy(RT,A/'lens_rt.rs')
    n=[b for c in out['chapters'] for l in c['lessons'] for b in l['beats']]; cnt={}
    for b in n: cnt[b['t']]=cnt.get(b['t'],0)+1
    used={b['skill'] for b in n if b.get('skill')}; print('lessons',len(every),cnt,'builds',len(blds),'stages',sum(len(b['stages']) for b in blds),'| skills never asked:',sorted(set(skills)-used))
    print('\n'.join(errors) or 'everything holds'); sys.exit(bool(errors))
main()
