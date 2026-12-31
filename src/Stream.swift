import AVFoundation
import Foundation

// All worker requests run on one serial queue, never on the audio thread.
final class Worker {
    private var process: Process?
    private var input: FileHandle?
    private var output: FileHandle?
    func close() {
        try? input?.close(); try? output?.close()
        if process?.isRunning == true { process?.terminate() }
        process = nil; input = nil; output = nil
    }
    deinit { close() }
    var native = false
    func start(draft:Bool = false) throws {
        if process?.isRunning == true { return }
        close()
        let p = Process(), to = Pipe(), from = Pipe()
        guard let resources = Bundle.main.resourceURL else { throw Failure("Нет ресурсов Fn²") }
        #if arch(arm64)
        let arch = "arm64"
        #else
        let arch = "x86_64"
        #endif
        let runtime = resources.appendingPathComponent("runtime/" + arch)
        p.executableURL = runtime.appendingPathComponent("python/bin/python3.12")
        p.environment = ["TRANSCRIBE_LIBRARY":runtime.appendingPathComponent("libtranscribe.dylib").path,
                         "PATH":"/usr/bin:/bin", "LANG":"en_US.UTF-8"]
        guard let script = Bundle.main.url(forResource:native ? "streaming" : "dictate",withExtension:"py") else { throw Failure("Нет модуля диктовки") }
        if draft { p.qualityOfService = .utility }
        p.arguments = ["-IB",script.path,draft ? "--draft" : "--offsets"]
        p.standardInput = to; p.standardOutput = from; p.standardError = FileHandle.nullDevice
        try p.run(); process = p; input = to.fileHandleForWriting; output = from.fileHandleForReading
        guard try reply()[0] == "ready" else { throw Failure("Ошибка загрузки GigaAM") }
    }
    private func read(_ count:Int) throws -> Data {
        guard let file = output else { throw Failure("Нет движка") }
        var result = Data()
        while result.count < count {
            var fd = pollfd(fd:file.fileDescriptor,events:Int16(POLLIN),revents:0)
            guard poll(&fd,1,30000)>0, let data = try file.read(upToCount:count-result.count), !data.isEmpty else { throw Failure("Движок не ответил") }
            result.append(data)
        }
        return result
    }
    private func reply() throws -> [String] {
        let n = try read(4).withUnsafeBytes { Int($0.loadUnaligned(as:UInt32.self).littleEndian) }
        guard n > 0, n < 1048576 else { throw Failure("Ошибка размера ответа") }
        let value = try JSONDecoder().decode([String].self,from:read(n))
        guard value.count == 2 else { throw Failure("Ошибка ответа") }
        return value
    }
    func send(_ data:Data? = nil) throws -> [String] {
        guard let file = input else { throw Failure("Нет движка") }
        var length = (data.map { UInt32($0.count) } ?? UInt32.max).littleEndian
        var packet = withUnsafeBytes(of:&length){ Data($0) }
        if let data { packet.append(data) }
        try file.write(contentsOf:packet)
        return try reply()
    }
}

