import ctypes as c
from pathlib import Path
import re

class Manuscript:
    def __init__(self):
        self.raw=self.anchor=self.text='';self.pinned=None;self.review=False
    def edit(self,text):
        self.anchor=self.raw;self.pinned=self.text=text;self.review=False
    def accept(self,raw):
        self.raw=raw
        if self.pinned is None: self.text=raw;return
        self.review=False
        if not self.anchor: tail=' '+raw
        elif raw.startswith(self.anchor): tail=raw[len(self.anchor):]
        else:
            old=re.findall(r'\w+',self.anchor.lower()); new=list(re.finditer(r'\w+',raw))
            n=min(len(old),6); hits=[i for i in range(max(n,len(old)-6),min(len(new),len(old)+6)+1) if n and [w.group().lower() for w in new[i-n:i]]==old[-n:]]
            if len(hits)!=1: self.review=True;return
            tail=raw[new[hits[0]-1].end():]
            if self.anchor[-1] in '.,!?;:…': tail=tail.lstrip('.,!?;:…')
        if not self.pinned or self.pinned[-1] in '.,!?;:… \n': tail=tail.lstrip('.,!?;:…')
        if not self.pinned or self.pinned[-1].isspace(): tail=tail.lstrip()
        self.text=self.pinned+tail

class Live:
    def __init__(self):
        self.dll=c.CDLL(str(Path(__file__).with_suffix('.dll')))
        self.dll.live_start.argtypes=[c.c_void_p,c.c_wchar_p];self.dll.live_start.restype=c.c_void_p
        self.dll.live_show.argtypes=[c.c_wchar_p,c.c_wchar_p]
        self.buffer=c.create_unicode_buffer(200001);self.handle=None
    def start(self,origin,label):
        self.doc=Manuscript();self.label='●  '+label+'   ·   Запись'
        self.handle=self.dll.live_start(origin[0] if origin else None,self.label)
        return bool(self.handle)
    def poll(self):
        if not self.handle: return 0
        action=self.dll.live_poll()
        if self.dll.live_read(self.buffer,len(self.buffer)): self.doc.edit(self.buffer.value.replace('\r\n','\n'))
        return action
    def render(self,raw):
        previous=self.doc.text;self.doc.accept(raw)
        text=self.doc.text.replace('\n','\r\n') if self.doc.text!=previous else None
        self.dll.live_show(text,'Проверьте правку перед вставкой' if self.doc.review else self.label)
    def hide(self):
        if self.handle: self.dll.live_hide();self.handle=None
