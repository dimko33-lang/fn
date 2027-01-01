import Cocoa

// One processor per recording. PCM16 mono, 16 kHz, same gain envelope as Android.
struct MicSignal {
    let boost:Bool
    private var gain=4.0
    private(set) var maximum=0
    private(set) var samples=0
    init(boost:Bool){self.boost=boost}
    mutating func process(_ pcm:UnsafeMutableBufferPointer<Int16>) -> Int {
        guard !pcm.isEmpty else {return 0}
        var peak=0
        for x in pcm {peak=max(peak,abs(Int(x)))}
        samples+=pcm.count
        if boost {
            let limit=max(1,min(4,30000.0/Double(max(1,peak))))
            gain=min(gain,limit)
            let next=min(limit,gain+3*Double(pcm.count)/9600), step=(next-gain)/Double(pcm.count)
            peak=0
            for i in pcm.indices {
                gain+=step
                let value=Int16(clamping:Int((Double(pcm[i])*gain).rounded()))
                pcm[i]=value;peak=max(peak,abs(Int(value)))
            }
            gain=next
        }
        maximum=max(maximum,peak);return peak
    }
    static func db(_ peak:Int)->Double {20*log10(Double(max(1,peak))/32768)}
    var summary:String {
        if samples==0 {return "Нет аудиоданных"}
        let level=maximum==0 ? "тишина" : "пик \(Int(Self.db(maximum).rounded())) дБFS"
        return String(format:"%.1f с · ",Double(samples)/16000)+level+(maximum>=32767 ? " · предел" : "")
    }
}

// Fast attack, slower fall, separate peak hold. Never feeds back into the audio path.
struct DeckLevel {
    static let count=40
    private var level=0.0, marker=0.0, holdUntil=0.0, last=0.0
    private var limitUntil=0.0
    var atLimit:Bool {last<limitUntil}
    var bars:Int {Int(level.rounded(.up))}
    var peak:Int {Int(marker.rounded(.up))}
    mutating func advance(_ sample:Int,now:Double) {
        let dt=max(0,now-last);last=now
        if sample>=32767 {limitUntil=now+1}
        let input=min(40,max(0,40+MicSignal.db(sample)/1.5))
        level=max(input,level-36*dt)
        if input>=marker {marker=input;holdUntil=now+0.48}
        else if now>holdUntil {marker=max(level,marker-22*min(dt,now-holdUntil))}
    }
}

@MainActor private final class DeckView:NSView {
    private var bars=0,peak=0,limit=false
    func update(_ value:DeckLevel){
        guard bars != value.bars || peak != value.peak || limit != value.atLimit else {return}
        limit=value.atLimit
        bars=value.bars;peak=value.peak;needsDisplay=true
    }
    private static let colors:[NSColor]=[
        NSColor(srgbRed:0.21,green:0.93,blue:0.59,alpha:1),
        NSColor(srgbRed:0.51,green:0.96,blue:0.51,alpha:1),
        NSColor(srgbRed:1,green:0.76,blue:0.30,alpha:1),
        NSColor(srgbRed:1,green:0.32,blue:0.28,alpha:1)
    ]
    override func draw(_ dirtyRect:NSRect){
        let plate=NSBezierPath(roundedRect:bounds.insetBy(dx:0.5,dy:0.5),xRadius:9,yRadius:9)
        NSGradient(starting:NSColor(white:0.17,alpha:0.98),ending:NSColor(white:0.046,alpha:0.98))?.draw(in:plate,angle:-90)
        NSColor(white:0.52,alpha:0.65).setStroke();plate.stroke()
        let dot=NSBezierPath(ovalIn:NSRect(x:8,y:8,width:7,height:7))
        NSGraphicsContext.saveGraphicsState()
        let glow=NSShadow();glow.shadowOffset = .zero;glow.shadowBlurRadius=4;glow.shadowColor=NSColor.systemRed;glow.set()
        NSColor.systemRed.setFill();dot.fill();NSGraphicsContext.restoreGraphicsState()
        NSColor(white:0.025,alpha:1).setFill()
        NSBezierPath(roundedRect:NSRect(x:19,y:4,width:248,height:15),xRadius:3,yRadius:3).fill()
        for i in 0..<DeckLevel.count {
            let color=Self.colors[i<24 ? 0 : i<34 ? 1 : i<36 ? 2 : 3]
            let cell=NSRect(x:CGFloat(22+i*6+i/10),y:6,width:5,height:11)
            let lit=i<bars || i+1==peak
            color.withAlphaComponent(lit ? 1 : 0.13).setFill();cell.fill()
            if lit {
                NSColor.white.withAlphaComponent(i+1==peak ? 0.74 : 0.3).setFill()
                NSRect(x:cell.minX,y:cell.maxY-2,width:5,height:2).fill()
            }
        }
        if limit {
            NSColor.systemRed.setStroke()
            let edge=NSBezierPath(roundedRect:bounds.insetBy(dx:1,dy:1),xRadius:9,yRadius:9)
            edge.lineWidth=2;edge.stroke()
        }
    }
}

