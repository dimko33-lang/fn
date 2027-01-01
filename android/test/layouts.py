"""Validate key order, tablet proportions and navigation clearance, without Android."""
from pathlib import Path
import subprocess, sys, tempfile
import xml.etree.ElementTree as ET

root=Path(__file__).resolve().parents[1]
a='{http://schemas.android.com/apk/res/android}'
bar=ET.parse(root/'res/layout/toolbar.xml').getroot()
assert bar.tag=='app.fnsquared.voice.Toolbar'
assert [b.get(a+'id') for b in bar]==['@+id/giga','@+id/tiny','@+id/chat','@+id/updates','@+id/gain','@+id/settings',None,'@+id/mic']
assert bar[6].tag=='Space' and bar[6].get(a+'layout_weight')=='1'
for b,icon in zip(bar[2:6],('chat','refresh','gain','settings')):
    assert b.tag=='ImageButton' and b.get(a+'src')=='@drawable/'+icon
    assert b.get(a+'tooltipText') and b.get(a+'tooltipText')==b.get(a+'contentDescription')
    assert b.get(a+'text') is None
    vector=ET.parse(root/f'res/drawable/{icon}.xml').getroot()
    assert vector.get(a+'width')==vector.get(a+'height')=='24dp'
assert bar[-1].get(a+'layout_width')=='48dp'
assert [b.get(a+'text') for b in bar[:2]]==['Giga','Tiny']
for width in (220,240,280,300,314,354,405,580,780):
    room=width-48
    icon=min(48,room//6,max(room//7,(room-96)//4))
    key=min(66,(room-4*icon)//2)
    assert icon>=24 and key>=38 and 2*key+4*icon+48<=width
    if width>=314:assert min(key,icon)>=42
    if width>=372:assert (key,icon)==(66,48)

def dim(path,name):
    node=ET.parse(root/'res'/path).find(f"dimen[@name='{name}']")
    return int(node.text.removesuffix('dp'))

with tempfile.TemporaryDirectory() as tmp:
    subprocess.run([sys.executable,root/'softkeyboard/layouts.py',tmp],check=True)
    files=list(Path(tmp).glob('*.xml'));assert len(files)==6
    for path in files:
        rows=ET.parse(path).getroot()
        codes=[[int(k.get(a+'codes')) for k in row] for row in rows]
        if path.stem in ('symbols','extra','numpad'):
            assert len(rows)==4 and all(r.get(a+'keyHeight')=='@dimen/fn_symbol_height' for r in rows[:3])
            assert rows[-1].get(a+'rowEdgeFlags')=='bottom'
            if path.stem=='symbols':
                assert codes[0]==list(map(ord,'1234567890'))
                assert codes[1]==list(map(ord,'@#₽_&-+()/'))
                assert codes[2]==[-1,42,34,39,58,59,33,63,-5]
                assert codes[3]==[-2,44,-102,32,46,10]
            elif path.stem=='extra':
                assert codes[0]==list(map(ord,'~`|•√π÷×§Δ'))
                assert codes[1]==list(map(ord,'£€$¢^°={}\\'))
                assert codes[2]==[-1,*map(ord,'%©®™✓[]'),-5]
                assert codes[3]==[-2,60,-102,32,62,10]
            if path.stem!='numpad':
                for r,expected in zip(rows,[[10]*10,[10]*10,[15]+[10]*7+[15],[15,10,10,40,10,15]]):
                    assert [float(k.get(a+'keyWidth').removesuffix('%p')) for k in r]==expected
            else:
                assert [row[1:4] for row in codes[:3]]==[list(map(ord,s)) for s in ('123','456','789')]
                assert codes[3]==[-2,44,48,46,10]
        else:
            assert len(rows)==5
            assert codes[0]==list(map(ord,'1234567890'))
            assert codes[-1]==[-2,44,-101,32,46,10]
            if path.stem=='emoji':
                assert ord('😊') in codes[3]
                assert set(map(ord,'«»“”—…ёъ')) <= set(codes[2])
        if path.stem=='russian':
            assert list(map(len,codes))==[10,11,11,11,6]
            assert codes[1]==list(map(ord,'йцукенгшщзх'))
        for w in [320,360,411,600,720,800,1024,1280]:
            for row in rows:
                ratios=[float(k.get(a+'keyWidth').removesuffix('%p'))/100 for k in row]
                assert abs(sum(ratios)-1)<0.0001
                assert min(ratios)*(w-20)>24

# Estimate 800x1280 Samsung layout at 210 dpi. The OS may already inset the IME.
density=210/160
row=round(dim('values-sw600dp/dimensions.xml','fn_key_height')*density)
header=round(int(bar.get(a+'layout_height').removesuffix('dp'))*density)
for outside in (0,24,63):
    padding=max(0,round(48*density)-outside)
    height=header+5*row+padding+outside
    assert abs(height-463)<6 and outside+padding>=62
    print('800×1280 estimate:',height,'px including navigation;',outside,'px already reserved')
for res in ('values/app.xml','values-land/dimensions.xml','values-sw600dp/dimensions.xml'):
    assert 3*dim(res,'fn_symbol_height')==4*dim(res,'fn_key_height')
tall=round(dim('values-sw600dp/dimensions.xml','fn_symbol_height')*density)
top=1280-63-5*row
centers=[top+(i+.43)*tall for i in range(3)]+[top+3*tall+row/2+1.8*density]
assert all(abs(a-b)<2 for a,b in zip(centers,[920.5,1009.5,1099,1185]))
print('PASS: 6 layouts, 8 widths, 9 toolbar widths; symbol row centers:',centers)
