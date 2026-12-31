import unittest
from live import Manuscript,Direct
import ctypes as c

class Field(Direct):
    def __init__(self):
        self.expected=self.doc='До 🐾 после'.encode('utf-16-le'); self.text='';self.failed=False
        self.anchor=self.left=self.right=5
    def state(self):return self.doc,self.left,self.right
    def msg(self,code,a,b):
        if code==0xb1:self.left,self.right=a,b;return
        assert code==0xc2
        payload=c.wstring_at(b).encode('utf-16-le')
        self.doc=self.doc[:self.left*2]+payload+self.doc[self.right*2:]
        self.left+=len(payload)//2;self.right=self.left

class DirectTest(unittest.TestCase):
    def test_revision_and_cursor(self):
        f=Field()
        for s in ('лес','лес зимой','лес весной.','лес весной.'):
            self.assertTrue(f.write(s))
        self.assertEqual(f.doc.decode('utf-16-le'),'До 🐾лес весной. после')
        f.left=f.right=0;self.assertFalse(f.write('нет'))
        self.assertEqual(f.doc.decode('utf-16-le'),'До 🐾лес весной. после')
    def test_changed(self):
        f=Field();f.doc+=b'x\x00';self.assertFalse(f.write('нет'))

class Editing(unittest.TestCase):
    def test_edit_and_continue(self):
        doc=Manuscript();doc.accept('Что дальше');doc.edit('Что дальше?')
        doc.accept('Что дальше. Я думаю');self.assertEqual(doc.text,'Что дальше? Я думаю')
        doc.edit('Дальше? Думаю');doc.accept('Что дальше. Я думаю о музыке.')
        self.assertEqual(doc.text,'Дальше? Думаю о музыке.')
        doc.edit('');doc.accept('Что дальше. Я думаю о музыке. Новый текст')
        self.assertEqual(doc.text,'Новый текст')
    def test_revisions(self):
        doc=Manuscript();doc.accept('Это старый текст');doc.edit('Это новый текст!')
        doc.accept('это старый текст, и дальше');self.assertEqual(doc.text,'Это новый текст! и дальше')
        doc.accept('Другая фраза');self.assertTrue(doc.review);self.assertEqual(doc.text,'Это новый текст! и дальше')
    def test_empty_and_long(self):
        doc=Manuscript();doc.edit('Записка:');doc.accept('начало')
        self.assertEqual(doc.text,'Записка: начало')
        s='слово '*6000;doc=Manuscript();doc.accept(s);doc.edit('Правка '+s);doc.accept(s+'Конец')
        self.assertEqual(doc.text,'Правка '+s+'Конец')

if __name__=='__main__': unittest.main()
