"""TinyASR C API. One local model and one stateful session per dictation."""
import ctypes as c
import json
from pathlib import Path
import sys
import numpy as np

class Tiny:
    def __init__(self):
        root=Path(__file__).resolve().parent/'tiny'
        self.lib=c.CDLL(str(root/('tinyasr.dll' if sys.platform=='win32' else 'libtinyasr.dylib')))
        self.model=self.session=None
        ptr,string,size,num=c.c_void_p,c.c_char_p,c.c_size_t,c.c_uint32
        def fn(name,result,*args):
            func=getattr(self.lib,'tinyasr_'+name)
            func.restype=result; func.argtypes=args
            return func
        load=fn('load_file',ptr,string,string,string,size)
        para=fn('set_para_file',c.c_int,ptr,string,string,size)
        self.release=fn('free',None,ptr)
        self.new=fn('session_new',ptr,ptr,string,ptr,num,c.c_int,string,size)
        self.push=fn('session_push',string,ptr,ptr,size)
        self.finish=fn('session_finish',string,ptr)
        self.discard=fn('session_free',None,ptr)
        self.err=c.create_string_buffer(1024)
        def path(name): return str(root/name).encode('utf-8')
        self.model=load(path('en-ru-uk.tzf'),path('silero_vad.onnx'),self.err,len(self.err))
        if not self.model: raise RuntimeError(self.err.value)
        fn('set_threads',None,ptr,num)(self.model,5)
        if not para(self.model,path('tinypar.tpar'),self.err,len(self.err)):
            self.close(); raise RuntimeError(self.err.value)
        self.reset()

    def close(self):
        if self.session: self.discard(self.session); self.session=None
        if self.model: self.release(self.model); self.model=None

    def reset(self):
        if self.session: self.discard(self.session)
        self.session=self.new(self.model,b'ru',None,4,0,self.err,len(self.err))
        if not self.session: raise RuntimeError(self.err.value)
        self.words=[]; self.draft=[]; self.last=''

    def feed(self,pcm):
        if pcm:
            floats=np.frombuffer(pcm,'<i2').astype('f')/32768
            events=json.loads(self.push(self.session,floats.ctypes.data,len(floats)))
            if not events: return None
        else:
            events=json.loads(self.finish(self.session))
            self.discard(self.session); self.session=None
        for event in events:
            if event['type']=='commit': self.words.extend(event['words']); self.draft=[]
            elif event['type']=='replace': self.words=event['words']; self.draft=[]
            elif event['type']=='partial': self.draft=event['open']+event['tail']
        text=''.join(('' if word.get('join') else ' ')+word['text'] for word in self.words+(self.draft if pcm else [])).strip()
        if pcm and text==self.last: return None
        self.last=text
        return text
