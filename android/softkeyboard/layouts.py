"""Adapt Android Open Source Project SoftKeyboard's QWERTY to Fn², RU and symbols."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ns='http://schemas.android.com/apk/res/android'
ET.register_namespace('android',ns)
a='{'+ns+'}'
base=ET.parse(Path(__file__).with_name('qwerty.xml')).getroot()
eng=[[int(key.get(a+'codes')) for key in row] for row in base[:3]]
assert eng[2][0]==-1 and eng[2][-1]==-5
ru=[list(map(ord,row)) for row in ['йцукенгшщзхъ','фывапролджэ','ячсмитьбюё']]
ru[2]=[-1,*ru[2],-5]
symbols=[list(map(ord,row)) for row in ['1234567890','«»“”\'"():;—','!?@#%&+-/=']]
symbols[2]=[-1,*symbols[2],-5]
more=[list(map(ord,row)) for row in ['₽$€£¥№_~^°','[]{}<>|\\*`…','😊😂❤️👍🙏🔥🐾🙂😉']]
more[2]=[-1,*map(ord,'😊😂❤👍🙏🔥🐾🙂😉'),-5]
# Leave the Samsung input-method switcher clear. The numeric layer is
# always the second key from the right, also when the device is rotated.
footer=[-101,44,32,46,-2,10]
for name,rows in [('latin',eng),('russian',ru),('symbols',symbols),('extra',more)]:
    root=ET.Element('Keyboard',dict(base.attrib));root.set(a+'keyHeight','@dimen/fn_key_height')
    for i,codes in enumerate([*rows,footer]):
        row=ET.SubElement(root,'Row');weights=[1]*len(codes)
        if i==3:weights=[12,10,40,10,14,14];row.set(a+'rowEdgeFlags','bottom')
        if i==0:row.set(a+'rowEdgeFlags','top')
        if i==2 and name=='latin':weights[0]=weights[-1]=1.5
        for j,code in enumerate(codes):
            width=100*weights[j]/sum(weights)
            key=ET.SubElement(row,'Key',{a+'codes':str(code),a+'keyWidth':f'{width:.4f}%p'})
            if code==-5:key.set(a+'isRepeatable','true')
            if i==3 and code==32:key.set(a+'keyWidth','@fraction/space_width')
            if i==3 and j==0:key.set(a+'horizontalGap','@fraction/system_corner')
            elif j==0:key.set(a+'keyEdgeFlags','left')
            if j==len(codes)-1:key.set(a+'keyEdgeFlags','right')
    ET.ElementTree(root).write(Path(sys.argv[1])/(name+'.xml'),encoding='utf-8',xml_declaration=True)
