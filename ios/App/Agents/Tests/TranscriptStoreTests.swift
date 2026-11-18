// Tests of the transcript ordering, appending, paging and row identity (pure logic). Written, not run.
import XCTest
@testable import App

@MainActor
final class TranscriptStoreTests: XCTestCase {
    private func e(_ text: String, _ time: UInt64, kind: TranscriptKind = .text) -> TranscriptEntry {
        AgentsFixtures.entry(text, at: time, kind: kind)
    }

    func testOrderedIsStableForEqualTimes() {
        let input = [e("c", 5), e("a", 1), e("b1", 3), e("b2", 3), e("b3", 3)]
        XCTAssertEqual(TranscriptStore.ordered(input).map(\.text), ["a", "b1", "b2", "b3", "c"])
    }

    func testOrderedKeepsAlreadySortedInput() {
        let input = [e("x", 1), e("y", 1), e("z", 2)]
        XCTAssertEqual(TranscriptStore.ordered(input), input)
    }

    func testAppendAddsNewEntriesAtTheEnd() {
        var store = TranscriptStore()
        store.replace(with: [e("a", 1)], more: true)
        store.append([e("b", 2), e("c", 3)], more: true)
        store.append([e("d", 4)], more: true)
        XCTAssertEqual(store.entries.map(\.text), ["a", "b", "c", "d"])
        XCTAssertTrue(store.more)
    }

    func testAppendSkipsEntriesTheSnapshotAlreadyHolds() {
        var store = TranscriptStore()
        store.replace(with: [e("a", 1), e("b", 2)], more: false)
        store.append([e("b", 2), e("c", 3)], more: false)
        XCTAssertEqual(store.entries.map(\.text), ["a", "b", "c"])
    }

    func testAppendKeepsARepeatedLineThatIsNew() {
        var store = TranscriptStore()
        store.replace(with: [e("ok", 1)], more: false)
        store.append([e("again", 2)], more: false)
        store.append([e("again", 2)], more: false)
        XCTAssertEqual(store.entries.map(\.text), ["ok", "again"],
                       "an event that equals the end of the store is taken as already held")
        store.append([e("ok", 3)], more: false)
        XCTAssertEqual(store.entries.map(\.text), ["ok", "again", "ok"])
    }

    func testPrependPutsTheOlderPageInFront() {
        var store = TranscriptStore()
        store.replace(with: [e("new", 10), e("newer", 11)], more: true)
        store.prepend([e("older", 0), e("old", 1)], more: false)
        XCTAssertEqual(store.entries.map(\.text), ["older", "old", "new", "newer"])
        XCTAssertFalse(store.more)
    }

    func testIsOlder() {
        var store = TranscriptStore()
        XCTAssertTrue(TranscriptStore.isOlder([e("x", 5)], than: store))
        store.replace(with: [e("a", 5)], more: true)
        XCTAssertTrue(TranscriptStore.isOlder([e("x", 1), e("y", 5)], than: store))
        XCTAssertFalse(TranscriptStore.isOlder([e("x", 6)], than: store))
        XCTAssertTrue(TranscriptStore.isOlder([], than: store))
    }

    func testRowIdsStableAcrossPrependAndAppend() {
        var store = TranscriptStore()
        store.replace(with: [e("a", 5), e("same", 6), e("same", 6)], more: true)
        let before = Dictionary(uniqueKeysWithValues: store.rows.map { ($0.id, $0.entry) })
        XCTAssertEqual(before.count, 3, "identical entries still get distinct ids")
        store.prepend([e("old", 1), e("same", 6)], more: false)
        store.append([e("tail", 9)], more: false)
        XCTAssertEqual(store.entries.map(\.text), ["old", "same", "a", "same", "same", "tail"])
        for (id, entry) in before {
            XCTAssertEqual(store.rows.first { $0.id == id }?.entry, entry)
        }
        XCTAssertEqual(Set(store.rows.map(\.id)).count, store.rows.count)
        XCTAssertFalse(store.more)
    }

    func testEmptyEventKeepsRowsAndUpdatesMore() {
        var store = TranscriptStore()
        store.replace(with: [e("a", 1)], more: false)
        store.append([], more: true)
        XCTAssertEqual(store.entries.map(\.text), ["a"])
        XCTAssertTrue(store.more)
    }

    func testLargeTranscriptPagesInOrder() {
        let count = 20_000
        let older = (0..<count).map { e("line \($0)", UInt64($0)) }
        var store = TranscriptStore()
        store.replace(with: Array(older[(count / 2)...]), more: true)
        store.prepend(Array(older[..<(count / 2)]), more: false)
        XCTAssertEqual(store.rows.count, count)
        XCTAssertEqual(store.entries.first?.text, "line 0")
        XCTAssertEqual(store.entries.last?.text, "line \(count - 1)")
        XCTAssertEqual(Set(store.rows.map(\.id)).count, count)
    }

    func testLongEntryPreviewIsCut() {
        let long = String(repeating: "x", count: TranscriptRowView.previewLimit + 10)
        XCTAssertTrue(TranscriptRowView.isLong(long))
        XCTAssertFalse(TranscriptRowView.isLong("short"))
        XCTAssertEqual(TranscriptRowView.preview(of: long).count, TranscriptRowView.previewLimit + 2)
        XCTAssertEqual(TranscriptRowView.firstLine(of: "\nfirst\nsecond"), "first")
    }
}
