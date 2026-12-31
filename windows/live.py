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

class Direct:
    # Standard Win32 Edit/RichEdit only. Messages below WM_USER are marshalled
    # by USER32; never emulate Backspace or replace the entire document.
    def __init__(self,user,target,origin):
        self.user,self.target,self.origin=user,target,origin
        self.h=origin[1]; self.failed=False;self.text=''
        self.send=user.SendMessageTimeoutW
        self.send.argtypes=[c.c_void_p,c.c_uint,c.c_size_t,c.c_size_t,c.c_uint,c.c_uint,c.POINTER(c.c_size_t)]
        self.send.restype=c.c_ssize_t
        name=c.create_unicode_buffer(256)
        user.GetClassNameW(self.h,name,256)
        if name.value.lower() not in ('edit','richedit20w','richedit50w') or user.GetWindowLongW(self.h,-16)&0x820: raise ValueError()
        if self.msg(0xd2): raise ValueError()  # EM_GETPASSWORDCHAR
        self.expected,self.anchor,end=self.state()
        if end!=self.anchor or end*2>len(self.expected): raise ValueError()
        # RichEdit offsets count CRLF differently from WM_GETTEXT.
        if name.value.lower()!='edit' and '\r' in self.expected.decode('utf-16-le'): raise ValueError()
    def msg(self,code,a=0,b=0):
        result=c.c_size_t()
        if not self.send(self.h,code,a,b,0x22,150,c.byref(result)): raise ValueError()
        return result.value
    def state(self):
        if self.target()!=self.origin or self.msg(0xd2) or self.msg(14)>65534: raise ValueError()
        buf=c.create_unicode_buffer(65536);n=self.msg(13,len(buf),c.addressof(buf))
        sel=self.msg(0xb0)
        if sel>=0xffffffff or n>=65535: raise ValueError()
        return c.string_at(buf,n*2),sel&65535,sel>>16
    def write(self,text):
        if self.failed: return False
        try:
            text=re.sub(r'[\x00-\x1f\x7f]',' ',text)
            end=self.anchor+len(self.text.encode('utf-16-le'))//2
            if self.state()!=(self.expected,end,end): raise ValueError()
            if text==self.text:return True
            data=text.encode('utf-16-le');start=self.anchor*2
            after=self.expected[:start]+data+self.expected[end*2:]
            if len(after)>131068:raise ValueError()
            append=text.startswith(self.text)
            if not append:self.msg(0xb1,self.anchor,end)
            if self.state()!=(self.expected,end if append else self.anchor,end):raise ValueError()
            value=c.create_unicode_buffer(text[len(self.text):] if append else text)
            self.msg(0xc2,1,c.addressof(value))
            end=self.anchor+len(data)//2
            if self.state()!=(after,end,end):raise ValueError()
            self.expected,self.text=after,text
            return True
        except (ValueError,OSError):
            self.failed=True;return False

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
