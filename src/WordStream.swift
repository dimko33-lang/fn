import Foundation

// Append only: never send Delete or cursor movement into a terminal or chat.
struct WordStream {
    private var sent="", previous=""
    private(set) var revised=false
    private static func key(_ word:Substring) -> String {
        word.lowercased().trimmingCharacters(in:.punctuationCharacters)
    }
    mutating func next(_ text:String, final:Bool) -> String? {
        let words=text.split(whereSeparator:{$0.isWhitespace})
        let prior=previous.split(separator:" ");previous=text
        var limit=words.count
        if !final {
            limit=0
            while limit<words.count-1 && limit<prior.count && words[limit]==prior[limit] {limit+=1}
        }
        let stable=words.prefix(limit).joined(separator:" ")
        if stable.hasPrefix(sent) {
            defer {sent=stable}
            return String(stable.dropFirst(sent.count))
        }
        // TinyASR may re-punctuate an earlier sentence. Resume only on a
        // unique matching word boundary near the previous end, never erase.
        let old=sent.split(separator:" "), count=min(3,old.count)
        guard count>0, words.count>=count else {return final ? nil : ""}
        let anchor=old.suffix(count).map(Self.key)
        guard !anchor.contains("") else {return final ? nil : ""}
        let low=max(count,old.count-3),high=min(words.count,old.count+3)
        guard low<=high else {return final ? nil : ""}
        let hits=(low...high).filter { words[($0-count)..<$0].map(Self.key)==anchor }
        guard hits.count==1,let end=hits.first else {return final ? nil : ""}
        let boundary=words.prefix(end).joined(separator:" ")
        guard stable.hasPrefix(boundary) else {return final ? nil : ""}
        revised=true; sent=stable
        return String(stable.dropFirst(boundary.count))
    }
}
