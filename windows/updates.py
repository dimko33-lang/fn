"""WinSparkle verifies Ed25519 signatures before offering the portable ZIP."""
import ctypes as c
import hashlib, json, os, shutil, subprocess, tempfile, threading, time, zipfile
from pathlib import Path

ROOT=Path(__file__).resolve().parent
FEED=b'https://raw.githubusercontent.com/dimko33-lang/fn/main/updates/windows-small.xml'
PUBLIC_KEY=b'ogk9U+RPac/ktLWZqIt7G9rD7jxCAML+bLjKwTOo+PY='
BUILD=26
VERSION='3.7'

# WinSparkle authenticates the whole archive, including this reuse manifest.
# Only copy files named by the signed release, never overlay an installation tree.
REUSE='Fn/reuse.json'
def reuse(z,root,folder):
    if REUSE not in z.namelist():return
    if z.getinfo(REUSE).file_size>2*1024**2:raise ValueError('Large manifest')
    records=json.loads(z.read(REUSE))
    if not isinstance(records,dict):raise ValueError('Unexpected manifest')
    root=root.resolve(strict=True)
    total=sum(i.file_size for i in z.infolist())
    for name,digest in records.items():
        parts=name.split('/')
        if (len(parts)<2 or parts[0] not in ('model','tiny','native','python') or
            any(not part or part.endswith((' ','.')) or ':' in part or '\\' in part for part in parts)):
            raise ValueError('Unexpected component path')
        src=root.joinpath(*parts);dst=(folder/'Fn').joinpath(*parts)
        if not src.is_file() or src.resolve()!=src.absolute() or dst.exists():raise ValueError('Missing or redirected component')
        total+=src.stat().st_size
        if total>1400*1024**2:raise ValueError('oversize')
        dst.parent.mkdir(parents=True,exist_ok=True)
        h=hashlib.sha256()
        with src.open('rb') as current,dst.open('xb') as fresh:
            for block in iter(lambda:current.read(1024**2),b''):
                h.update(block);fresh.write(block)
        if h.hexdigest()!=digest:raise ValueError('Local component mismatch')
    (folder/REUSE).unlink()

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
        folder=Path(tempfile.mkdtemp(prefix='Fn-update-',dir=root.parent))
        try:
            z.extractall(folder)
            reuse(z,root,folder)
            for name in ('Fn.exe','app.py','python/pythonw.exe','model/step.onnx','WinSparkle.dll','replace.exe'):
                component=folder/'Fn'/name
                if not component.is_file() or not component.stat().st_size:raise ValueError('Missing component')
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
            self.installing=False
            self.events.put(('update_failed',None)); return -1
    def close(self):
        self.lib.win_sparkle_cleanup()
