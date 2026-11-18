import XCTest
@testable import App

@MainActor
final class SessionListModelTests: XCTestCase {
    func testLoadsAndOrdersSessions() async {
        let core = FakeSessionsCore(host: Fixtures.host(id: "h"), result: .success([
            Fixtures.session(id: "1", name: "old", createdMs: 1, lastAttachedMs: 10),
            Fixtures.session(id: "2", name: "never", createdMs: 50, lastAttachedMs: nil),
            Fixtures.session(id: "3", name: "recent", createdMs: 2, lastAttachedMs: 99),
        ]))
        let model = SessionListModel(hostID: "h", core: core)
        await model.load()
        XCTAssertEqual(model.sessions.map(\.id), ["3", "1", "2"])
        XCTAssertNil(model.errorMessage)
        XCTAssertTrue(model.loadedOnce)
        XCTAssertFalse(model.loading)
    }

    func testKeyChangedHostIsNeverContacted() async {
        let core = FakeSessionsCore(host: Fixtures.host(id: "h", keyChanged: true), result: .success([Fixtures.session()]))
        let model = SessionListModel(hostID: "h", core: core)
        await model.load()
        XCTAssertEqual(core.calls, 0)
        XCTAssertTrue(model.keyChanged)
        XCTAssertFalse(model.canCreate)
        XCTAssertTrue(model.sessions.isEmpty)
    }

    func testKeyChangedErrorSwitchesToTheNotice() async {
        let core = FakeSessionsCore(host: Fixtures.host(id: "h"), result: .failure(.KeyChanged(host: "h")))
        core.markKeyChangedOnFailure = true
        let model = SessionListModel(hostID: "h", core: core)
        await model.load()
        XCTAssertTrue(model.keyChanged)
        XCTAssertNil(model.errorMessage)
    }

    func testFailureIsShownInline() async {
        let core = FakeSessionsCore(host: Fixtures.host(id: "h"), result: .failure(.Unreachable(message: "The host could not be reached over the direct route.")))
        let model = SessionListModel(hostID: "h", core: core)
        await model.load()
        XCTAssertEqual(model.errorMessage, "The host could not be reached over the direct route.")
        core.result = .success([Fixtures.session()])
        await model.load()
        XCTAssertNil(model.errorMessage)
        XCTAssertEqual(model.sessions.count, 1)
    }

    func testStubCoreIsUsable() async {
        let core = FakeSessionsCore(host: Fixtures.host(id: "h"), result: .failure(.NotImplemented))
        let model = SessionListModel(hostID: "h", core: core)
        await model.load()
        XCTAssertEqual(model.errorMessage, "This is not available yet.")
    }

    func testNewSessionOnlyForWritingRoles() {
        XCTAssertFalse(SessionListModel(hostID: "h", core: FakeSessionsCore(host: Fixtures.host(role: .readOnly), result: .success([]))).canCreate)
        XCTAssertTrue(SessionListModel(hostID: "h", core: FakeSessionsCore(host: Fixtures.host(role: .readWrite), result: .success([]))).canCreate)
        XCTAssertTrue(SessionListModel(hostID: "h", core: FakeSessionsCore(host: Fixtures.host(role: .admin), result: .success([]))).canCreate)
    }

    func testMissingHost() {
        let model = SessionListModel(hostID: "h", core: FakeSessionsCore(host: nil, result: .success([])))
        XCTAssertTrue(model.hostMissing)
        XCTAssertEqual(model.title, "Sessions")
    }

    func testNewSessionName() {
        XCTAssertNil(SessionListModel.newSessionName("   "))
        XCTAssertEqual(SessionListModel.newSessionName("  build \n"), "build")
        XCTAssertEqual(SessionListModel.newSessionName("a\u{7}b"), "ab")
        XCTAssertEqual(SessionListModel.newSessionName(String(repeating: "n", count: 100))?.count, SessionListModel.maxNameLength)
    }

    func testDetailLine() {
        XCTAssertEqual(SessionListModel.detail(Fixtures.session(tabs: 1, panes: 1, clients: 0)), "1 tab · 1 pane · 80×24")
        XCTAssertEqual(SessionListModel.detail(Fixtures.session(tabs: 2, panes: 3, clients: 2)), "2 tabs · 3 panes · 80×24 · 2 clients attached")
    }
}
