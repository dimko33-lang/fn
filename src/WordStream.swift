import Foundation

// Terminal and Telegram are append-only. The boundary refers to *the latest
// hypothesis*, not to the bytes previously typed, which may no longer occur.
struct WordStream {
    private var previous=[String]()
    private var boundary=0
    private(set) var revised=false
    private static func key(_ word:String) -> String {
        word.lowercased().trimmingCharacters(in:.punctuationCharacters)
    }
    mutating func next(_ text:String, final:Bool, holdTail:Bool=false) -> String? {
        var words=text.split(whereSeparator:{$0.isWhitespace}).map(String.init)
        // TinyASR supplies a provisional sentence ending on each update.
        // Send the word now, but don't type a period after every partial.
        if !final, var tail=words.last {
            while let c=tail.last, ".,!?;:…".contains(c) {tail.removeLast()}
            if tail.isEmpty {words.removeLast()} else {words[words.count-1]=tail}
        }
        guard !words.isEmpty else {return final && boundary>0 ? nil : ""}
        var extra=""
        // Fast path for growing tokens: «ска» → «сказал» types just «зал».
        if boundary>0, words.count>=boundary, words.starts(with:previous.prefix(boundary-1)),
           words[boundary-1].hasPrefix(previous[boundary-1]) {
            extra=String(words[boundary-1].dropFirst(previous[boundary-1].count))
        } else if boundary>0 {
            // Locate a surviving stretch at or immediately after the boundary.
            // A replacement with no unique match consumes the same word slots;
            // it must not block all subsequent words for the rest of the session.
            let old=boundary
            var mapped:Int?
            for offset in 0...min(2,previous.count-old) {
                let end=old+offset, size=min(3,end)
                let anchor=previous[(end-size)..<end].map(Self.key)
                let low=max(size,end-4), high=min(words.count,end+4)
                guard low<=high,!anchor.contains("") else {continue}
                let hits=(low...high).filter { words[($0-size)..<$0].map(Self.key)==anchor }
                if hits.count==1,let match=hits.first,match>offset {
                    mapped=match-offset;break
                }
            }
            if let mapped {boundary=mapped}
            if boundary>words.count {revised=true;return final ? nil : ""}
            let before=previous.prefix(old).joined(separator:" ")
            let after=words.prefix(boundary).joined(separator:" ")
            if after.hasPrefix(before) {extra=String(after.dropFirst(before.count))}
            else {revised=true}
        }
        let limit=holdTail && !final ? words.count-1 : words.count
        previous=words
        guard limit>boundary else {return extra}
        let chunk=words[boundary..<limit].joined(separator:" ")
        let separator=boundary==0 ? "" : " "
        boundary=limit
        return extra+separator+chunk
    }
}
