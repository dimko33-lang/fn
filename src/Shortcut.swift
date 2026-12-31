import Cocoa
import Carbon.HIToolbox

struct DictationKey: Codable, Equatable {
    let code: Int
    let modifiers: UInt32
    let name: String
    static let fn = DictationKey(code:kVK_Function,modifiers:0,name:"Fn")
    static let caps = DictationKey(code:kVK_CapsLock,modifiers:0,name:"Caps Lock")
    static let functions = [kVK_F1,kVK_F2,kVK_F3,kVK_F4,kVK_F5,kVK_F6,kVK_F7,kVK_F8,kVK_F9,kVK_F10,kVK_F11,kVK_F12,kVK_F13,kVK_F14,kVK_F15,kVK_F16,kVK_F17,kVK_F18,kVK_F19,kVK_F20]
    var valid: Bool {
        if self == .fn || self == .caps { return true }
        guard (0...127).contains(code), ![kVK_Function,kVK_CapsLock,kVK_Escape,kVK_Return,kVK_ANSI_KeypadEnter].contains(code),
              modifiers & ~UInt32(cmdKey|shiftKey|optionKey|controlKey) == 0 else { return false }
        if modifiers==0 { return Self.functions.contains(code) }
        if modifiers==UInt32(cmdKey) && [kVK_ANSI_V,kVK_ANSI_C,kVK_ANSI_X,kVK_ANSI_Q,kVK_ANSI_Z,kVK_ANSI_A].contains(code) { return false }
        return modifiers & UInt32(cmdKey|optionKey|controlKey) != 0
    }
    static func capture(_ e:NSEvent) -> Self? {
        let key = Int(e.keyCode)
        if e.type == .flagsChanged {
            if key == kVK_Function && e.modifierFlags.contains(.function) { return .fn }
            return key == kVK_CapsLock ? .caps : nil
        }
        var mods:UInt32=0, label=""
        for (flag,mask,symbol) in [(NSEvent.ModifierFlags.control,controlKey,"⌃"),(.option,optionKey,"⌥"),(.shift,shiftKey,"⇧"),(.command,cmdKey,"⌘")] where e.modifierFlags.contains(flag) {
            mods |= UInt32(mask); label += symbol
        }
        if let n=functions.firstIndex(of:key) { label += "F\(n+1)" }
        else if key==kVK_Space { label += "Пробел" }
        else { label += e.charactersIgnoringModifiers?.uppercased() ?? "#\(key)" }
        return Self(code:key,modifiers:mods,name:label)
    }
    static func check() {
        precondition(fn.valid && caps.valid && Self(code:kVK_F8,modifiers:0,name:"F8").valid)
        precondition(!Self(code:kVK_ANSI_A,modifiers:0,name:"A").valid)
        precondition(!Self(code:kVK_ANSI_V,modifiers:UInt32(cmdKey),name:"⌘V").valid)
        precondition(Self(code:kVK_Space,modifiers:UInt32(controlKey|optionKey),name:"⌃⌥Space").valid)
    }
}

