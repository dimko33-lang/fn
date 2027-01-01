import AVFoundation
import Foundation

enum SpeechModel:String, CaseIterable {
    case giga,tiny,dev,multi,nemo
    var title:String {
        switch self {
        case .giga:return "GigaAM v4"
        case .tiny:return "TinyASR · Telegram"
        case .dev:return "GigaAM Dev · ИТ-термины"
        case .multi:return "GigaAM Multi · 21 язык"
        case .nemo:return "NVIDIA Nemotron · русский"
        }
    }
    var optionalPack:Bool {self == .multi || self == .nemo}
    var shortName:String {self == .multi ? "Multi" : "Nemotron"}
    var sizeMB:Int {self == .multi ? 802 : 790}
    var installed:Bool {
        guard optionalPack else {return true}
        let folder=self == .multi ? "multi-v2-int8-1" : "nemotron-35-int4-1"
        let path=FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/Application Support/FnSquared/Models/\(folder)/ready")
        return FileManager.default.fileExists(atPath:path.path)
    }
    static var current:SpeechModel {
        let prefs=UserDefaults.standard
        let model=SpeechModel(rawValue:prefs.string(forKey:"speechModel") ?? "") ?? (prefs.bool(forKey:"useTiny") ? .tiny : .giga)
        return model.installed ? model : .giga
    }
    func save(){
        UserDefaults.standard.set(rawValue,forKey:"speechModel")
        UserDefaults.standard.set(self == .tiny,forKey:"useTiny")
    }
}

// All worker requests run on one serial queue, never on the audio thread.
final class Worker {
    let model:SpeechModel
    init(model:SpeechModel) { self.model=model }
    private var process: Process?
    private var input: FileHandle?
    private var output: FileHandle?
    func close() {
        try? input?.close(); try? output?.close()
        if process?.isRunning == true { process?.terminate() }
        process = nil; input = nil; output = nil
    }
    deinit { close() }
    static func python() throws -> Process {
        let p=Process()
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
        return p
    }
    func start() throws {
        if process?.isRunning == true { return }
        close()
        let p=try Worker.python(), to=Pipe(), from=Pipe()
        guard let script = Bundle.main.url(forResource:"streaming",withExtension:"py") else { throw Failure("Нет модуля диктовки") }
        p.arguments = ["-IB",script.path,"--"+model.rawValue]
        p.standardInput = to; p.standardOutput = from; p.standardError = FileHandle.nullDevice
        try p.run(); process = p; input = to.fileHandleForWriting; output = from.fileHandleForReading
        guard try reply()[0] == "ready" else { throw Failure("Ошибка загрузки модели") }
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
    func send(_ data:Data? = nil, raw:Bool=false) throws -> [String] {
        guard let file = input else { throw Failure("Нет движка") }
        // Reserved reset packets select the speech gate per take, without reloading weights.
        var length = (data.map { UInt32($0.count) } ?? (raw ? UInt32.max-1 : UInt32.max)).littleEndian
        var packet = withUnsafeBytes(of:&length){ Data($0) }
        if let data { packet.append(data) }
        try file.write(contentsOf:packet)
        return try reply()
    }
}

final class Speech {
    let queue = DispatchQueue(label:"FnVoice2.decoder",qos:.userInitiated)
    private var worker = Worker(model:SpeechModel.current)
    func select(model:SpeechModel, done:@escaping(Bool)->Void) {
        queue.async {
            let next=Worker(model:model)
            do {
                try next.start()
                self.worker.close(); self.worker=next; done(true)
            } catch { next.close(); done(false) }
        }
    }
    private var failed = false
    private var backup = Data()
    func preload(_ ready:@escaping(Bool)->Void) {
        queue.async {
            do { try self.worker.start(); ready(true) }
            catch { self.worker.close(); ready(false) }
        }
    }
    private var raw=false
    func reset() {
        let bypass = !UserDefaults.standard.bool(forKey:"useSilero")
        queue.async {
            self.raw=bypass && self.worker.model != .tiny
            self.backup = Data(); self.failed = false
            do { try self.worker.start(); _ = try self.worker.send(raw:self.raw) }
            catch { self.failed = true; self.worker.close() }
        }
    }
    func feed(_ pcm:Data, partial:@escaping(String)->Void) {
        guard !pcm.isEmpty else { return }
        queue.async {
            self.backup.append(pcm)
            if self.failed { return }
            do {
                let result = try self.worker.send(pcm)
                if result[0] == "partial" { partial(result[1]) }
            } catch { self.failed = true; self.worker.close() }
        }
    }
    func finish(_ done:@escaping(Result<String,Error>)->Void) {
        queue.async {
            defer { self.backup = Data() }
            for attempt in 0...1 {
                do {
                    if self.failed {
                        try self.worker.start(); _ = try self.worker.send(raw:self.raw)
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
    private var signal=MicSignal(boost:UserDefaults.standard.bool(forKey:"boostMic"))
    private var peak=0
    func takePeak()->Int {
        guard lock.try() else {return 0}
        defer {lock.unlock()}
        let value=peak;peak=0;return value
    }
    var summary:String {signal.summary+(signal.boost ? " · усиление" : "")}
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
            let pcm=UnsafeMutableBufferPointer(start:samples[0],count:Int(out.frameLength))
            self.peak=max(self.peak,self.signal.process(pcm))
            feed(Data(bytes:samples[0],count:pcm.count*2))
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
