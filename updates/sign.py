"""Prepare signed feeds from final ZIPs. Never edit a signed XML by hand."""
from pathlib import Path
import hashlib, plistlib, subprocess, sys, tempfile, shutil, zipfile
import xml.etree.ElementTree as ET

repo=Path(__file__).resolve().parents[1]
tools=repo/'vendor/sparkle/bin'
account='app.fnsquared.preview'
ns='http://www.andymatuschak.org/xml-namespaces/sparkle'
archives=Path(sys.argv[1]).resolve()
mac=archives/'fn-macos-universal.zip'
win=archives/'fn-windows-x64.zip'
with zipfile.ZipFile(mac) as z:
    info=plistlib.loads(z.read(next(n for n in z.namelist() if n.count('/')==2 and n.endswith('.app/Contents/Info.plist'))))
version=info['CFBundleShortVersionString']; build=info['CFBundleVersion']
with zipfile.ZipFile(win) as z:
    if z.read('Fn/build.txt').decode()!=build: raise ValueError('Windows build mismatch')
    if info['SUPublicEDKey'].encode() not in z.read('Fn/updates.py'): raise ValueError('Update key mismatch')
if subprocess.check_output([tools/'generate_keys','--account',account,'-p'],text=True).strip()!=info['SUPublicEDKey']:
    raise ValueError('Wrong signing identity')
tag=f'v{version}.0-preview.{build}'
prefix=f'https://github.com/dimko33-lang/fn/releases/download/{tag}/'
def sign(*args):
    return subprocess.check_output([tools/'sign_update','--account',account,*args],text=True).strip()
with tempfile.TemporaryDirectory() as work:
    folder=Path(work)
    shutil.copyfile(mac,folder/mac.name)
    subprocess.run([tools/'generate_appcast','--account',account,'--maximum-deltas','0','--download-url-prefix',prefix,folder],check=True)
    xml=folder/'macos.xml'
    sign('--verify',xml)
    item=ET.parse(xml).find('./channel/item/enclosure')
    if item.get('url')!=prefix+mac.name: raise ValueError('Unexpected URL')
    sign('--verify',mac,item.get('{'+ns+'}edSignature'))
    signature=sign('-p',win)
    sign('--verify',win,signature)
    feed=f'''<?xml version="1.0" encoding="utf-8"?>
<rss version="2.0" xmlns:sparkle="{ns}"><channel>
<title>Fn² · Windows</title>
<item><title>Fn² {version} · {build}</title>
<enclosure url="{prefix}{win.name}" sparkle:version="{build}" sparkle:shortVersionString="{version}" sparkle:os="windows-x64" sparkle:edSignature="{signature}" length="{win.stat().st_size}" type="application/zip"/>
</item></channel></rss>
'''
    ET.fromstring(feed)
    (repo/'updates/windows.xml').write_text(feed,encoding='utf-8')
    shutil.copyfile(xml,repo/'updates/macos.xml')
(archives/'SHA256SUMS').write_text(''.join(f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n' for p in (mac,win)))
print('Verified:',tag)