@MainActor final class Deck:NSPanel {
    private let strip=DeckView(frame:NSRect(x:0,y:0,width:276,height:23))
    private weak var capture:Capture?
    private var timer:Timer?
    private var levelValue=DeckLevel()
    override var canBecomeKey:Bool {false}
    override var canBecomeMain:Bool {false}
    init(screen:NSScreen){
        let area=screen.visibleFrame
        let rect=NSRect(x:floor(area.midX-138),y:area.minY+2,width:276,height:23)
        super.init(contentRect:rect,styleMask:[.borderless,.nonactivatingPanel],backing:.buffered,defer:false)
        isReleasedWhenClosed=false;ignoresMouseEvents=true;isOpaque=false;backgroundColor = .clear
        level = .floating;hidesOnDeactivate=false;hasShadow=false
        collectionBehavior=[.canJoinAllSpaces,.fullScreenAuxiliary,.ignoresCycle]
        contentView=strip;setFrame(rect,display:false)
    }
    func start(_ source:Capture){
        capture=source;orderFrontRegardless()
        let t=Timer(timeInterval:1.0/30,repeats:true){ [weak self] t in
            MainActor.assumeIsolated {
                guard let self,let source=self.capture else {t.invalidate();return}
                self.levelValue.advance(source.takePeak(),now:ProcessInfo.processInfo.systemUptime)
                self.strip.update(self.levelValue)
            }
        }
        timer=t;RunLoop.main.add(t,forMode:.common)
    }
    func stopMeter(){timer?.invalidate();timer=nil;orderOut(nil)}
    static func check(){
        var signal=MicSignal(boost:true), off=MicSignal(boost:false)
        var quiet:[Int16]=[1,-500,0,500]
        precondition(quiet.withUnsafeMutableBufferPointer{signal.process($0)}==2000 && quiet==[4,-2000,0,2000])
        var full=Array(Int16.min...Int16.max),copy=full
        precondition(full.withUnsafeMutableBufferPointer{signal.process($0)}==32768 && full==copy)
        precondition(copy.withUnsafeMutableBufferPointer{off.process($0)}==32768 && full==copy)
        var v=DeckLevel();v.advance(0,now:1);precondition(v.bars==0)
        v.advance(17000,now:1.5);precondition(v.bars==37 && !v.atLimit)
        v.advance(32768,now:2);precondition(v.bars==40 && v.peak==40)
        v.advance(0,now:2.3);precondition(v.bars<40 && v.peak==40 && v.atLimit)
        v.advance(0,now:3.1);precondition(!v.atLimit)
        v.advance(0,now:5);precondition(v.bars==0 && v.peak==0)
        if let screen=NSScreen.main {
            let panel=Deck(screen:screen);precondition(!panel.canBecomeKey && panel.ignoresMouseEvents && !panel.isVisible)
            precondition(panel.frame.maxY<=screen.visibleFrame.minY+25)
            v.advance(32000,now:6);panel.strip.update(v)
            if let rep=panel.strip.bitmapImageRepForCachingDisplay(in:panel.strip.bounds){
                panel.strip.cacheDisplay(in:panel.strip.bounds,to:rep)
                if let path=ProcessInfo.processInfo.environment["FN_METER_TEST_PNG"] {try! rep.representation(using:.png,properties:[:])!.write(to:URL(fileURLWithPath:path))}
            }
            panel.stopMeter();precondition(panel.timer==nil && !panel.isVisible)
        }
        print("PASS: mono level, peak hold, gain, full PCM range, panel and non-interactive geometry")
    }
}
