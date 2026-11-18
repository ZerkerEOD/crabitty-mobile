import XCTest
@testable import App

@MainActor
final class SettingsModelTests: XCTestCase {
    func testChangesAreSaved() {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        model.update { $0.clipboardClear = false }
        XCTAssertFalse(core.stored.clipboardClear)
        XCTAssertFalse(model.settings.clipboardClear)
    }

    func testRefusedChangeRollsBack() {
        let core = FakeSettingsCore()
        core.refuseUpdate = .storage("The settings file is damaged.")
        let model = SettingsModel(core: core)
        model.update { $0.secureScreen = false }
        XCTAssertTrue(model.settings.secureScreen)
        XCTAssertEqual(model.errorMessage, "The settings file is damaged.")
    }

    func testReadNewOutputIsTheCoresSetting() {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        XCTAssertFalse(model.settings.readNewOutput, "off by default (14.4)")
        model.update { $0.readNewOutput = true }
        XCTAssertTrue(core.stored.readNewOutput)
        XCTAssertTrue(model.settings.readNewOutput)
    }

    func testFontSizeIsClamped() {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        model.setFontSize(80)
        XCTAssertEqual(core.stored.fontSize, 32)
        model.setFontSize(2)
        XCTAssertEqual(core.stored.fontSize, 6)
    }

    func testDeviceNameIsSanitised() {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        model.setDeviceName("  My\u{0}Phone  ")
        XCTAssertEqual(core.stored.deviceName, "MyPhone")
    }

    func testRelayURLGoesToTheCoreAndIsShownRedacted() async {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        let saved = await model.saveRelayURL("  https://secret@relay.example/path  ")
        XCTAssertTrue(saved)
        XCTAssertEqual(core.relayCalls, ["https://secret@relay.example/path"])
        XCTAssertEqual(model.settings.relayUrlRedacted, "https://••••@relay.example")
        await model.removeRelayURL()
        XCTAssertEqual(core.relayCalls.last, .some(nil))
        XCTAssertNil(model.settings.relayUrlRedacted)
    }

    func testEmptyRelayURLIsNotSent() async {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        let saved = await model.saveRelayURL("   ")
        XCTAssertFalse(saved)
        XCTAssertTrue(core.relayCalls.isEmpty)
    }

    func testRefusedRelayURLShowsTheCoreSentence() async {
        let core = FakeSettingsCore()
        core.relayFailure = .invalid("The relay URL must start with https://.")
        let model = SettingsModel(core: core)
        let saved = await model.saveRelayURL("http://relay")
        XCTAssertFalse(saved)
        XCTAssertEqual(model.errorMessage, "The relay URL must start with https://.")
    }

    func testNotificationsSwitchGoesToPush() async {
        let core = FakeSettingsCore()
        let push = FakePushControl()
        let model = SettingsModel(core: core, push: push)
        await model.setPushEnabled(true)
        await model.setPushEnabled(false)
        XCTAssertEqual(push.enabledCalls, [true, false])
    }

    func testLockscreenDetailsAreMirroredForTheExtension() {
        let core = FakeSettingsCore()
        let push = FakePushControl()
        let model = SettingsModel(core: core, push: push)
        model.setLockscreenDetails(true)
        XCTAssertTrue(core.stored.lockscreenDetails)
        XCTAssertEqual(push.detailsCalls, [true])
    }

    func testAppLockOffAppliesAtOnce() async {
        let core = FakeSettingsCore()
        core.stored.appLock = true
        let lock = AppLock(policy: AppLockPolicy(enabled: true, afterSeconds: 0))
        let model = SettingsModel(core: core, lock: lock)
        await model.setAppLock(false)
        XCTAssertFalse(core.stored.appLock)
        XCTAssertFalse(lock.locked, "turning the lock off unlocks")
    }

    func testFingerprintOnlyOnRequest() {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        model.reload()
        XCTAssertEqual(core.fingerprintCalls, 0, "showing settings must not create the device key")
        model.revealFingerprint()
        XCTAssertEqual(core.fingerprintCalls, 1)
        XCTAssertEqual(model.fingerprint, "SHA256:BBBBBBBBBBBBBBBBBBBBBB")
        XCTAssertEqual(model.hardware, .secureEnclave)
    }

    func testSyncJoinAndLeave() async {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        let joined = await model.joinSync(" sync-join-uri ")
        XCTAssertTrue(joined)
        XCTAssertEqual(core.joinCalls, ["sync-join-uri"])
        XCTAssertEqual(model.syncInfo?.joined, true)
        model.leaveSync()
        XCTAssertEqual(model.syncInfo?.joined, false)
    }

    func testForgetEverything() async {
        let core = FakeSettingsCore()
        let model = SettingsModel(core: core)
        model.revealFingerprint()
        let done = await model.forgetEverything()
        XCTAssertTrue(done)
        XCTAssertTrue(core.forgotEverything)
        XCTAssertNil(model.fingerprint)
    }

    func testWithoutCoreThePlaceholderShows() async {
        let model = SettingsModel(core: nil)
        XCTAssertEqual(model.settings, SettingsModel.placeholder)
        model.update { $0.appLock = true }
        XCTAssertFalse(model.settings.appLock)
        let saved = await model.saveRelayURL("https://relay.example")
        XCTAssertFalse(saved)
    }

