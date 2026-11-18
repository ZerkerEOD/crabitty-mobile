import Foundation

/// A transcript row's identity: stable when older entries are prepended (paging) or newer
/// ones appended (streaming), since `TranscriptEntry` has no id of its own.
struct TranscriptRowID: Hashable {
    /// Hash of the entry's time, role, kind and text.
    let fingerprint: Int
    /// Among identical entries: 0, 1, 2 ... in the order they were appended (a snapshot counts
    /// as appended), -1, -2 ... in the order older pages put them in front.
    let occurrence: Int
}

struct TranscriptRow: Identifiable, Equatable {
    let id: TranscriptRowID
    let entry: TranscriptEntry
}

/// The loaded part of one agent session's transcript, oldest first. Pure value logic; the view
/// model owns one for the session on screen.
///
/// The interface contract (11.2, `AgentsEvents.on_transcript`): an event carries only entries
/// not delivered before, oldest first, which are appended; after `load_more` the older page
/// arrives first, in a callback of its own, and is prepended. Each event costs the size of its
/// own entries, not of the whole transcript. The channel's `transcript(agentSession:)` is read
/// only when a session is first shown (`replace`).
struct TranscriptStore: Equatable {
    private(set) var rows: [TranscriptRow] = []
    /// Older entries exist on the host (`more` of the last `on_transcript`).
    private(set) var more = false
    /// Per fingerprint: identical entries seen so far at the end (ids 0, 1, 2 ...) and at the
    /// front (ids -1, -2 ...), so a row keeps its id whatever is added on either side.
    private var tailCount: [Int: Int] = [:]
    private var headCount: [Int: Int] = [:]

    var entries: [TranscriptEntry] { rows.map(\.entry) }
    var isEmpty: Bool { rows.isEmpty }

    /// Replaces everything (first load of a session, from the channel's snapshot).
    mutating func replace(with entries: [TranscriptEntry], more: Bool) {
        rows = []
        tailCount = [:]
        headCount = [:]
        appendRows(TranscriptStore.ordered(entries))
        self.more = more
    }

    /// Applies an `on_transcript` event of new entries: appended. Entries the end of the store
    /// already holds (a snapshot read just before the event that delivered them) are skipped.
    mutating func append(_ entries: [TranscriptEntry], more: Bool) {
        let overlap = TranscriptStore.overlap(tail: rows, head: entries)
        appendRows(entries.dropFirst(overlap))
        self.more = more
    }

    /// Applies the `on_transcript` event that answers `load_more`: the older page, prepended.
    /// Entries the front of the store already holds are skipped.
    mutating func prepend(_ page: [TranscriptEntry], more: Bool) {
        let overlap = TranscriptStore.overlap(tail: page, head: rows.prefix(page.count).map(\.entry))
        var added: [TranscriptRow] = []
        added.reserveCapacity(page.count - overlap)
        for entry in page.dropLast(overlap).reversed() {
            let fp = TranscriptStore.fingerprint(entry)
            let n = headCount[fp, default: 0]
            headCount[fp] = n + 1
            added.append(TranscriptRow(id: TranscriptRowID(fingerprint: fp, occurrence: -1 - n), entry: entry))
        }
        rows.insert(contentsOf: added.reversed(), at: 0)
        self.more = more
    }

    /// Whether `page` ends no later than the store begins (the shape of a `load_more` answer).
    static func isOlder(_ page: [TranscriptEntry], than store: TranscriptStore) -> Bool {
        guard let last = page.last, let first = store.rows.first?.entry else { return true }
        return last.timeMs <= first.timeMs
    }

    private mutating func appendRows<S: Sequence>(_ entries: S) where S.Element == TranscriptEntry {
        for entry in entries {
            let fp = TranscriptStore.fingerprint(entry)
            let n = tailCount[fp, default: 0]
            tailCount[fp] = n + 1
            rows.append(TranscriptRow(id: TranscriptRowID(fingerprint: fp, occurrence: n), entry: entry))
        }
    }

    /// The largest `k` such that the last `k` entries of `tail` equal the first `k` of `head`.
    /// Costs at most `head.count` squared comparisons (an event's size, never the transcript's).
    static func overlap(tail: [TranscriptRow], head: [TranscriptEntry]) -> Int {
        overlap(tail: tail.suffix(head.count).map(\.entry), head: head)
    }

    static func overlap(tail: [TranscriptEntry], head: [TranscriptEntry]) -> Int {
        var k = min(tail.count, head.count)
        while k > 0 {
            if tail.suffix(k).elementsEqual(head.prefix(k)) { return k }
            k -= 1
        }
        return 0
    }

    /// Oldest first by `timeMs`; entries with the same time keep the order the core gave
    /// (a stable sort; Swift's `sort` is not guaranteed stable). Used for snapshots only.
    static func ordered(_ entries: [TranscriptEntry]) -> [TranscriptEntry] {
        var sorted = true
        for i in entries.indices.dropFirst() where entries[i - 1].timeMs > entries[i].timeMs {
            sorted = false
            break
        }
        if sorted { return entries }
        return entries.enumerated()
            .sorted { a, b in
                a.element.timeMs != b.element.timeMs ? a.element.timeMs < b.element.timeMs : a.offset < b.offset
            }
            .map(\.element)
    }

    static func fingerprint(_ entry: TranscriptEntry) -> Int {
        var h = Hasher()
        h.combine(entry.timeMs)
        h.combine(entry.role)
        h.combine(entry.kind)
        h.combine(entry.text)
        return h.finalize()
    }
}
