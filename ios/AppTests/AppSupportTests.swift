import XCTest
@testable import App

final class UserMessageTests: XCTestCase {
    func testCoreSentencesPassThrough() {
        XCTAssertEqual(UserMessage.text(for: CoreError.expired("The invitation expired.")), "The invitation expired.")
        XCTAssertEqual(UserMessage.text(for: CoreError.refused(" The host refused the pairing. ")), "The host refused the pairing.")
    }

    func testEmptyMessagesGetASentence() {
        XCTAssertEqual(UserMessage.text(for: CoreError.unreachable("")), "The host could not be reached.")
        XCTAssertEqual(UserMessage.text(for: CoreError.refused("  ")), "The host refused the request.")
    }

    func testCoreFragmentsBecomeSentences() {
        XCTAssertEqual(UserMessage.text(for: CoreError.unreachable("the host did not answer")), "The host did not answer.")
        XCTAssertEqual(UserMessage.asSentence("the session ended"), "The session ended.")
        XCTAssertEqual(UserMessage.asSentence("Done!"), "Done!")
        XCTAssertEqual(UserMessage.asSentence("  "), "")
    }

    func testRevokedHostSentence() {
        XCTAssertEqual(UserMessage.text(for: CoreError.refused(HostRevoked.coreSentence)), HostRevoked.sentence)
        XCTAssertEqual(UserMessage.text(for: CoreError.NotPaired(host: "h")), HostRevoked.sentence)
        XCTAssertTrue(HostRevoked.matches("This device is no longer paired with this host: pair again or remove it."))
        XCTAssertFalse(HostRevoked.matches("the host refused the request"))
        XCTAssertTrue(HostRevoked.isRevokedError(CoreError.NotPaired(host: "h")))
        XCTAssertFalse(HostRevoked.isRevokedError(CoreError.refused("busy")))
    }

    func testCasesWithoutMessage() {
        XCTAssertEqual(UserMessage.text(for: CoreError.NotImplemented), "This is not available yet.")
        XCTAssertEqual(UserMessage.text(for: CoreError.ReadOnly), "This pairing is view only.")
        XCTAssertEqual(UserMessage.text(for: CoreError.KeyChanged(host: "h")), UserMessage.keyChanged)
    }

    func testInternalDetailsAreNotShown() {
        XCTAssertEqual(UserMessage.text(for: CoreError.internalFailure("panic at api/rt.rs:42")), UserMessage.generic)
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

    func testCoreVersionShownOnlyWhenItDiffers() {
        func info(_ app: String, _ core: String?) -> AboutInfo {
            AboutInfo(productName: "P", appVersion: app, build: "7", coreVersion: core, creditLine: "c", licence: "l")
        }
        XCTAssertNil(info("1.2.0", "1.2.0").coreLine)
        XCTAssertNil(info("1.2.0", nil).coreLine)
        XCTAssertEqual(info("1.2.0", "1.3.0").coreLine, "Core 1.3.0")
        XCTAssertEqual(info("1.2.0", "1.2.0").versionText, "Version 1.2.0 (7)")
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

// The network kind mapping is tested with `NetworkChangeFilter` (App/Terminal/Tests): its
// `CoreLifecycleBridge` is the one NWPathMonitor of the app.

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
