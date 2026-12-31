"""Build from the pinned upstream TinyASR source on an Intel Mac. No model downloads at runtime."""
from pathlib import Path
import gzip,hashlib,os,shutil,subprocess,sys

revision='c2e03f26442ab2e4b9e14c3919a85eede2f86d84'
root=Path(__file__).resolve().parents[1]
out=root/'vendor/tiny'; out.mkdir(parents=True,exist_ok=True)
src=Path(sys.argv[1]).resolve()
weights={
 'en-ru-uk.tzf':'5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53',
 'silero_vad.onnx':'4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13',
 'tinypar.tpar':'e8b35212b43fd673de7fd86ced813fe44a2b126132a52b1c394d227e04917f4c'}
for name,digest in weights.items():
    data=(src/'models'/(name+'.gz')).read_bytes()
    if hashlib.sha256(data).hexdigest()!=digest: raise ValueError(name)
    (out/name).write_bytes(gzip.decompress(data))
shutil.copyfile(src/'LICENSE',out/'LICENSE')
(out/'NOTICE.txt').write_text('TinyASR · TelegramMessenger · Apache 2.0\nhttps://github.com/dkaraush/tinyasr/tree/'+revision+'\nhttps://huggingface.co/TelegramMessenger/TinyASR\n',encoding='utf-8')

def run(*args): subprocess.run(args,cwd=src,check=True)
def compile(target,kind,path):
    run(os.environ.get('RUSTC','rustc'),'--edition=2024','--crate-name','tinyasr','--crate-type',kind,'--cfg','feature="std"','--cfg','feature="c-api"','-C','opt-level=3','-C','panic=abort','--target',target,'src/lib.rs','-o',path)
if 'mac' in sys.argv:
    libs=[]
    for arch in ('x86_64','aarch64'):
        lib=out/f'{arch}.dylib';compile(arch+'-apple-darwin','cdylib',lib);libs.append(lib)
    run('lipo','-create',*libs,'-output',out/'libtinyasr.dylib')
if 'win' in sys.argv:
    zig=os.environ.get('ZIG','zig'); archive=out/'tinyasr.a'
    compile('x86_64-pc-windows-gnu','staticlib',archive)
    # This pinned Rust 1.101.0 object duplicates Zig's Windows stack probe.
    obj='compiler_builtins-0ab65327659f8c15.compiler_builtins.d72dd8735efd33e6-cgu.221.rcgu.o'
    run(zig,'ar','d',archive,obj)
    run(zig,'cc','-target','x86_64-windows-gnu','-shared','-s',root/'tiny/exports.def',archive,'-lkernel32','-lntdll','-luserenv','-lws2_32','-ldbghelp','-lapi-ms-win-core-synch-l1-2-0','-lunwind','-o',out/'tinyasr.dll')
