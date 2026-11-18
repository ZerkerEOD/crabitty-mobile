import Foundation

/// The settings screen's state (mobile.md 5.8) over `SettingsCore`. Every change is saved at
/// once with `updateSettings`; a refused change is rolled back to the core's value and the
/// reason shown. The relay URL is never kept after it was handed to the core, and never logged.
@MainActor
final class SettingsModel: ObservableObject {
    @Published private(set) var settings: Settings
    @Published private(set) var themes: [ThemeInfo] = []
    @Published private(set) var syncInfo: SyncInfo?
    @Published private(set) var fingerprint: String?
    @Published private(set) var hardware: HardwareLevel?
    /// Whether the device key exists (it is made at the first pairing, 6.1); nil when the
    /// screen cannot tell. Before it exists, "Key storage" claims no hardware.
    @Published private(set) var hasDeviceKey: Bool?
    @Published private(set) var busy = false
    @Published var errorMessage: String?
    /// A short confirmation ("Saved", "Synced"), cleared by the screen.
    @Published var notice: String?

    private let core: SettingsCore?
    /// Push (IOSPUSH's `PushCoordinator` in the app): the notifications switch and the
    /// lock-screen mirror read by the extension.
    private let push: PushControl?
    /// The app lock (IOSPLAT's `AppLock`, owned by `AppModel`).
    private let lock: AppLock?
    /// Asks the keychain whether the device key exists, without making it (IOSPLAT's
    /// `DeviceKeySigner.hasKey`).
    private let keyExists: (() -> Bool)?

    init(core: SettingsCore?, push: PushControl? = nil, lock: AppLock? = nil, keyExists: (() -> Bool)? = nil) {
        self.core = core
        self.push = push
        self.lock = lock
        self.keyExists = keyExists
        self.settings = core?.settings() ?? Self.placeholder
    }

    var hasCore: Bool { core != nil }

    /// Shown (disabled) while the core is not available.
    nonisolated static let placeholder = Settings(
        relayUrlRedacted: nil,
        syncUrlRedacted: nil,
        theme: "",
        fontSize: 14,
        cursorBlock: true,
        keyRow: KeyRowEditorModel.defaultRow,
        secureScreen: true,
        appLock: false,
        appLockAfterS: 0,
        lockscreenDetails: false,
        clipboardClear: true,
        osc52: .ask,
        pushEnabled: false,
        deviceName: "",
        readNewOutput: false
    )

    func reload() {
        guard let core else { return }
        settings = core.settings()
        themes = core.themes()
        syncInfo = core.syncInfo()
        hardware = core.deviceHardware()
        hasDeviceKey = keyExists?()
    }

    /// Applies one change and saves it.
    func update(_ change: (inout Settings) -> Void) {
        guard let core else { return }
        var next = settings
        change(&next)
        guard next != settings else { return }
        do {
            try core.updateSettings(settings: next)
            settings = core.settings()
        } catch {
            errorMessage = UserMessage.text(for: error)
            settings = core.settings()
        }
    }

    // MARK: appearance and privacy

    func setFontSize(_ size: Float) {
        update { $0.fontSize = SettingsText.clampedFontSize(size) }
    }

    func setDeviceName(_ text: String) {
        let name = SettingsText.sanitizedDeviceName(text)
        update { $0.deviceName = name }
    }

    func setKeyRow(_ items: [KeyRowItem]) {
        update { $0.keyRow = items }
    }

    // MARK: privacy

    /// The lock-screen details switch (5.8): saved, then mirrored for the extension at once.
    func setLockscreenDetails(_ on: Bool) {
        update { $0.lockscreenDetails = on }
        push?.setLockscreenDetails(settings.lockscreenDetails)
    }

    /// The app lock switch (5.8). Turning it on first proves the owner can unlock (Face ID,
    /// Touch ID or the passcode), so nobody locks themselves out; turning it off is immediate.
    func setAppLock(_ on: Bool) async {
        if on, let lock {
            let (ok, why) = await lock.confirmEnable()
            guard ok else {
                if let why { errorMessage = why }
                return
            }
        }
        update { $0.appLock = on }
        applyLockPolicy()
    }

