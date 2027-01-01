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

def decode(engine, audio, results):
    try:
        engine.reset()
        for raw in iter(audio.get,None):
            partial=engine.feed(raw)
            if partial is not None: results.put(('partial',partial))
        results.put(('final',engine.feed(b'')))
    except Exception:
        results.put(('error','Не удалось распознать речь. Запустите диктовку ещё раз.'))

def run():
    from shortcut import Shortcut,valid,RIGHT,CAPS
    kernel=c.WinDLL('kernel32',use_last_error=True)
    kernel.CreateMutexW.restype=w.HANDLE
    mutex=kernel.CreateMutexW(None,False,'Local\\FnSquared.Dictation')
    if not mutex or c.get_last_error()==183: raise RuntimeError('Fn² уже запущена. Проверьте область уведомлений.')
    from live import Live,Direct
    live=Live(); review=False; intent=0
    user.SetForegroundWindow.argtypes=[w.HWND]
    pref=Path(os.environ['LOCALAPPDATA'])/'FnSquared'/'tiny'
    direct_pref=pref.with_name('direct'); direct_mode=direct_pref.exists(); direct=None
    import catalog
    selection=pref.with_name('model.txt')
    labels={'giga':'GigaAM v4','tiny':'TinyASR · Telegram','dev':'GigaAM Dev · ИТ-термины','multi':'GigaAM Multi · 21 язык','nemo':'NVIDIA Nemotron · русский'}
    packs={'multi':('Multi',802,'Tdhdcd'),'nemo':('Nemotron',790,'onnx-community, INT4, экспериментальная версия с подсказкой русского языка')}
    model='tiny' if pref.exists() else 'giga'
    if selection.is_file():
        saved=selection.read_text(encoding='ascii',errors='ignore').strip()
        if saved in labels:model=saved
    try: engine=recognizer(model)
    except Exception:
        if model not in ('dev','multi','nemo'):raise
        model='giga';engine=recognizer(model)
    downloading=False;progress=0
    if '--smoke' in sys.argv:
        assert c.sizeof(Key)==40 and c.sizeof(Focus)==72
        assert valid(RIGHT,0) and valid(CAPS,0) and valid(119,0) and valid(32,3) and not valid(65,0)
        for name in labels:
            if name in packs and not catalog.installed(name):continue
            test=recognizer(name); audio,results=queue.Queue(),queue.Queue()
            for _ in range(10): audio.put(bytes(3200))
            audio.put(None); decode(test,audio,results); test.close()
            assert results.get_nowait()==('final','')
        assert live.start(None,'Тест'); live.render('Проверка окна'); live.poll(); live.hide()
        picture('#242639'); print('PASS: Windows runtime, VAD, ONNX and UI resources'); return
    shortcut=Shortcut()
    events = queue.Queue(); last=''; mic=None; busy=False; origin=None
    def enqueue(action):
        def handler(icon,item): events.put((action,None))
        return handler
    def fetch_pack(key):
        try:
            catalog.download(lambda p: events.put(('progress',p)) if p%5==0 else None,key)
            events.put(('downloaded',True))
        except Exception:events.put(('downloaded',False))
    def pack_item(key):
        name,size,_=packs[key]
        def title(item):
            if downloading==key:return f'Загружаю {name} · {progress}%'
            return labels[key] if catalog.installed(key) else f'Скачать {labels[key]} · {size} МБ…'
        return pystray.MenuItem(title,enqueue(key),radio=True,checked=lambda item:model==key,enabled=lambda item:not downloading)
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
        pystray.MenuItem('Способ ввода',pystray.Menu(
            pystray.MenuItem('В окне редактора',enqueue('editor'),radio=True,checked=lambda item:not direct_mode),
            pystray.MenuItem('Прямо в поле',enqueue('direct'),radio=True,checked=lambda item:direct_mode))),
        pystray.MenuItem('Модель',pystray.Menu(
            pystray.MenuItem(labels['giga'],enqueue('giga'),radio=True,checked=lambda item:model=='giga'),
            pystray.MenuItem(labels['tiny'],enqueue('tiny'),radio=True,checked=lambda item:model=='tiny'),
            pystray.MenuItem(labels['dev'],enqueue('dev'),radio=True,checked=lambda item:model=='dev'),
            pack_item('multi'),pack_item('nemo'),
            pystray.MenuItem('Удалить Nemotron с диска…',enqueue('remove_nemo'),visible=lambda item:catalog.installed('nemo') and model!='nemo'),
            pystray.MenuItem('Удалить Multi с диска…',enqueue('remove_multi'),visible=lambda item:catalog.installed() and model!='multi'))),
        pystray.MenuItem('Назначить клавишу…',enqueue('choose')),
        pystray.MenuItem('Скопировать последнюю диктовку',enqueue('copy')),
        pystray.MenuItem('Проверить обновления…',enqueue('update')),
        pystray.MenuItem('Проверять раз в сутки',enqueue('daily'),checked=lambda item:updates.daily),
        pystray.MenuItem('Поговорить с Никитой…',enqueue('chat')),
        pystray.MenuItem('Выйти',enqueue('exit'))))
    threading.Thread(target=icon.run,daemon=True).start()
    msg=w.MSG()
    try:
        while True:
            updates.tick()
            button=live.poll()
            if button:
                intent=button
                if mic: events.put(('stop',None))
                elif review: events.put(('confirm',None))
            if user.PeekMessageW(c.byref(msg),None,0x312,0x312,1): events.put(('toggle',None))
            if mic and time.monotonic()-started>180: events.put(('stop',None))
            try: action,value=events.get(timeout=0.025)
            except queue.Empty: continue
            if action=='exit': break
            if updates.installing: continue
            if action in ('direct','editor'):
                if busy: icon.notify('Сначала завершите диктовку.'); continue
                try:
                    direct_pref.parent.mkdir(parents=True,exist_ok=True)
                    if action=='direct': direct_pref.touch()
                    else: direct_pref.unlink(missing_ok=True)
                    direct_mode=action=='direct';icon.update_menu()
                except OSError: icon.notify('Не удалось записать настройки.')
                continue
            if action=='progress':
                progress=value;icon.update_menu();continue
            if action=='downloaded':
                name=packs[downloading][0];downloading=False;icon.update_menu()
                icon.notify(f'{name} загружена. Выберите её в меню «Модель».' if value else f'Не удалось скачать {name}. Проверьте сеть и свободное место.');continue
            if action in ('remove_multi','remove_nemo') or (action in packs and not catalog.installed(action)):
                key=action.removeprefix('remove_')
                if busy or downloading or model==key:continue
                name,size,source=packs[key];remove=action!=key
                prompt=f'Удалить {name} и освободить {size} МБ?' if remove else f'Скачать {labels[key]} ({size} МБ) с Hugging Face? ONNX: {source}.'
                if user.MessageBoxW(None,prompt,'Fn²',0x10024)!=6:continue
                if remove:
                    try: catalog.remove(key)
                    except OSError: icon.notify(f'Не удалось удалить {name}.')
                else:
                    progress=0;downloading=key;threading.Thread(target=fetch_pack,args=(key,),daemon=True).start()
                icon.update_menu();continue
            if action in labels:
                if busy: icon.notify('Сначала завершите диктовку.'); continue
                if action==model or not updates.enter(): continue
                try:
                    next_engine=recognizer(action)
                    pref.parent.mkdir(parents=True,exist_ok=True)
                    tmp=selection.with_suffix('.tmp');tmp.write_text(action,encoding='ascii');tmp.replace(selection)
                    engine.close();engine=next_engine;model=action;icon.update_menu()
                    icon.notify('Выбрана модель: '+labels[model])
                except Exception: icon.notify('Ошибка смены модели.')
                finally: updates.leave()
                continue
            if action=='chat':
                if busy: icon.notify('Сначала завершите диктовку.'); continue
                try: os.startfile('https://t.me/+qVu-MWiMnkxiNjNi')
                except OSError: icon.notify('Не удалось открыть LightRoom в Telegram.')
                continue
            if action=='update_failed':
                icon.notify('Не удалось собрать обновление. Скачайте полный ZIP с github.com/dimko33-lang/fn.'); continue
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
            if action=='partial':
                if direct is not None:
                    if value and not direct.failed and not direct.write(value) and mic: events.put(('stop',None))
                elif intent!=3: live.render(value)
                continue
            if action in ('toggle','stop') and mic:
                mic.stop(); mic.close(); mic=None; audio.put(None)
                icon.icon=wait; icon.title='Fn² · Завершаю распознавание'
            elif action=='toggle' and not busy:
                if not updates.enter(): continue
                origin=target(); audio=queue.Queue(); lost=threading.Event();intent=0
                direct=None
                if direct_mode and origin:
                    try: direct=Direct(user,target,origin)
                    except (ValueError,OSError): pass
                if direct is None and not live.start(origin,labels[model]):
                    updates.leave();icon.notify('Не удалось открыть окно диктовки.');continue
                def capture(data,frames,timing,status):
                    if status: lost.set()
                    audio.put(bytes(data))
                try:
                    mic=sd.RawInputStream(samplerate=16000,channels=1,dtype='int16',blocksize=1600,callback=capture)
                    mic.start()
                except Exception:
                    if mic: mic.close()
                    mic=None; live.hide(); updates.leave(); icon.notify('Проверьте микрофон и разрешение на запись в Windows.'); continue
                started=time.monotonic(); busy=True; icon.icon=red; icon.title='Fn² · Запись · '+shortcut.name+' для остановки'
                threading.Thread(target=decode,args=(engine,audio,events),daemon=True).start()
            elif action in ('error','final') or (review and action in ('confirm','toggle')):
                if mic: mic.close(); mic=None
                icon.icon=idle; icon.title='Fn² · '+shortcut.name
                if direct is not None:
                    last=(value if action=='final' else '') or direct.text
                    if action=='error' or not value or lost.is_set() or not direct.write(value):
                        icon.notify('Проверьте ввод · итог в меню Fn²' if last else 'Речь не распознана')
                    direct=None;busy=False;updates.leave();continue
                if action=='final' and intent!=3: live.render(value)
                if not review and intent!=3 and (action=='error' or live.doc.review or lost.is_set() or time.monotonic()-started>=180):
                    live.dll.live_show(None,'Проверьте текст · вставка только по кнопке')
                    review=True;intent=0;continue
                if review and action=='toggle': continue
                review=busy=False
                if intent==3 or not live.doc.text.strip():
                    live.hide();updates.leave();continue
                last=live.doc.text.strip()
                if origin and user.GetForegroundWindow()==live.handle:
                    user.SetForegroundWindow(origin[0])
                live.hide()
                if intent==2:
                    try: copy()
                    except Exception: icon.notify('Буфер обмена недоступен')
                else:
                    deadline=time.monotonic()+0.45
                    while time.monotonic()<deadline and any(user.GetAsyncKeyState(k)<0 for k in (16,17,18,shortcut.key[0])): time.sleep(.01)
                    safe=''.join(' ' if unicodedata.category(x)=='Cc' else x for x in last)
                    if not insert(safe,origin): icon.notify('Текст доступен в меню Fn² → Скопировать последнюю диктовку.')
                updates.leave()
    finally:
        if mic: mic.close()
        shortcut.release(); icon.stop(); updates.close()

if __name__=='__main__':
    try:
        import sounddevice as sd, pystray
        from PIL import Image,ImageDraw
        from streaming import recognizer
        run()
    except Exception as exc:
        if '--smoke' in sys.argv: raise
        user.MessageBoxW(None,str(exc)[:500],'Fn² · Ошибка',16)
        sys.exit(1)
