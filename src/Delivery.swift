import Cocoa
import Carbon.HIToolbox

// Verify the receiving control twice. Never press Return in an ordinary shell.
@MainActor final class Delivery {
    let pid: pid_t
    private let app: AXUIElement
    private let field: AXUIElement
    private let window: AXUIElement
    private let identifier: String
    private let originalApp: NSRunningApplication
    private let document: String?
    private let originalTitle: String?
    private let pi: Int?
    private var before: String?
    private var terminal: Bool { identifier == "com.apple.Terminal" }
    private static func value(_ el:AXUIElement,_ key:String) -> CFTypeRef? {
        var result:CFTypeRef?
        guard AXUIElementCopyAttributeValue(el,key as CFString,&result) == .success else { return nil }
        return result
    }
    private static func element(_ el:AXUIElement,_ key:String) -> AXUIElement? {
        guard let v=value(el,key),CFGetTypeID(v)==AXUIElementGetTypeID() else { return nil }
        return (v as! AXUIElement)
    }
    private static func focused(_ app:AXUIElement,_ window:AXUIElement,_ id:String) -> AXUIElement? {
        let current=element(app,kAXFocusedUIElementAttribute)
        // Qt sometimes reports its window as focused instead of the active editor.
        if id=="com.tdesktop.Telegram", current == nil || CFEqual(current!,window),
           let children=value(window,kAXChildrenAttribute) as? [AXUIElement] {
            let fields=children.filter { child in
                guard let role=value(child,kAXRoleAttribute) as? String,[kAXTextFieldRole,kAXTextAreaRole].contains(role) else {return false}
                return value(child,kAXFocusedAttribute) as? Bool == true
            }
            if fields.count==1 {return fields[0]}
        }
        return current
    }
    init?() {
        guard !IsSecureEventInputEnabled(),AXIsProcessTrusted(),let front=NSWorkspace.shared.frontmostApplication else { return nil }
        pid=front.processIdentifier; identifier=front.bundleIdentifier ?? ""
        app=AXUIElementCreateApplication(pid); AXUIElementSetMessagingTimeout(app,0.3)
        guard let w=Self.element(app,kAXFocusedWindowAttribute),let f=Self.focused(app,w,identifier),
              Self.value(f,kAXSubroleAttribute) as? String != "AXSecureTextField" else { return nil }
        field=f; window=w; originalApp=front
        document=Self.value(w,kAXDocumentAttribute) as? String
        originalTitle=Self.value(w,kAXTitleAttribute) as? String
        pi=identifier == "com.apple.Terminal" ? Self.foregroundPi(pid) : nil
    }
    private func validTarget() -> Bool {
        guard !originalApp.isTerminated, !IsSecureEventInputEnabled(), AXIsProcessTrusted(),
              Self.value(window,kAXRoleAttribute) as? String == kAXWindowRole,
              Self.value(field,kAXRoleAttribute) != nil,
              Self.value(field,kAXSubroleAttribute) as? String != "AXSecureTextField" else { return false }
        if terminal { return true }
        if let document { return Self.value(window,kAXDocumentAttribute) as? String == document }
        return (Self.value(window,kAXTitleAttribute) as? String) == originalTitle
    }
    // Raise only the captured window. Never select a tab by its title, restore a
    // different field in the same window, or send blindly after switching Spaces.
    func returnToWindow() async -> Bool {
        if matches() { return true }
        guard validTarget(), Self.value(window,kAXMinimizedAttribute) as? Bool != true else { return false }
        if NSWorkspace.shared.frontmostApplication?.processIdentifier == pid,
           let current = Self.element(app,kAXFocusedWindowAttribute), CFEqual(current,window) {
            // Nonactivating panels release focus asynchronously in some apps.
            // Only wait for the captured field; never force another control to focus.
            for _ in 0..<6 {
                do { try await Task.sleep(for:.milliseconds(40)) } catch { return false }
                guard NSWorkspace.shared.frontmostApplication?.processIdentifier == pid,
                      let current = Self.element(app,kAXFocusedWindowAttribute), CFEqual(current,window) else { return false }
                if matches() { return true }
            }
            return false
        }
        if let parent = Self.element(field,kAXWindowAttribute), !CFEqual(parent,window) { return false }
        if let children = Self.value(window,kAXChildrenAttribute) as? [AXUIElement],
           children.contains(where:{ Self.value($0,kAXRoleAttribute) as? String == kAXSheetRole }) { return false }
        AXUIElementSetAttributeValue(window,kAXMainAttribute as CFString,kCFBooleanTrue)
        AXUIElementPerformAction(window,kAXRaiseAction as CFString)
        if !originalApp.isActive { _ = originalApp.activate(options:[]) }
        for _ in 0..<12 {
            do { try await Task.sleep(for:.milliseconds(75)) } catch { return false }
            if matches() {
                // Wait out window/Space animations; paste() verifies the field again.
                do { try await Task.sleep(for:.milliseconds(130)) } catch { return false }
                return matches()
            }
        }
        return false
    }
    func matches() -> Bool {
        guard validTarget(),NSWorkspace.shared.frontmostApplication?.processIdentifier==pid,
              let w=Self.element(app,kAXFocusedWindowAttribute),CFEqual(w,window),
              let f=Self.focused(app,w,identifier),CFEqual(f,field),
              Self.value(f,kAXSubroleAttribute) as? String != "AXSecureTextField" else { return false }
        // A plain terminal is a valid paste target. If Pi was captured, never
        // fall through to a shell after Pi exits or the session changes.
        if terminal, let pi { return pi == Self.foregroundPi(pid) }
        return true
    }
    private var plainTerminal: Bool {
        Self.pasteOnly(identifier,pi:pi)
    }
    private static func pasteOnly(_ id:String,pi:Int?) -> Bool {
        if id == "com.apple.Terminal" { return pi == nil }
        return id.lowercased().contains("iterm") || id.lowercased().contains("ghostty")
    }
    private var expected: NSString?
    private var anchor = 0, written = 0
    private func selection() -> CFRange? {
        guard let v=Self.value(field,kAXSelectedTextRangeAttribute), CFGetTypeID(v)==AXValueGetTypeID() else { return nil }
        var r=CFRange()
        guard AXValueGetValue(v as! AXValue,.cfRange,&r) else { return nil }; return r
    }
    private func snapshot() -> NSString? {
        guard matches(), let s=Self.value(field,kAXValueAttribute) as? NSString, s.length<=65535 else {return nil}
        return s
    }
    // A Telegram selection is a one-shot replacement target. Terminal
    // selections are for copying; never type over them. Store offsets only.
    private var replacement:CFRange?
    private static func canType(_ current:CFRange?, replacing initial:CFRange?) -> Bool {
        guard let current, current.length>=0 else {return false}
        guard let initial else {return current.length==0}
        return initial.location>=0 && initial.length>0 && current.location==initial.location && current.length==initial.length
    }
    private var stream:WordStream?
    private var telegram:Bool { identifier=="com.tdesktop.Telegram" || identifier=="ru.keepcoder.Telegram" }
    // Permission to keep a local draft only. Never use this weaker check to type.
    var localDraftAllowed:Bool {
        guard telegram || terminal, !originalApp.isTerminated, !IsSecureEventInputEnabled(), AXIsProcessTrusted(),
              NSWorkspace.shared.frontmostApplication?.processIdentifier==pid,
              let w=Self.element(app,kAXFocusedWindowAttribute), CFEqual(w,window),
              Self.value(field,kAXSubroleAttribute) as? String != "AXSecureTextField" else {return false}
        if terminal {return matches()}
        if let f=Self.element(app,kAXFocusedUIElementAttribute), Self.value(f,kAXSubroleAttribute) as? String == "AXSecureTextField" {return false}
        return true
    }
    private var sent=""
    private var initialRange=NSRange()
    private var canResume=false
    private static func difference(_ old:[UInt32],_ new:[UInt32])->String? {
        for (i,label) in ["Клавиша","Левая кнопка мыши","Правая кнопка мыши","Средняя кнопка мыши"].enumerated() where old[i] != new[i] {return label}
        return nil
    }
    private static func modifier()->String? {
        let flags=CGEventSource.flagsState(.combinedSessionState)
        for (flag,name) in [(CGEventFlags.maskShift,"Shift"),(.maskCommand,"⌘"),(.maskAlternate,"⌥"),(.maskControl,"Control")] where flags.contains(flag) {return name}
        return nil
    }
    private static func unchanged(_ original:NSString,_ range:NSRange,_ sent:String,_ current:NSString,_ caret:CFRange)->Bool {
        let wanted=sent.isEmpty ? original as String : original.replacingCharacters(in:range,with:sent)
        return caret.location==range.location+sent.utf16.count && caret.length==(sent.isEmpty ? range.length : 0) && wanted.utf16.elementsEqual((current as String).utf16)
    }
    // Reconcile only an exact Telegram prefix, never a Terminal screen or a guessed overlap.
    private static func remainder(_ text:String,after sent:String)->String? {
        let line=singleLine(text).split(whereSeparator:{$0.isWhitespace}).joined(separator:" ")
        guard !sent.isEmpty,line.utf16.starts(with:sent.utf16) else {return nil}
        return (line as NSString).substring(from:sent.utf16.count)
    }
    func finishDraft(_ text:String)->Bool {
        let counts=Self.inputCounts()
        guard telegram,canResume,let suffix=Self.remainder(text,after:sent),
              let expected,let current=snapshot(),let caret=selection(),
              Self.unchanged(expected,initialRange,sent,current,caret),Self.modifier()==nil,
              counts==Self.inputCounts(),matches() else {return false}
        activity=counts
        return suffix.isEmpty || (readyToType() && typeAddition(suffix))
    }
    private(set) var waitingForTelegram=false
    private(set) var interruption="Ввод остановлен"
    // Retry only before posting any events. Never retarget another chat/control.
    private func readyToType() -> Bool {
        guard matches(), let current=selection() else {
            guard telegram else {interruption="Terminal: не подтверждены поле, курсор или сеанс";return false}
            interruption="Сменилось приложение или включён защищённый ввод"
            guard !originalApp.isTerminated, AXIsProcessTrusted(), !IsSecureEventInputEnabled(),
                  NSWorkspace.shared.frontmostApplication?.processIdentifier==pid,
                  Self.value(field,kAXSubroleAttribute) as? String != "AXSecureTextField" else {return false}
            if let reason=Self.difference(activity,Self.inputCounts()) {interruption=reason;return false}
            if let w=Self.element(app,kAXFocusedWindowAttribute), !CFEqual(w,window) {interruption="Сменилось окно Telegram";return false}
            if let f=Self.focused(app,window,identifier), !CFEqual(f,window), !CFEqual(f,field) {
                if Self.value(f,kAXSubroleAttribute) as? String == "AXSecureTextField" {return false}
                if let role=Self.value(f,kAXRoleAttribute) as? String, [kAXTextAreaRole,kAXTextFieldRole].contains(role) {
                    interruption="Telegram сменил поле ввода";return false
                }
            }
            interruption="Telegram не подтвердил поле ввода"
            canResume=true;waitingForTelegram=true;return false
        }
        guard Self.canType(current,replacing:replacement) else {interruption="Изменилось выделение";return false}
        if let reason=Self.difference(activity,Self.inputCounts()) {
            interruption=reason;canResume=true;return false
        }
        if let name=Self.modifier() {
            interruption="Удерживается "+name;canResume=true;waitingForTelegram=true;return false
        }
        return true
    }
    var needsReview:Bool {stream?.revised == true}
    private var activity:[UInt32]=[]
    private static func inputCounts() -> [UInt32] {
        [CGEventType.keyDown,.leftMouseDown,.rightMouseDown,.otherMouseDown].map {CGEventSource.counterForEventType(.hidSystemState,eventType:$0)}
    }
    func beginDirect() -> Bool {
        if terminal || telegram {
            guard matches(),let role=Self.value(field,kAXRoleAttribute) as? String,
                  [kAXTextAreaRole,kAXTextFieldRole].contains(role),let range=selection() else {return false}
            replacement = !terminal && range.length>0 ? range : nil
            guard Self.canType(range,replacing:replacement) else {return false}
            activity=Self.inputCounts()
            if telegram,let start=snapshot(),range.location>=0,range.location<=start.length,range.length<=start.length-range.location {
                expected=start;initialRange=NSRange(location:range.location,length:range.length)
            }
            stream=WordStream();return true
        }
        guard !plainTerminal, let role=Self.value(field,kAXRoleAttribute) as? String,
              [kAXTextAreaRole,kAXTextFieldRole].contains(role) else {return false}
        for attr in [kAXSelectedTextRangeAttribute,kAXSelectedTextAttribute] {
            var writable:DarwinBoolean=false
            guard AXUIElementIsAttributeSettable(field,attr as CFString,&writable) == .success, writable.boolValue else {return false}
        }
        guard let text=snapshot(),let r=selection(),r.length==0,r.location>=0,r.location<=text.length else {return false}
        expected=text; anchor=r.location; return true
    }
    var debounceTail:Bool {stream != nil && UserDefaults.standard.bool(forKey:"useTiny")}
    func direct(_ text:String, final:Bool=false, flush:Bool=false) -> Bool {
        waitingForTelegram=false;canResume=false;interruption="Ввод остановлен"
        if var candidate=stream {
            let hold=debounceTail && !flush
            guard let addition=candidate.next(Self.singleLine(text),final:final,holdTail:hold) else {return false}
            if addition.isEmpty {stream=candidate;return true}
            guard readyToType() else {return false}
            stream=candidate
            // The first normal keystroke replaces the selection in Telegram.
            // No Delete key and no change on silence or an empty hypothesis.
            replacement=nil
            return typeAddition(addition)
        }
        guard let old=expected,let now=snapshot(),now.isEqual(to:old as String),let caret=selection(),caret.location==anchor+written,caret.length==0 else {return false}
        let range=NSRange(location:anchor,length:written)
        let next=old.replacingCharacters(in:range,with:text) as NSString
        guard next.length<=65535 else { return false }
        if next.isEqual(to:old as String) {return true}
        let previous=old.substring(with:range)
        let append=text.utf16.starts(with:previous.utf16)
        let change=append ? (text as NSString).substring(from:written) : text
        var r=CFRange(location:append ? anchor+written : anchor,length:append ? 0 : written)
        if !append {
            guard let v=AXValueCreate(.cfRange,&r),AXUIElementSetAttributeValue(field,kAXSelectedTextRangeAttribute as CFString,v) == .success else {return false}
        }
        guard let check=snapshot(),check.isEqual(to:old as String),let sel=selection(),sel.location==r.location,sel.length==r.length,
              AXUIElementSetAttributeValue(field,kAXSelectedTextAttribute as CFString,change as CFString) == .success else {return false}
        written=text.utf16.count; expected=next
        guard let after=snapshot(),after.isEqual(to:next as String),let end=selection() else {return false}
        return end.length==0 && end.location==anchor+written
    }
    private func typeAddition(_ addition:String)->Bool {
        for scalar in addition.unicodeScalars {
            if let reason=Self.difference(activity,Self.inputCounts()) {interruption=reason;canResume=true;return false}
            guard !IsSecureEventInputEnabled(),NSWorkspace.shared.frontmostApplication?.processIdentifier==pid,
                  let down=CGEvent(keyboardEventSource:nil,virtualKey:0,keyDown:true),let up=CGEvent(keyboardEventSource:nil,virtualKey:0,keyDown:false) else {interruption="Прерван набор символов";return false}
            let units=Array(String(scalar).utf16)
            for event in [down,up] {
                event.flags=[];event.keyboardSetUnicodeString(stringLength:units.count,unicodeString:units);event.postToPid(pid)
            }
            if telegram {sent.unicodeScalars.append(scalar)}
        }
        return true
    }
    var allowsSubmit: Bool { !plainTerminal }
    func pasteText(_ text:String) -> String {
        plainTerminal ? Self.singleLine(text) : text
    }
    private static func singleLine(_ text:String) -> String {
        // A newline or control key can execute a command even without Return.
        text.components(separatedBy:CharacterSet.controlCharacters.union(.newlines)).joined(separator:" ")
    }
    private static func foregroundPi(_ pid:pid_t) -> Int? {
        // Prefer the single-session path; otherwise identify the focused tab by its TTY.
        let p=Process(), pipe=Pipe(); p.executableURL=URL(fileURLWithPath:"/bin/ps")
        p.arguments=["-A","-o","pid=,ppid=,pgid=,tpgid=,tty=,comm="]; p.standardOutput=pipe; p.standardError=FileHandle.nullDevice
        do { try p.run() } catch { return nil }
        let bytes=pipe.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit()
        guard p.terminationStatus==0 else { return nil }
        let listing = String(decoding:bytes,as:UTF8.self)
        if let one = parsePi(listing,parent:Int(pid)) { return one }
        guard NSWorkspace.shared.frontmostApplication?.processIdentifier == pid,
              let script = NSAppleScript(source:"tell application id \"com.apple.Terminal\" to get tty of selected tab of front window"),
              let device = script.executeAndReturnError(nil).stringValue, device.hasPrefix("/dev/tty"),
              NSWorkspace.shared.frontmostApplication?.processIdentifier == pid else { return nil }
        return parsePi(listing,parent:Int(pid),selected:String(device.dropFirst(5)))
    }
    private static let launcher = "/bin/zsh -f /Applications/Белочка.app/Contents/Resources/Pi.command"
    private nonisolated static func launcherCommand(_ pid:Int) -> String? {
        let p=Process(), pipe=Pipe()
        p.executableURL=URL(fileURLWithPath:"/bin/ps")
        p.arguments=["-ww","-p",String(pid),"-o","args="]
        p.standardOutput=pipe; p.standardError=FileHandle.nullDevice
        do { try p.run() } catch { return nil }
        let bytes=pipe.fileHandleForReading.readDataToEndOfFile(); p.waitUntilExit()
        guard p.terminationStatus==0 else { return nil }
        return String(decoding:bytes,as:UTF8.self).trimmingCharacters(in:.newlines)
    }
    static func parsePi(_ output:String,parent:Int,selected:String? = nil,command:(Int)->String? = launcherCommand) -> Int? {
        let rows=output.split(separator:"\n").map { $0.split(maxSplits:5,whereSeparator:{$0.isWhitespace}) }.filter{$0.count==6 && $0[4] != "??"}
        let sessions=Set(rows.filter{Int($0[1])==parent}.map{$0[4]})
        let tty: Substring
        if let selected {
            guard sessions.contains(selected[...]) else { return nil }
            tty = selected[...]
        } else {
            guard sessions.count==1,let only=sessions.first else { return nil }
            tty = only
        }
        let front=rows.filter{$0[4]==tty && $0[2]==$0[3] && $0[0]==$0[2]}
        guard front.count==1,let row=front.first else { return nil }
        let name=row[5].trimmingCharacters(in:.whitespacesAndNewlines)
        if name=="pi" || name.hasSuffix("/pi") { return Int(row[0]) }
        // Белочка waits for Pi in the same foreground group. Pin the child, not the launcher.
        guard name=="/bin/zsh", let leader=Int(row[0]) else { return nil }
        let children=rows.filter { $0[4]==tty && $0[1]==row[0] && $0[2]==row[0] && $0[3]==row[0] }
        guard children.count==1, let child=children.first,
              child[5].trimmingCharacters(in:.whitespacesAndNewlines)=="pi",
              command(leader)==launcher else { return nil }
        return Int(child[0])
    }
    private func content() -> String? {
        if terminal,let n=Self.value(field,kAXNumberOfCharactersAttribute) as? Int {
            var range=CFRange(location:max(0,n-8192),length:min(n,8192)); var v:CFTypeRef?
            if let r=AXValueCreate(.cfRange,&range),AXUIElementCopyParameterizedAttributeValue(field,kAXStringForRangeParameterizedAttribute as CFString,r,&v) == .success,let text=v as? String { return text }
        }
        return Self.value(field,kAXValueAttribute) as? String
    }
    func prepare() {
        let role=Self.value(field,kAXRoleAttribute) as? String ?? ""
        guard allowsSubmit,["AXTextArea","AXTextField","AXComboBox"].contains(role) else { return }
        before=content()
    }
    static func confirmed(_ text:String, old:String, new:String, terminal:Bool) -> Bool {
        guard !text.isEmpty,old != new else { return false }
        if terminal {
            // Pi collapses large pastes. Its editor counts UTF-16 code units, not Swift Characters.
            let length = text.utf16.count
            let lines = text.utf8.reduce(1) { $1 == 10 ? $0 + 1 : $0 }
            if length > 1000 || lines > 10 {
                // A line count alone cannot confirm the exact length of a multiline paste.
                guard lines <= 10, !text.contains("\t"), !text.contains("\r") else { return false }
                let pattern = "\\[paste #[1-9][0-9]* \(length) chars\\]"
                guard let regex = try? NSRegularExpression(pattern:pattern) else { return false }
                func markers(_ value:String) -> [String] {
                    let str = value as NSString
                    return regex.matches(in:value,range:NSRange(location:0,length:str.length)).map { str.substring(with:$0.range) }
                }
                var added = markers(new)
                for marker in markers(old) {
                    if let pos = added.firstIndex(of:marker) { added.remove(at:pos) }
                }
                return added.count == 1
            }
            let clean:(String)->String = { $0.filter { !$0.isWhitespace && !"│┃▏▕".contains($0) } }
            let tail=String(clean(text).suffix(96))
            guard !tail.isEmpty else { return false }
            return clean(new).components(separatedBy:tail).count > clean(old).components(separatedBy:tail).count
        }
        guard new.utf16.count == old.utf16.count + text.utf16.count else { return false }
        return new.components(separatedBy:text).count > old.components(separatedBy:text).count
    }
    var canObservePaste: Bool { before != nil }
    var waitingForPaste: Bool {
        guard let prior=before, matches() else { return false }
        return content() == prior
    }
    var keepClipboard: Bool { !terminal && waitingForPaste }
    private(set) var skipReason = "вставка не подтверждена"
    func submit(_ text:String) -> Bool {
        guard allowsSubmit,let prior=before else { skipReason="поле не удалось прочитать"; return false }
        guard matches() else { skipReason="сменилось поле или сеанс"; return false }
        guard let now=content(),Self.confirmed(text,old:prior,new:now,terminal:terminal) else { return false }
        guard CGEventSource.flagsState(.combinedSessionState).intersection([.maskShift,.maskCommand,.maskAlternate,.maskControl]).isEmpty else { skipReason="зажата клавиша-модификатор"; return false }
        guard let a=CGEvent(keyboardEventSource:nil,virtualKey:CGKeyCode(kVK_Return),keyDown:true),
              let b=CGEvent(keyboardEventSource:nil,virtualKey:CGKeyCode(kVK_Return),keyDown:false),matches() else { skipReason="не удалось отправить Enter в исходное поле"; return false }
        for event in [a,b] { event.flags=[]; event.postToPid(pid) }
        return true
    }
    static func check() {
        precondition(remainder("Привет 🙂\nмир",after:"Привет 🙂")==" мир")
        precondition(remainder("готово",after:"готово")=="")
        precondition(remainder("новый текст",after:"старый")==nil)
        precondition(remainder("начало",after:"")==nil)
        let initial=NSRange(location:2,length:1),cursor=CFRange(location:5,length:0)
        precondition(unchanged("🙂x!",initial,"три","🙂три!",cursor))
        precondition(!unchanged("🙂x!",initial,"три","🙂три?",cursor))
        precondition(!unchanged("🙂x!",initial,"три","🙂три!",CFRange(location:4,length:0)))
        precondition(difference([0,0,0,0],[0,1,0,0])=="Левая кнопка мыши")
        let selected=CFRange(location:7,length:12),caret=CFRange(location:7,length:0)
        // A failed focus check must not consume unsent Telegram words.
        var committed=WordStream()
        precondition(committed.next("Открой",final:false)=="Открой")
        var pending=committed
        precondition(pending.next("Открой проект",final:false)==" проект")
        pending=committed
        precondition(pending.next("Открой проект на GitHub",final:false)==" проект на GitHub")
        committed=pending
        precondition(committed.next("Открой проект на GitHub",final:false)=="")
        precondition(canType(selected,replacing:selected))
        precondition(!canType(caret,replacing:selected))
        precondition(!canType(CFRange(location:8,length:12),replacing:selected))
        precondition(!canType(CFRange(location:7,length:13),replacing:selected))
        precondition(!canType(selected,replacing:nil) && canType(caret,replacing:nil))
        precondition(!canType(nil,replacing:selected))
        var words=WordStream()
        precondition(words.next("Добрый",final:false)=="Добрый")
        precondition(words.next("Добрый ден",final:false)==" ден")
        precondition(words.next("Добрый день!",final:true)=="ь!")
        precondition(words.next("Вечер",final:true)==nil)
        var revised=WordStream()
        precondition(revised.next("В лесу",final:false)=="В лесу")
        precondition(revised.next("В лесу гуляем",final:false)==" гуляем")
        precondition(revised.next("В, лесу гуляем дальше.",final:true)==" дальше." && revised.revised)
        var tail=WordStream()
        precondition(tail.next("который ты ска",final:false)=="который ты ска")
        precondition(tail.next("который ты сказал",final:false)=="зал")
        precondition(tail.next("который ты сказал",final:true)=="")
        var tiny=WordStream()
        precondition(tiny.next("ты сказал.",final:false,holdTail:true)=="ты")
        precondition(tiny.next("ты сказал.",final:false)==" сказал")
        precondition(tiny.next("ты сказал дальше.",final:true)==" дальше.")
        var changed=WordStream()
        precondition(changed.next("Я вышел на",final:false,holdTail:true)=="Я вышел")
        precondition(changed.next("Я вышла на улицу",final:false,holdTail:true)==" на" && changed.revised)
        precondition(changed.next("Я вышла на улицу и",final:false,holdTail:true)==" улицу")
        precondition(changed.next("Я вышла на улицу и пошла домой.",final:true)==" и пошла домой.")
        var shifted=WordStream()
        precondition(shifted.next("Будем гулять в лесу завтра",final:false,holdTail:true)=="Будем гулять в лесу")
        precondition(shifted.next("Мы будем гулять в лесу завтра утром",final:false,holdTail:true)==" завтра")
        precondition(shifted.next("Мы будем гулять в лесу завтра утром.",final:true)==" утром.")
        precondition(singleLine("Привет\nмир\r\t!")=="Привет мир  !")
        precondition(singleLine("текст 🐿️")=="текст 🐿️")
        precondition(pasteOnly("com.apple.Terminal",pi:nil))
        precondition(!pasteOnly("com.apple.Terminal",pi:21))
        precondition(!pasteOnly("com.apple.TextEdit",pi:nil))
        let fixture="10 1 10 20 ttys001 login\n20 10 20 20 ttys001 pi"
        precondition(parsePi(fixture,parent:1)==20)
        precondition(parsePi(fixture.replacingOccurrences(of:" pi",with:"  pi"),parent:1)==20)
        precondition(parsePi(fixture.replacingOccurrences(of:"pi",with:"zsh"),parent:1)==nil)
        precondition(parsePi(fixture+"\n30 1 30 30 ttys002 login",parent:1)==nil)
        let shell=fixture.replacingOccurrences(of:" pi",with:" /bin/zsh")
        let wrapped=shell+"\n21 20 20 20 ttys001 pi"
        let known:(Int)->String? = { $0==20 ? launcher : nil }
        precondition(parsePi(wrapped,parent:1,command:known)==21)
        precondition(parsePi(wrapped,parent:1,command:{ _ in "/bin/zsh" })==nil)
        precondition(parsePi(shell,parent:1,command:known)==nil)
        precondition(parsePi(wrapped+"\n22 20 20 20 ttys001 cat",parent:1,command:known)==nil)
        precondition(parsePi(shell+"\n21 20 21 20 ttys001 pi",parent:1,command:known)==nil)
        let tabs=fixture+"\n30 1 30 40 ttys002 login\n40 30 40 40 ttys002  pi"
        precondition(parsePi(tabs,parent:1,selected:"ttys001")==20)
        precondition(parsePi(tabs,parent:1,selected:"ttys002")==40)
        precondition(parsePi(tabs,parent:1,selected:"ttys003")==nil)
        precondition(parsePi(tabs.replacingOccurrences(of:"  pi",with:"  zsh"),parent:1,selected:"ttys002")==nil)
        precondition(confirmed("Проба записи.",old:"",new:"Проба\n записи.",terminal:true))
        precondition(!confirmed("Проба",old:"Проба",new:"Проба\n",terminal:true))
        let long = String(repeating:"я",count:1000)+"💡"
        let marker = "[paste #12 1002 chars]"
        precondition(confirmed(long,old:"",new:marker,terminal:true))
        precondition(!confirmed(long,old:"",new:"[paste #12 1001 chars]",terminal:true))
        precondition(!confirmed(long,old:marker,new:marker+" changed",terminal:true))
        precondition(!confirmed(long,old:"",new:marker,terminal:false))
        precondition(!confirmed(long,old:"",new:marker+marker,terminal:true))
        precondition(confirmed("Привет",old:"",new:"Привет",terminal:false))
        precondition(!confirmed("Привет",old:"",new:"Другое",terminal:false))
        print("PASS: paste and foreground guards")
    }
}