    func testPlaceholderDefaultsFollowTheSpec() {
        let p = SettingsModel.placeholder
        XCTAssertTrue(p.secureScreen)
        XCTAssertFalse(p.appLock)
        XCTAssertFalse(p.lockscreenDetails)
        XCTAssertTrue(p.clipboardClear)
        XCTAssertEqual(p.osc52, .ask)
    }

    func testKeyStorageClaimsNothingBeforeAKeyExists() {
        var exists = false
        let model = SettingsModel(core: FakeSettingsCore(), keyExists: { exists })
        model.reload()
        XCTAssertEqual(model.hasDeviceKey, false)
        XCTAssertEqual(SettingsText.keyStorageText(.secureEnclave, hasKey: model.hasDeviceKey), "No key yet")
        exists = true
        model.revealFingerprint()
        XCTAssertEqual(SettingsText.keyStorageText(.secureEnclave, hasKey: model.hasDeviceKey), "Stored in the Secure Enclave")
        XCTAssertNil(SettingsText.keyStorageText(.software, hasKey: nil))
    }
}

/// Records the settings screen's calls into push.
@MainActor
private final class FakePushControl: PushControl {
    private(set) var enabledCalls: [Bool] = []
    private(set) var detailsCalls: [Bool] = []
    func setEnabled(_ on: Bool) async { enabledCalls.append(on) }
    func setLockscreenDetails(_ on: Bool) { detailsCalls.append(on) }
}

final class SettingsTextTests: XCTestCase {
    func testDeviceNameIsAtMost64Bytes() {
        let long = String(repeating: "é", count: 40) // 2 bytes each
        let name = SettingsText.sanitizedDeviceName(long)
        XCTAssertLessThanOrEqual(name.utf8.count, 64)
        XCTAssertEqual(name.count, 32)
    }

    func testDeviceNameKeepsWholeCharacters() {
        let name = SettingsText.sanitizedDeviceName(String(repeating: "a", count: 63) + "😀")
        XCTAssertEqual(name, String(repeating: "a", count: 63))
    }

    func testLockTimeouts() {
        XCTAssertEqual(SettingsText.lockTimeouts, [0, 60, 300, 900])
        XCTAssertEqual(SettingsText.lockTimeoutText(0), "Immediately")
        XCTAssertEqual(SettingsText.lockTimeoutText(60), "After 1 minute")
        XCTAssertEqual(SettingsText.lockTimeoutText(900), "After 15 minutes")
    }

    func testSyncStatus() {
        XCTAssertEqual(SettingsText.syncStatusText(Fixtures.syncInfo()), "Not joined")
        XCTAssertEqual(SettingsText.syncStatusText(Fixtures.syncInfo(joined: true, themes: 1)), "Joined · 1 theme · not synced yet")
        XCTAssertEqual(SettingsText.syncStatusText(Fixtures.syncInfo(joined: true, error: "The sync service could not be reached.")),
                       "The sync service could not be reached.")
    }

    func testEnteredURL() {
        XCTAssertNil(SettingsText.enteredURL("  \n"))
        XCTAssertEqual(SettingsText.enteredURL(" https://r.example "), "https://r.example")
    }

    func testHardwareText() {
        XCTAssertEqual(SettingsText.hardwareText(.secureEnclave), "Stored in the Secure Enclave")
        XCTAssertEqual(SettingsText.hardwareText(.software), "Stored in software, not in secure hardware")
    }
}

final class KeyRowEditorTests: XCTestCase {
    func testDefaultRowMatchesTheSpec() {
        let row = KeyRowEditorModel.defaultRow
        XCTAssertEqual(row.first, .esc)
        XCTAssertEqual(row.last, .hideKeyboard)
        XCTAssertTrue(row.contains(.functionPage))
        XCTAssertTrue(row.contains(.text(text: "|")))
        XCTAssertEqual(row.count, 19)
    }

    func testFixedKeysAppearOnce() {
        var editor = KeyRowEditorModel(items: [.esc])
        editor.add(.esc)
        editor.add(.tab)
        XCTAssertEqual(editor.items, [.esc, .tab])
        XCTAssertFalse(editor.addableKeys.contains(.esc))
    }

    func testTextKeys() {
        var editor = KeyRowEditorModel(items: [])
        XCTAssertTrue(editor.addText(" ls "))
        XCTAssertFalse(editor.addText(""))
        XCTAssertFalse(editor.addText("much too long"))
        XCTAssertFalse(editor.addText("a\u{1b}"))
        XCTAssertEqual(editor.items, [.text(text: "ls")])
    }

    func testMoveAndRemove() {
        var editor = KeyRowEditorModel(items: [.esc, .tab, .ctrl, .alt])
        editor.move(fromOffsets: IndexSet(integer: 0), toOffset: 3)
        XCTAssertEqual(editor.items, [.tab, .ctrl, .esc, .alt])
        editor.move(fromOffsets: IndexSet(integer: 3), toOffset: 0)
        XCTAssertEqual(editor.items, [.alt, .tab, .ctrl, .esc])
        editor.remove(atOffsets: IndexSet([0, 2]))
        XCTAssertEqual(editor.items, [.tab, .esc])
        editor.restoreDefault()
        XCTAssertEqual(editor.items, KeyRowEditorModel.defaultRow)
    }

    func testSpokenNames() {
        XCTAssertEqual(KeyRowItem.ctrl.editorName, "Control")
        XCTAssertEqual(KeyRowItem.esc.editorName, "Escape")
    }
}
