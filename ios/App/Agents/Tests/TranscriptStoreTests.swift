#if canImport(XCTest)
// Tests of the transcript ordering, merging and row identity (pure logic). Written, not run.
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

    func testMergeSkipsEntriesAlreadyHeldAsAMultiset() {
        let current = [e("ok", 1), e("ok", 2)]
        let delta = [e("ok", 2), e("ok", 2), e("new", 3)]
        XCTAssertEqual(TranscriptStore.merge(current, delta).map(\.timeMs), [1, 2, 2, 3])
    }

    func testMergePrependsOlderPage() {
        let current = [e("new", 10), e("newer", 11)]
        let page = [e("old", 1), e("older", 0)]
        XCTAssertEqual(TranscriptStore.merge(current, page).map(\.text), ["older", "old", "new", "newer"])
    }

    func testRowIdsStableAcrossPrependAndAppend() {
        var store = TranscriptStore()
        store.replace(with: [e("a", 5), e("same", 6), e("same", 6)], more: true)
        let before = Dictionary(uniqueKeysWithValues: store.rows.map { ($0.id, $0.entry) })
        XCTAssertEqual(before.count, 3, "identical entries still get distinct ids")
        store.apply(snapshot: [], delta: [e("old", 1), e("tail", 9)], more: false)
        XCTAssertEqual(store.entries.map(\.text), ["old", "a", "same", "same", "tail"])
        for (id, entry) in before {
            XCTAssertEqual(store.rows.first { $0.id == id }?.entry, entry)
        }
        XCTAssertFalse(store.more)
    }

    func testEmptyEventKeepsRowsAndUpdatesMore() {
        var store = TranscriptStore()
        store.replace(with: [e("a", 1)], more: false)
        store.apply(snapshot: [], delta: [], more: true)
        XCTAssertEqual(store.entries.map(\.text), ["a"])
        XCTAssertTrue(store.more)
    }

    func testLargeTranscriptMergesInOrder() {
        let count = 20_000
        let older = (0..<count).map { e("line \($0)", UInt64($0)) }
        var store = TranscriptStore()
        store.replace(with: Array(older[(count / 2)...]), more: true)
        store.apply(snapshot: [], delta: Array(older[..<(count / 2)]), more: false)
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
#endif
