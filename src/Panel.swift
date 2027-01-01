import Cocoa

@MainActor final class DraftTextView: NSTextView {
    override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }
    override var needsPanelToBecomeKey: Bool { true }
    override func mouseDown(with event:NSEvent) {
        if isEditable { window?.makeKey(); window?.makeFirstResponder(self) }
        super.mouseDown(with:event)
    }
    override func performKeyEquivalent(with event:NSEvent) -> Bool {
        let flags = event.modifierFlags.intersection([.command,.shift,.control,.option])
        if isEditable && flags == .command {
            switch event.keyCode {
            case 0: selectAll(nil); return true
            case 6: undoManager?.undo(); return true
            case 7: cut(nil); return true
            case 8: copy(nil); return true
            case 9: pasteAsPlainText(nil); return true
            default: break
            }
        }
        if isEditable && flags == [.command,.shift] && event.keyCode == 6 { undoManager?.redo(); return true }
        return super.performKeyEquivalent(with:event)
    }
}

@MainActor final class DictationPanel: NSPanel, NSTextViewDelegate {
    enum Phase { case recording, draft, finishing }
    let scroll = NSScrollView()
    let text = DraftTextView(frame:.zero)
    private weak var owner:Voice?
    private var interacted = false
    var editing:Bool { isKeyWindow && firstResponder === text }
    // Called once from the Fn start event, never from ASR updates or window changes.
    func beginEditing() {
        guard isVisible, text.isEditable, !scroll.isHidden else { return }
        initialFirstResponder = text
        makeKeyAndOrderFront(nil)
        makeFirstResponder(text)
        text.setSelectedRange(NSRange(location:(text.string as NSString).length,length:0))
        text.scrollRangeToVisible(text.selectedRange())
    }
    func finishEditing() {
        if text.hasMarkedText() { text.unmarkText() }
        if isKeyWindow { makeFirstResponder(nil) }
        orderOut(nil)
    }
    func textDidChange(_ note:Notification) {
        guard !resizing, text.isEditable else { return }
        interacted = true; fullText = text.string
        owner?.didEdit(fullText)
    }
    let caption = NSTextField(labelWithString:"")
    private var fullText = ""
    private var resizing = false
    private let area: NSRect
    private let width: CGFloat
    private var maxHeight: CGFloat { floor(area.height * 0.67) }
    override var canBecomeKey: Bool { true }
    override var canBecomeMain: Bool { false }
    private var bottom: CGFloat { max(0, text.frame.height-scroll.contentView.bounds.height) }
    private var atEnd: Bool { scroll.contentView.bounds.minY >= bottom-10 }
    init(screen:NSScreen, owner:Voice) {
        area = screen.visibleFrame
        width = min(984,area.width-40)
        super.init(contentRect:NSRect(x:area.midX-width/2,y:area.minY+22,width:width,height:134),styleMask:[.borderless,.nonactivatingPanel],backing:.buffered,defer:false)
        self.owner = owner; becomesKeyOnlyIfNeeded = true
        isFloatingPanel = true; isOpaque = false; backgroundColor = .clear; hasShadow = true
        hidesOnDeactivate = false; level = .floating; isReleasedWhenClosed = false
        collectionBehavior = [.canJoinAllSpaces,.fullScreenAuxiliary,.ignoresCycle]
        appearance = NSAppearance(named:.darkAqua)
        let root = contentView!; root.wantsLayer = true
        root.layer?.cornerRadius = 20; root.layer?.masksToBounds = true
        root.layer?.backgroundColor = NSColor(white:0.095,alpha:0.98).cgColor
        root.layer?.borderWidth = 1; root.layer?.borderColor = NSColor(white:1,alpha:0.16).cgColor
        caption.font = .systemFont(ofSize:14,weight:.semibold)
        root.addSubview(caption); root.addSubview(scroll)
        scroll.hasVerticalScroller = true; scroll.autohidesScrollers = true; scroll.scrollerStyle = .overlay
        scroll.drawsBackground = false; scroll.borderType = .noBorder; scroll.verticalScrollElasticity = .none
        text.isEditable = false; text.isSelectable = false; text.drawsBackground = false
        text.isRichText = false; text.importsGraphics = false; text.delegate = self
        text.isAutomaticQuoteSubstitutionEnabled = false; text.isAutomaticDashSubstitutionEnabled = false
        text.isAutomaticTextReplacementEnabled = false; text.isAutomaticSpellingCorrectionEnabled = false
        text.insertionPointColor = NSColor(white:1,alpha:0.38); text.allowsUndo = true
        text.isVerticallyResizable = false; text.isHorizontallyResizable = false
        text.textContainerInset = NSSize(width:0,height:3)
        text.textContainer?.lineFragmentPadding = 0; text.textContainer?.widthTracksTextView = false
        text.textContainer?.containerSize = NSSize(width:width-68,height:CGFloat.greatestFiniteMagnitude)
        scroll.documentView = text
    }
    func toEnd() { scroll.contentView.scroll(to:NSPoint(x:0,y:bottom)); scroll.reflectScrolledClipView(scroll.contentView) }
    func render(_ value:String,phase:Phase,info:String,display:Bool = true) {
        let selection = text.selectedRange()
        let length = (text.string as NSString).length
        // Keyboard edits have already updated text.string. Only a fresh speech
        // update should pull an unselected insertion point back to the end.
        let newSpeech = phase == .recording && value != text.string
        let resume = editing && newSpeech && selection.length == 0 && selection.location < length
        let keepCaret = editing && (selection.length > 0 || (!newSpeech && selection.location < length))
        let follow = !keepCaret && (resume || atEnd || fullText.isEmpty)
        let offset = scroll.contentView.bounds.minY
        resizing = true
        caption.stringValue = "●"
        caption.textColor = .systemRed
        let paragraph = NSMutableParagraphStyle(); paragraph.lineSpacing = 4
        let style: [NSAttributedString.Key:Any] = [.font:NSFont.systemFont(ofSize:18),.foregroundColor:NSColor.white,.paragraphStyle:paragraph]
        if text.isEditable != (phase == .recording) { text.isEditable = phase == .recording }
        text.isSelectable = phase != .finishing
        if let storage = text.textStorage, value != text.string {
            let newLength = (value as NSString).length
            let start = (value as NSString).hasPrefix(text.string) ? length : 0
            let fresh = (value as NSString).substring(from:start)
            storage.replaceCharacters(in:NSRange(location:start,length:length-start),with:NSAttributedString(string:fresh,attributes:style))
            if keepCaret {
                let pos = min(newLength,selection.location)
                text.setSelectedRange(NSRange(location:pos,length:min(selection.length,newLength-pos)))
            } else { text.setSelectedRange(NSRange(location:newLength,length:0)) }
        }
        if phase == .recording { text.typingAttributes = style }
        fullText = value
        let layout = text.layoutManager!, container = text.textContainer!
        layout.ensureLayout(for:container)
        let needed = ceil(max(layout.usedRect(for:container).height,layout.extraLineFragmentRect.maxY))+12
        let empty = value.isEmpty && !interacted
        let height = min(maxHeight,max(60,needed+25))
        let panelWidth:CGFloat = empty ? min(144,width) : width
        let rect = NSRect(x:area.midX-panelWidth/2,y:area.minY+22,width:panelWidth,height:height)
        setFrame(rect,display:display,animate:false)
        caption.frame = NSRect(x:14,y:height-38,width:18,height:21)
        scroll.frame = NSRect(x:37,y:11,width:panelWidth-48,height:height-22)
        text.setFrameSize(NSSize(width:panelWidth-64,height:max(needed,scroll.contentView.bounds.height)))
        if follow { toEnd() } else {
            scroll.contentView.scroll(to:NSPoint(x:0,y:min(offset,bottom))); scroll.reflectScrolledClipView(scroll.contentView)
        }
        resizing = false
        if display && !isVisible && phase != .finishing { orderFrontRegardless() }
    }
    static func checkFocus(_ owner:Voice) {
        let front = NSWorkspace.shared.frontmostApplication?.processIdentifier
        let panel = DictationPanel(screen:NSScreen.main!,owner:owner)
        panel.render("",phase:.recording,info:""); panel.beginEditing()
        RunLoop.current.run(until:Date().addingTimeInterval(0.08))
        precondition(panel.editing && panel.text.selectedRange().location == 0)
        panel.render("Дальше",phase:.recording,info:"")
        precondition(panel.text.selectedRange().location == 6)
        panel.text.insertText("?",replacementRange:panel.text.selectedRange())
        panel.text.insertNewline(nil)
        precondition(panel.text.string == "Дальше?\n")
        panel.render("Дальше?\nДа",phase:.recording,info:"")
        precondition(panel.text.selectedRange().location == 10)
        panel.text.setSelectedRange(NSRange(location:2,length:0))
        panel.render("Дальше?\nДа",phase:.recording,info:"")
        precondition(panel.text.selectedRange().location == 2)
        panel.render("Дальше?\nДа, конечно",phase:.recording,info:"")
        precondition(panel.text.selectedRange().location == (panel.text.string as NSString).length)
        panel.text.setSelectedRange(NSRange(location:2,length:2))
        panel.render("Дальше?\nДа, конечно же",phase:.recording,info:"")
        precondition(panel.text.selectedRange() == NSRange(location:2,length:2))
        panel.finishEditing()
        precondition(!panel.editing && !panel.isVisible && NSWorkspace.shared.frontmostApplication?.processIdentifier == front)
        print("PASS: autofocus, follow end, punctuation, newline, selection, return focus")
    }
    static func check(_ owner:Voice) {
        let panel = DictationPanel(screen:NSScreen.main!,owner:owner)
        panel.render("",phase:.recording,info:"Тест",display:false)
        let start = panel.frame
        precondition(abs(panel.text.insertionPointColor.alphaComponent - 0.38) < 0.01)
        panel.render("Черновик",phase:.draft,info:"",display:false)
        precondition(!panel.text.isEditable && panel.text.isSelectable && panel.text.string=="Черновик")
        panel.render("Есть идея",phase:.recording,info:"",display:false)
        panel.text.insertText("?",replacementRange:NSRange(location:9,length:0))
        precondition(owner.partial == "Есть идея?" && panel.text.isEditable)
        panel.render("Есть идея? Продолжение",phase:.recording,info:"",display:false)
        precondition(panel.text.string == "Есть идея? Продолжение")
        panel.text.insertText("",replacementRange: NSRange(location:0,length:(panel.text.string as NSString).length))
        panel.render("",phase:.recording,info:"",display:false)
        precondition(!panel.scroll.isHidden)
        let value = String(repeating:"Длинная фраза о музыке и новой идее для проекта. ",count:650)
        panel.render(value,phase:.recording,info:"Тест",display:false)
        precondition(panel.frame.height > start.height && panel.frame.height <= panel.maxHeight && panel.frame.minY == start.minY)
        precondition(panel.atEnd && panel.bottom > 100 && panel.text.string == value && panel.frame.width == min(984,panel.area.width-40))
        panel.scroll.contentView.scroll(to:NSPoint(x:0,y:80))
        panel.render(value+"И ещё одна мысль.",phase:.finishing,info:"Тест",display:false)
        precondition(abs(panel.scroll.contentView.bounds.minY-80)<2 && panel.caption.stringValue == "●")
        panel.toEnd(); panel.finishEditing()
        precondition(panel.atEnd && !panel.isVisible && !panel.contentView!.subviews.contains { $0 is NSButton })
        print("PASS panel: \(panel.text.string.count) chars, height \(start.height) → \(panel.frame.height), scroll \(panel.bottom)")
    }
}
