"""Global dictation shortcut. Custom key names come only from the focused dialog."""
import ctypes as c
from ctypes import wintypes as w
import json, os
from pathlib import Path

RIGHT, CAPS = 0xA3, 0x14
DEFAULT = (RIGHT,0)
config = Path(os.environ['LOCALAPPDATA'])/'FnSquared'/'shortcut.json'
user = c.WinDLL('user32',use_last_error=True)
native = c.WinDLL(str(Path(__file__).with_suffix('.dll')))
native.releaseShortcut.restype=None

def valid(vk,mods):
    if type(vk)!=int or type(mods)!=int or not 1<=vk<=254 or not 0<=mods<=7: return False
    if vk in (CAPS,RIGHT): return mods==0
    if vk in (16,17,18,27,91,92,229,231) or 160<=vk<=165: return False
    if mods==2 and vk in map(ord,'ACVXYZ'): return False
    if vk==123 or (mods==1 and vk==115): return False  # F12, Alt+F4
    return bool(mods&3) or 112<=vk<=135 or vk in (19,45,145)

def label(vk,mods):
    if vk==RIGHT: return 'Правый Ctrl'
    if vk==CAPS: return 'Caps Lock'
    parts=[s for bit,s in [(2,'Ctrl'),(1,'Alt'),(4,'Shift')] if mods&bit]
    buf=c.create_unicode_buffer(80)
    code=user.MapVirtualKeyW(vk,4)
    user.GetKeyNameTextW(((code&255)<<16) | (1<<24 if code>255 else 0),buf,len(buf))
    return '+'.join(parts+[buf.value or f'VK {vk}'])

class Shortcut:
    def __init__(self):
        self.key=None
        # Ensure the owner has a message queue before the listener starts.
        msg=w.MSG(); user.PeekMessageW(c.byref(msg),None,0,0,0)
        try:
            saved=json.loads(config.read_text(encoding='utf-8'))
            if isinstance(saved,list) and len(saved)==2 and valid(*saved): self.key=tuple(saved)
        except (OSError,ValueError): pass
        if not self.bind(self.key or DEFAULT) and not self.bind(DEFAULT):
            raise RuntimeError('Не удалось назначить клавишу диктовки')
    def bind(self,key):
        vk,mods=key
        if not valid(vk,mods): return False
        ok=native.specialShortcut(vk) if vk in (RIGHT,CAPS) else user.RegisterHotKey(None,1,mods|0x4000,vk)
        if ok: self.key=key
        return bool(ok)
    def release(self):
        if self.key[0] in (RIGHT,CAPS): native.releaseShortcut()
        else: user.UnregisterHotKey(None,1)
    @property
    def name(self): return label(*self.key)
    def choose(self):
        import tkinter as tk
        previous=self.key
        root=tk.Tk(); root.title('Fn² · Клавиша диктовки'); root.resizable(False,False)
        root.attributes('-topmost',True)
        chosen=previous; saved=False
        display=tk.StringVar(value=self.name)
        note=tk.StringVar(value='Нажмите клавишу или сочетание. Esc — отмена.')
        tk.Label(root,textvariable=display,font=('Segoe UI',18,'bold')).pack(pady=(18,5))
        tk.Label(root,textvariable=note,width=57,wraplength=390,height=3).pack(padx=10)
        def pick(key):
            nonlocal chosen
            if not valid(*key):
                note.set('Для обычных клавиш добавьте Ctrl или Alt. Можно выбрать F1–F24, правый Ctrl или Caps Lock.')
                save_button.configure(state='disabled'); return
            chosen=key; display.set(label(*key)); save_button.configure(state='normal')
            note.set('Пока работает Fn², Caps Lock не меняет регистр.' if key[0]==CAPS else 'Нажмите «Сохранить» для подтверждения.')
        def pressed(e):
            if e.keycode==27: root.quit(); return 'break'
            if e.keycode==17:
                if user.GetAsyncKeyState(RIGHT)<0: pick(DEFAULT)
            elif e.keycode not in (16,18,91,92):
                mods=sum(bit for vk,bit in [(17,2),(18,1),(16,4)] if user.GetAsyncKeyState(vk)<0)
                pick((e.keycode,mods))
            return 'break'
        def save():
            nonlocal saved
            if not self.bind(chosen):
                note.set('Сочетание занято или недоступно. Попробуйте другое.'); return
            try:
                config.parent.mkdir(parents=True,exist_ok=True)
                tmp=config.with_suffix('.tmp'); tmp.write_text(json.dumps(chosen),encoding='utf-8'); tmp.replace(config)
            except OSError:
                self.release(); note.set('Не удалось записать настройки.'); return
            saved=True; root.quit()
        controls=tk.Frame(root); controls.pack(pady=(4,16))
        for title,cmd in [('Правый Ctrl',lambda:pick(DEFAULT)),('Caps Lock',lambda:pick((CAPS,0))),('Отмена',root.quit)]:
            tk.Button(controls,text=title,command=cmd).pack(side='left',padx=4)
        save_button=tk.Button(controls,text='Сохранить',command=save); save_button.pack(side='left',padx=4)
        for widget in controls.winfo_children(): widget.configure(takefocus=False)
        root.bind('<KeyPress>',pressed); root.protocol('WM_DELETE_WINDOW',root.quit)
        self.release()
        try:
            root.after(100,root.focus_force); root.mainloop()
        finally:
            root.destroy()
            if not saved and not self.bind(previous) and not self.bind(DEFAULT): raise RuntimeError('Клавиша недоступна')
            msg=w.MSG()
            while user.PeekMessageW(c.byref(msg),None,0x312,0x312,1): pass
