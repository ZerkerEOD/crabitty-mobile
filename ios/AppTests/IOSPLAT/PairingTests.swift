import XCTest
@testable import App

/// The pairing flow's model and texts (IOSPLAT; unrun: O2). The core is a fake that records
/// every call, so the tests can prove what was sent when.
@MainActor
final class PairingTests: XCTestCase {
    final class FakeCore: PairingCore {
        enum Call: Equatable {
            case pair(String)
            case check(String, String)
            case confirmed(String, String, String)
            case syncJoin(String)
        }
        var calls: [Call] = []
        var pairResult: Result<HostSummary, CoreError> = .success(PairingTests.host)
        var checkResult: Result<FingerprintCheck, CoreError> = .success(
            FingerprintCheck(keyId: String(repeating: "a", count: 32),
                             fingerprint: "SHA256:abcdefghijklmnopqrstuv", endpoint: "10.0.0.2:7443"))

        func pair(uri: String) async throws -> HostSummary {
            calls.append(.pair(uri))
            return try pairResult.get()
        }
        func pairCheck(endpoint: String, shortCode: String) async throws -> FingerprintCheck {
            calls.append(.check(endpoint, shortCode))
            return try checkResult.get()
        }
        func pairConfirmed(endpoint: String, shortCode: String, keyId: String) async throws -> HostSummary {
            calls.append(.confirmed(endpoint, shortCode, keyId))
            return try pairResult.get()
        }
        func syncJoin(uri: String) async throws -> SyncInfo {
            calls.append(.syncJoin(uri))
            return SyncInfo(joined: true, lastRoundMs: nil, themes: 0, error: nil)
        }
    }

    nonisolated static let host = HostSummary(
        id: String(repeating: "a", count: 32), name: "desk", label: nil,
        fingerprint: "SHA256:abcdefghijklmnopqrstuv", role: .readWrite, endpoints: ["10.0.0.2:7443"],
        hosted: false, routePref: .auto, ticketExpiresMs: nil, keyChanged: false, rotating: false,
        push: .off, lastConnectedMs: nil)

    static func preview(_ kind: PairInputKind, expires: UInt64? = 10_000) -> PairPreview {
        PairPreview(kind: kind, daemonName: "desk", fingerprint: "SHA256:abcdefghijklmnopqrstuv",
                    role: .readWrite, expiresMs: expires, direct: ["10.0.0.2:7443"], hosted: true,
                    joinsSync: false)
    }

    private let code33 = "ABCDE-FGHJK-MNPQR-STVWX-YZ012-34567-89A"

    private func model(_ core: FakeCore, kind: PairInputKind = .invitation,
                       expires: UInt64? = 10_000, now: UInt64 = 1_000) -> PairingModel {
        PairingModel(core: core, parse: { _ in Self.preview(kind, expires: expires) }, nowMs: { now })
    }

    // MARK: URI form

    func testScannedInvitationShowsPreviewAndSendsNothing() {
        let core = FakeCore()
        let m = model(core)
        m.submit(text: "  pair-uri  ")
        guard case .preview(_, let uri) = m.step else { return XCTFail("\(m.step)") }
        XCTAssertEqual(uri, "pair-uri")
        XCTAssertTrue(core.calls.isEmpty, "the preview is offline")
    }

    func testPairSendsTheURIOnlyOnConfirm() async {
        let core = FakeCore()
        let m = model(core)
        m.submit(text: "pair-uri")
        m.confirmPreview()
        await m.settle()
        XCTAssertEqual(core.calls, [.pair("pair-uri")])
        XCTAssertEqual(m.step, .paired(Self.host))
    }

    func testExpiredInvitationIsNotSent() {
        let core = FakeCore()
        let m = model(core, expires: 500, now: 1_000)
        m.submit(text: "pair-uri")
        m.confirmPreview()
        XCTAssertTrue(core.calls.isEmpty)
        guard case .failed = m.step else { return XCTFail("\(m.step)") }
    }

    func testUnknownTextIsNotAPairingCode() {
        let m = model(FakeCore(), kind: .unknown)
        m.submit(text: "hello")
        XCTAssertEqual(m.step, .notPairing)
        m.backToEntry()
        XCTAssertEqual(m.step, .entry)
    }

    func testSyncJoinURI() async {
        let core = FakeCore()
        let m = model(core, kind: .syncJoin)
        m.submit(text: "join-uri")
        XCTAssertEqual(m.step, .syncJoin(uri: "join-uri"))
        m.confirmSyncJoin()
        await m.settle()
        XCTAssertEqual(core.calls, [.syncJoin("join-uri")])
        guard case .syncJoined = m.step else { return XCTFail("\(m.step)") }
    }

    func testCoreErrorBecomesASentence() async {
        let core = FakeCore()
        core.pairResult = .failure(.expired("the invitation has expired"))
        let m = model(core)
        m.submit(text: "pair-uri")
        m.confirmPreview()
        await m.settle()
        XCTAssertEqual(m.step, .failed("The invitation has expired."))
    }

    // MARK: Short form: the fingerprint comparison comes before anything is sent

    func testCheckThenSameSendsProofToTheComparedKey() async {
        let core = FakeCore()
        let m = model(core)
        m.address = " 10.0.0.2:7443 "
        m.code = code33.lowercased()
        XCTAssertTrue(m.canCheck)
        m.checkShortCode()
        await m.settle()
        XCTAssertEqual(core.calls, [.check("10.0.0.2:7443", code33)])
        guard case .compare(let attempt) = m.step else { return XCTFail("\(m.step)") }
        XCTAssertEqual(attempt.check.fingerprint, "SHA256:abcdefghijklmnopqrstuv")

        // Editing the fields after the check changes nothing that is sent.
        m.address = "evil.example:1"
        m.code = "OTHER"
        m.fingerprintsMatch()
        await m.settle()
        XCTAssertEqual(core.calls, [
            .check("10.0.0.2:7443", code33),
            .confirmed("10.0.0.2:7443", code33, String(repeating: "a", count: 32)),
        ])
        XCTAssertEqual(m.step, .paired(Self.host))
        XCTAssertEqual(m.code, "", "the code is cleared after pairing")
    }

