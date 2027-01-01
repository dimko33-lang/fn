"""Check generated AOSP key geometry without an Android device."""
from pathlib import Path
import subprocess, sys, tempfile
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
a = '{http://schemas.android.com/apk/res/android}'
bar = ET.parse(root/'res/layout/toolbar.xml').getroot()
assert bar[-1].get(a+'id') == '@+id/mic' and bar[-1].get(a+'layout_width') == '48dp'
assert bar.get(a+'layoutDirection') == 'ltr'
with tempfile.TemporaryDirectory() as tmp:
    subprocess.run([sys.executable,root/'softkeyboard/layouts.py',tmp],check=True)
    files = list(Path(tmp).glob('*.xml'))
    assert len(files)==4
    for w in [320,360,411,599,600,720,800,899,900,1024,1280]:
        config = 'values-w900dp/width.xml' if w>=900 else 'values-w600dp/width.xml' if w>=600 else 'values/app.xml'
        fractions = {'@fraction/'+el.get('name'):el.text for el in ET.parse(root/'res'/config).findall('fraction')}
        def pixels(value):
            return int(float(fractions.get(value,value).removesuffix('%p')) * w / 100 + .5)
        for path in files:
            row=ET.parse(path).getroot()[-1]
            assert [int(key.get(a+'codes')) for key in row]==[-101,44,32,46,-2,10]
            left=pixels(row[0].get(a+'horizontalGap'))
            assert left>=56 and row[0].get(a+'keyEdgeFlags') is None
            widths=[pixels(key.get(a+'keyWidth')) for key in row]
            assert abs(sum(widths)+left-w)<=3
            assert left+sum(widths[:-2]) >= .70*w
        print(f'{w}dp: reserved {left}dp, 123 at {left+sum(widths[:-2])}dp, all four layouts OK')
