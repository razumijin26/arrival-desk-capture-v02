#!/usr/bin/env python3
"""Deterministic synthetic MRZ benchmark. No real identity data generated or stored.
Generate new holdout seeds; do not tune on the holdout. Requires Pillow, numpy,
Node.js, optional Tesseract executable. Outputs metrics only (no recognized text).
"""
from pathlib import Path
import argparse, json, random, subprocess, tempfile, time, csv, statistics, shutil, os, concurrent.futures
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter, ImageEnhance
ROOT=Path(__file__).resolve().parent
FONTS=[
('/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf','DejaVu'),
('/usr/share/fonts/truetype/liberation/LiberationMono-Regular.ttf','Liberation'),
('/usr/share/fonts/truetype/noto/NotoSansMono-Regular.ttf','Noto'),
('/usr/share/fonts/truetype/artifacts/dm-mono/DMMono_400Regular.ttf','DMMono'),
('/opt/codex/runtimes/codex-primary-runtime/dependencies/native/poppler/poppler/fonts/UbuntuMono-R.ttf','Ubuntu')]
def check(s):
    return str(sum((0 if c=='<' else int(c) if c.isdigit() else ord(c)-55)*[7,3,1][i%3] for i,c in enumerate(s))%10)
def mrz(fmt,r):
    number='TEST'+''.join(r.choice('0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ') for _ in range(5))
    dob=r.choice(['810216','920921','001219','051223']); expiry=r.choice(['350123','360614','371105'])
    surname='SPECIMEN'+r.choice('ABCDEFGH'); given='TEST'+r.choice('KLMNOPQR')+'<SAMPLE'; name=surname+'<<'+given
    if fmt=='TD1':
        a='I<UTO'+number+check(number)+'<'*15
        b=dob+check(dob)+'<'+expiry+check(expiry)+'UTO'+'<'*11
        return '\n'.join([a,b+check(a[5:]+b[:7]+b[8:15]+b[18:29]),name.ljust(30,'<')])
    n=44 if fmt=='TD3' else 36; a=(('P<' if n==44 else 'I<')+'UTO'+name).ljust(n,'<')
    b=number+check(number)+'UTO'+dob+check(dob)+'<'+expiry+check(expiry)+('<'*14+'0' if n==44 else '<'*7)
    return a+'\n'+b+check(b[:10]+b[13:20]+b[21:])
def render(raw,font,condition,r):
    lines=raw.splitlines(); im=Image.new('L',(2000,len(lines)*112+70),249); d=ImageDraw.Draw(im)
    for i,line in enumerate(lines):d.text((42,35+i*112),line,font=font,fill=16)
    if condition=='low_res': im=im.resize((700,round(im.height*.35)),Image.Resampling.LANCZOS)
    if condition=='blur': im=im.filter(ImageFilter.GaussianBlur(2.3))
    if condition=='skew': im=im.rotate(r.choice([-2,2]),Image.Resampling.BICUBIC,expand=True,fillcolor=249)
    if condition=='shadow':
        a=np.asarray(im,dtype=np.float32); x=np.linspace(.43,1,a.shape[1]); im=Image.fromarray(np.uint8(a*x))
    if condition=='glare':
        a=np.asarray(im,dtype=np.float32); y,x=np.ogrid[:a.shape[0],:a.shape[1]]; g=np.exp(-((x-a.shape[1]*.60)/135)**2-((y-a.shape[0]*.5)/120)**2)*.72; im=Image.fromarray(np.uint8(a+(255-a)*g))
    if condition=='noise':
        a=np.asarray(im,dtype=np.float32); noise=np.random.default_rng(r.randrange(2**32)).normal(0,9,a.shape); im=Image.fromarray(np.uint8(np.clip(a+noise,0,255)))
    return im
def run_tess(job):
    case, language=job
    st=time.perf_counter(); raw=''
    try:
        p=subprocess.run(['tesseract',case['png'],'stdout','--psm','6','-l',language,*(['--tessdata-dir',str(ROOT.parent/'app/src/main/assets/tessdata')] if language=='ocrb_int' else []),'-c','tessedit_char_whitelist=ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789<'],capture_output=True,text=True,timeout=15,env={**os.environ,'OMP_THREAD_LIMIT':'1'})
        raw='\n'.join(''.join(x.split()) for x in p.stdout.upper().splitlines() if x.strip())
    except (OSError,subprocess.TimeoutExpired):pass
    return {'id':case['id'],'engine':'tesseract-'+language,'raw':raw,'penalty':None,'ms':round((time.perf_counter()-st)*1000,1)}
