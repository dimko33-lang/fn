"""Explicit, optional Multi installation outside the app. No network on recognition."""
import hashlib,json,os,shutil,sys,tempfile
from pathlib import Path

NAME='multi-v2-int8-1'
PARENT=(Path(os.environ['LOCALAPPDATA']) if sys.platform=='win32' else Path.home()/'Library/Application Support')/'FnSquared'/'Models'
MULTI=PARENT/NAME

def manifest():
    info=json.loads(Path(__file__).with_name('dev').joinpath('multi.json').read_text(encoding='utf-8'))
    if info['id']!=NAME:raise ValueError('Unknown model')
    return info

def installed():
    return (MULTI/'ready').is_file()

def verified():
    if not installed():raise FileNotFoundError(NAME)
    for name,size,digest in manifest()['files']:
        f=MULTI/name
        if f.is_symlink() or f.stat().st_size!=size:raise ValueError(name)
        with f.open('rb') as stream:
            if hashlib.file_digest(stream,'sha256').hexdigest()!=digest:raise ValueError(name)
    return MULTI

def unpack(stream,info,folder,progress):
    # The manifest is shipped inside the signed app. Never use paths or sizes from the tar.
    total=0;archive=hashlib.sha256();last=-1
    def take(n):
        nonlocal total,last
        buf=stream.read(n)
        if len(buf)!=n:raise EOFError('Short download')
        archive.update(buf);total+=n
        percent=total*100//info['size']
        if percent!=last:progress(percent);last=percent
        return buf
    for name,size,digest in info['files']:
        header=take(512)
        if header[:100].split(b'\0')[0]!=name.encode() or header[156:157]!=b'0':raise ValueError('Invalid header')
        h=hashlib.sha256()
        with (folder/name).open('xb') as f:
            left=size
            while left:
                buf=take(min(262144,left));left-=len(buf);h.update(buf);f.write(buf)
        if h.hexdigest()!=digest:raise ValueError(name)
        if size%512:take(512-size%512)
    take(info['size']-total)
    if stream.read(1) or archive.hexdigest()!=info['sha256']:raise ValueError('Invalid archive')
    (folder/'ready').write_text(info['sha256'],encoding='ascii')

def download(progress=lambda p:None):
    import urllib.request
    info=manifest();PARENT.mkdir(parents=True,exist_ok=True)
    if installed():verified();return
    if shutil.disk_usage(PARENT).free<info['size']+32000000:raise OSError('Disk full')
    with tempfile.TemporaryDirectory(dir=PARENT,prefix='.download-') as tmp:
        folder=Path(tmp)/NAME;folder.mkdir()
        with urllib.request.urlopen(info['url'],timeout=60) as response:
            if not response.url.startswith('https://') or response.status!=200:raise OSError('HTTPS required')
            unpack(response,info,folder,progress)
        folder.rename(MULTI)

def remove():
    if MULTI.is_dir():shutil.rmtree(MULTI)

if __name__=='__main__':
    if sys.argv[1:]==['download']:download(lambda p:print(p,flush=True))
    elif sys.argv[1:]==['remove']:remove()
    else:raise SystemExit(2)
