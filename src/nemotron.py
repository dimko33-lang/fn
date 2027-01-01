"""CPU streaming for onnx-community Nemotron 3.5 ASR 0.6B INT4, 560 ms export."""
import numpy as np

# Slaney scale, area-normalised triangles and centered 25 ms Hann frames.
_m=np.linspace(0,15+27*np.log(8)/np.log(6.4),130)
_hz=np.where(_m<15,_m*1000/15,1000*np.exp((_m-15)*np.log(6.4)/27))
_d=_hz[:,None]-np.fft.rfftfreq(512,1/16000)
_width=np.diff(_hz)[:,None]
MEL=(np.maximum(0,np.minimum(-_d[:-2]/_width[:-1],_d[2:]/_width[1:]))*2/(_hz[2:]-_hz[:-2])[:,None]).astype('f')
WINDOW=np.hanning(400).astype('f')
BLANK=13087
STEP=56*160

class Nemotron:
    def __init__(self,folder,graph):
        self.pieces=(folder/'vocab.txt').read_text(encoding='utf-8').splitlines()
        if len(self.pieces)!=BLANK+1 or self.pieces[-1]!='<blank>':raise ValueError('Wrong vocabulary')
        self.encoder=graph('encoder',5,folder)
        self.decoder=graph('decoder',1,folder)
        self.joint=graph('joint',1,folder)
        self.language=np.array([11],np.int64)  # ru-RU
        self.reset()

    def reset(self):
        self.last=0.;self.samples=np.zeros(200,'f');self.tokens=[]
        self.history=np.zeros((9,128),'f')
        self.cache=[np.zeros((1,24,56,1024),'f'),np.zeros((1,24,1024,8),'f'),np.zeros(1,np.int64)]
        state=np.zeros((2,1,640),'f')
        self.pred,self.h,self.c=self.decoder(np.array([[BLANK]],np.int64),state,state)

    def block(self):
        windows=np.lib.stride_tricks.sliding_window_view(self.samples[:STEP+240],400)[::160]
        spec=np.abs(np.fft.rfft(windows*WINDOW,n=512,axis=1))**2
        features=np.log(spec@MEL.T+2**-24).astype('f')
        batch=np.concatenate((self.history,features))[None]
        self.history=features[-9:].copy()
        frames,length,*self.cache=self.encoder(batch,np.array([65],np.int64),*self.cache,self.language)
        for i in range(int(length[0])):
            for _ in range(10):
                k=int(self.joint(frames[:,i:i+1],self.pred.transpose(0,2,1))[0].argmax())
                if k==BLANK:break
                piece=self.pieces[k]
                if not piece.startswith('<'):self.tokens.append(piece)
                self.pred,self.h,self.c=self.decoder(np.array([[k]],np.int64),self.h,self.c)

    def feed(self,raw,final=False):
        old=len(self.tokens)
        x=np.frombuffer(raw,'<i2').astype('f')/32768
        if len(x):
            prev=x[-1];x[1:]-=0.97*x[:-1];x[0]-=0.97*self.last;self.last=prev
            self.samples=np.concatenate((self.samples,x))
        if final:self.samples=np.pad(self.samples,(0,STEP+40))
        while len(self.samples)>=STEP+240:
            self.block();self.samples=self.samples[STEP:]
        if final or old!=len(self.tokens):return ' '.join(''.join(self.tokens).replace('▁',' ').split())
