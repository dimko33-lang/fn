import Cocoa
import AVFoundation
import Carbon.HIToolbox

struct Failure: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}
func replay(_ url: URL, live:Bool, speech:Speech) throws {
    let file = try AVAudioFile(forReading:url, commonFormat:.pcmFormatInt16, interleaved:false)
    let fmt = file.processingFormat
    guard fmt.sampleRate == 16000, fmt.channelCount == 1, file.length > 0, file.length <= 16000*601,
          let buffer = AVAudioPCMBuffer(pcmFormat:fmt, frameCapacity:AVAudioFrameCount(file.length)) else {
        throw Failure("Нужна запись 16 кГц, моно, до 10 минут")
    }
    try file.read(into:buffer)
    guard let samples = buffer.int16ChannelData else { throw Failure("Нет звука") }
    let data = Data(bytes:samples[0], count:Int(buffer.frameLength)*2)
    let sem = DispatchSemaphore(value:0)
    var loaded = false
    speech.preload { loaded = $0; sem.signal() }; sem.wait()
    guard loaded else { throw Failure("Движок не загрузился") }
    let start = ProcessInfo.processInfo.systemUptime
    speech.reset()
    for pos in stride(from:0,to:data.count,by:3200) {
        let end = min(pos+3200,data.count)
        if live { Thread.sleep(forTimeInterval:max(0,start+Double(end)/32000-ProcessInfo.processInfo.systemUptime)) }
        speech.feed(data.subdata(in:pos..<end)) { print("partial",ProcessInfo.processInfo.systemUptime-start,$0) }
    }
    let stop = ProcessInfo.processInfo.systemUptime
    var result:Result<String,Error>?
    speech.finish { result = $0; sem.signal() }; sem.wait()
    print("final",ProcessInfo.processInfo.systemUptime-stop,try result!.get())
}

// Keep the original clipboard in memory only until the target consumes ⌘V.
@MainActor final class PasteLease {
    private let board: NSPasteboard
    private let saved: [NSPasteboardItem]
    private let version: Int

    init?(_ text: String, on board: NSPasteboard = .general) {
        let before = board.changeCount
        var items: [NSPasteboardItem] = []
        for source in board.pasteboardItems ?? [] {
            let item = NSPasteboardItem()
            for type in source.types {
                guard let data = source.data(forType: type), item.setData(data, forType: type) else { return nil }
            }
            items.append(item)
        }
        let temporary = NSPasteboardItem()
        guard temporary.setString(text, forType: .string),
              temporary.setData(Data(), forType: NSPasteboard.PasteboardType("org.nspasteboard.TransientType")),
              board.changeCount == before else { return nil }
        let cleared = board.clearContents()
        guard board.writeObjects([temporary]) else {
            if board.changeCount == cleared && !items.isEmpty { board.writeObjects(items) }
            return nil
        }
        self.board = board
        saved = items
        version = board.changeCount
    }

    var unchanged: Bool { board.changeCount == version }
    func restore() {
        guard board.changeCount == version else { return }
        board.clearContents()
        if !saved.isEmpty { board.writeObjects(saved) }
    }
}

struct FnGesture {
    enum Action { case start, finish, none }
    private var start: UInt64?
    private var down = false
    mutating func event(pressed:Bool, time:UInt64, recording:Bool, busy:Bool) -> Action {
        guard down != pressed else { return .none }
        down = pressed
        if pressed {
            start = nil
            guard !busy else { return .none }
            if recording { return .finish }
            start = time
            return .start
        }
        defer { start = nil }
        guard let start, recording, !busy, time >= start, time-start >= 350_000_000 else { return .none }
        return .finish
    }
    static func check() {
        var g = FnGesture()
        func event(_ down:Bool,_ ms:UInt64,_ recording:Bool,_ busy:Bool = false) -> Action {
            g.event(pressed:down,time:ms*1_000_000,recording:recording,busy:busy)
        }
        precondition(event(true,0,false) == .start && event(false,3000,true) == .finish)
        precondition(event(true,4000,false) == .start && event(false,4100,true) == .none)
        precondition(event(true,7000,true) == .finish && event(false,8000,false) == .none)
        precondition(event(true,9000,false,true) == .none && event(false,9900,false) == .none)
        print("PASS: hold, tap, no double submit, busy")
    }
}