    func testDifferentSendsNothingAndClearsTheCode() async {
        let core = FakeCore()
        let m = model(core)
        m.address = "10.0.0.2:7443"
        m.code = code33
        m.checkShortCode()
        await m.settle()
        m.fingerprintsDiffer()
        XCTAssertEqual(m.step, .mismatch)
        XCTAssertEqual(core.calls, [.check("10.0.0.2:7443", code33)], "no proof after a mismatch")
        XCTAssertEqual(m.code, "")
        m.fingerprintsMatch()  // a stale tap after the mismatch
        await m.settle()
        XCTAssertEqual(core.calls.count, 1)
    }

    func testConfirmIsUnreachableWithoutACheck() async {
        let core = FakeCore()
        let m = model(core)
        m.address = "10.0.0.2:7443"
        m.code = code33
        m.fingerprintsMatch()
        await m.settle()
        XCTAssertTrue(core.calls.isEmpty)
        XCTAssertEqual(m.step, .entry)
    }

    func testCheckNeedsAFullCode() {
        let core = FakeCore()
        let m = model(core)
        m.address = "10.0.0.2:7443"
        m.code = "ABCDE"
        XCTAssertFalse(m.canCheck)
        m.checkShortCode()
        XCTAssertTrue(core.calls.isEmpty)
    }

    func testCheckFailureKeepsTheFieldsForAFix() async {
        let core = FakeCore()
        core.checkResult = .failure(.unreachable("host unreachable"))
        let m = model(core)
        m.address = "10.0.0.9:7443"
        m.code = code33
        m.checkShortCode()
        await m.settle()
        XCTAssertEqual(m.step, .failed("Host unreachable."))
        m.backToEntry()
        XCTAssertEqual(m.code, code33)
        XCTAssertEqual(m.address, "10.0.0.9:7443")
    }

    func testResetClearsEverything() {
        let m = model(FakeCore())
        m.address = "a"
        m.code = "b"
        m.pasted = "c"
        m.reset()
        XCTAssertEqual([m.address, m.code, m.pasted], ["", "", ""])
        XCTAssertEqual(m.step, .entry)
    }

    func testEntryFromRoute() {
        XCTAssertEqual(PairEntry(route: .pairScan), .scan)
        XCTAssertEqual(PairEntry(route: .pairPaste), .paste)
        XCTAssertEqual(PairEntry(route: .pairShortCode), .shortCode)
        XCTAssertNil(PairEntry(route: .hosts))
    }

    // MARK: Texts

    func testCodeRules() {
        XCTAssertEqual(PairText.normalizedCode(" abcde -\nfghjk "), "ABCDE-FGHJK")
        XCTAssertEqual(PairText.symbolCount(code33), 33)
        XCTAssertEqual(PairText.symbolCount(code33.replacingOccurrences(of: "-", with: "")), 33)
        XCTAssertTrue(PairText.canCheck(address: "host.example:7443", code: code33))
        XCTAssertFalse(PairText.canCheck(address: "", code: code33))
        XCTAssertFalse(PairText.canCheck(address: "a b", code: code33))
        XCTAssertFalse(PairText.canCheck(address: "host", code: code33 + "X"))
    }

    func testErrorSentences() {
        XCTAssertEqual(PairText.message(for: CoreError.refused("the host refused the pairing")),
                       "The host refused the pairing.")
        XCTAssertEqual(PairText.message(for: CoreError.exists("")),
                       "This host is already paired with another key: forget it first.")
        XCTAssertEqual(PairText.message(for: CoreError.NotImplemented),
                       "Pairing is not available in this build yet.")
        XCTAssertFalse(PairText.message(for: CoreError.internalFailure("panic at x.rs:1")).contains("x.rs"),
                       "internal details are not shown")
        XCTAssertEqual(PairText.message(for: PlatformError.Cancelled), "Cancelled.")
        struct Other: Error {}
        XCTAssertEqual(PairText.message(for: Other()), "Something went wrong. Try again.")
    }

    func testPreviewTexts() {
        XCTAssertEqual(PairText.roleName(.readOnly), "View only")
        XCTAssertEqual(PairText.roleName(.admin), "Admin")
        XCTAssertEqual(PairText.routes(direct: ["a", "b"], hosted: true), "Direct (2 addresses) and hosted")
        XCTAssertEqual(PairText.routes(direct: ["a"], hosted: false), "Direct (1 address)")
        XCTAssertEqual(PairText.routes(direct: [], hosted: true), "Hosted")
        XCTAssertEqual(PairText.expiry(expiresMs: 245_000, nowMs: 0), "Expires in 4 min 05 s")
        XCTAssertEqual(PairText.expiry(expiresMs: 12_000, nowMs: 0), "Expires in 12 s")
        XCTAssertEqual(PairText.expiry(expiresMs: 1, nowMs: 1), "Expired")
        XCTAssertTrue(PairText.isExpired(expiresMs: 5, nowMs: 5))
        XCTAssertFalse(PairText.isExpired(expiresMs: nil, nowMs: 5))
        XCTAssertEqual(PairText.fingerprintGroups("SHA256:abcdefghij"), "SHA256: abcd efgh ij")
    }
}
