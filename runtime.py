"""Prepare private, architecture-specific runtimes from pinned upstream binaries."""
import hashlib, json, shutil, subprocess, zipfile
from pathlib import Path

cache = Path('vendor')
cache.mkdir(exist_ok=True)

def fetch(name, url, digest):
    p = cache / name
    if not p.exists():
        tmp = p.with_suffix('.partial')
        subprocess.run(['curl','-fsSL','--retry','2','--max-time','120','-o',str(tmp),url],check=True)
        tmp.replace(p)
    if hashlib.sha256(p.read_bytes()).hexdigest() != digest:
        raise ValueError(f'Checksum failed: {p}')
    return p

def wheel(package, version, tag, digest, site):
    name = f'{package}-{version}-{tag}.whl'
    url = ''
    if not (cache/name).exists():
        data = subprocess.check_output(['curl','-fsSL','--max-time','30',f'https://pypi.org/pypi/{package}/{version}/json'])
        url = next(x['url'] for x in json.loads(data)['urls'] if x['filename']==name)
    with zipfile.ZipFile(fetch(name,url,digest)) as z:
        z.extractall(site)

def prepare(arch, cpu, backend, py, tc, numpy, ort):
    target=cache/arch
    if target.exists(): shutil.rmtree(target)
    target.mkdir()
    runtime=fetch(f'python-{arch}.tar.gz',f'https://github.com/astral-sh/python-build-standalone/releases/download/20261215/cpython-3.12.16%2B20261215-{cpu}-apple-darwin-install_only_stripped.tar.gz',py)
    lib=fetch(f'transcribe-{arch}.tar.gz',f'https://github.com/handy-computer/transcribe.cpp/releases/download/v0.6.0/transcribe-native-0.6.0-macos-{arch}-{backend}.tar.gz',tc)
    subprocess.run(['tar','-xzf',runtime,'-C',target,'python/bin/python3.12','python/lib/python3.12'],check=True)
    subprocess.run(['tar','-xzf',lib,'-C',target,'--strip-components','1'],check=True)
    site=target/'python/lib/python3.12/site-packages'
    if site.exists(): shutil.rmtree(site)
    wheel('transcribe_cpp','0.6.0','py3-none-any','332a5bd73a62b6d63d6b2f06e4b52d9b3c2322de3674ba34609e75947cfae6b1',site)
    wheel('numpy','1.26.4','cp312-cp312-macosx_'+('11_0_arm64' if arch=='arm64' else '10_9_x86_64'),numpy,site)
    wheel('onnxruntime','1.23.2','cp312-cp312-macosx_13_0_'+arch,ort,site)
    for p in target.rglob('*'):
        if p.is_symlink() and (not p.exists() or target.resolve() not in p.resolve().parents): raise ValueError(p)
    print('Prepared',arch,flush=True)

prepare('x86_64','x86_64','cpu','c6383b7e07bfda82bde259e716b1a66b57e794601bc883c4a60a14d5685fa995','0b5382a82b973c6d2bed58a6fb309af0eb863fc3296a220d5f548dc2c7c3967f','b3ce300f3644fb06443ee2222c2201dd3a89ea6040541412b8fa189341847218','218295a8acae83905f6f1aed8cacb8e3eb3bd7513a13fe4ba3b2664a19fc4a6b')
prepare('arm64','aarch64','metal','608715a9847420a9928bdf8d2fb8138b85fdd688880a5f957c25513160597255','fd0449374270bf29e38669dbb503d9ab646b0ee6f04a6fff208f2e76c41bde2a','03a8c78d01d9781b28a6989f6fa1bb2c4f2d51201cf99d3dd875df6fbd96b23b','b8f029a6b98d3cf5be564d52802bb50a8489ab73409fa9db0bf583eabb7c2321')
