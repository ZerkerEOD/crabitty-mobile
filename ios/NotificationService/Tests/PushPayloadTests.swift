import XCTest
import UserNotifications

// PushTests target (written, unrun: no Mac, owner item O2). A logic-test bundle without a
// host app: it compiles NotificationService/Shared and the pure files of App/Platform/Push
// directly and links no Rust library (integration.diff adds the target).

private let hostID = "0123456789abcdef0123456789abcdef"

private func fields(
    kind: String = "command.finished",
    session: String? = "build",
    title: String = "tests done",
    collapse: String? = nil
) -> PushFields {
    PushFields(
        host: hostID, hostName: "workstation", kind: kind, headline: "Command finished",
        session: session, title: title, eventId: "e1", collapse: collapse
    )
}

/// The relay's APNs body (mobile.md 18.5) as iOS hands it to the extension.
private func apnsUserInfo(h: Any?) -> [AnyHashable: Any] {
    var info: [AnyHashable: Any] = [
        "aps": ["alert": ["loc-key": "PUSH_PLACEHOLDER"], "mutable-content": 1, "sound": "default"],
    ]
    if let h { info["h"] = h }
    return info
}

final class PushEnvelopeTests: XCTestCase {
    func testExtractsTheField() {
        XCTAssertEqual(PushEnvelope.field(from: apnsUserInfo(h: "AQID-_9z")), "AQID-_9z")
    }

    func testMissingFieldIsNil() {
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: nil)))
    }

    func testFieldOfAnotherTypeIsNil() {
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: 42)))
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: ["x": 1])))
    }

    func testEmptyFieldIsNil() {
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: "")))
    }

    func testPaddingAndStandardAlphabetAreRefused() {
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: "AQID==")))
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: "AQ+D/w")))
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: "AQ ID")))
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: "AQ\u{00e9}D")))
    }

    func testLengthBound() {
        let max = String(repeating: "A", count: PushEnvelope.maxFieldLength)
        XCTAssertEqual(PushEnvelope.field(from: apnsUserInfo(h: max)), max)
        XCTAssertNil(PushEnvelope.field(from: apnsUserInfo(h: max + "A")))
    }
}

final class PushPipelineTests: XCTestCase {
    func testDecodedPayloadReachesOpen() {
        var opened: Data?
        let pipeline = PushPipeline(
            decode: { $0 == "AQID" ? Data([1, 2, 3]) : nil },
            open: { payload in
                opened = payload
                return .notification(fields())
            }
        )
        XCTAssertEqual(pipeline.run(userInfo: apnsUserInfo(h: "AQID")), .notification(fields()))
        XCTAssertEqual(opened, Data([1, 2, 3]))
    }

    func testMissingFieldIsUnreadableWithoutOpening() {
        var calls = 0
        let pipeline = PushPipeline(decode: { _ in Data([1]) }, open: { _ in calls += 1; return .duplicate })
        XCTAssertEqual(pipeline.run(userInfo: apnsUserInfo(h: nil)), .unreadable)
        XCTAssertEqual(calls, 0)
    }

    func testUndecodableFieldIsUnreadable() {
        var calls = 0
        let pipeline = PushPipeline(decode: { _ in nil }, open: { _ in calls += 1; return .duplicate })
        XCTAssertEqual(pipeline.run(userInfo: apnsUserInfo(h: "AQID")), .unreadable)
        XCTAssertEqual(calls, 0)
    }

    func testEmptyPayloadIsUnreadable() {
        let pipeline = PushPipeline(decode: { _ in Data() }, open: { _ in .notification(fields()) })
        XCTAssertEqual(pipeline.run(userInfo: apnsUserInfo(h: "AQID")), .unreadable)
    }

    func testOpenOutcomesPassThrough() {
        for outcome in [OpenOutcome.duplicate, .stale, .unreadable] {
            let pipeline = PushPipeline(decode: { _ in Data([1]) }, open: { _ in outcome })
            XCTAssertEqual(pipeline.run(userInfo: apnsUserInfo(h: "AQ")), outcome)
        }
    }

    func testClock() {
        XCTAssertEqual(PushClock.nowMs(Date(timeIntervalSince1970: 1.5)), 1500)
        XCTAssertEqual(PushClock.nowMs(Date(timeIntervalSince1970: -5)), 0)
    }
}