    func setAppLockAfter(_ seconds: UInt32) {
        update { $0.appLockAfterS = seconds }
        applyLockPolicy()
    }

    private func applyLockPolicy() {
        lock?.update(policy: AppLockPolicy(enabled: settings.appLock, afterSeconds: settings.appLockAfterS))
    }

    // MARK: notifications

    /// The notifications switch (5.8, 8.2), handled by push alone: `setEnabled` asks for
    /// permission, saves `push_enabled` and registers with APNs when turned on, and saves it
    /// and unregisters everywhere when turned off (8.2 item 5). The status sentence is push's
    /// (`PushCoordinator.status`, shown by the screen).
    func setPushEnabled(_ on: Bool) async {
        guard core != nil, let push else { return }
        await push.setEnabled(on)
        reload()
    }

    // MARK: relay URL (5.8; section 16: "Relay URL" and nothing else)

    /// Saves the relay URL; true when the core accepted it (the field is then cleared).
    @discardableResult
    func saveRelayURL(_ text: String) async -> Bool {
        guard let core, let url = SettingsText.enteredURL(text) else { return false }
        return await run(notice: "Relay URL saved") {
            try await core.setRelayUrl(url: url)
        }
    }

    func removeRelayURL() async {
        guard let core else { return }
        await run(notice: "Relay URL removed") {
            try await core.setRelayUrl(url: nil)
        }
    }

    // MARK: theme sync (section 10)

    @discardableResult
    func joinSync(_ text: String) async -> Bool {
        guard let core, let uri = SettingsText.enteredURL(text) else { return false }
        return await run(notice: "Joined theme sync") {
            let info = try await core.syncJoin(uri: uri)
            self.syncInfo = info
        }
    }

    func syncNow() async {
        guard let core else { return }
        await run(notice: nil) {
            let info = try await core.syncNow()
            self.syncInfo = info
        }
    }

    func leaveSync() {
        guard let core else { return }
        do {
            try core.syncLeave()
            notice = "Left theme sync"
        } catch {
            errorMessage = UserMessage.text(for: error)
        }
        reload()
    }

    @discardableResult
    func saveSyncURL(_ text: String) async -> Bool {
        guard let core, let url = SettingsText.enteredURL(text) else { return false }
        return await run(notice: "Sync service URL saved") {
            try await core.setSyncUrl(url: url)
        }
    }

    func removeSyncURL() async {
        guard let core else { return }
        await run(notice: nil) {
            try await core.setSyncUrl(url: nil)
        }
    }

    /// The synced status pushed by the core (`CoreEvents.onSync`).
    func syncChanged(_ info: SyncInfo?) {
        guard let info else { return }
        syncInfo = info
        themes = core?.themes() ?? themes
    }

    // MARK: this device

    /// Shows the device key's fingerprint. Asked for explicitly, because the core creates the
    /// key when it does not exist yet (11.2) and 6.1 creates it at the first pairing.
    func revealFingerprint() {
        guard let core else { return }
        do {
            fingerprint = try core.deviceFingerprint()
        } catch {
            errorMessage = UserMessage.text(for: error)
        }
        hardware = core.deviceHardware()
        hasDeviceKey = keyExists?()
    }

    /// "Forget all hosts and keys" (6.4). True when done.
    @discardableResult
    func forgetEverything() async -> Bool {
        guard let core else { return false }
        let done = await run(notice: "Everything was forgotten") {
            try await core.forgetEverything()
        }
        if done {
            fingerprint = nil
        }
        return done
    }

    // MARK: helpers

    @discardableResult
    private func run(notice text: String?, _ work: () async throws -> Void) async -> Bool {
        busy = true
        defer { busy = false }
        do {
            try await work()
            if let text { notice = text }
            reload()
            return true
        } catch {
            errorMessage = UserMessage.text(for: error)
            reload()
            return false
        }
    }
}
