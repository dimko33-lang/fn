"""Local GigaAM v4 E2E RNN-T. 16 kHz PCM in, stateful ONNX inference; no network."""
import sys,struct,json,wave,time
from pathlib import Path
import os
# The 64x161 mel filter is tiny: BLAS thread pools would spin between packets.
os.environ['OPENBLAS_NUM_THREADS']='1'
os.environ['VECLIB_MAXIMUM_THREADS']='1'
import numpy as np
import onnxruntime as rt

ROOT=Path(__file__).resolve().parent
MODEL=Path(sys.argv[2]) if len(sys.argv)>2 and sys.argv[1]=='--offsets' else ROOT/'model'
BLANK=1024
HANN=np.hanning(321)[:-1].astype('f')
freq=np.arange(161)*50
edges=700*(10**np.linspace(0,np.log10(1+8000/700),66)-1)
dist=edges[:,None]-freq
mel=np.maximum(0,np.minimum(-dist[:-2]/np.diff(edges)[:-1,None],dist[2:]/np.diff(edges)[1:,None])).astype('f')

def graph(key,threads,folder=None):
    opt=rt.SessionOptions(); opt.intra_op_num_threads=threads; opt.inter_op_num_threads=1
    opt.add_session_config_entry('session.intra_op.allow_spinning','0')
    sess=rt.InferenceSession(str((folder or MODEL)/(key+'.onnx')),sess_options=opt,providers=['CPUExecutionProvider'])
    names=[x.name for x in sess.get_inputs()]
    def run(*values): return sess.run(None,dict(zip(names,values,strict=True)))
    run.zeros=lambda first:[np.zeros(x.shape,'f') for x in sess.get_inputs()[first:]]
    return run

