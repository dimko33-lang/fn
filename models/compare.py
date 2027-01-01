"""Local desktop benchmark. No microphone, storage of audio or network access."""
import argparse,json,os,re,struct,subprocess,sys,time,wave
from pathlib import Path


def wer(reference,text):
    def words(s):return re.findall(r'\w+',s.casefold().replace('ё','е'))
    ref,hyp=words(reference),words(text)
    if not ref:raise ValueError('Empty reference')
    row=list(range(len(hyp)+1))
    for i,word in enumerate(ref,1):
        prev=row;row=[i]
        for j,token in enumerate(hyp,1):row.append(min(prev[j]+1,row[-1]+1,prev[j-1]+(word!=token)))
    return round(row[-1]*100/len(ref),2)


def compare(root,name,raw,bypass=False):
    mac=sys.platform=='darwin'
    runtime=root/'runtime'/os.uname().machine if mac else root/'python'
    python=runtime/'python/bin/python3.12' if mac else runtime/'python.exe'
    env=os.environ.copy()
    if mac:env['TRANSCRIBE_LIBRARY']=str(runtime/'libtranscribe.dylib')
    start=time.perf_counter()
    with subprocess.Popen([python,'-IB',root/'streaming.py','--'+name],env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE) as proc:
        def request(code,chunk=None):
            if chunk is not None:
                proc.stdin.write(struct.pack('<I',len(chunk))+chunk);proc.stdin.flush()
            size,=struct.unpack('<I',proc.stdout.read(4));kind,text=json.loads(proc.stdout.read(size))
            if kind not in code:raise RuntimeError(kind)
            return text
        request(('ready',))
        if bypass:
            proc.stdin.write(struct.pack('<I',0xfffffffe));proc.stdin.flush();request(('reset',))
        ready=time.perf_counter();first=None;updates=0
        previous='';revisions=0;first_compute=None;available=0.0
        for i in range(0,len(raw),3200):
            chunk=raw[i:i+3200]
            before=time.perf_counter();current=request(('ok','partial'),chunk);cost=time.perf_counter()-before
            audio=(i+len(chunk))/32000
            available=max(audio,available)+cost
            if current:
                updates+=1
                if first is None:first=round(audio,3);first_compute=round(available,3)
                if previous and not current.startswith(previous):revisions+=1
                previous=current
        before=time.perf_counter();text=request(('final',),b'');end=time.perf_counter()
        elapsed=end-ready;proc.stdin.close()
        if proc.wait()!=0:raise RuntimeError(name)
    return dict(model=name,filter='Tiny' if name=='tiny' else 'raw' if bypass else 'Silero',load_s=round(ready-start,3),compute_s=round(elapsed,3),
                rtf=round(elapsed*32000/len(raw),4),first_audio_s=first,estimated_first_s=first_compute,
                final_ms=round((end-before)*1000,1),updates=updates,partial_revisions=revisions,
                final_revised=bool(previous and not text.startswith(previous)),text=text)


def main():
    cli=argparse.ArgumentParser(description='Compare installed Fn² models on the same mono 16 kHz PCM16 WAV file')
    cli.add_argument('resources',type=Path);cli.add_argument('wav',type=Path)
    cli.add_argument('models',nargs='+',choices=['giga','tiny','dev','multi','nemo'])
    cli.add_argument('--reference',type=Path,help='Optional UTF-8 reference transcript')
    cli.add_argument('--compare-filter',action='store_true',help='Also run without Silero (Mac 3.8+, except Tiny)')
    args=cli.parse_args()
    if args.compare_filter and sys.platform!='darwin':cli.error('--compare-filter needs Mac 3.8+')
    with wave.open(str(args.wav)) as f:
        if f.getparams()[:3]!=(1,2,16000) or not 0<f.getnframes()<=16000*180:cli.error('Expected 1–180 s of mono 16 kHz PCM16 WAV')
        raw=f.readframes(f.getnframes())
    ref=args.reference.read_text(encoding='utf-8') if args.reference else None
    for name in args.models:
        for bypass in ([False,True] if args.compare_filter and name!='tiny' else [False]):
            result=compare(args.resources.resolve(),name,raw,bypass)
            if ref is not None:result['wer_percent']=wer(ref,result['text'])
            print(json.dumps(result,ensure_ascii=False),flush=True)

if __name__=='__main__':main()
