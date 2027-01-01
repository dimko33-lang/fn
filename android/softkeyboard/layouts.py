"""Generate AOSP Keyboard layouts. Four-row layers occupy the same surface as letters."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ns='http://schemas.android.com/apk/res/android'
ET.register_namespace('android',ns)
a='{'+ns+'}'
base=ET.parse(Path(__file__).with_name('qwerty.xml')).getroot()
eng=[[int(key.get(a+'codes')) for key in row] for row in base[:3]]
assert eng[2][0]==-1 and eng[2][-1]==-5

def chars(text):return list(map(ord,text))
def layers(first,second,third):return [chars(first),chars(second),[-1,*chars(third),-5]]

def emit(name,rows,weights):
    root=ET.Element('Keyboard',dict(base.attrib));root.set(a+'keyHeight','@dimen/fn_key_height')
    for i,codes in enumerate(rows):
        row=ET.SubElement(root,'Row');sizes=weights.get(i,[1]*len(codes))
        assert len(codes)==len(sizes)
        if len(rows)==4 and i<3:row.set(a+'keyHeight','@dimen/fn_symbol_height')
        if i==0:row.set(a+'rowEdgeFlags','top')
        if i==len(rows)-1:row.set(a+'rowEdgeFlags','bottom')
        for j,code in enumerate(codes):
            width=100*sizes[j]/sum(sizes)
            key=ET.SubElement(row,'Key',{a+'codes':str(code),a+'keyWidth':f'{width:.4f}%p'})
            if code==-5:key.set(a+'isRepeatable','true')
            if j==0:key.set(a+'keyEdgeFlags','left')
            if j==len(codes)-1:key.set(a+'keyEdgeFlags','right')
    ET.ElementTree(root).write(Path(sys.argv[1])/(name+'.xml'),encoding='utf-8',xml_declaration=True)

ru=layers('йцукенгшщзх','фывапролджэ','ячсмитьбю')
emoji=layers('₽$€£¥№_~^°','«»“”—…ёъ|`','😊😂❤👍🙏🔥🐾🙂😉')
footer=[-2,44,-101,32,46,10]
for name,rows in [('latin',eng),('russian',ru),('emoji',emoji)]:
    side=1.5 if name=='latin' else 1.25
    emit(name,[chars('1234567890'),*rows,footer],{3:[side]+[1]*(len(rows[2])-2)+[side],4:[15,10,10,40,10,15]})

symbol_widths={2:[15]+[10]*7+[15],3:[15,10,10,40,10,15]}
emit('symbols',[chars('1234567890'),chars('@#₽_&-+()/'),[-1,*chars('*"\':;!?'),-5],
                [-2,44,-102,32,46,10]],symbol_widths)
emit('extra',[chars('~`|•√π÷×§Δ'),chars('£€$¢^°={}\\'),[-1,*chars('%©®™✓[]'),-5],
              [-2,ord('<'),-102,32,ord('>'),10]],symbol_widths)
emit('numpad',[[-1,*chars('123'),-5],chars('+456-'),chars('×789÷'),[-2,*chars(',0.'),10]],{})
