"""Fn² Windows preview. Only the registered shortcut starts microphone capture."""
import ctypes as c
from ctypes import wintypes as w
import os, queue, sys, threading, time, unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))  # trusted application files, even under python -I
user = c.WinDLL('user32', use_last_error=True)
user.GetForegroundWindow.restype = w.HWND
user.GetWindowThreadProcessId.argtypes = [w.HWND, c.c_void_p]
user.GetWindowLongW.argtypes = [w.HWND, c.c_int]
user.GetClassNameW.argtypes = [w.HWND, w.LPWSTR, c.c_int]
user.GetAsyncKeyState.restype = c.c_short

class Focus(c.Structure):
    _fields_ = [('size', w.DWORD), ('flags', w.DWORD)] + [(n, w.HWND) for n in ('active','focus','capture','menu','move','caret')] + [('rect',w.RECT)]

class Key(c.Structure):
    # INPUT on Win64: type + padding, then a 32-byte union containing KEYBDINPUT.
    _fields_ = [('type', w.DWORD), ('pad', w.DWORD), ('vk', w.WORD), ('scan', w.WORD),
                ('flags', w.DWORD), ('time', w.DWORD), ('extra', c.c_size_t), ('tail', c.c_uint64)]

def target():
    hwnd = user.GetForegroundWindow()
    if not hwnd: return None
    info = Focus(); info.size = c.sizeof(info)
    thread = user.GetWindowThreadProcessId(hwnd, None)
    if not thread or not user.GetGUIThreadInfo(thread, c.byref(info)) or not info.focus: return None
    name = c.create_unicode_buffer(256)
    if not user.GetClassNameW(info.focus, name, 256): return None
    if 'edit' in name.value.lower() and user.GetWindowLongW(info.focus,-16) & 0x20: return None
    return hwnd, info.focus, thread

def insert(text, origin):
    # Unicode keystrokes, never Return, never a clipboard replacement. No retries.
    if not origin or target()!=origin or any(user.GetAsyncKeyState(k)<0 for k in (16,17,18,32,91,92)): return False
    units = memoryview(text.encode('utf-16-le')).cast('H')
    events = (Key*(2*len(units)))()
    for i, unit in enumerate(units):
        events[2*i] = Key(type=1,scan=unit,flags=4)
        events[2*i+1] = Key(type=1,scan=unit,flags=6)
    return target()==origin and user.SendInput(len(events),events,c.sizeof(Key))==len(events)