class Engine:
    def __init__(self,ms=320,threads=5,name='giga'):
        folder=MODEL;self.language=();self.blank=BLANK
        if name=='multi':
            if str(ROOT) not in sys.path:sys.path.insert(0,str(ROOT))
            import catalog
            folder=catalog.verified();self.blank=4026
            auto=np.zeros((1,32),'f');auto[0,0]=1;self.language=(auto,)
        head=ROOT/'dev' if name=='dev' else folder
        self.front=graph('frontend',1,folder); self.step=graph('step',threads,folder)
        self.decoder=graph('decoder',1,head); self.joint=graph('joint',1,head)
        self.pieces=(folder/'pieces.txt').read_text(encoding='utf-8').splitlines()
        if len(self.pieces)!=self.blank:raise ValueError('Wrong vocabulary')
        self.reset(ms)
    def reset(self,ms=None):
        if ms is not None:
            assert ms in (160,320,640)
            self.context=np.array([ms//40],dtype=np.int64); self.frames=ms//10
        self.audio=b''; self.fstate=self.front.zeros(2); self.cache=self.step.zeros(5+len(self.language))
        self.position=np.array([0],dtype=np.int64); self.valid=np.array([0],dtype=np.int64); self.tokens=[]
        self.pred,self.h,self.c=self.decoder(np.array([[self.blank]],dtype=np.int64),np.zeros((1,1,320),'f'),np.zeros((1,1,320),'f'))
    def block(self,raw,n):
        x=np.frombuffer(raw,'<i2').astype('f')/32768
        windows=np.lib.stride_tricks.sliding_window_view(x,320)[::160][:n]
        spec=np.abs(np.fft.rfft(windows*HANN,axis=1))**2
        features=np.zeros((1,64,self.frames),'f')
        features[0,:,:n]=np.log(np.clip(mel@spec.T,1e-9,1e9))
        pre,counts,*self.fstate=self.front(features,np.array([n],dtype=np.int64),*self.fstate)
        enc,length,self.position,self.valid,*self.cache=self.step(pre,counts,self.context,self.position,self.valid,*self.language,*self.cache)
        for i in range(int(length[0])):
            frame=np.ascontiguousarray(enc[:,:,i:i+1])
            for _ in range(10):
                k=int(self.joint(frame,self.pred.transpose(0,2,1))[0].argmax())
                if k==self.blank: break
                self.tokens.append(self.pieces[k])
                self.pred,self.h,self.c=self.decoder(np.array([[k]],dtype=np.int64),self.h,self.c)
    def feed(self,raw,final=False):
        self.audio+=raw
        old=len(self.tokens)
        size=self.frames*320
        while len(self.audio)>=size+320:
            self.block(self.audio[:size+320],self.frames); self.audio=self.audio[size:]
        if final:
            n=len(self.audio)//320-1
            if n>0: self.block(self.audio,n)
            self.audio=b''
        if final or old!=len(self.tokens): return ''.join(self.tokens).replace('▁',' ').strip()
        return None

def reply(code,text=''):
    b=json.dumps([code,text],ensure_ascii=False).encode()
    sys.stdout.buffer.write(struct.pack('<I',len(b))+b); sys.stdout.buffer.flush()

class SpeechGate:
    # Silero consumes 512 samples (32 ms) per score. Keep a short pre-roll so
    # requiring four speech frames does not remove a word's initial consonant.
    def __init__(self):
        if sys.platform == 'win32':
            native=ROOT/'native'
            self.dll_dir=os.add_dll_directory(str(native))
            os.environ['TRANSCRIBE_LIBRARY']=str(native/'transcribe.dll')
        import transcribe_cpp as tc
        weights=ROOT/'silero.gguf'
        self.model=tc.Model(weights,backend='cpu')
        self.vad=self.model.vad_session(n_threads=1)
        self.reset()
    def reset(self):
        self.vad.stream_reset()
        self.pending=self.preroll=b''
        self.voiced=self.quiet=0
        self.open=self.heard=False
    def filter(self,raw,final=False):
        self.pending+=raw
        out=bytearray()
        scores=self.vad.stream_feed(np.frombuffer(raw,'<i2').astype('f')/32768).probs if raw else ()
        if final: scores+=self.vad.stream_flush().probs
        for p in scores:
            frame,self.pending=self.pending[:1024],self.pending[1024:]
            if self.open:
                self.quiet=self.quiet+1 if p<0.35 else 0
                out.extend(frame)
                if self.quiet>=16:
                    self.open=False; self.voiced=0
            else:
                self.preroll=(self.preroll+frame)[-10240:]
                self.voiced=self.voiced+1 if p>=0.5 else 0
                if self.voiced>=4:
                    self.open=self.heard=True; self.quiet=0
                    out.extend(self.preroll); self.preroll=b''
        return bytes(out)

class Giga:
    def __init__(self,name='giga'):
        if name=='nemo':
            if str(ROOT) not in sys.path:sys.path.insert(0,str(ROOT))
            import catalog
            from nemotron import Nemotron
            self.engine=Nemotron(catalog.verified(name),graph)
        else:self.engine=Engine(name=name)
        self.gate=SpeechGate()
        self.bypass=False
    def reset(self):
        self.engine.reset(); self.gate.reset()
    def feed(self,raw):
        if self.bypass:
            return self.engine.feed(raw) if raw else self.engine.feed(bytes(10240),True)
        if not raw:
            # Pad the last syllable when recording stops mid-block.
            tail=self.gate.filter(b'',True)
            return self.engine.feed(tail+bytes(10240),True) if self.gate.heard else ''
        speech=self.gate.filter(raw)
        return self.engine.feed(speech) if speech else None
    def close(self): pass

def recognizer(name):
    if name in ('giga','dev','multi','nemo'): return Giga(name)
    if name!='tiny': raise ValueError('Unknown engine')
    if str(ROOT) not in sys.path: sys.path.insert(0,str(ROOT))
    from tiny_engine import Tiny
    return Tiny()

def serve(engine):
    source=sys.stdin.buffer; reply('ready')
    while True:
        h=source.read(4)
        if len(h)!=4: return
        size,=struct.unpack('<I',h)
        if size in (0xffffffff,0xfffffffe):
            if isinstance(engine,Giga):engine.bypass=size==0xfffffffe
            engine.reset(); reply('reset')
        elif size==0: reply('final',engine.feed(b''))
        else:
            if size>65536 or size%2: return
            raw=source.read(size)
            if len(raw)!=size: return
            update=engine.feed(raw)
            if update is not None: reply('partial',update)
            else: reply('ok')

if __name__=='__main__':
    if '--bench' in sys.argv:
        import resource  # macOS benchmark only
        with wave.open(str(ROOT.parent/'bench/sample.wav')) as w: raw=w.readframes(w.getnframes())
        start=time.perf_counter(); engine=Engine(320,int(sys.argv[2])); print('load',time.perf_counter()-start)
        for ms in (320,160,640):
            engine.reset(ms); start=time.perf_counter(); first=None; count=0
            for i in range(0,len(raw),3200):
                block=raw[i:i+3200]; t=time.perf_counter(); text=engine.feed(block)
                if text:
                    if first is None: first=(i+len(block))/32000+time.perf_counter()-t
                    count+=1
            t=time.perf_counter(); value=engine.feed(b'',True)
            print('context',ms,'first',first,'updates',count,'total',time.perf_counter()-start,'flush',time.perf_counter()-t,'rss',resource.getrusage(resource.RUSAGE_SELF).ru_maxrss//2**20,value,flush=True)
    else: serve(recognizer(next((m for m in ('tiny','dev','multi','nemo') if '--'+m in sys.argv),'giga')))
