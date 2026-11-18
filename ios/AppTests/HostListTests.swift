import XCTest
@testable import App

final class HostBadgesTests: XCTestCase {
    func testRouteBadge() {
        XCTAssertEqual(HostBadges.make(host: Fixtures.host(endpoints: ["a"], hosted: false), alert: nil, nowMs: 0).route, .direct)
        XCTAssertEqual(HostBadges.make(host: Fixtures.host(endpoints: [], hosted: true), alert: nil, nowMs: 0).route, .hosted)
        XCTAssertEqual(HostBadges.make(host: Fixtures.host(endpoints: ["a"], hosted: true), alert: nil, nowMs: 0).route, .both)
        XCTAssertNil(HostBadges.make(host: Fixtures.host(endpoints: [], hosted: false), alert: nil, nowMs: 0).route)
    }

    func testRoleText() {
        XCTAssertEqual(HostBadges.roleText(.readOnly), "View only")
        XCTAssertEqual(HostBadges.roleText(.readWrite), "Full access")
        XCTAssertEqual(HostBadges.roleText(.admin), "Admin")
    }

    func testNoWarningsForAHealthyHost() {
        let badges = HostBadges.make(host: Fixtures.host(hosted: true, ticketExpiresMs: 2_000, push: .on), alert: nil, nowMs: 1_000)
        XCTAssertEqual(badges.warnings, [])
    }

    func testKeyChangedFromSummaryOrAlert() {
        XCTAssertEqual(HostBadges.make(host: Fixtures.host(keyChanged: true), alert: nil, nowMs: 0).warnings, [.keyChanged])
        XCTAssertEqual(HostBadges.make(host: Fixtures.host(), alert: .keyChanged, nowMs: 0).warnings, [.keyChanged])
    }

    func testHostedExpiredOnlyForHostedHosts() {
        let expired = Fixtures.host(hosted: true, ticketExpiresMs: 500)
        XCTAssertEqual(HostBadges.make(host: expired, alert: nil, nowMs: 1_000).warnings, [.hostedExpired])
        XCTAssertEqual(HostBadges.make(host: Fixtures.host(hosted: true), alert: .ticketExpired, nowMs: 0).warnings, [.hostedExpired])
        let direct = Fixtures.host(hosted: false, ticketExpiresMs: 500)
        XCTAssertEqual(HostBadges.make(host: direct, alert: nil, nowMs: 1_000).warnings, [])
    }

    func testNotificationsNotSetUp() {
        let failed = Fixtures.host(push: .failed(reason: "the host uses another relay"))
        XCTAssertEqual(
            HostBadges.make(host: failed, alert: nil, nowMs: 0).warnings,
            [.notificationsNotSetUp(reason: "the host uses another relay")]
        )
        let alerted = Fixtures.host(push: .pending)
        XCTAssertEqual(
            HostBadges.make(host: alerted, alert: .pushFailed(reason: "x"), nowMs: 0).warnings,
            [.notificationsNotSetUp(reason: "x")]
        )
        let off = Fixtures.host(push: .off)
        XCTAssertEqual(HostBadges.make(host: off, alert: .pushFailed(reason: "x"), nowMs: 0).warnings, [])
    }

    func testRevokedAlert() {
        XCTAssertEqual(HostBadges.make(host: Fixtures.host(), alert: .revoked, nowMs: 0).warnings, [.revoked])
        XCTAssertEqual(HostBadges.Warning.revoked.text, "No longer paired")
    }

    func testRevokedMarkOutlivesALaterAlert() {
        // The app keeps revoked hosts apart: a later push failure must not hide the mark.
        let badges = HostBadges.make(host: Fixtures.host(push: .off), alert: .pushFailed(reason: "x"), nowMs: 0, revoked: true)
        XCTAssertEqual(badges.warnings, [.revoked])
    }
}

@MainActor
final class HostListModelTests: XCTestCase {
    func testReloadSortsByDisplayName() {
        let core = FakeHostsCore([
            Fixtures.host(id: "1", name: "zeta"),
            Fixtures.host(id: "2", name: "alpha"),
            Fixtures.host(id: "3", name: "mid", label: "Beta"),
        ])
        let model = HostListModel(core: core)
        model.reload()
        XCTAssertEqual(model.hosts.map(\.id), ["2", "3", "1"])
    }

