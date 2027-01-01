"""Build from the project root using Python 3.12. Weights stay outside Git."""
import hashlib,json,os,shutil,subprocess,sys,tarfile,zipfile
from pathlib import Path

cache=Path('vendor/windows'); cache.mkdir(parents=True,exist_ok=True)
out=Path('build/windows/Fn'); out.mkdir(parents=True,exist_ok=False)

def check(p,digest):
    if hashlib.sha256(p.read_bytes()).hexdigest()!=digest: raise ValueError(p)

def get(p,url,digest):
    if not p.exists(): subprocess.run(['curl','-fsSL','--retry','2','-o',str(p),url],check=True)
    check(p,digest)

def unpack(p,url,digest,folder,strip=False):
    get(p,url,digest)
    with tarfile.open(p) as t:
        for f in t:
            if not f.isfile() or '/site-packages/' in f.name: continue
            if strip: f.name=f.name.split('/',1)[1]
            t.extract(f,folder,filter='data')

unpack(Path('vendor/win-python.tar.gz'),'https://github.com/astral-sh/python-build-standalone/releases/download/20261215/cpython-3.12.16%2B20261215-x86_64-pc-windows-msvc-install_only_stripped.tar.gz','51ce1061f62891598a63d3adefd55d4e6381ac82f2d2dbc7fe352511789831da',out)
unpack(Path('vendor/win-tc.tar.gz'),'https://github.com/handy-computer/transcribe.cpp/releases/download/v0.6.0/transcribe-native-0.6.0-windows-x86_64-cpu-vulkan.tar.gz','d30604227513b5b6545544940806379b5d4e2349efd47265d4db6611cdab453f',out/'native',True)
for line in Path('windows/wheels.sha256').read_text().splitlines():
    digest,name=line.split(); path=cache/name
    if not path.exists():
        package,version=name.split('-')[:2]
        meta=json.loads(subprocess.check_output(['curl','-fsSL',f'https://pypi.org/pypi/{package}/{version}/json']))
        get(path,next(x['url'] for x in meta['urls'] if x['filename']==name),digest)
    check(path,digest)
    with zipfile.ZipFile(path) as z: z.extractall(out/'python/Lib/site-packages')
for line in Path('weights.sha256').read_text().splitlines():
    digest,name=line.split(); path=Path('vendor/weights')/name
    check(path,digest); (out/name).parent.mkdir(exist_ok=True); shutil.copyfile(path,out/name)
ws=Path('vendor/WinSparkle.zip')
get(ws,'https://github.com/vslavik/winsparkle/releases/download/v0.9.4/WinSparkle-0.9.4.zip','6037df37fc263bd1650a1c4949681a9d40ffe991d01f35892a406cb5d103c976')
with zipfile.ZipFile(ws) as z:
    (out/'WinSparkle.dll').write_bytes(z.read('WinSparkle-0.9.4/x64/Release/WinSparkle.dll'))
    for name in ('COPYING','COPYING.expat'):
        (out/('WinSparkle-'+name)).write_bytes(z.read('WinSparkle-0.9.4/'+name))
import runpy
(out/'build.txt').write_text(str(runpy.run_path('windows/updates.py')['BUILD']),encoding='ascii')
(out/'tiny').mkdir()
for name in ('LICENSE','NOTICE.txt','tinyasr.dll','en-ru-uk.tzf','tinypar.tpar','silero_vad.onnx'):
    shutil.copy(Path('vendor/tiny')/name,out/'tiny')
subprocess.run([sys.executable,'models/prepare.py',str(out/'dev'),str(out/'model/pieces.txt')],check=True)
for name in ['src/catalog.py','src/nemotron.py','src/streaming.py','src/tiny_engine.py','windows/app.py','windows/live.py','windows/shortcut.py','windows/updates.py','windows/README.md']: shutil.copy(name,out)
subprocess.run([os.environ.get('ZIG','zig'),'cc','-target','x86_64-windows-gnu','-Os','-s','-shared','-o',str(out/'live.dll'),'windows/live.c','-luser32','-lgdi32'],check=True)
subprocess.run([os.environ.get('ZIG','zig'),'cc','-target','x86_64-windows-gnu','-Os','-s','-municode','-o',str(out/'replace.exe'),'windows/replace.c','-luser32'],check=True)
subprocess.run([os.environ.get('ZIG','zig'),'cc','-target','x86_64-windows-gnu','-Os','-s','-shared','-o',str(out/'shortcut.dll'),'windows/shortcut.c','-luser32'],check=True)
subprocess.run([os.environ.get('ZIG','zig'),'cc','-target','x86_64-windows-gnu','-Os','-s','-Wl,--subsystem,windows','-o',str(out/'Fn.exe'),'windows/launcher.c','-luser32'],check=True)
Path('dist').mkdir(exist_ok=True)
with zipfile.ZipFile('dist/fn-windows-x64.zip','w',zipfile.ZIP_DEFLATED,strict_timestamps=False) as z:
    for path in sorted(out.rglob('*')):
        if path.is_file() and path.suffix not in ('.pdb','.obj','.lib','.pyc'): z.write(path,path.relative_to(out.parent))
