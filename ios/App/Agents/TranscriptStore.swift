import Foundation

/// A transcript row's identity: stable when older entries are prepended (paging) or newer
/// ones appended (streaming), since `TranscriptEntry` has no id of its own.
struct TranscriptRowID: Hashable {
    /// Hash of the entry's time, role, kind and text.
    let fingerprint: Int
    /// How many identical entries come before this one.
    let occurrence: Int
}

struct TranscriptRow: Identifiable, Equatable {
    let id: TranscriptRowID
    let entry: TranscriptEntry
}

/// The loaded part of one agent session's transcript, oldest first. Pure value logic; the view
/// model owns one for the session on screen.
///
/// The interface leaves open whether `on_transcript` carries the whole loaded transcript or
/// only new entries. The store accepts both: the view model passes the channel's
/// `transcript(agentSession:)` (the transcript loaded so far, authoritative) as `snapshot`, and
/// the event's entries as `delta`, which are merged only when the snapshot is empty.
struct TranscriptStore: Equatable {
    private(set) var rows: [TranscriptRow] = []
    /// Older entries exist on the host (`more` of the last `on_transcript`).
    private(set) var more = false

    var entries: [TranscriptEntry] { rows.map(\.entry) }
    var isEmpty: Bool { rows.isEmpty }

    /// Replaces everything (first load of a session).
    mutating func replace(with entries: [TranscriptEntry], more: Bool) {
        rows = TranscriptStore.rows(for: TranscriptStore.ordered(entries))
        self.more = more
    }

    /// Applies an `on_transcript` event.
    mutating func apply(snapshot: [TranscriptEntry], delta: [TranscriptEntry], more: Bool) {
        if !snapshot.isEmpty {
            rows = TranscriptStore.rows(for: TranscriptStore.ordered(snapshot))
        } else if !delta.isEmpty {
            rows = TranscriptStore.rows(for: TranscriptStore.merge(entries, delta))
        }
        self.more = more
    }

    /// Oldest first by `timeMs`; entries with the same time keep the order the core gave
    /// (a stable sort; Swift's `sort` is not guaranteed stable).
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

    /// `current` plus the entries of `delta` it does not hold yet (as a multiset: an entry
    /// that appears twice in `delta` and once in `current` is added once), in order.
    static func merge(_ current: [TranscriptEntry], _ delta: [TranscriptEntry]) -> [TranscriptEntry] {
        var have: [TranscriptEntry: Int] = [:]
        for entry in current { have[entry, default: 0] += 1 }
        var out = current
        for entry in delta {
            if let n = have[entry], n > 0 {
                have[entry] = n - 1
            } else {
                out.append(entry)
            }
        }
        return ordered(out)
    }

    static func rows(for entries: [TranscriptEntry]) -> [TranscriptRow] {
        var seen: [Int: Int] = [:]
        var rows: [TranscriptRow] = []
        rows.reserveCapacity(entries.count)
        for entry in entries {
            let fp = fingerprint(entry)
            let n = seen[fp, default: 0]
            seen[fp] = n + 1
            rows.append(TranscriptRow(id: TranscriptRowID(fingerprint: fp, occurrence: n), entry: entry))
        }
        return rows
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
