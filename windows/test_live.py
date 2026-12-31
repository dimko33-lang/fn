import unittest
from live import Manuscript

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