def main():
    ap=argparse.ArgumentParser();ap.add_argument('--seed',type=int,default=20261224);ap.add_argument('--count',type=int,default=2,help='distinct document variants per format per split');ap.add_argument('--out',type=Path,default=ROOT/'results');ap.add_argument('--no-tess',action='store_true');ap.add_argument('--holdout-seed',type=int,help='use a new seed for every final evaluation');ap.add_argument('--fixtures',type=Path,help='JSON manifest of authorized fictional/specimen crops; never guest IDs');a=ap.parse_args()
    a.out.mkdir(parents=True,exist_ok=True)
    fonts=[(p,n) for p,n in FONTS if Path(p).exists()]
    if len(fonts)<2: raise SystemExit('Install fonts or edit FONTS. At least 2 required.')
    print('Fonts:',', '.join(n for p,n in fonts),flush=True)
    with tempfile.TemporaryDirectory() as td:
        base=Path(td); cases=[]; conditions=['clean','low_res','blur','skew','shadow','glare','noise']
        for split,seed in [('tune',a.seed),('holdout',a.holdout_seed if a.holdout_seed is not None else a.seed+1)]:
            r=random.Random(seed)
            for fmt in ('TD1','TD2','TD3'):
                for i in range(a.count):
                    raw=mrz(fmt,r); fp,fn=fonts[(i+(0 if split=='tune' else max(1,len(fonts)-2)))%len(fonts)];font=ImageFont.truetype(fp,66)
                    for condition in conditions:
                        cid=f'{split}-{fmt}-{i}-{condition}';im=render(raw,font,condition,r)
                        p=base/(cid+'.png');im.save(p);g=base/(cid+'.gray');g.write_bytes(im.tobytes())
                        cases.append(dict(id=cid,split=split,format=fmt,condition=condition,font=fn,expected=raw,png=str(p),gray=str(g),w=im.width,h=im.height))
            for i,condition in enumerate(['blank','broken_checksum','ordinary_text']):
                raw=mrz('TD3',r)
                if condition=='broken_checksum': raw=raw[:-1]+str((int(raw[-1])+1)%10)
                elif condition=='ordinary_text': raw='NOT A DOCUMENT\nNOT AN MRZ'
                else: raw='\n'
                im=render(raw,ImageFont.truetype(fonts[0][0],66),'clean',r)
                cid=f'{split}-negative-{i}';p=base/(cid+'.png');im.save(p);g=base/(cid+'.gray');g.write_bytes(im.tobytes())
                cases.append(dict(id=cid,split=split,format='negative',condition=condition,font=fonts[0][1],expected='',png=str(p),gray=str(g),w=im.width,h=im.height))
        if a.fixtures:
            # Manifest holds local paths/ground truth; never copied into result exports.
            fixture_rows=json.loads(a.fixtures.read_text())
            for i,item in enumerate(fixture_rows):
                if item.get('split') not in ('tune','holdout'):raise ValueError('Fixture split must be tune or holdout')
                expected=item['expected']
                fmt={ (30,30,30):'TD1',(36,36):'TD2',(44,44):'TD3'}.get(tuple(map(len,expected.splitlines())), 'negative')
                if expected and fmt=='negative':raise ValueError('Incorrect expected MRZ shape')
                im=Image.open(a.fixtures.parent/item['image']).convert('L')
                if im.width*im.height>16_000_000: raise ValueError('Fixture too large; crop MRZ first')
                cid=f"{item['split']}-fixture-{i}";p=base/(cid+'.png');im.save(p);g=base/(cid+'.gray');g.write_bytes(im.tobytes())
                cases.append(dict(id=cid,split=item['split'],format=fmt,condition='fixture',font='unknown',expected=expected,png=str(p),gray=str(g),w=im.width,h=im.height))
        manifest=base/'manifest.json';manifest.write_text(json.dumps(cases))
        output=base/'raw.json'
        subprocess.run(['node',str(ROOT/'grid_runner.js'),str(manifest),str(output)],check=True)
        data=json.loads(output.read_text())
        if shutil.which('tesseract') and not a.no_tess:
            with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex: data.extend(ex.map(run_tess,[(c,l) for c in cases for l in ('eng','ocrb_int')]))
        tpath=base/'engine_output.json';tpath.write_text(json.dumps(data));scores=base/'scores.json'
        subprocess.run(['node',str(ROOT/'grid_runner.js'),'score',str(manifest),str(tpath),str(scores)],check=True)
        rows=json.loads(scores.read_text())
    with (a.out/'metrics.csv').open('w',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(rows[0]));w.writeheader();w.writerows(rows)
    summary=[]
    for engine in sorted(set(x['engine'] for x in rows)):
        for split in ['tune','holdout']:
            rr=[x for x in rows if x['engine']==engine and x['split']==split];pos=[x for x in rr if x['format']!='negative']; neg=[x for x in rr if x['format']=='negative']
            summary.append(dict(engine=engine,split=split,n=len(pos),exact=sum(x['exact'] for x in pos),accepted_exact=sum(x['exact'] and x['accepted'] for x in pos),wrong_accepted=sum(x['accepted'] and not x['exact'] for x in pos),negative_n=len(neg),negative_accepted=sum(x['accepted'] for x in neg),p50_ms=round(statistics.median(x['ms'] for x in pos),1),p95_ms=sorted(x['ms'] for x in pos)[max(0,int(len(pos)*.95+.999)-1)]))
    # Only tune split ranks candidates; reserve holdout for evaluation of chosen candidate.
    tune=[x for x in summary if x['split']=='tune' and not x['wrong_accepted'] and not x['negative_accepted']]
    chosen=min(tune,key=lambda x:(-x['accepted_exact'],x['p95_ms'])) if tune else None
    holdout=next((x for x in summary if chosen and x['split']=='holdout' and x['engine']==chosen['engine']),None)
    baseline=next(x for x in summary if x['split']=='holdout' and x['engine']=='grid-1100')
    gate=bool(holdout and holdout['wrong_accepted']==0 and holdout['negative_accepted']==0 and holdout['accepted_exact']>=baseline['accepted_exact'])
    result={'seed':a.seed,'holdout_seed':a.holdout_seed if a.holdout_seed is not None else a.seed+1,'sample_count':len(cases),'selection':chosen['engine'] if chosen else None,'heldout_promotion_gate':gate,'gate_reason':'No incorrect checksum-passing candidates, no negative acceptance and no exact-match regression required. Device validation still required.','summary':summary}
    (a.out/'summary.json').write_text(json.dumps(result,indent=2));print(json.dumps(result,indent=2),flush=True)
if __name__=='__main__':main()
