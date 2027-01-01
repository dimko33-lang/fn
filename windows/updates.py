"""WinSparkle verifies Ed25519 signatures before offering the portable ZIP."""
import ctypes as c
import os, shutil, subprocess, tempfile, threading, time, zipfile
from pathlib import Path

ROOT=Path(__file__).resolve().parent
FEED=b'https://raw.githubusercontent.com/dimko33-lang/fn/main/updates/windows.xml'
PUBLIC_KEY=b'ogk9U+RPac/ktLWZqIt7G9rD7jxCAML+bLjKwTOo+PY='
BUILD=24
VERSION='3.5.1'

def stage(archive,root=ROOT):
    if root.is_symlink() or root.name.casefold()!='fn' or not (root/'Fn.exe').is_file():
        raise ValueError('Portable updates require a separate Fn folder')
    with zipfile.ZipFile(archive) as z:
        if sum(i.file_size for i in z.infolist())>1400*1024**2: raise ValueError('oversize')
        for item in z.infolist():
            name=item.filename.rstrip('/')
            if not name.startswith('Fn/') or any(ch in name for ch in ':\\') or any(part in ('','.','..') for part in name.split('/')):
                raise ValueError('Unexpected archive path')
        if int(z.read('Fn/build.txt'))<=BUILD: raise ValueError('Not a new Windows build')
        for name in ('Fn.exe','app.py','python/pythonw.exe','model/step.onnx','WinSparkle.dll','replace.exe'):
            if not z.getinfo('Fn/'+name).file_size: raise ValueError('Missing component')
        folder=Path(tempfile.mkdtemp(prefix='Fn-update-',dir=root.parent))
        try:
            z.extractall(folder)
            shutil.copyfile(root/'replace.exe',folder/'replace.exe')
        except Exception:
            shutil.rmtree(folder,ignore_errors=True); raise
    return folder

class Updates:
    def __init__(self,events):
        self.events=events
        self.lock=threading.Lock(); self.active=False; self.installing=False
        self.lib=c.CDLL(str(ROOT/'WinSparkle.dll'))
        self.pref=Path(os.environ['LOCALAPPDATA'])/'FnSquared'/'manual-updates'
        self.daily=not self.pref.exists()
        dll=self.lib
        dll.win_sparkle_set_app_details.argtypes=[c.c_wchar_p]*3
        dll.win_sparkle_set_app_details('FnSquared','Fn²',VERSION)
        dll.win_sparkle_set_app_build_version.argtypes=[c.c_wchar_p]
        dll.win_sparkle_set_app_build_version(str(BUILD))
        dll.win_sparkle_set_appcast_url(FEED)
        if dll.win_sparkle_set_eddsa_public_key(PUBLIC_KEY)!=1: raise RuntimeError('Invalid update key')
        dll.win_sparkle_set_update_check_interval(86400)
        # Let WinSparkle manage the first check. Tick for long-running tray sessions too.
        dll.win_sparkle_set_automatic_check_for_updates(int(self.daily))
        self.ready=c.CFUNCTYPE(c.c_int)(lambda: int(not self.active and not self.installing))
        self.run=c.CFUNCTYPE(c.c_int,c.c_wchar_p)(self.install)
        self.shutdown=c.CFUNCTYPE(None)(lambda:self.events.put(('exit',None)))
        dll.win_sparkle_set_can_shutdown_callback(self.ready)
        dll.win_sparkle_set_user_run_installer_callback(self.run)
        dll.win_sparkle_set_shutdown_request_callback(self.shutdown)
        dll.win_sparkle_get_last_check_time.restype=c.c_int64
        dll.win_sparkle_init()
        self.next_tick=time.monotonic()+3600
    def enter(self):
        with self.lock:
            if self.installing: return False
            self.active=True; return True
    def leave(self):
        with self.lock: self.active=False
    def toggle(self):
        if self.daily:
            self.pref.parent.mkdir(parents=True,exist_ok=True); self.pref.touch()
        else: self.pref.unlink(missing_ok=True)
        self.daily=not self.daily
        self.lib.win_sparkle_set_automatic_check_for_updates(int(self.daily))
    def tick(self):
        if self.daily and not self.active and not self.installing and time.monotonic()>=self.next_tick:
            self.next_tick=time.monotonic()+3600
            if time.time()-self.lib.win_sparkle_get_last_check_time()>=86400:
                self.lib.win_sparkle_check_update_without_ui()
    def check(self):
        self.lib.win_sparkle_check_update_with_ui()
    def install(self,archive):
        # Never return 0: a ZIP must not fall through to ShellExecute.
        with self.lock:
            if self.active or self.installing: return -1
            self.installing=True
        try:
            folder=stage(archive)
            subprocess.Popen([str(folder/'replace.exe'),str(os.getpid()),str(ROOT),str(folder/'Fn'),str(folder/'previous')],cwd=folder,creationflags=subprocess.CREATE_NO_WINDOW)
            return 1
        except Exception:
            self.installing=False; return -1
    def close(self):
        self.lib.win_sparkle_cleanup()