final class Speech {
    let queue = DispatchQueue(label:"FnVoice2.decoder",qos:.userInitiated)
    private var worker = Worker()
    private let draftQueue = DispatchQueue(label:"FnVoice2.preview",qos:.utility)
    private let drafts = Worker()
    private var revision = 0, committed = 0, lastDraft = 0
    private var drafting = false, stable = ""
    private var failed = false
    private var backup = Data()
    func mode(_ native:Bool, ready:@escaping(Bool)->Void) {
        queue.async {
            self.revision += 1
            self.draftQueue.async { self.drafts.close() }
            let next = Worker(); next.native = native
            do {
                try next.start()
                self.worker.close(); self.worker = next
                ready(true)
            } catch { next.close(); ready(false) }
        }
    }
    func reset() {
        queue.async {
            self.revision += 1; self.committed = 0; self.lastDraft = 0; self.stable = ""
            self.backup = Data(); self.failed = false
            do { try self.worker.start(); _ = try self.worker.send() }
            catch { self.failed = true; self.worker.close() }
        }
    }
    func feed(_ pcm:Data, partial:@escaping(String)->Void) {
        guard !pcm.isEmpty else { return }
        let captured = ProcessInfo.processInfo.systemUptime
        queue.async {
            self.backup.append(pcm)
            if self.failed { return }
            do {
                let result = try self.worker.send(pcm)
                if result[0].hasPrefix("base:"), let offset = Int(result[0].dropFirst(5)) {
                    self.committed = offset; self.lastDraft = max(self.lastDraft,offset)
                    self.stable = result[1]
                    if offset > 0 && !self.stable.isEmpty { partial(self.stable) }
                } else if result[0] == "partial" { partial(result[1]) }
                if self.worker.native { return }
                // Drafts are disposable. No queued backlog, and final recognition never waits for one.
                let end = self.backup.count, base = self.committed, id = self.revision
                guard !self.drafting, end-self.lastDraft >= 27200, end-base >= 25600, end-base <= 384000,
                      ProcessInfo.processInfo.systemUptime-captured < 0.22 else { return }
                self.drafting = true; self.lastDraft = end
                let snapshot = self.backup.subdata(in:base..<end)
                self.draftQueue.async {
                    let preview: String
                    do {
                        try self.drafts.start(draft:true)
                        preview = try self.drafts.send(snapshot)[1]
                    } catch { self.drafts.close(); preview = "" }
                    self.queue.async {
                        self.drafting = false
                        guard self.revision == id, self.committed == base, !preview.isEmpty else { return }
                        partial(self.stable.isEmpty ? preview : self.stable + " " + preview)
                    }
                }
            } catch { self.failed = true; self.worker.close() }
        }
    }
    func finish(_ done:@escaping(Result<String,Error>)->Void) {
        queue.async {
            self.revision += 1
            defer { self.backup = Data(); self.stable = "" }
            for attempt in 0...1 {
                do {
                    if self.failed {
                        try self.worker.start(); _ = try self.worker.send()
                        for pos in stride(from:0,to:self.backup.count,by:16000) {
                            _ = try self.worker.send(self.backup.subdata(in:pos..<min(pos+16000,self.backup.count)))
                        }
                    }
                    let result = try self.worker.send(Data())
                    guard result[0] == "final" else { throw Failure("Нет итогового текста") }
                    self.failed = false; done(.success(result[1])); return
                } catch {
                    self.failed = true; self.worker.close()
                    if attempt == 1 { done(.failure(error)) }
                }
            }
        }
    }
}

// A fresh converter per recording; retain only raw PCM for a single retry in memory.
final class Capture {
    private let engine = AVAudioEngine()
    private let lock = NSLock()
    private var live = false
    private var installed = false
    private(set) var error = false
    func start(_ feed:@escaping(Data)->Void) throws {
        let node = engine.inputNode, fmt = node.outputFormat(forBus:0)
        guard fmt.sampleRate > 0, fmt.channelCount > 0,
              let dest = AVAudioFormat(commonFormat:.pcmFormatInt16,sampleRate:16000,channels:1,interleaved:false),
              let converter = AVAudioConverter(from:fmt,to:dest) else { throw Failure("Микрофон недоступен") }
        live = true
        node.installTap(onBus:0,bufferSize:4096,format:fmt) { [weak self] buffer,_ in
            guard let self else { return }
            self.lock.lock(); defer { self.lock.unlock() }
            guard self.live else { return }
            let capacity = AVAudioFrameCount(ceil(Double(buffer.frameLength)*16000/fmt.sampleRate))+256
            guard let out = AVAudioPCMBuffer(pcmFormat:dest,frameCapacity:capacity) else { self.error = true; return }
            var sent = false, err:NSError?
            let result = converter.convert(to:out,error:&err) { _, flag in
                if sent { flag.pointee = .noDataNow; return nil }
                sent = true; flag.pointee = .haveData; return buffer
            }
            guard result != .error, let samples = out.int16ChannelData else { self.error = true; return }
            feed(Data(bytes:samples[0],count:Int(out.frameLength)*2))
        }
        installed = true
        do { try engine.start() } catch { stop(); throw error }
    }
    func stop() {
        lock.lock(); live = false; lock.unlock()
        if installed { engine.inputNode.removeTap(onBus:0); installed = false }
        engine.stop()
    }
}
