"""Sign a full ZIP and a sparse ZIP for clients with the same reusable files.
Usage: python3 updates/windows_release.py NEW.zip OLD.zip windows-v3.6-alpha.7
Publish both ZIPs first; only then copy the generated feeds into updates/.
"""
from pathlib import Path
import hashlib,json,os,re,runpy,subprocess,sys,zipfile
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parents[1]
ACCOUNT='app.fnsquared.preview'
NS='http://www.andymatuschak.org/xml-namespaces/sparkle'
ET.register_namespace('sparkle',NS)

def sha(data):return hashlib.sha256(data).hexdigest()

def sparse(new,old,dest):
    reuse={}
    with zipfile.ZipFile(new) as current,zipfile.ZipFile(old) as previous,zipfile.ZipFile(dest,'w',zipfile.ZIP_DEFLATED) as out:
        for entry in current.infolist():
            name=entry.filename;data=current.read(entry)
            if (name.startswith(('Fn/model/','Fn/tiny/','Fn/python/','Fn/native/')) and len(data)>=16384
                    and name in previous.NameToInfo and data==previous.read(name)):
                reuse[name[3:]]=sha(data)
            else:out.writestr(name,data)
        if not reuse:raise ValueError('No reusable components')
        out.writestr('Fn/reuse.json',json.dumps(reuse,sort_keys=True))

def release(new,old,tag):
    if not re.fullmatch(r'windows-v[\d.]+-alpha\.\d+',tag) or new.name!='fn-windows-x64.zip':raise ValueError('Unexpected URL')
    config=runpy.run_path(str(ROOT/'windows/updates.py'))
    build=str(config['BUILD']);version=config['VERSION'];dest=new.parent
    tools=Path(os.environ.get('SPARKLE_BIN',ROOT/'vendor/sparkle/bin'))
    def run(name,*args):return subprocess.check_output([tools/name,'--account',ACCOUNT,*args],text=True).strip()
    if run('generate_keys','-p').encode()!=config['PUBLIC_KEY']:raise ValueError('Wrong signing identity')
    with zipfile.ZipFile(new) as z:
        if z.read('Fn/build.txt')!=build.encode() or z.read('Fn/updates.py')!=(ROOT/'windows/updates.py').read_bytes():raise ValueError('Build mismatch')
    small=dest/'fn-windows-small.zip';sparse(new,old,small)
    for archive,feed in [(new,'windows.xml'),(small,'windows-small.xml')]:
        signature=run('sign_update','-p',archive);run('sign_update','--verify',archive,signature)
        rss=ET.Element('rss',version='2.0');channel=ET.SubElement(rss,'channel');ET.SubElement(channel,'title').text='Fn² · Windows'
        item=ET.SubElement(channel,'item');ET.SubElement(item,'title').text=f'Fn² {version} · {build}'
        fields={'version':build,'shortVersionString':version,'os':'windows-x64','edSignature':signature}
        ET.SubElement(item,'enclosure',{'{'+NS+'}'+k:v for k,v in fields.items()},url=f'https://github.com/dimko33-lang/fn/releases/download/{tag}/{archive.name}',length=str(archive.stat().st_size),type='application/zip')
        ET.ElementTree(rss).write(dest/feed,encoding='utf-8',xml_declaration=True)
    (dest/'SHA256SUMS').write_text(''.join(f'{sha(f.read_bytes())}  {f.name}\n' for f in [new,small]))

if __name__=='__main__':release(Path(sys.argv[1]),Path(sys.argv[2]),sys.argv[3])
