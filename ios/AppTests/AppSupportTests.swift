import XCTest
@testable import App

final class UserMessageTests: XCTestCase {
    func testCoreSentencesPassThrough() {
        XCTAssertEqual(UserMessage.text(for: CoreError.Expired(message: "The invitation expired.")), "The invitation expired.")
        XCTAssertEqual(UserMessage.text(for: CoreError.Refused(message: " The host refused the pairing. ")), "The host refused the pairing.")
    }

    func testEmptyMessagesGetASentence() {
        XCTAssertEqual(UserMessage.text(for: CoreError.Unreachable(message: "")), "The host could not be reached.")
    }

    func testCasesWithoutMessage() {
        XCTAssertEqual(UserMessage.text(for: CoreError.NotImplemented), "This is not available yet.")
        XCTAssertEqual(UserMessage.text(for: CoreError.ReadOnly), "This pairing is view only.")
        XCTAssertEqual(UserMessage.text(for: CoreError.KeyChanged(host: "h")), UserMessage.keyChanged)
    }

    func testInternalDetailsAreNotShown() {
        XCTAssertEqual(UserMessage.text(for: CoreError.Internal(message: "panic at api/rt.rs:42")), UserMessage.generic)
    }

    func testOtherErrors() {
        struct Other: Error {}
        XCTAssertEqual(UserMessage.text(for: Other()), UserMessage.generic)
        XCTAssertEqual(UserMessage.text(for: PlatformError.Cancelled), "Cancelled.")
    }
}

final class AboutInfoTests: XCTestCase {
    func testInfoComesFromTheBrandConstants() {
        let info = AboutInfo.current(coreVersion: "0.7.0")
        XCTAssertEqual(info.productName, Brand.productName)
        XCTAssertEqual(info.creditLine, Brand.creditLine)
        XCTAssertEqual(info.licence, "Apache License 2.0")
    }

    func testDiagnosticsWithAndWithoutCore() {
        let info = AboutInfo(productName: "P", appVersion: "1.2", build: "7", coreVersion: "0.7.0",
                             creditLine: "c", licence: "l")
        let with = AboutInfo.diagnostics(info: info, core: FakeDiagnosticsCore(), osVersion: "17.4")
        XCTAssertEqual(with, "app 1.2 (7)\nios 17.4\ncore 0.7.0\nbackend metal\nhosts 2")
        let without = AboutInfo.diagnostics(info: info, core: nil, osVersion: "17.4")
        XCTAssertTrue(without.hasSuffix("core not started"))
    }

    func testCreditConstantsMakeTheCreditLine() {
        // 5.1: the three splash lines are the credit line's words.
        let joined = [Brand.creditIntro, Brand.creditName, "(\(Brand.creditHandle))"].joined(separator: " ")
        XCTAssertEqual(joined, Brand.creditLine)
    }
}

final class NetworkKindTests: XCTestCase {
    func testMapping() {
        XCTAssertEqual(NetworkWatcher.kind(satisfied: false, wifi: true, cellular: true), .none)
        XCTAssertEqual(NetworkWatcher.kind(satisfied: true, wifi: true, cellular: true), .wifi)
        XCTAssertEqual(NetworkWatcher.kind(satisfied: true, wifi: false, cellular: true), .cellular)
        XCTAssertEqual(NetworkWatcher.kind(satisfied: true, wifi: false, cellular: false), .other)
    }
}

final class ResourceTests: XCTestCase {
    func testPushPlaceholderIsLocalised() {
        // 15.2 P14: the placeholder is the app's own string under the brand's key.
        let text = Bundle.main.localizedString(forKey: Brand.pushPlaceholderKey, value: nil, table: nil)
        XCTAssertEqual(text, "Activity on a host")
    }

    func testTimeTextNeverReadsInTheFuture() {
        let now = Date(timeIntervalSince1970: 1_000)
        let text = TimeText.relative(ms: 2_000_000, now: now)
        XCTAssertFalse(text.hasPrefix("in "))
    }
}