@MainActor final class Voice: NSObject, NSApplicationDelegate {
    let icon = NSStatusBar.system.statusItem(withLength:NSStatusItem.variableLength)
    let retry = NSMenuItem(title:"Проверить доступ к Fn", action:#selector(enable), keyEquivalent:"")
    var tap: CFMachPort?
    var recorder: Capture?
    let speech = Speech()
    var generation = 0
    var partial = ""
    private var manuscript = Manuscript()
    func didEdit(_ text:String) {
        manuscript.edit(text); partial = text
        if recorder != nil { updateHUD() }
    }
    var limit: Timer?
    private let otherVersions = ["local.nikita.fnvoice", "local.nikita.fnvoice2"]
    var originalRunning: Bool { otherVersions.contains { !NSRunningApplication.runningApplications(withBundleIdentifier:$0).isEmpty } }
    var busy = false
    private let updates = Updates()
    private var modelItems=[NSMenuItem]()
    private var removals=[NSMenuItem]()
    private var managing=false
    private func refreshModels(){
        for (entry,model) in zip(modelItems,SpeechModel.allCases){
            entry.state = model == SpeechModel.current ? .on : .off
            entry.title = model.installed ? model.title : "Скачать \(model.title) · \(model.sizeMB) МБ…"
        }
        for entry in removals {
            let pack=SpeechModel.allCases[entry.tag]
            entry.title="Удалить \(pack.shortName) с диска…"
            entry.isHidden = !pack.installed || SpeechModel.current == pack
        }
    }
    @objc func managePack(_ item:NSMenuItem){
        guard !managing && !busy && recorder == nil else { NSSound.beep();return }
        let index=item.tag, remove=removals.contains(item)
        let pack=SpeechModel.allCases[index]
        guard pack.optionalPack, !remove || SpeechModel.current != pack else {return}
        let name=pack.shortName
        let alert=NSAlert();alert.messageText=remove ? "Удалить \(name)?" : "Скачать \(name)?"
        let details=pack == .multi ? "21 язык, включая русский. ONNX: Tdhdcd." : "NVIDIA Nemotron 3.5 Streaming. Многоязычная модель с подсказкой русского языка. Экспериментальная версия INT4 от onnx-community."
        alert.informativeText=remove ? "Освободится около \(pack.sizeMB) МБ. Встроенные модели останутся." : "\(details) \(pack.sizeMB) МБ с Hugging Face. После загрузки выберите \(name) в меню «Модель»."
        alert.addButton(withTitle:remove ? "Удалить" : "Скачать");alert.addButton(withTitle:"Отмена")
        guard alert.runModal() == .alertFirstButtonReturn, !busy, recorder == nil else {return}
        managing=true;item.title=remove ? "Удаляю \(name)…" : "Загружаю \(name)…"
        DispatchQueue.global(qos:.utility).async {
            var ok=false
            do {
                let p=try Worker.python(), pipe=Pipe()
                guard let script=Bundle.main.url(forResource:"catalog",withExtension:"py") else {throw Failure("Нет каталога")}
                p.arguments=["-IB",script.path,remove ? "remove":"download",pack.rawValue]
                p.standardOutput=pipe;p.standardError=FileHandle.nullDevice
                try p.run()
                while true {
                    let data=pipe.fileHandleForReading.availableData
                    if data.isEmpty {break}
                    if let n=String(decoding:data,as:UTF8.self).split(separator:"\n").last.flatMap({Int($0)}) {
                        DispatchQueue.main.async {self.modelItems[index].title="Загружаю \(name) · \(n)%"}
                    }
                }
                p.waitUntilExit();ok=p.terminationStatus==0
            }catch{}
            let success=ok
            DispatchQueue.main.async {
                self.managing=false;self.refreshModels()
                if !success {let a=NSAlert();a.messageText="Не удалось изменить каталог \(name)";a.informativeText="Проверьте сеть и свободное место.";a.runModal()}
            }
        }
    }
    @objc func selectModel(_ item:NSMenuItem) {
        guard !busy && recorder == nil else { NSSound.beep();return }
        guard item.state != .on else {return}
        let model=SpeechModel.allCases[item.tag]
        if model.optionalPack {
            guard !managing else {return}
            if !model.installed {managePack(item);return}
        }
        busy=true;show("Загрузка модели…", "Fn² …")
        speech.select(model:model) { [weak self] ok in
            DispatchQueue.main.async {
                guard let self else {return}
                self.busy=false
                if ok {
                    model.save();self.refreshModels();self.refreshMic()
                }
                self.show(ok ? "Модель: " + item.title : "Ошибка загрузки. Оставлена прежняя модель.")
            }
        }
    }
    var gesture = FnGesture()
    private let shortcut = Shortcut()
    @objc func selectShortcut() {
        guard !busy && recorder == nil else { NSSound.beep(); return }
        shortcut.choose(); gesture = FnGesture()
        if tap != nil { show("Клавиша диктовки: " + shortcut.current.name) }
    }
    private var destination: Delivery?
    private var requestedEnter = false
    private var permissionWatch: Timer?
    private var autoEnter: Bool { !UserDefaults.standard.bool(forKey:"manualReturn") }
    @objc func changeEnter(_ item:NSMenuItem) {
        UserDefaults.standard.set(autoEnter,forKey:"manualReturn")
        item.state = autoEnter ? .on : .off
        if !autoEnter { requestedEnter = false }
        updateHUD()
    }
    var target: pid_t?
    private var lease: PasteLease?
    private var lastText = ""
    private var savedDraft = ""
    private let draftItem=NSMenuItem(title:"Скопировать последний прерванный ввод",action:#selector(copyDraft),keyEquivalent:"")
    @objc private func copyDraft() {
        guard !savedDraft.isEmpty,!IsSecureEventInputEnabled() else {return}
        let board=NSPasteboard.general
        board.clearContents();board.setString(savedDraft,forType:.string)
        show("Полный черновик скопирован")
    }
    private var hud: DictationPanel?
    private var clipboardAtStop = -1
    private func hidePanel() {
        hud?.finishEditing(); hud = nil
    }
    private func recover(_ text:String, _ reason:String) {
        destination = nil; partial = ""
        guard !text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else { show(reason); return }
        lastText = text
        let board = NSPasteboard.general
        guard board.changeCount == clipboardAtStop, !IsSecureEventInputEnabled() else {
            show(reason + " · текст сохранён в меню Fn²"); return
        }
        board.clearContents()
        let copied = board.setString(text,forType:.string)
        show(reason + (copied ? " · текст в буфере, ⌘V" : " · текст сохранён в меню Fn²"))
    }
    private var deck:Deck?
    private var micSettings=[NSMenuItem]()
    private let micKeys=["hideMeter","boostMic","useSilero"]
    private let lastLevel=NSMenuItem(title:"",action:nil,keyEquivalent:"")
    private let lastStop=NSMenuItem(title:"",action:nil,keyEquivalent:"")
    private func refreshMic(){
        for item in micSettings {
            let flag=UserDefaults.standard.bool(forKey:micKeys[item.tag])
            item.state=(item.tag==0 ? !flag : flag) ? .on : .off
            item.isEnabled=recorder==nil && !(item.tag==2 && SpeechModel.current == .tiny)
        }
    }
    @objc private func changeMic(_ item:NSMenuItem){
        guard recorder==nil, !busy else {NSSound.beep();return}
        let key=micKeys[item.tag],prefs=UserDefaults.standard
        prefs.set(!prefs.bool(forKey:key),forKey:key);refreshMic()
    }
    private func closeMeter(){deck?.stopMeter();deck=nil;refreshMic()}
    private var directActive=false, directFailed=false, fallback=false
    private var tailRevision=0
    private var telegramDeadline:TimeInterval?
    private func keepDraftOrStop() {
        directFailed=true
        guard destination?.localDraftAllowed==true else {stop(returnToOrigin:false,reason:destination?.interruption ?? "Потеря поля ввода");return}
        let reason=destination?.interruption ?? "Ввод приостановлен"
        show(reason+" · запись продолжается · итог в меню", "🔴 Fn² · черновик")
    }
    private func sendPartial(_ id:Int, flush:Bool=false) {
        guard generation==id, recorder != nil, directActive, !partial.isEmpty else {return}
        tailRevision+=1
        let revision=tailRevision
        let now=ProcessInfo.processInfo.systemUptime
        // Never replay after a partial keystroke, changed field or expired retry.
        if directFailed {keepDraftOrStop();return}
        if let end=telegramDeadline, now>=end {keepDraftOrStop();return}
        if destination?.direct(partial,flush:flush) != true {
            guard destination?.waitingForTelegram==true else {keepDraftOrStop();return}
            if telegramDeadline==nil {telegramDeadline=now+1.5}
            DispatchQueue.main.asyncAfter(deadline:.now()+0.075) { [weak self] in
                guard let self, self.tailRevision==revision else {return}
                self.sendPartial(id,flush:flush)
            }
            return
        }
        telegramDeadline=nil
        if !flush, destination?.debounceTail==true {
            DispatchQueue.main.asyncAfter(deadline:.now()+0.38) { [weak self] in
                guard let self, self.tailRevision==revision else {return}
                self.sendPartial(id,flush:true)
            }
        }
    }
    @objc func selectInput(_ item:NSMenuItem) {
        guard !busy, recorder==nil else {return}
        UserDefaults.standard.set(item.tag==1,forKey:"directInput")
        for entry in item.menu?.items ?? [] {entry.state = entry.tag==item.tag ? .on : .off}
    }
    private var hudEnabled: Bool { !UserDefaults.standard.bool(forKey:"hideHUD") }
    @objc func toggleHUD(_ item:NSMenuItem) {
        UserDefaults.standard.set(hudEnabled,forKey:"hideHUD")
        item.state = hudEnabled ? .on : .off
        updateHUD()
    }
    private func updateHUD() {
        let draft=directActive && directFailed
        guard draft || (!directActive && (hudEnabled || fallback)), recorder != nil, !busy, let screen = NSScreen.main else {
            hidePanel(); return
        }
        let panel = hud ?? DictationPanel(screen:screen,owner:self)
        hud = panel
        panel.render(partial,phase:draft ? .draft : .recording,info:"")
    }
    func show(_ message:String, _ symbol:String = "Fn²") {
        updateHUD()
        icon.button?.title = symbol; icon.button?.toolTip = message
        retry.isHidden = tap != nil && !originalRunning
    }
    @objc func talkToNikita() {
        guard !busy, recorder == nil else { NSSound.beep(); return }
        if !NSWorkspace.shared.open(URL(string:"https://t.me/+qVu-MWiMnkxiNjNi")!) {
            let alert = NSAlert()
            alert.messageText = "Не удалось открыть LightRoom в Telegram"
            alert.informativeText = "https://t.me/+qVu-MWiMnkxiNjNi"
            alert.runModal()
        }
    }
    func setupMenu() {
        let menu = NSMenu()
        let send = menu.addItem(withTitle:"Автоотправка (Enter)",action:#selector(changeEnter(_:)),keyEquivalent:"")
        send.target = self; send.state = autoEnter ? .on : .off
        let option = menu.addItem(withTitle:"Плашка внизу экрана",action:#selector(toggleHUD(_:)),keyEquivalent:"")
        option.target = self; option.state = hudEnabled ? .on : .off
        let modes=NSMenu()
        for (i,title) in ["В окне редактора","Прямо в поле · без Enter"].enumerated() {
            let item=modes.addItem(withTitle:title,action:#selector(selectInput(_:)),keyEquivalent:"")
            item.tag=i; item.target=self; item.state = (i==1)==UserDefaults.standard.bool(forKey:"directInput") ? .on : .off
        }
        menu.addItem(withTitle:"Способ ввода",action:nil,keyEquivalent:"").submenu=modes
        let models=NSMenu()
        for (index,model) in SpeechModel.allCases.enumerated() {
            let item=models.addItem(withTitle:model.title,action:#selector(selectModel(_:)),keyEquivalent:"")
            item.tag=index;item.target=self;modelItems.append(item)
        }
        for (index,model) in SpeechModel.allCases.enumerated() where model.optionalPack {
            let item=models.addItem(withTitle:"",action:#selector(managePack(_:)),keyEquivalent:"")
            item.tag=index;item.target=self;removals.append(item)
        }
        refreshModels()
        menu.addItem(withTitle:"Модель",action:nil,keyEquivalent:"").submenu=models
        let mic=NSMenu();mic.autoenablesItems=false
        for (i,title) in ["Индикатор уровня внизу","Усилить тихую речь","Фильтр речи Silero"].enumerated(){
            let item=mic.addItem(withTitle:title,action:#selector(changeMic(_:)),keyEquivalent:"")
            item.tag=i;item.target=self;micSettings.append(item)
        }
        micSettings[1].toolTip="До +12 дБ с защитой от перегрузки. Фон тоже станет громче."
        micSettings[2].toolTip="Прежний режим. Экономит ресурсы в паузах, но может пропустить тихую речь. Не применяется к Tiny."
        for item in [NSMenuItem.separator(),lastLevel,lastStop]{item.isHidden=true;item.isEnabled=false;mic.addItem(item)}
        menu.addItem(withTitle:"Микрофон",action:nil,keyEquivalent:"").submenu=mic;refreshMic()
        menu.addItem(withTitle:"Назначить клавишу…",action:#selector(selectShortcut),keyEquivalent:"").target = self
        menu.addItem(.separator())
        updates.attach(to:menu)
        let chat = menu.addItem(withTitle:"Поговорить с Никитой…",action:#selector(talkToNikita),keyEquivalent:"")
        chat.target = self
        chat.toolTip = "Открыть группу LightRoom в Telegram после завершения диктовки"
        menu.addItem(.separator())
        retry.isHidden = true; retry.target = self; menu.addItem(retry)
        menu.addItem(withTitle:"Выйти",action:#selector(quit),keyEquivalent:"").target = self
        let copy = NSMenuItem(title:"Скопировать последнюю диктовку",action:#selector(copyLast),keyEquivalent:"")
        copy.target = self
        menu.insertItem(copy, at:2)
        draftItem.isHidden=savedDraft.isEmpty;draftItem.target=self
        menu.insertItem(draftItem,at:3)
        icon.menu = menu
    }
    func applicationDidFinishLaunching(_ note:Notification) {
        setupMenu()
        updates.start { [weak self] in self?.busy == true || self?.managing == true || self?.recorder != nil }
        let center = NSWorkspace.shared.notificationCenter
        center.addObserver(self,selector:#selector(otherExited(_:)),name:NSWorkspace.didTerminateApplicationNotification,object:nil)
        center.addObserver(self,selector:#selector(wake(_:)),name:NSWorkspace.didWakeNotification,object:nil)
        speech.preload { [weak self] loaded in
            if !loaded { DispatchQueue.main.async {
                guard let self else {return}
                if SpeechModel.current.optionalPack && !self.busy && self.recorder == nil {self.selectModel(self.modelItems[0])}
                else {self.show("Не удалось загрузить модель", "Fn² !")}
            }}
        }
        enable()
    }
    private var shortcutStarted = false
    @objc func otherExited(_ note:Notification) {
        guard let app = note.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication,
              (otherVersions + ["com.pais.handy"]).contains(app.bundleIdentifier ?? "") else { return }
        DispatchQueue.main.async { self.enable() }
    }
    @objc func wake(_ note:Notification) {
        if let tap, CFMachPortIsValid(tap) { CGEvent.tapEnable(tap:tap,enable:true); gesture = FnGesture() }
        else { tap = nil; enable() }
    }
    @objc func enable() {
        guard !busy && recorder == nil else { return }
        if originalRunning { show("Сначала выйдите из старого FnVoice"); return }
        if NSWorkspace.shared.runningApplications.contains(where:{$0.bundleIdentifier == "com.pais.handy"}) {
            show("Закройте Handy, чтобы использовать Fn", "Fn² !"); return
        }
        if AVCaptureDevice.authorizationStatus(for:.audio) == .notDetermined {
            show("Ожидаю разрешения на микрофон", "Fn² …")
            AVCaptureDevice.requestAccess(for:.audio) { _ in DispatchQueue.main.async { self.enable() } }; return
        }
        guard AVCaptureDevice.authorizationStatus(for:.audio) == .authorized else { show("Разрешите микрофон в настройках", "Fn !"); return }
        guard AXIsProcessTrustedWithOptions([kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String:true] as CFDictionary) else {
            show("Универсальный доступ → Fn²", "Fn² !")
            permissionWatch?.invalidate()
            let deadline = Date().addingTimeInterval(180)
            permissionWatch = Timer.scheduledTimer(withTimeInterval:2,repeats:true) { [weak self] timer in
                if AXIsProcessTrusted() { timer.invalidate(); DispatchQueue.main.async { self?.enable() } }
                else if Date() > deadline { timer.invalidate() }
            }; return
        }
        if let port = tap, !CFMachPortIsValid(port) { tap = nil }
        if tap == nil {
            let callback: CGEventTapCallBack = { _, type, event, context in
                let app = Unmanaged<Voice>.fromOpaque(context!).takeUnretainedValue()
                if type == .tapDisabledByTimeout || type == .tapDisabledByUserInput {
                    DispatchQueue.main.async {
                        if let port = app.tap { CGEvent.tapEnable(tap:port,enable:true) }
                        app.gesture = FnGesture()
                    }
                } else if type == .flagsChanged {
                    let code=Int(event.getIntegerValueField(.keyboardEventKeycode))
                    if code==kVK_Function || code==kVK_CapsLock {
                        let pressed = event.flags.contains(.maskSecondaryFn)
                        let time = event.timestamp
                        DispatchQueue.main.async { app.shortcut.flags(code,pressed,time) }
                    }
                }
                return Unmanaged.passUnretained(event)
            }
            guard let port = CGEvent.tapCreate(tap:.cgSessionEventTap,place:.tailAppendEventTap,options:.listenOnly,
                eventsOfInterest:1 << CGEventType.flagsChanged.rawValue,callback:callback,userInfo:Unmanaged.passUnretained(self).toOpaque()) else {
                _ = CGRequestListenEventAccess(); show("Разрешите мониторинг ввода и перезапустите", "Fn !"); return
            }
            tap = port
            CFRunLoopAddSource(CFRunLoopGetMain(),CFMachPortCreateRunLoopSource(nil,port,0),.commonModes)
        }
        if let port = tap { CGEvent.tapEnable(tap:port,enable:true) }
        gesture = FnGesture(); permissionWatch?.invalidate()
        if !shortcutStarted {
            shortcutStarted=true
            let ok=shortcut.start { [weak self] down,time in self?.key(down,time:time) }
            if !ok { show("Сохранённая клавиша недоступна · используйте Fn"); return }
        }
        show("Клавиша диктовки: " + shortcut.current.name)
    }
    func key(_ pressed:Bool,time:UInt64) {
        if pressed && recorder == nil && originalRunning { show("Запущен старый FnVoice"); return }
        if updates.installPending && recorder == nil { return }
        switch gesture.event(pressed:pressed,time:time,recording:recorder != nil,busy:busy) {
        case .start: toggle()
        case .finish: requestedEnter = autoEnter; stop(returnToOrigin:true,reason:pressed ? "Повторное нажатие" : "Клавиша отпущена после удержания")
        case .none: break
        }
    }
    @objc func toggle() {
        guard !busy else { return }
        if recorder != nil { stop(); return }
        guard tap != nil else { enable(); return }
        hidePanel(); requestedEnter = false
        destination = Delivery()
        let requested=UserDefaults.standard.bool(forKey:"directInput")
        directActive=requested && destination?.beginDirect()==true
        directFailed=false; telegramDeadline=nil; fallback=requested && !directActive
        do {
            target = NSWorkspace.shared.frontmostApplication?.processIdentifier
            let r = Capture(), decoder = speech
            generation += 1; let id = generation; partial = ""; manuscript = Manuscript()
            decoder.reset()
            try r.start { [weak self] data in
                decoder.feed(data) { [weak self] text in
                    DispatchQueue.main.async { [weak self] in
                        guard let self, self.generation == id, self.recorder != nil else { return }
                        self.partial = self.manuscript.accept(text)
                        if self.directActive {
                            self.sendPartial(id)
                            return
                        }
                        if self.hud?.text.hasMarkedText() != true { self.updateHUD() }
                    }
                }
            }
            limit = Timer.scheduledTimer(withTimeInterval:3600,repeats:false) { [weak self] _ in
                DispatchQueue.main.async { if self?.generation == id { self?.stop(returnToOrigin:false,reason:"Лимит записи — 1 час") } }
            }
            recorder = r;refreshMic()
            if !UserDefaults.standard.bool(forKey:"hideMeter"),let screen=NSScreen.main {
                let meter=Deck(screen:screen);deck=meter;meter.start(r)
            }
            show(directActive ? "Запись прямо в поле" : fallback ? "Для этого поля открыт редактор" : "Запись", "🔴 Fn²")
            if !IsSecureEventInputEnabled(), let pid = target,
               NSWorkspace.shared.frontmostApplication?.processIdentifier == pid {
                hud?.beginEditing()
            }
        } catch { cancel(); show(error.localizedDescription,"Fn !") }
    }
    @objc func stop() { stop(returnToOrigin:false) }
    private func stop(returnToOrigin:Bool,reason:String="Остановлено вручную") {
        guard let r = recorder else { return }
        limit?.invalidate(); limit = nil; r.stop(); recorder = nil; busy = true;closeMeter()
        let gate=SpeechModel.current == .tiny ? "Tiny" : UserDefaults.standard.bool(forKey:"useSilero") ? "Silero" : "без фильтра"
        lastLevel.title=r.summary+" · "+gate
        lastStop.title=r.error ? "Ошибка преобразования звука" : reason
        for item in lastLevel.menu?.items.suffix(3) ?? [] {item.isHidden=false}
        // Release panel focus before resolving the remembered destination.
        hidePanel()
        clipboardAtStop = NSPasteboard.general.changeCount
        let bad = r.error
        show("Распознаю локально", "Fn² …")
        speech.finish { result in
            DispatchQueue.main.async {
                let recovered = self.partial
                if case .failure = result {self.lastStop.title += " · ошибка распознавания"}
                else if (try? result.get())?.isEmpty==true {self.lastStop.title += " · нет текста"}
                self.busy = false; self.partial = ""
                if self.directActive {
                    self.directActive=false
                    defer {self.destination=nil}
                    let final=(try? result.get()) ?? ""
                    let full=final.isEmpty ? recovered : final
                    guard !full.isEmpty else {self.show("Речь не распознана", "Fn !");return}
                    self.lastText=full
                    guard !bad, !self.directFailed, !final.isEmpty, self.destination?.direct(final,final:true)==true else {
                        let reason=self.destination?.interruption ?? "Ввод остановлен"
                        if !self.lastStop.title.contains(reason) {self.lastStop.title += " · "+reason}
                        self.savedDraft=full;self.draftItem.isHidden=false
                        if returnToOrigin, !bad, !final.isEmpty, self.destination?.finishDraft(final)==true {
                            self.lastStop.title += " · продолжен ввод без Enter"
                            self.show("Ввод продолжен · без Enter");return
                        }
                        if returnToOrigin, self.destination?.localDraftAllowed==true {
                            self.recover(full,reason+" · полный черновик")
                        } else {self.show(reason+" · полный черновик в меню Fn²")}
                        self.icon.button?.title="Fn² · черновик"
                        return
                    }
                    if self.destination?.needsReview==true {self.show("Есть уточнения · итог в меню Fn²", "Fn !")}
                    else {self.show("Введено · без Enter")};return
                }
                if bad {
                    let saved = (try? result.get()).flatMap { $0.isEmpty ? nil : self.manuscript.accept($0) } ?? recovered
                    self.recover(saved,"Ошибка звука · текст неполный"); return
                }
                switch result {
                case .failure(let e):
                    self.recover(recovered,e.localizedDescription)
                case .success(let text):
                    let final = self.manuscript.accept(text)
                    if self.manuscript.review {
                        self.recover(final,"Проверьте правку · без отправки")
                    } else if returnToOrigin, let recipient = self.destination,
                              !final.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty {
                        self.busy = true; self.partial = final
                        Task { @MainActor in
                            let found = await recipient.returnToWindow()
                            self.busy = false; self.partial = ""
                            if found { self.paste(final) }
                            else {
                                self.recover(final,"Исходное поле недоступно")
                            }
                        }
                    } else { self.paste(final) }
                }
            }
        }
    }
    func paste(_ text:String) {
        guard !text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else {
            show(manuscript.edited ? "Пустая диктовка · без вставки" : "Речь не распознана"); return
        }
        lastText = text
        lease?.restore(); lease = nil
        guard let recipient = destination, recipient.matches(),let pid = target, recipient.pid == pid,
              !IsSecureEventInputEnabled(), AXIsProcessTrusted(),
              let a = CGEvent(keyboardEventSource:nil,virtualKey:CGKeyCode(kVK_ANSI_V),keyDown:true),
              let b = CGEvent(keyboardEventSource:nil,virtualKey:CGKeyCode(kVK_ANSI_V),keyDown:false),
              let temporary = PasteLease(recipient.pasteText(text)) else {
            recover(text,"Поле недоступно"); return
        }
        let send = !fallback && requestedEnter && autoEnter && recipient.allowsSubmit
        if send { recipient.prepare() }
        guard recipient.matches() && temporary.unchanged else {
            destination = nil
            show(temporary.unchanged ? "Поле изменилось · текст в буфере, ⌘V" : "Текст сохранён в меню Fn²"); return
        }
        lease = temporary; busy = true
        for e in [a,b] { e.flags = .maskCommand; e.postToPid(pid) }
        Task { @MainActor [weak self] in
            guard let self, self.lease === temporary else { return }
            if send && recipient.canObservePaste {
                // Check immediately. The deadline is a fallback, not a minimum delay.
                let clock = ContinuousClock()
                let deadline = clock.now.advanced(by:.milliseconds(710))
                var interval = 8
                while self.autoEnter, temporary.unchanged, clock.now < deadline, recipient.waitingForPaste {
                    try? await clock.sleep(until:min(deadline,clock.now.advanced(by:.milliseconds(interval))))
                    guard self.lease === temporary else { return }
                    interval = min(50,interval * 2)
                }
            } else {
                // No auto-send: keep the clipboard available for asynchronous readers.
                try? await Task.sleep(for:.milliseconds(350))
            }
            guard self.lease === temporary else { return }
            let submitted = send && self.autoEnter && temporary.unchanged && recipient.submit(text)
            let unchanged = temporary.unchanged
            let pending = !submitted && unchanged && recipient.keepClipboard
            if !pending { temporary.restore() }
            self.lease = nil; self.busy = false; self.destination = nil; self.partial = ""
            let reason: String
            if !self.autoEnter { reason = "автоотправка выключена" }
            else if !self.requestedEnter { reason = "запись завершена не горячей клавишей" }
            else if !recipient.allowsSubmit { reason = "терминал без подтверждённого Pi" }
            else if !unchanged { reason = "изменился буфер обмена" }
            else { reason = recipient.skipReason }
            self.show(submitted ? "Вставлено · Enter" : pending ? "Вставка не подтверждена · текст в буфере" : "Enter вручную · " + reason)
        }
    }
    @objc func copyLast() {
        guard !lastText.isEmpty else { show("Пока нет диктовки"); return }
        let board = NSPasteboard.general
        board.clearContents(); board.setString(lastText,forType:.string)
        show("Последняя диктовка скопирована")
    }
    @objc func cancel() {
        guard !busy else { return }; generation += 1; limit?.invalidate(); limit = nil
        recorder?.stop(); recorder = nil; closeMeter(); partial = ""; speech.reset(); show("Запись отменена")
    }
    @objc func quit() {
        guard !busy else { show("Дождитесь распознавания", "Fn …"); return }
        NSApp.terminate(nil)
    }
    func applicationWillTerminate(_ note:Notification) { shortcut.stop(); NSWorkspace.shared.notificationCenter.removeObserver(self); lease?.restore(); recorder?.stop(); closeMeter() }
}
signal(SIGPIPE,SIG_IGN)
if CommandLine.arguments.contains("--focus-test") {
    MainActor.assumeIsolated { _ = NSApplication.shared; DictationPanel.checkFocus(Voice()) }
} else if CommandLine.arguments.contains("--delivery-test") {
    MainActor.assumeIsolated { FnGesture.check(); DictationKey.check(); Delivery.check() }
} else if CommandLine.arguments.contains("--panel-test") {
    MainActor.assumeIsolated {
        _ = NSApplication.shared
        let voice = Voice(); voice.setupMenu()
        let items = voice.icon.menu!.items.filter { !$0.isHidden && !$0.isSeparatorItem }.map(\.title)
        precondition(items == ["Автоотправка (Enter)", "Плашка внизу экрана", "Скопировать последнюю диктовку", "Способ ввода", "Модель", "Микрофон", "Назначить клавишу…", "Проверить обновления…", "Проверять раз в сутки", "Поговорить с Никитой…", "Выйти"])
        print("Menu:",items)
        Manuscript.check(); DictationPanel.check(voice); Deck.check()
    }
} else if CommandLine.arguments.count == 3 && ["--test","--live-test","--native-test","--native-live-test"].contains(CommandLine.arguments[1]) {
    UserDefaults.standard.setVolatileDomain(["speechModel":ProcessInfo.processInfo.environment["FN_TEST_MODEL"] ?? "giga","useTiny":ProcessInfo.processInfo.environment["FN_TEST_MODEL"]=="tiny"],forName:UserDefaults.argumentDomain)
    let decoder = Speech(), flag = CommandLine.arguments[1]
    try replay(URL(fileURLWithPath:CommandLine.arguments[2]),live:flag.contains("live-test"),speech:decoder)
} else {
    MainActor.assumeIsolated {
        let app = NSApplication.shared
        let delegate = Voice(); app.delegate = delegate
        withExtendedLifetime(delegate) { app.run() }
    }
}