final class PushComposerTests: XCTestCase {
    private func placeholderContent() -> UNMutableNotificationContent {
        let content = UNMutableNotificationContent()
        content.body = "placeholder"
        content.sound = .default
        content.userInfo = apnsUserInfo(h: "AQID")
        return content
    }

    func testDetailsWhenAllowed() {
        let composed = PushComposer.compose(.notification(fields()), showDetails: true)
        XCTAssertEqual(composed.text, .details(title: "workstation", subtitle: "build", body: "Command finished: tests done"))
        XCTAssertFalse(composed.silent)
        XCTAssertEqual(composed.link?.target, .session(host: hostID, name: "build"))

        let content = placeholderContent()
        PushComposer.apply(composed, to: content)
        XCTAssertEqual(content.title, "workstation")
        XCTAssertEqual(content.subtitle, "build")
        XCTAssertEqual(content.body, "Command finished: tests done")
        XCTAssertEqual(content.categoryIdentifier, PushComposer.categoryIdentifier)
        XCTAssertNotNil(content.sound)
    }

    func testPlaceholderStaysWithoutDetails() {
        let composed = PushComposer.compose(.notification(fields()), showDetails: false)
        XCTAssertEqual(composed.text, .placeholder)
        let content = placeholderContent()
        PushComposer.apply(composed, to: content)
        XCTAssertEqual(content.body, "placeholder")
        XCTAssertEqual(content.title, "")
        XCTAssertEqual(content.subtitle, "")
        // The tap still opens the right place.
        XCTAssertEqual(PushDeepLink(userInfo: content.userInfo)?.target, .session(host: hostID, name: "build"))
    }

    func testUnreadableKeepsThePlaceholderAndDropsTheCiphertext() {
        let content = placeholderContent()
        PushComposer.apply(PushComposer.compose(.unreadable, showDetails: true), to: content)
        XCTAssertEqual(content.body, "placeholder")
        XCTAssertNotNil(content.sound)
        XCTAssertNil(content.userInfo["h"])
        XCTAssertNil(PushDeepLink(userInfo: content.userInfo))
    }

    func testDuplicateAndStaleAreSilentPlaceholders() {
        for outcome in [OpenOutcome.duplicate, .stale] {
            let composed = PushComposer.compose(outcome, showDetails: true)
            XCTAssertEqual(composed.text, .placeholder)
            XCTAssertTrue(composed.silent)
            let content = placeholderContent()
            PushComposer.apply(composed, to: content)
            XCTAssertEqual(content.body, "placeholder")
            XCTAssertNil(content.sound)
            XCTAssertEqual(content.interruptionLevel, .passive)
        }
    }

    func testPlaceholderForTimeoutHasNoCiphertext() {
        let content = PushComposer.placeholder(from: placeholderContent())
        XCTAssertEqual(content.body, "placeholder")
        XCTAssertTrue(content.userInfo.isEmpty)
    }

    func testThreadIsTheCollapseIdOrTheHost() {
        XCTAssertEqual(PushComposer.compose(.notification(fields(collapse: "a1b2")), showDetails: false).threadIdentifier, "a1b2")
        XCTAssertEqual(PushComposer.compose(.notification(fields(collapse: nil)), showDetails: false).threadIdentifier, hostID)
        XCTAssertEqual(PushComposer.compose(.notification(fields(collapse: "not hex")), showDetails: false).threadIdentifier, hostID)
    }

    func testBodyWithoutTitleOrSession() {
        let composed = PushComposer.compose(.notification(fields(session: nil, title: "")), showDetails: true)
        XCTAssertEqual(composed.text, .details(title: "workstation", subtitle: "", body: "Command finished"))
        XCTAssertEqual(composed.link?.target, .sessions(host: hostID))
    }

    func testAgentKindsLinkToAgents() {
        let composed = PushComposer.compose(.notification(fields(kind: "plugin:agents/permission")), showDetails: false)
        XCTAssertEqual(composed.link?.target, .agents(host: hostID))
    }

    func testAgentSessionIdIsNotShownButKeptForTheLink() {
        let agentFields = fields(kind: "plugin:agents/permission", session: "agent:7f3a")
        let composed = PushComposer.compose(.notification(agentFields), showDetails: true)
        XCTAssertEqual(composed.text, .details(title: "workstation", subtitle: "", body: "Command finished: tests done"))
        XCTAssertEqual(composed.link?.session, "agent:7f3a")
    }

