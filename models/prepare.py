"""Package only the two compatible Dev graphs. Keep base v4 and its tokenizer unchanged."""
import hashlib, shutil, subprocess, sys, tempfile
from pathlib import Path

HERE=Path(__file__).resolve().parent
URL='https://huggingface.co/Valeriy-P/gigaam-dev-onnx/resolve/a7f0ae4fc7f2d062db156ab7d4e5ba96663f8dfe/'
HASHES={'decoder.onnx':'5e3b500594b98b787a0dcb3c81863ab41567cc3ea6c27ccc619f7063cd02af36',
        'joint.onnx':'cfb85e0b0813825d0e6b29faa63fece0239e99c90fac5cb87f21cf0344c24445',
        'vocab.txt':'4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923'}

def prepare(out,pieces):
    cache=HERE.parent/'vendor'/'dev'
    cache.mkdir(parents=True,exist_ok=True)
    for name,digest in HASHES.items():
        path=cache/name
        if not path.exists():
            with tempfile.TemporaryDirectory(dir=cache) as tmp:
                part=Path(tmp)/name
                subprocess.run(['curl','-fsSL','--retry','3','--proto','=https','--proto-redir','=https',URL+name,'-o',part],check=True)
                if hashlib.sha256(part.read_bytes()).hexdigest()!=digest:raise ValueError(name)
                part.replace(path)
        if hashlib.sha256(path.read_bytes()).hexdigest()!=digest:raise ValueError(name)
    vocab=pieces.read_text(encoding='utf-8').splitlines()
    if (cache/'vocab.txt').read_text(encoding='utf-8').splitlines()!=[f'{s} {i}' for i,s in enumerate(vocab)]+['<blk> 1024']:
        raise ValueError('Incompatible Dev vocabulary')
    out.mkdir(parents=True,exist_ok=True)
    for f in ('decoder.onnx','joint.onnx'):shutil.copyfile(cache/f,out/f)
    for f in ('multi.json','Multi-LICENSE.txt'):shutil.copyfile(HERE/f,out/f)
    shutil.copytree(HERE/'licenses',out/'licenses',dirs_exist_ok=True)

if __name__=='__main__':prepare(Path(sys.argv[1]),Path(sys.argv[2]))
