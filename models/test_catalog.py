"""Run from the root with Python 3.11+: python3 -B models/test_catalog.py"""
import hashlib,io,json,sys,tempfile,unittest
from pathlib import Path
from unittest.mock import patch

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/'src'))
import catalog

def digest(data):return hashlib.sha256(data).hexdigest()

class Response(io.BytesIO):
    url='https://example.invalid/model'
    status=200

class CatalogTest(unittest.TestCase):
    def test_pins(self):
        data=json.loads((ROOT/'models/multi.json').read_text())
        self.assertEqual(data['id'],catalog.NAME)
        self.assertEqual([x[0] for x in data['files']],['frontend.onnx','step.onnx','decoder.onnx','joint.onnx','pieces.txt'])
        provider=(ROOT/'android/updater/ModelStream.java').read_text()
        for field in ('id','url','size'):self.assertIn(str(data[field]),provider)

    def test_stream(self):
        body=b'test pack';header=bytearray(512);header[:9]=b'step.onnx';header[156]=48
        raw=bytes(header)+body.ljust(512,b'\0')+bytes(1024)
        info=dict(size=len(raw),sha256=digest(raw),url=Response.url,files=[['step.onnx',len(body),digest(body)]])
        with tempfile.TemporaryDirectory() as work,patch.object(catalog,'PARENT',Path(work)),patch.object(catalog,'MULTI',Path(work)/catalog.NAME),patch.object(catalog,'manifest',return_value=info):
            for broken in (raw[:-1],raw+b'!',b'../'+raw[3:],raw[:512]+b'!'+raw[513:],raw[:-1]+b'!'):
                with patch('urllib.request.urlopen',return_value=Response(broken)),self.assertRaises((ValueError,EOFError)):
                    catalog.download()
                self.assertEqual(list(Path(work).iterdir()),[])
            with patch('urllib.request.urlopen',return_value=Response(raw)) as network:
                catalog.download();catalog.download();network.assert_called_once()
            self.assertTrue(catalog.installed())
            (catalog.verified()/'step.onnx').write_bytes(b'x'*len(body))
            with self.assertRaises(ValueError):catalog.verified()
            catalog.remove();self.assertFalse(catalog.installed())

if __name__=='__main__':unittest.main()