    func testCleanDropsControlAndBidiCharacters() {
        XCTAssertEqual(PushComposer.clean("a\u{1b}[31mb"), "a[31mb")
        XCTAssertEqual(PushComposer.clean("x\u{202e}y\u{2066}z"), "xyz")
        XCTAssertEqual(PushComposer.clean("  one\n\ttwo  "), "one two")
    }

    func testCleanBoundsLength() {
        let long = String(repeating: "w", count: 1000)
        let cleaned = PushComposer.clean(long)
        XCTAssertEqual(cleaned.count, PushComposer.maxTextLength)
        XCTAssertTrue(cleaned.hasSuffix("\u{2026}"))
    }
}

final class PushDeepLinkTests: XCTestCase {
    func testRoundTripThroughUserInfo() {
        let link = PushDeepLink(host: hostID, session: "build", kind: "command.finished")
        XCTAssertNotNil(link)
        XCTAssertEqual(PushDeepLink(userInfo: link!.userInfo), link)
    }

    func testRefusesHostsThatAreNotKeyIDs() {
        XCTAssertNil(PushDeepLink(host: "", session: nil, kind: "k"))
        XCTAssertNil(PushDeepLink(host: hostID.uppercased(), session: nil, kind: "k"))
        XCTAssertNil(PushDeepLink(host: hostID + "0", session: nil, kind: "k"))
        XCTAssertNil(PushDeepLink(host: "g123456789abcdef0123456789abcdef", session: nil, kind: "k"))
    }

    func testBounds() {
        XCTAssertNil(PushDeepLink(host: hostID, session: String(repeating: "s", count: 257), kind: "k"))
        XCTAssertNil(PushDeepLink(host: hostID, session: nil, kind: String(repeating: "k", count: 129)))
    }

    func testEmptySessionIsNone() {
        XCTAssertEqual(PushDeepLink(host: hostID, session: "", kind: "k")?.target, .sessions(host: hostID))
    }

    func testForeignUserInfoIsIgnored() {
        XCTAssertNil(PushDeepLink(userInfo: apnsUserInfo(h: "AQID")))
        XCTAssertNil(PushDeepLink(userInfo: ["link": ["v": 2, "host": hostID, "kind": "k"]]))
        XCTAssertNil(PushDeepLink(userInfo: ["link": "text"]))
    }
}

final class DeliveryGateTests: XCTestCase {
    func testTimeoutFirstKeepsThePlaceholder() {
        var delivered: [String] = []
        let gate = DeliveryGate<String> { delivered.append($0) }
        XCTAssertTrue(gate.deliver("placeholder"))      // serviceExtensionTimeWillExpire
        XCTAssertFalse(gate.deliver("details"))         // the late result
        XCTAssertEqual(delivered, ["placeholder"])
        XCTAssertTrue(gate.isDelivered)
    }

    func testResultFirst() {
        var delivered: [String] = []
        let gate = DeliveryGate<String> { delivered.append($0) }
        XCTAssertFalse(gate.isDelivered)
        gate.deliver("details")
        gate.deliver("placeholder")
        XCTAssertEqual(delivered, ["details"])
    }

    func testConcurrentDeliveriesCallTheHandlerOnce() {
        let counter = NSLock()
        var calls = 0
        let gate = DeliveryGate<Int> { _ in counter.lock(); calls += 1; counter.unlock() }
        DispatchQueue.concurrentPerform(iterations: 64) { gate.deliver($0) }
        XCTAssertEqual(calls, 1)
    }
}

final class PushSharedSettingsTests: XCTestCase {
    func testInfoValues() {
        XCTAssertEqual(PushSharedSettings.resolvedInfoValue(" group.example "), "group.example")
        XCTAssertNil(PushSharedSettings.resolvedInfoValue("$(AppIdentifierPrefix)example"))
        XCTAssertNil(PushSharedSettings.resolvedInfoValue(""))
        XCTAssertNil(PushSharedSettings.resolvedInfoValue(nil))
        XCTAssertNil(PushSharedSettings.resolvedInfoValue(3))
    }

    func testLockScreenDetailsDefaultOff() {
        let suite = "push-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)
        defer { defaults?.removePersistentDomain(forName: suite) }
        XCTAssertFalse(PushSharedSettings.showDetails(defaults: defaults))
        XCTAssertFalse(PushSharedSettings.showDetails(defaults: nil))
        PushSharedSettings.setShowDetails(true, defaults: defaults)
        XCTAssertTrue(PushSharedSettings.showDetails(defaults: defaults))
    }
}
