"""Exercise ZIP staging separately from WinSparkle's signature verification."""
import hashlib,json,tempfile,unittest,zipfile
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
    def test_reuse(self):
        data=b'local-model';self.make()
        with zipfile.ZipFile(self.archive,'a') as z:
            z.writestr('Fn/reuse.json',json.dumps({'model/joint.onnx':hashlib.sha256(data).hexdigest()}))
        (self.root/'model').mkdir();src=self.root/'model/joint.onnx'
        self.assertRaises(ValueError,stage,self.archive,self.root)
        src.write_bytes(b'wrong');self.assertRaises(ValueError,stage,self.archive,self.root)
        self.assertFalse(list(self.root.parent.glob('Fn-update-*')))
        src.write_bytes(data);folder=stage(self.archive,self.root)
        self.assertEqual((folder/'Fn/model/joint.onnx').read_bytes(),data)
        self.assertFalse((folder/'Fn/reuse.json').exists())
    def test_invalid_reuse_paths(self):
        for path in ('model/../../bad','python/C:x','model/step.onnx','../foo','tiny/..\\bad'):
            self.make()
            with zipfile.ZipFile(self.archive,'a') as z:z.writestr('Fn/reuse.json',json.dumps({path:'0'*64}))
            self.assertRaises(ValueError,stage,self.archive,self.root)
    def test_reject(self):
        for version in (BUILD-1,BUILD):
            self.make(version); self.assertRaises(ValueError,stage,self.archive,self.root)
        for name in ('Fn/../bad','other/file','Fn/a:b','Fn/..\\bad'):
            self.make(extra=name); self.assertRaises(ValueError,stage,self.archive,self.root)
        self.assertEqual((self.root/'Fn.exe').read_bytes(),b'old')

if __name__=='__main__': unittest.main()
