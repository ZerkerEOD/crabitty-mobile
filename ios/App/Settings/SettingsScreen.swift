import SwiftUI

/// Settings (mobile.md 5.8): relay URL, appearance, privacy, notifications, theme sync, this
/// device, About. Labels follow section 16: the relay field says "Relay URL" and how an access
/// code goes into it, nothing else.
struct SettingsScreen: View {
    let status: AppModel.CoreStatus

    @EnvironmentObject private var app: AppModel
    @EnvironmentObject private var router: AppRouter
    @StateObject private var model: SettingsModel
    @ObservedObject private var push = PushCoordinator.shared

    @State private var relayText = ""
    @State private var syncCodeText = ""
    @State private var syncURLText = ""
    @State private var deviceNameText = ""
    @State private var confirmingForgetAll = false
    @State private var confirmingLeaveSync = false
    @FocusState private var deviceNameFocused: Bool

    init(core: SettingsCore?, status: AppModel.CoreStatus) {
        self.status = status
        _model = StateObject(wrappedValue: SettingsModel(
            core: core, push: PushCoordinator.shared, lock: AppModel.shared.lock,
            keyExists: { DeviceKeySigner().hasKey(alias: DeviceKeySigner.identityAlias) }))
    }

    var body: some View {
        Form {
            if status != .ready {
                Section {
                    CoreStatusBanner(status: status).appRow()
                }
            }
            Group {
                relaySection
                appearanceSection
                accessibilitySection
                privacySection
                notificationsSection
                syncSection
                deviceSection
            }
            .disabled(!model.hasCore)
            Section {
                NavigationLink(value: Route.about) {
                    Label("About", systemImage: "info.circle")
                }
                .appRow()
            }
        }
        .appScreen()
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            model.reload()
            deviceNameText = model.settings.deviceName
        }
        .onChange(of: app.syncInfo) { _, info in model.syncChanged(info) }
        .overlay {
            if model.busy {
                ProgressView()
                    .padding(20)
                    .background(AppPalette.ink3, in: RoundedRectangle(cornerRadius: 12))
                    .accessibilityLabel("Working")
            }
        }
        .errorAlert($model.errorMessage)
        .alert(
            model.notice ?? "",
            isPresented: Binding(get: { model.notice != nil }, set: { if !$0 { model.notice = nil } }),
            actions: { Button("OK", role: .cancel) {} }
        )
        .confirmationDialog("Forget all hosts and keys?", isPresented: $confirmingForgetAll, titleVisibility: .visible) {
            Button("Forget everything", role: .destructive) {
                Task {
                    if await model.forgetEverything() {
                        app.clearAlerts()
                        router.popToRoot()
                    }
                }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Every paired host, this phone's device key, its notification registrations and the synced themes are removed. Hosts keep this device in their list until you revoke it there.")
        }
        .confirmationDialog("Leave theme sync?", isPresented: $confirmingLeaveSync, titleVisibility: .visible) {
            Button("Leave", role: .destructive) { model.leaveSync() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("The synced themes are removed from this phone.")
        }
    }

    // MARK: sections

    private var relaySection: some View {
        Section {
            if let redacted = model.settings.relayUrlRedacted {
                LabeledContent("Relay URL") {
                    Text(redacted)
                        .foregroundStyle(AppPalette.chalkDim)
                        .textSelection(.disabled)
                }
                .appRow()
                Button("Remove", role: .destructive) {
                    Task { await model.removeRelayURL() }
                }
                .appRow()
            } else {
                URLField(title: "Relay URL", text: $relayText)
                    .appRow()
                Button("Save") {
                    Task {
                        if await model.saveRelayURL(relayText) { relayText = "" }
                    }
                }
                .disabled(SettingsText.enteredURL(relayText) == nil)
                .appRow()
            }
        } header: {
            Text("Relay URL")
        } footer: {
            Text("If your relay gave you an access code, include it in the URL: https://CODE@host")
        }
    }

    private var appearanceSection: some View {
        Section("Appearance") {
            Picker("Terminal theme", selection: Binding(
                get: { model.settings.theme },
                set: { name in model.update { $0.theme = name } }
            )) {
                if model.themes.isEmpty {
                    Text(model.settings.theme.isEmpty ? "Default" : model.settings.theme)
                        .tag(model.settings.theme)
                }
                ForEach(model.themes, id: \.name) { theme in
                    Text(theme.source == .synced ? "\(theme.name) (synced)" : theme.name)
                        .tag(theme.name)
                }
            }
            .appRow()

            Stepper(value: Binding(
                get: { model.settings.fontSize },
                set: { model.setFontSize($0) }
            ), in: SettingsText.fontSizeRange, step: 1) {
                LabeledContent("Font size", value: "\(Int(model.settings.fontSize)) pt")
            }
            .accessibilityValue("\(Int(model.settings.fontSize)) points")
            .appRow()

            Picker("Cursor", selection: Binding(
                get: { model.settings.cursorBlock },
                set: { block in model.update { $0.cursorBlock = block } }
            )) {
                Text("Block").tag(true)
                Text("Bar").tag(false)
            }
            .appRow()

            NavigationLink {
                KeyRowEditorScreen(items: model.settings.keyRow) { model.setKeyRow($0) }
            } label: {
                LabeledContent("Key row", value: "\(model.settings.keyRow.count) keys")
            }
            .appRow()
        }
    }

    /// "Read new output" (14.4): the core's setting, also switchable from the terminal's menu.
    private var accessibilitySection: some View {
        Section {
            Toggle("Read new output", isOn: setting(\.readNewOutput))
                .appRow()
        } header: {
            Text("Accessibility")
        } footer: {
            Text("With VoiceOver on, new output in the terminal is read aloud.")
        }
    }

    private var privacySection: some View {
        Section {
            Toggle("Hide content in the app switcher and screenshots", isOn: setting(\.secureScreen))
                .appRow()
            Toggle("App lock", isOn: Binding(
                get: { model.settings.appLock },
                set: { on in Task { await model.setAppLock(on) } }
            ))
                .appRow()
            if model.settings.appLock {
                Picker("Lock", selection: Binding(
                    get: { model.settings.appLockAfterS },
                    set: { model.setAppLockAfter($0) }
                )) {
                    ForEach(SettingsText.lockTimeouts, id: \.self) { seconds in
                        Text(SettingsText.lockTimeoutText(seconds)).tag(seconds)
                    }
                }
                .appRow()
            }
            Toggle("Show notification details on the lock screen", isOn: Binding(
                get: { model.settings.lockscreenDetails },
                set: { model.setLockscreenDetails($0) }
            ))
                .appRow()
            Toggle("Clear copied text after 2 minutes", isOn: setting(\.clipboardClear))
                .appRow()
            Picker("Clipboard writes from programs", selection: setting(\.osc52)) {
                ForEach([Osc52Policy.ask, .allow, .never], id: \.self) { policy in
                    Text(SettingsText.osc52Text(policy)).tag(policy)
                }
            }
            .appRow()
        } header: {
            Text("Privacy")
        } footer: {
            Text("App lock uses Face ID, Touch ID or the device passcode.")
        }
    }

    private var notificationsSection: some View {
        Section {
            Toggle("Notifications", isOn: Binding(
                get: { model.settings.pushEnabled },
                set: { on in Task { await model.setPushEnabled(on) } }
            ))
            .appRow()
            if case .failed(let sentence) = push.status {
                Text(verbatim: sentence)
                    .font(.footnote)
                    .foregroundStyle(AppPalette.chalkDim)
                    .appRow()
            }
        } header: {
            Text("Notifications")
        } footer: {
            Text("Each host can also be turned on or off in the host list.")
        }
    }

    private var syncSection: some View {
        Section {
            let info = model.syncInfo ?? app.syncInfo
            LabeledContent("Status") {
                Text(info.map { SettingsText.syncStatusText($0) } ?? "Not joined")
                    .foregroundStyle(AppPalette.chalkDim)
            }
            .accessibilityElement(children: .combine)
            .appRow()
            if info?.joined == true {
                Button("Sync now") { Task { await model.syncNow() } }
                    .appRow()
                if let redacted = model.settings.syncUrlRedacted {
                    LabeledContent("Sync service URL") {
                        Text(redacted).foregroundStyle(AppPalette.chalkDim)
                    }
                    .appRow()
                    Button("Remove sync service URL", role: .destructive) {
                        Task { await model.removeSyncURL() }
                    }
                    .appRow()
                } else {
                    URLField(title: "Sync service URL (optional)", text: $syncURLText)
                        .appRow()
                    Button("Save sync service URL") {
                        Task {
                            if await model.saveSyncURL(syncURLText) { syncURLText = "" }
                        }
                    }
                    .disabled(SettingsText.enteredURL(syncURLText) == nil)
                    .appRow()
                }
                Button("Leave", role: .destructive) { confirmingLeaveSync = true }
                    .appRow()
            } else {
                URLField(title: "Join code", text: $syncCodeText)
                    .appRow()
                Button("Join") {
                    Task {
                        if await model.joinSync(syncCodeText) { syncCodeText = "" }
                    }
                }
                .disabled(SettingsText.enteredURL(syncCodeText) == nil)
                .appRow()
            }
        } header: {
            Text("Theme sync")
        } footer: {
            Text("Paste the join code a desktop shows to read its themes on this phone. This phone never changes the synced themes.")
        }
    }

    private var deviceSection: some View {
        Section("This device") {
            TextField("Name", text: $deviceNameText)
                .focused($deviceNameFocused)
                .textInputAutocapitalization(.words)
                .autocorrectionDisabled()
                .submitLabel(.done)
                .onSubmit { saveDeviceName() }
                .onChange(of: deviceNameFocused) { _, focused in
                    if !focused { saveDeviceName() }
                }
                .accessibilityLabel("Device name")
                .appRow()
            if let fingerprint = model.fingerprint {
                LabeledContent("Device key") {
                    Text(fingerprint)
                        .font(.system(.footnote, design: .monospaced))
                        .foregroundStyle(AppPalette.chalkDim)
                        .textSelection(.enabled)
                }
                .appRow()
            } else {
                Button("Show the device key fingerprint") { model.revealFingerprint() }
                    .appRow()
            }
            if let hardware = model.hardware,
               let storage = SettingsText.keyStorageText(hardware, hasKey: model.hasDeviceKey) {
                LabeledContent("Key storage", value: storage)
                    .appRow()
            }
            Button("Forget all hosts and keys", role: .destructive) {
                confirmingForgetAll = true
            }
            .appRow()
        }
    }

    // MARK: helpers

    private func setting<T>(_ keyPath: WritableKeyPath<Settings, T>) -> Binding<T> {
        Binding(
            get: { model.settings[keyPath: keyPath] },
            set: { value in model.update { $0[keyPath: keyPath] = value } }
        )
    }

    private func saveDeviceName() {
        model.setDeviceName(deviceNameText)
        deviceNameText = model.settings.deviceName
    }
}

/// A URL field without autocorrection or autocapitalisation. URLs and join codes may carry a
/// credential (5.8): no content type (nothing offered for AutoFill), and once saved the screen
/// shows only the core's redacted form and clears the field.
private struct URLField: View {
    let title: String
    @Binding var text: String

    var body: some View {
        TextField(title, text: $text, axis: .vertical)
            .keyboardType(.URL)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .lineLimit(1...3)
            .accessibilityLabel(title)
    }
}
