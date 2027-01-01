"""Build small FND1 packages from verified release APKs. Pass NEW.apk OLD_CODE=OLD.apk ..."""
from pathlib import Path
import hashlib, json, struct, sys, zipfile, zlib, xml.etree.ElementTree as ET


def digest(data): return hashlib.sha256(data).digest()


def span(data,entry):
    start=entry.header_offset
    start+=30+sum(struct.unpack_from('<HH',data,start+26))
    return start,start+entry.compress_size


def create(old,new):
    source=old.read_bytes(); target=new.read_bytes()
    patch=bytearray(b'FND1'+digest(source)+digest(target)); cursor=0
    with zipfile.ZipFile(old) as a,zipfile.ZipFile(new) as b:
        for entry in sorted(b.infolist(),key=lambda i:i.header_offset):
            name=entry.filename
            if entry.compress_size<1024 or name not in a.NameToInfo:continue
            start,end=span(source,a.getinfo(name)); dest,stop=span(target,entry)
            if source[start:end]!=target[dest:stop]:continue
            patch.extend(struct.pack('>III',dest-cursor,start,end-start));patch.extend(target[cursor:dest]);cursor=stop
    patch.extend(struct.pack('>III',len(target)-cursor,0,0));patch.extend(target[cursor:])
    if len(patch)>32*1024**2:return None
    compressed=zlib.compress(patch,9)
    return compressed if len(compressed)<=16*1024**2 else None


if __name__=='__main__':
    manifest=ET.parse(Path(__file__).resolve().parents[1]/'AndroidManifest.xml').getroot()
    ns='{http://schemas.android.com/apk/res/android}'
    build=int(manifest.get(ns+'versionCode'));version=manifest.get(ns+'versionName')
    new=Path(sys.argv[1]);out=new.parent
    feed=dict(build=build,version=version,tag=f'android-v{version}-alpha.{build}',sha256=digest(new.read_bytes()).hex(),patches={})
    helper=ET.parse(Path(__file__).with_name('AndroidManifest.xml')).getroot()
    apk=(out/'fn-updater.apk').read_bytes()
    feed['size']=new.stat().st_size
    feed['updater']=dict(build=int(helper.get(ns+'versionCode')),version=helper.get(ns+'versionName'),size=len(apk),sha256=digest(apk).hex())
    for arg in sys.argv[2:]:
        code,old=arg.split('=',1)
        if not 0<int(code)<build or code in feed['patches']:raise ValueError(code)
        data=create(Path(old),new)
        if not data:print('Full APK required:',code);continue
        (out/f'fn-{code}-{build}.fnd').write_bytes(data)
        feed['patches'][code]=dict(size=len(data),sha256=digest(data).hex())
    (out/'android.json').write_text(json.dumps(feed,indent=2)+'\n')
