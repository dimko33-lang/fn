"""Generate and verify Sparkle full + delta updates from trusted signed ZIPs.
python3 updates/macos_release.py NEW/fn-macos-universal.zip TAG PREVIOUS.zip [OLDER.zip ...]
"""
from pathlib import Path
import hashlib,os,plistlib,shutil,subprocess,sys,tempfile,zipfile
import xml.etree.ElementTree as ET
from urllib.parse import unquote,urlparse
ROOT=Path(__file__).resolve().parents[1]
TOOLS=Path(os.environ.get('SPARKLE_BIN',ROOT/'vendor/sparkle/bin'))
ACCOUNT='app.fnsquared.preview'
NS='http://www.andymatuschak.org/xml-namespaces/sparkle'
ET.register_namespace('sparkle',NS)

def info(path):
    with zipfile.ZipFile(path) as z:
        entry,=[p for p in z.namelist() if p.count('/')==2 and p.endswith('.app/Contents/Info.plist')]
        return plistlib.loads(z.read(entry))

def tool(name,*args):return subprocess.check_output([TOOLS/name,'--account',ACCOUNT,*args],text=True).strip()

def release(new,tag,older):
    current=info(new);build=current['CFBundleVersion'];prefix=f'https://github.com/dimko33-lang/fn/releases/download/{tag}/'
    if tool('generate_keys','-p')!=current['SUPublicEDKey']:raise ValueError('Wrong signing key')
    if not older:raise ValueError('Supply at least one previous ZIP')
    with tempfile.TemporaryDirectory() as work:
        folder=Path(work);shutil.copyfile(new,folder/new.name);previous={}
        for archive in older:
            old=info(archive);v=old['CFBundleVersion']
            if not v.isdecimal() or int(v)>=int(build) or old['CFBundleIdentifier']!=current['CFBundleIdentifier']:raise ValueError(archive)
            previous[v]=archive;shutil.copyfile(archive,folder/f'old-{v}.zip')
        tool('generate_appcast','--versions',build,'--maximum-versions','1','--maximum-deltas',str(len(older)),'--download-url-prefix',prefix,folder)
        xml=folder/'macos.xml';tool('sign_update','--verify',xml)
        tree=ET.parse(xml);item=tree.find('./channel/item');en=item.find('enclosure')
        if en.get('url')!=prefix+new.name or item.findtext('{'+NS+'}version')!=build:raise ValueError('Wrong full update')
        tool('sign_update','--verify',new,en.get('{'+NS+'}edSignature'))
        subprocess.run(['ditto','-x','-k',new,folder/'new'],check=True)
        files=[new];deltas=item.findall('./{'+NS+'}deltas/enclosure')
        if not deltas:raise ValueError('No delta generated; check version and signing compatibility')
        for node in deltas:
            v=node.get('{'+NS+'}deltaFrom');base=previous[v]
            patch=folder/Path(unquote(urlparse(node.get('url')).path)).name
            tool('sign_update','--verify',patch,node.get('{'+NS+'}edSignature'))
            before=folder/f'before-{v}';after=folder/f'after-{v}.app'
            subprocess.run(['ditto','-x','-k',base,before],check=True)
            subprocess.run([TOOLS/'BinaryDelta','apply',before/'Fn².app',after,patch],check=True)
            subprocess.run(['codesign','--verify','--deep','--strict',after],check=True)
            subprocess.run(['diff','-qr',after,folder/'new/Fn².app'],check=True)
            # GitHub normalizes some Unicode asset names. Generate a fresh feed with ASCII names.
            dest=new.parent/f'fn-mac-{v}-{build}.delta';shutil.copyfile(patch,dest);files.append(dest)
            node.set('url',prefix+dest.name)
        dest=new.parent/'macos.xml';tree.write(dest,encoding='utf-8',xml_declaration=True)
        tool('sign_update',dest);tool('sign_update','--verify',dest)
        (new.parent/'SHA256SUMS-macos').write_text(''.join(f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n' for p in files))
        return files

if __name__=='__main__':print(release(Path(sys.argv[1]),sys.argv[2],list(map(Path,sys.argv[3:]))))