    func testDisplayNamePrefersTheLabel() {
        XCTAssertEqual(HostListModel.displayName(Fixtures.host(name: "box", label: "Office")), "Office")
        XCTAssertEqual(HostListModel.displayName(Fixtures.host(name: "box", label: "  ")), "box")
        XCTAssertEqual(HostListModel.displayName(Fixtures.host(name: "box", label: nil)), "box")
    }

    func testRenameTrimsAndEmptyClears() {
        let host = Fixtures.host(id: "1")
        let core = FakeHostsCore([host])
        let model = HostListModel(core: core)
        model.rename(host, to: "  Office  ")
        model.rename(host, to: "   ")
        XCTAssertEqual(core.labels.map(\.1), ["Office", nil])
        XCTAssertNil(model.errorMessage)
    }

    func testRenameIsCapped() {
        let host = Fixtures.host(id: "1")
        let core = FakeHostsCore([host])
        let model = HostListModel(core: core)
        model.rename(host, to: String(repeating: "x", count: 200))
        XCTAssertEqual(core.labels.first?.1?.count, HostListModel.maxLabelLength)
    }

    func testRouteChangeSkipsTheCurrentPreference() {
        let host = Fixtures.host(id: "1", routePref: .auto)
        let core = FakeHostsCore([host])
        let model = HostListModel(core: core)
        model.setRoute(host, .auto)
        model.setRoute(host, .hostedOnly)
        XCTAssertEqual(core.routes.map(\.1), [.hostedOnly])
    }

    func testNotificationsToggle() {
        let host = Fixtures.host(id: "1")
        let core = FakeHostsCore([host])
        let model = HostListModel(core: core)
        model.setNotifications(host, on: true)
        XCTAssertEqual(core.pushes.first?.0, "1")
        XCTAssertEqual(core.pushes.first?.1, true)
    }

    func testFailureBecomesAPlainSentence() {
        let host = Fixtures.host(id: "1")
        let core = FakeHostsCore([host])
        core.failure = .NotImplemented
        let model = HostListModel(core: core)
        model.setNotifications(host, on: true)
        XCTAssertEqual(model.errorMessage, "This is not available yet.")
    }

    func testForgetTellsTheHostWhenAsked() async {
        let host = Fixtures.host(id: "1")
        let core = FakeHostsCore([host])
        let model = HostListModel(core: core)
        model.reload()
        await model.forget(host, tellHost: true)
        XCTAssertEqual(core.forgotten.first?.0, "1")
        XCTAssertEqual(core.forgotten.first?.1, true)
        XCTAssertTrue(model.hosts.isEmpty)
        XCTAssertFalse(model.busy)
    }

    func testWithoutCoreTheListIsEmptyAndNothingCrashes() async {
        let model = HostListModel(core: nil)
        model.reload()
        model.rename(Fixtures.host(), to: "x")
        await model.forget(Fixtures.host(), tellHost: true)
        XCTAssertTrue(model.hosts.isEmpty)
        XCTAssertFalse(model.hasCore)
    }
}

@MainActor
final class RevokedHostsTests: XCTestCase {
    func testRevokedMarkOutlivesLaterAlertsAndClearsOnPairing() {
        let app = AppModel(router: AppRouter())
        app.hostAlert(host: "h", alert: .revoked)
        app.hostAlert(host: "h", alert: .pushFailed(reason: "x"))
        XCTAssertTrue(app.revokedHosts.contains("h"))
        app.pairedAgain(host: "h")
        XCTAssertFalse(app.revokedHosts.contains("h"))
        XCTAssertNil(app.hostAlerts["h"])
    }

    func testRemovingTheHostDropsItsMark() {
        let app = AppModel(router: AppRouter())
        app.hostAlert(host: "h", alert: .revoked)
        app.clearAlerts(host: "h")
        XCTAssertTrue(app.revokedHosts.isEmpty)
    }
}
