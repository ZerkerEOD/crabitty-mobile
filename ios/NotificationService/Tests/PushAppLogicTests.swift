import XCTest

// The pure app-side push logic (App/Platform/Push/PushToken.swift, PushDestination.swift),
// compiled into the PushTests target (written, unrun: no Mac, O2).

private let hostID = "fedcba9876543210fedcba9876543210"

final class PushTokenTests: XCTestCase {
    func testLowerCaseHex() {
        XCTAssertEqual(PushToken.hex(Data([0x00, 0x0f, 0xa0, 0xff, 0x7b])), "000fa0ff7b")
    }

    func testEmpty() {
        XCTAssertEqual(PushToken.hex(Data()), "")
    }

    func testTypicalLength() {
        let token = Data((0..<32).map { UInt8($0 * 7 & 0xff) })
        let hex = PushToken.hex(token)
        XCTAssertEqual(hex.count, 64)
        XCTAssertEqual(hex, hex.lowercased())
    }
}

final class PushLinkResolverTests: XCTestCase {
    private func link(session: String?, kind: String = "command.finished") -> PushDeepLink {
        PushDeepLink(host: hostID, session: session, kind: kind)!
    }

    func testNamedSessionOpensTheTerminal() async {
        let destination = await PushLinkResolver.destination(for: link(session: "build")) { host in
            XCTAssertEqual(host, hostID)
            return [PushSessionRef(id: "aa", name: "other"), PushSessionRef(id: "bb", name: "build")]
        }
        XCTAssertEqual(destination, .terminal(host: hostID, session: "bb"))
    }

    func testGoneSessionOpensTheList() async {
        let destination = await PushLinkResolver.destination(for: link(session: "build")) { _ in
            [PushSessionRef(id: "aa", name: "other")]
        }
        XCTAssertEqual(destination, .sessions(host: hostID))
    }

    func testLookupFailureOpensTheList() async {
        struct Failure: Error {}
        let destination = await PushLinkResolver.destination(for: link(session: "build")) { _ in throw Failure() }
        XCTAssertEqual(destination, .sessions(host: hostID))
    }

    func testNoSessionOpensTheListWithoutLookup() async {
        let destination = await PushLinkResolver.destination(for: link(session: nil)) { _ in
            XCTFail("no lookup expected")
            return []
        }
        XCTAssertEqual(destination, .sessions(host: hostID))
    }

    func testAgentKindsOpenAgents() async {
        let destination = await PushLinkResolver.destination(
            for: link(session: "agent:7f3a", kind: "plugin:agents/waiting")
        ) { _ in
            XCTFail("no lookup expected")
            return []
        }
        XCTAssertEqual(destination, .agents(host: hostID))
    }
}