@MainActor final class Shortcut {
    private var hotKey: EventHotKeyRef?
    private var handler: EventHandlerRef?
    private var token: UInt32=0
    private var callback: ((Bool,UInt64)->Void)?
    private(set) var current = DictationKey.fn
    private var selecting = false
    private static let setting="dictationShortcut"
    func start(_ callback:@escaping (Bool,UInt64)->Void) -> Bool {
        self.callback=callback
        var types=[EventTypeSpec(eventClass:OSType(kEventClassKeyboard),eventKind:UInt32(kEventHotKeyPressed)),EventTypeSpec(eventClass:OSType(kEventClassKeyboard),eventKind:UInt32(kEventHotKeyReleased))]
        let status=InstallEventHandler(GetApplicationEventTarget(),{ _,event,context in
            guard let event, let context else { return OSStatus(eventNotHandledErr) }
            var id=EventHotKeyID()
            guard GetEventParameter(event,EventParamName(kEventParamDirectObject),EventParamType(typeEventHotKeyID),nil,MemoryLayout<EventHotKeyID>.size,nil,&id)==noErr, id.signature==0x464e5351 else { return OSStatus(eventNotHandledErr) }
            let pressed=GetEventKind(event)==UInt32(kEventHotKeyPressed)
            let instance=Unmanaged<Shortcut>.fromOpaque(context).takeUnretainedValue()
            MainActor.assumeIsolated {
                if id.id==instance.token && !instance.selecting { instance.callback?(pressed,DispatchTime.now().uptimeNanoseconds) }
            }
            return noErr
        },types.count,&types,Unmanaged.passUnretained(self).toOpaque(),&handler)
        guard status==noErr else { return false }
        guard let data=UserDefaults.standard.data(forKey:Self.setting) else { return true }
        guard let stored=try? JSONDecoder().decode(DictationKey.self,from:data) else { return false }
        return bind(stored)
    }
    func stop() {
        if let hotKey { UnregisterEventHotKey(hotKey); self.hotKey=nil }
        if let handler { RemoveEventHandler(handler); self.handler=nil }
    }
    private func bind(_ next:DictationKey) -> Bool {
        guard next.valid else { return false }
        if current.code==next.code && current.modifiers==next.modifiers { return true }
        var fresh:EventHotKeyRef?
        let nextID=token &+ 1
        if next != .fn && next != .caps {
            guard handler != nil, RegisterEventHotKey(UInt32(next.code),next.modifiers,EventHotKeyID(signature:0x464e5351,id:nextID),GetApplicationEventTarget(),0,&fresh)==noErr else { return false }
        }
        if let hotKey { UnregisterEventHotKey(hotKey) }
        hotKey=fresh; current=next; token=nextID; return true
    }
    func flags(_ code:Int, _ down:Bool, _ time:UInt64) {
        guard !selecting, current.code==code else { return }
        if current == .fn { callback?(down,time) }
        else if current == .caps { callback?(true,time); callback?(false,time) }
    }
    func choose() {
        guard !selecting else { return }
        selecting=true; defer { selecting=false }
        let alert=NSAlert(); alert.messageText="Назначить клавишу диктовки"
        alert.informativeText="Нажмите Fn, Caps Lock, F-клавишу или сочетание с ⌘, ⌥ или ⌃. Esc — отмена."
        let save=alert.addButton(withTitle:"Сохранить")
        alert.addButton(withTitle:"Отмена")
        alert.addButton(withTitle:"Вернуть Fn")
        let display=NSTextField(labelWithString:current.name)
        display.alignment = .center; display.font = .systemFont(ofSize:16,weight:.semibold)
        display.frame=NSRect(x:0,y:0,width:350,height:50); display.maximumNumberOfLines=2
        alert.accessoryView=display
        var choice=current
        let monitor=NSEvent.addLocalMonitorForEvents(matching:[.keyDown,.flagsChanged]) { e in
            if e.keyCode==kVK_Escape { return e }
            if let key=DictationKey.capture(e) {
                choice=key; save.isEnabled=key.valid
                display.stringValue = !key.valid ? "Выберите другую клавишу" : key == .caps ? "Caps Lock\nРегистр тоже будет меняться" : key.name
            }
            return nil
        }
        NSApp.activate(ignoringOtherApps:true)
        let answer=alert.runModal()
        if let monitor { NSEvent.removeMonitor(monitor) }
        if answer == .alertThirdButtonReturn { choice = .fn }
        else if answer != .alertFirstButtonReturn { return }
        guard bind(choice) else {
            let failure=NSAlert(); failure.messageText="Клавиша занята или недоступна"; failure.informativeText="Оставлена прежняя клавиша: \(current.name)"; failure.runModal(); return
        }
        UserDefaults.standard.set(try? JSONEncoder().encode(current),forKey:Self.setting)
    }
}
