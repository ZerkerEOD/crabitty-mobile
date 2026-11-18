import SwiftUI
import UIKit

/// About (mobile.md 5.8): product name, version, the credit line, the licence, third-party
/// notices, "Show welcome screen" and "Copy diagnostics". The repository link waits for its
/// brand constant (no public repository yet, owner item O11).
struct AboutScreen: View {
    @EnvironmentObject private var app: AppModel
    @EnvironmentObject private var router: AppRouter
    @State private var copied = false

    private var info: AboutInfo {
        AboutInfo.current(coreVersion: app.core == nil ? nil : coreVersion())
    }

    var body: some View {
        let info = self.info
        List {
            Section {
                VStack(alignment: .leading, spacing: 6) {
                    Text(info.productName)
                        .font(.title2.weight(.bold))
                        .foregroundStyle(AppPalette.chalk)
                    Text(info.versionText)
                        .foregroundStyle(AppPalette.chalkDim)
                    if let core = info.coreVersion {
                        Text("Core \(core)")
                            .font(.footnote)
                            .foregroundStyle(AppPalette.chalkDim)
                    }
                    Text(info.creditLine)
                        .font(.subheadline)
                        .foregroundStyle(AppPalette.chalk)
                        .padding(.top, 4)
                }
                .padding(.vertical, 6)
                .accessibilityElement(children: .combine)
                .appRow()
            }
            Section("Licence") {
                LabeledContent("Licence", value: info.licence)
                    .appRow()
                NavigationLink {
                    NoticesScreen()
                } label: {
                    Text("Third-party notices")
                }
                .appRow()
            }
            Section {
                Button {
                    router.showSplash()
                } label: {
                    Label("Show welcome screen", systemImage: "sparkles")
                }
                .frame(minHeight: 44)
                .appRow()
                Button {
                    let text = AboutInfo.diagnostics(
                        info: info,
                        core: app.core,
                        osVersion: UIDevice.current.systemVersion
                    )
                    AppClipboard.copy(text, expiry: 120)
                    copied = true
                } label: {
                    Label("Copy diagnostics", systemImage: "doc.on.doc")
                }
                .frame(minHeight: 44)
                .appRow()
            } footer: {
                Text("Diagnostics hold versions and counts only: no host names, addresses, keys or session names.")
            }
        }
        .appScreen()
        .navigationTitle("About")
        .navigationBarTitleDisplayMode(.inline)
        .alert("Diagnostics copied", isPresented: $copied) {
            Button("OK", role: .cancel) {}
        }
    }

    /// The core library's version from the generated `brand()` (11.2).
    private func coreVersion() -> String? {
        let version = brand().coreVersion
        return version.isEmpty ? nil : version
    }
}

/// The bundled third-party notices.
struct NoticesScreen: View {
    @State private var text = AboutInfo.notices()

    var body: some View {
        ScrollView {
            Text(text)
                .font(.footnote)
                .foregroundStyle(AppPalette.chalk)
                .textSelection(.enabled)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
        }
        .background(AppPalette.ink.ignoresSafeArea())
        .navigationTitle("Third-party notices")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(AppPalette.ink1, for: .navigationBar)
        .toolbarBackground(.visible, for: .navigationBar)
        .toolbarColorScheme(.dark, for: .navigationBar)
    }
}