def picture(color):
    im = Image.new('RGBA',(64,64),color)
    draw = ImageDraw.Draw(im)
    for x,h in zip((10,20,30,40,50),(12,26,44,32,16)):
        draw.rounded_rectangle((x,32-h//2,x+5,32+h//2),radius=2,fill='white')
    return im

def decode(engine, gate, audio, results):
    try:
        engine.reset(); gate.reset()
        for raw in iter(audio.get, None):
            speech = gate.filter(raw)
            if speech: engine.feed(speech)
        tail = gate.filter(b'',True)
        final = engine.feed(tail+bytes(10240),True) if gate.heard else ''
        results.put(('final',final))
    except Exception:
        results.put(('error','Не удалось распознать речь. Запустите диктовку ещё раз.'))

def run():
    from shortcut import Shortcut,valid,RIGHT,CAPS
    kernel=c.WinDLL('kernel32',use_last_error=True)
    kernel.CreateMutexW.restype=w.HANDLE
    mutex=kernel.CreateMutexW(None,False,'Local\\FnSquared.Dictation')
    if not mutex or c.get_last_error()==183: raise RuntimeError('Fn² уже запущена. Проверьте область уведомлений.')
    engine,gate = Engine(),SpeechGate()
    if '--smoke' in sys.argv:
        assert c.sizeof(Key)==40 and c.sizeof(Focus)==72
        assert valid(RIGHT,0) and valid(CAPS,0) and valid(119,0) and valid(32,3) and not valid(65,0)
        audio, results = queue.Queue(), queue.Queue()
        for _ in range(10): audio.put(bytes(3200))
        audio.put(None); decode(engine,gate,audio,results)
        assert results.get_nowait()==('final','')
        engine.reset(); engine.feed(bytes(32000)); engine.feed(bytes(10240),True)
        picture('#242639'); print('PASS: Windows runtime, VAD, ONNX and UI resources'); return
    shortcut=Shortcut()
    events = queue.Queue(); last=''; mic=None; busy=False; origin=None
    def enqueue(action):
        def handler(icon,item): events.put((action,None))
        return handler
    def copy():
        if not last: return
        import tkinter as tk
        root=tk.Tk(); root.withdraw()
        try: root.clipboard_clear(); root.clipboard_append(last); root.update()
        finally: root.destroy()
    from updates import Updates
    updates=Updates(events)
    idle,red,wait = [picture(col) for col in ('#3730a3','#dc2626','#b45309')]
    icon = pystray.Icon('FnSquared',idle,'Fn² · '+shortcut.name,pystray.Menu(
        pystray.MenuItem('Назначить клавишу…',enqueue('choose')),
        pystray.MenuItem('Скопировать последнюю диктовку',enqueue('copy')),
        pystray.MenuItem('Проверить обновления…',enqueue('update')),
        pystray.MenuItem('Проверять раз в сутки',enqueue('daily'),checked=lambda item:updates.daily),
        pystray.MenuItem('Выйти',enqueue('exit'))))
    threading.Thread(target=icon.run,daemon=True).start()
    msg=w.MSG()
    try:
        while True:
            updates.tick()
            if user.PeekMessageW(c.byref(msg),None,0x312,0x312,1): events.put(('toggle',None))
            if mic and time.monotonic()-started>180: events.put(('stop',None))
            try: action,value=events.get(timeout=0.025)
            except queue.Empty: continue
            if action=='exit': break
            if updates.installing: continue
            if action=='update':
                if busy: icon.notify('Сначала завершите диктовку.'); continue
                updates.check(); continue
            if action=='daily':
                try: updates.toggle(); icon.update_menu()
                except OSError: icon.notify('Не удалось записать настройки.')
                continue
            if action=='choose':
                if busy: icon.notify('Сначала завершите диктовку.'); continue
                if not updates.enter(): continue
                try: shortcut.choose(); icon.title='Fn² · '+shortcut.name
                finally: updates.leave()
                continue
            if action=='copy':
                try: copy()
                except Exception: icon.notify('Буфер обмена недоступен')
                continue
            if action in ('toggle','stop') and mic:
                mic.stop(); mic.close(); mic=None; audio.put(None)
                icon.icon=wait; icon.title='Fn² · Завершаю распознавание'
            elif action=='toggle' and not busy:
                if not updates.enter(): continue
                origin=target(); audio=queue.Queue(); lost=threading.Event()
                def capture(data,frames,timing,status):
                    if status: lost.set()
                    audio.put(bytes(data))
                try:
                    mic=sd.RawInputStream(samplerate=16000,channels=1,dtype='int16',blocksize=1600,callback=capture)
                    mic.start()
                except Exception:
                    if mic: mic.close()
                    mic=None; updates.leave(); icon.notify('Проверьте микрофон и разрешение на запись в Windows.'); continue
                started=time.monotonic(); busy=True; icon.icon=red; icon.title='Fn² · Запись · '+shortcut.name+' для остановки'
                threading.Thread(target=decode,args=(engine,gate,audio,events),daemon=True).start()
            elif action in ('error','final'):
                if mic: mic.close(); mic=None
                icon.icon=idle; icon.title='Fn² · '+shortcut.name; busy=False
                if action=='error' or not value:
                    updates.leave(); icon.notify(value or 'Речь не распознана'); continue
                last=''.join(' ' if unicodedata.category(x)=='Cc' else x for x in value).strip()
                deadline=time.monotonic()+0.45
                while time.monotonic()<deadline and any(user.GetAsyncKeyState(k)<0 for k in (16,17,18,shortcut.key[0])): time.sleep(.01)
                if lost.is_set() or time.monotonic()-started>=180 or not insert(last,origin):
                    icon.notify('Проверьте текст. Копия доступна в меню Fn².')
                updates.leave()
    finally:
        if mic: mic.close()
        shortcut.release(); icon.stop(); updates.close()

if __name__=='__main__':
    try:
        import sounddevice as sd, pystray
        from PIL import Image,ImageDraw
        from streaming import Engine,SpeechGate
        run()
    except Exception as exc:
        if '--smoke' in sys.argv: raise
        user.MessageBoxW(None,str(exc)[:500],'Fn² · Ошибка',16)
        sys.exit(1)
