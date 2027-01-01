"""Explicit optional packs outside the app. No network on recognition."""
import hashlib,json,os,shutil,sys,tempfile
from pathlib import Path

NAME='multi-v2-int8-1'
PARENT=(Path(os.environ['LOCALAPPDATA']) if sys.platform=='win32' else Path.home()/'Library/Application Support')/'FnSquared'/'Models'
MULTI=PARENT/NAME

def manifest():
    info=json.loads(Path(__file__).with_name('dev').joinpath('multi.json').read_text(encoding='utf-8'))
    if info['id']!=NAME:raise ValueError('Unknown model')
    return info

NEMO=PARENT/'nemotron-35-int4-1'
NEMO_URL='https://huggingface.co/onnx-community/nemotron-3.5-asr-streaming-0.6b-onnx-int4/resolve/8364d9e2dd9da23789b480bdbba9e423717e42ee/'
NEMO_FILES=[
    ('encoder.onnx',2677548,'0b05217594ec0bda442e43a90a298ac2471a3bdcea9b169de34214e61a730e17'),
    ('encoder.onnx.data',690089984,'2f27295855aeb99ab1f8cd2254418d9ad7a087ea8dbe85f5596b4d887ea7d630'),
    ('decoder.onnx',4696,'6a9f608dcbab71ebd81ffa4c198e82a5b6bb10f1c1830a94c752c5f543454df3'),
    ('decoder.onnx.data',59785216,'e5fd55cbeeb268f9d383e2ee72735b9fbbb13aea4bc7cd38cb73b8e16f1366c7'),
    ('joint.onnx',2136,'e2c7d2fa40a243bf82eaca36c15698c52129de9361d2875d7f223f67fcd9482d'),
    ('joint.onnx.data',37830656,'2e0fb1c060f3777a1a76e78d5589dd54f01505a06dffbd2588e315508b402c12'),
    ('vocab.txt',64024,'ca88922ac5a92c911b79985b69634d7a4c2ef604d61b71bbe2982210dd77cd43')]

def pack(model):return {'multi':MULTI,'nemo':NEMO}[model]

def installed(model='multi'):
    return (pack(model)/'ready').is_file()

def verified(model='multi'):
    folder=pack(model)
    if not installed(model):raise FileNotFoundError(folder.name)
    for name,size,digest in (NEMO_FILES if model=='nemo' else manifest()['files']):
        f=folder/name
        if f.is_symlink() or f.stat().st_size!=size:raise ValueError(name)
        with f.open('rb') as stream:
            if hashlib.file_digest(stream,'sha256').hexdigest()!=digest:raise ValueError(name)
    return folder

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

def fetch_nemo(progress):
    import urllib.request
    size=sum(n for _,n,_ in NEMO_FILES)
    if shutil.disk_usage(PARENT).free<size+32000000:raise OSError('Disk full')
    done=0;last=-1
    with tempfile.TemporaryDirectory(dir=PARENT,prefix='.download-') as tmp:
        folder=Path(tmp)/NEMO.name;folder.mkdir()
        for name,left,digest in NEMO_FILES:
            h=hashlib.sha256()
            with urllib.request.urlopen(NEMO_URL+name,timeout=90) as r,(folder/name).open('xb') as f:
                if not r.url.startswith('https://') or r.status!=200:raise OSError('HTTPS required')
                while left:
                    data=r.read(min(262144,left))
                    if not data:raise EOFError(name)
                    f.write(data);h.update(data);left-=len(data);done+=len(data)
                    percent=done*100//size
                    if percent!=last:progress(percent);last=percent
                if r.read(1) or h.hexdigest()!=digest:raise ValueError(name)
        (folder/'ready').touch();folder.rename(NEMO)

def download(progress=lambda p:None,model='multi'):
    import urllib.request
    PARENT.mkdir(parents=True,exist_ok=True)
    if installed(model):verified(model);return
    if model=='nemo':return fetch_nemo(progress)
    info=manifest()
    if shutil.disk_usage(PARENT).free<info['size']+32000000:raise OSError('Disk full')
    with tempfile.TemporaryDirectory(dir=PARENT,prefix='.download-') as tmp:
        folder=Path(tmp)/NAME;folder.mkdir()
        with urllib.request.urlopen(info['url'],timeout=60) as response:
            if not response.url.startswith('https://') or response.status!=200:raise OSError('HTTPS required')
            unpack(response,info,folder,progress)
        folder.rename(MULTI)

def remove(model='multi'):
    folder=pack(model)
    if folder.is_dir():shutil.rmtree(folder)

if __name__=='__main__':
    model=sys.argv[2] if len(sys.argv)==3 else 'multi'
    if sys.argv[1]=='download':download(lambda p:print(p,flush=True),model)
    elif sys.argv[1]=='remove':remove(model)
    else:raise SystemExit(2)
