"""One private stdin/stdout pair per app; no sockets, audio files or idle timers."""
from array import array
import json, os, struct, sys
from pathlib import Path
from contextlib import ExitStack
assets = Path(__file__).resolve().parent
import transcribe_cpp as tc

RATE = 16000
STEP = RATE // 10
DRAFT = '--draft' in sys.argv
OFFSETS = '--offsets' in sys.argv

def respond(kind, text=''):
    data = json.dumps([kind, text], ensure_ascii=False).encode()
    sys.stdout.buffer.write(struct.pack('<I', len(data)) + data)
    sys.stdout.buffer.flush()

class Dictation:
    def __init__(self, vad, asr):
        self.vad, self.asr = vad, asr
        self.reset()

    def reset(self):
        self.samples = array('h')
        self.parts = []
        self.consumed = 0
        self.reported = 0
        self.cursor = 5 * RATE
        self.best = None

    def decode(self, cut):
        chunk, self.samples = self.samples[:cut], self.samples[cut:]
        self.consumed += len(chunk)*2
        self.cursor = 5 * RATE
        self.best = None
        if len(chunk) < 2400:
            return
        pcm = array('f', (x/32768.0 for x in chunk))
        # Silero validates speech; pad short final fragments for the acoustic model.
        if not self.vad.run(pcm, min_speech_ms=120).segments:
            return
        if len(pcm) < RATE:
            pcm.extend([0.0] * (RATE-len(pcm)))
        text = self.asr.run(pcm, timestamps='none').text.strip()
        if text:
            self.parts.append(text)

    def feed(self, raw):
        self.samples.frombytes(raw)
        before = len(self.parts)
        while self.cursor <= len(self.samples):
            end = self.cursor
            self.cursor += STEP
            power = sum(x*x for x in self.samples[end-STEP:end])/STEP
            if end >= 10*RATE and (self.best is None or power < self.best[0]):
                self.best = (power, end - STEP//2)
            if power < 100**2:
                self.decode(end)
            elif end >= 12*RATE:
                self.decode(self.best[1])
        if OFFSETS and self.consumed != self.reported:
            self.reported = self.consumed
            respond('base:'+str(self.consumed), ' '.join(self.parts))
        else:
            respond('partial', ' '.join(self.parts)) if len(self.parts)>before else respond('ok')

with ExitStack() as stack:
    detector = stack.enter_context(tc.Model(Path(__file__).with_name('silero.gguf'), backend='cpu'))
    vad = stack.enter_context(detector.vad_session(n_threads=1))
    model = stack.enter_context(tc.Model(assets/'gigaam-v4.gguf', backend='cpu'))
    asr = stack.enter_context(model.session(n_threads=5 if DRAFT else 9))
    current = Dictation(vad, asr)
    source = sys.stdin.buffer
    respond('ready')
    while True:
        header = source.read(4)
        if len(header)!=4: break
        size, = struct.unpack('<I', header)
        if size == 0xffffffff:
            current.reset()
            respond('reset')
        elif size == 0:
            current.decode(len(current.samples))
            respond('final', ' '.join(current.parts))
            current.reset()
        else:
            if size > (RATE*26 if DRAFT else 65536) or size % 2: break
            raw = source.read(size)
            if len(raw)!=size: break
            if DRAFT:
                current.reset()
                current.samples.frombytes(raw)
                current.decode(len(current.samples))
                respond('draft', ' '.join(current.parts))
                current.reset()
            else:
                current.feed(raw)
            del raw
