import Foundation

// Keep the recognizer's hypotheses distinct from the author's text. Each manual
// edit pins what was visible then; only later speech belongs after that prefix.
struct Manuscript {
    private var raw = ""
    private var anchor = ""
    private var pinned: String?
    private var previousSuffix = ""
    private(set) var review = false
    var edited: Bool { pinned != nil }
    mutating func edit(_ text:String) {
        anchor = raw; pinned = text; previousSuffix = ""; review = false
    }
    mutating func accept(_ next:String) -> String {
        raw = next
        guard let pinned else { return next }
        var tail: String
        review = false
        if anchor.isEmpty { tail = next.isEmpty ? "" : " " + next }
        else if next.hasPrefix(anchor) {
            tail = String(next.dropFirst(anchor.count))
        } else if let aligned = Self.remainder(anchor,next) {
            tail = aligned
        } else {
            // Do not guess which words to delete, or send an ambiguous revision.
            review = true; return pinned + previousSuffix
        }
        let punctuation = ".,!?;:…"
        if pinned.isEmpty || pinned.last.map({ punctuation.contains($0) || $0.isWhitespace }) == true {
            tail = String(tail.drop(while:{ punctuation.contains($0) }))
        }
        if pinned.isEmpty || pinned.last?.isWhitespace == true {
            tail = String(tail.drop(while:{ $0.isWhitespace }))
        }
        previousSuffix = tail
        return pinned + tail
    }
    // The full-context recognizer may revise its provisional last words and
    // punctuation. Re-anchor only at a unique matching suffix of spoken words.
    private static func remainder(_ old:String,_ new:String) -> String? {
        let words:(String)->[Substring] = { $0.split(whereSeparator:{ !$0.isLetter && !$0.isNumber }) }
        let before = words(old), after = words(new)
        guard !before.isEmpty && !after.isEmpty else { return nil }
        let count = min(before.count,6)
        let suffix = before.suffix(count).map { $0.lowercased() }
        let lo = max(count,before.count-6), hi = min(after.count,before.count+6)
        guard lo <= hi else { return nil }
        let hits = (lo...hi).filter { end in
            after[(end-count)..<end].map { $0.lowercased() } == suffix
        }
        guard hits.count == 1, let boundary = hits.first else { return nil }
        let remaining = new[after[boundary-1].endIndex...]
        if old.last?.isPunctuation == true { return String(remaining.drop(while:{ $0.isPunctuation })) }
        return String(remaining)
    }
    static func check() {
        var m = Manuscript()
        precondition(m.accept("Что дальше") == "Что дальше")
        m.edit("Что дальше?")
        precondition(m.accept("Что дальше. Я думаю") == "Что дальше? Я думаю")
        m.edit("Что дальше? Думаю")
        precondition(m.accept("Что дальше. Я думаю о музыке") == "Что дальше? Думаю о музыке")
        m.edit("Что дальше? Думаю о музыке!")
        precondition(m.accept("Что дальше. Я думаю о музыке.") == "Что дальше? Думаю о музыке!")
        m.edit(""); precondition(m.accept("Что дальше. Я думаю о музыке. Новый текст") == "Новый текст")
        var p = Manuscript(); _ = p.accept("Это старый текст")
        p.edit("Это новый текст!")
        precondition(p.accept("это старый текст, и дальше") == "Это новый текст! и дальше" && !p.review)
        precondition(p.accept("совсем другая фраза") == "Это новый текст! и дальше" && p.review)
        print("PASS: manual punctuation, deletion, continued speech, revised hypothesis, conflict")
    }
}
