"""Exercise ZIP staging separately from WinSparkle's signature verification."""
import tempfile,unittest,zipfile
from pathlib import Path
from updates import BUILD,stage

class Stage(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory(); self.addCleanup(tmp.cleanup)
        self.root=Path(tmp.name)/'Fn'; self.root.mkdir()
        for f in ('Fn.exe','replace.exe'): (self.root/f).write_bytes(b'old')
        self.archive=self.root.parent/'test.zip'
    def make(self,version=BUILD+1,extra=None):
        with zipfile.ZipFile(self.archive,'w') as z:
            z.writestr('Fn/build.txt',str(version))
            for f in ('Fn.exe','app.py','python/pythonw.exe','model/step.onnx','WinSparkle.dll','replace.exe'):
                z.writestr('Fn/'+f,b'new')
            if extra: z.writestr(extra,b'unexpected')
    def test_stage(self):
        self.make(); folder=stage(self.archive,self.root)
        self.assertEqual((self.root/'Fn.exe').read_bytes(),b'old')
        self.assertEqual((folder/'Fn/Fn.exe').read_bytes(),b'new')
        self.assertEqual((folder/'replace.exe').read_bytes(),b'old')
    def test_reject(self):
        for version in (BUILD-1,BUILD):
            self.make(version); self.assertRaises(ValueError,stage,self.archive,self.root)
        for name in ('Fn/../bad','other/file','Fn/a:b','Fn/..\\bad'):
            self.make(extra=name); self.assertRaises(ValueError,stage,self.archive,self.root)
        self.assertEqual((self.root/'Fn.exe').read_bytes(),b'old')

if __name__=='__main__': unittest.main()
