import Foundation

/// The core calls the pairing screens make (mobile.md 11.2). `MobileCore` conforms; tests use
/// a fake.
protocol PairingCore: AnyObject {
    func pair(uri: String) async throws -> HostSummary
    func pairCheck(endpoint: String, shortCode: String) async throws -> FingerprintCheck
    func pairConfirmed(endpoint: String, shortCode: String, keyId: String) async throws -> HostSummary
    func syncJoin(uri: String) async throws -> SyncInfo
}

extension MobileCore: PairingCore {}

/// Where a pairing flow starts (the three pairing routes of `Route`).
enum PairEntry: Equatable {
    case scan, paste, shortCode

    init?(route: Route) {
        switch route {
        case .pairScan: self = .scan
        case .pairPaste: self = .paste
        case .pairShortCode: self = .shortCode
        default: return nil
        }
    }
}

/// A short-code attempt after `pair_check`: the fingerprint to compare, with the exact
/// address and code that were checked. Nothing has been sent to the host yet.
struct ShortCodeAttempt: Equatable {
    let endpoint: String
    let code: String
    let check: FingerprintCheck
}

/// The steps of the pairing screens (5.3).
enum PairStep: Equatable {
    /// Scanning, pasting or typing.
    case entry
    /// A pairing URI was read: the confirmation sheet. Nothing sent yet.
    case preview(PairPreview, uri: String)
    /// A sync re-join URI (`k=join`, section 10) was read.
    case syncJoin(uri: String)
    /// The text was not a pairing code.
    case notPairing
    /// A core call is running.
    case working(String)
    /// The short form's fingerprint comparison (5.3 item 3, Phase 6 spec 7.6). Nothing sent yet.
    case compare(ShortCodeAttempt)
    /// The user said the fingerprints differ: stopped, nothing sent.
    case mismatch
    case paired(HostSummary)
    case syncJoined(SyncInfo)
    /// A plain sentence; "Try again" returns to `.entry`.
    case failed(String)
}

/// The pairing flow's state (mobile.md 5.3, 15.2 P7 and P8).
///
/// The rule this type exists to keep: in the short form, `pairConfirmed` (which sends the
/// proof) is reachable only from `.compare`, only after the user pressed "Same", and only with
/// the endpoint, code and key id that `pairCheck` used and returned, never with fields edited
/// afterwards. A URI is only sent by `pair` after the user pressed "Pair" on the preview.
///
/// Secrets (the URI, the short code) live in this object only while needed and are cleared on
/// success, on a mismatch and on reset. Nothing here logs.
@MainActor
final class PairingModel: ObservableObject {
    @Published private(set) var step: PairStep = .entry
    /// The short form's fields.
    @Published var address = ""
    @Published var code = ""
    /// The paste field.
    @Published var pasted = ""

    private let core: PairingCore
    private let parse: (String) -> PairPreview
    private let nowMs: () -> UInt64
    private var running: Task<Void, Never>?

    init(core: PairingCore,
         parse: @escaping (String) -> PairPreview = { parsePairInput(text: $0) },
         nowMs: @escaping () -> UInt64 = { UInt64(Date().timeIntervalSince1970 * 1000) }) {
        self.core = core
        self.parse = parse
        self.nowMs = nowMs
    }

    var now: UInt64 { nowMs() }

    var canCheck: Bool { PairText.canCheck(address: address, code: code) && !isWorking }

    var isWorking: Bool {
        if case .working = step { return true }
        return false
    }

    // MARK: Scan and paste

    /// Text from the camera or the paste field: classified offline, nothing is sent.
    func submit(text: String) {
        guard !isWorking else { return }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let preview = parse(trimmed)
        switch preview.kind {
        case .invitation: step = .preview(preview, uri: trimmed)
        case .syncJoin: step = .syncJoin(uri: trimmed)
        case .unknown: step = .notPairing
        }
    }

    func submitPasted() { submit(text: pasted) }

    /// "Pair" on the preview sheet: the only call that sends a URI.
    func confirmPreview() {
        guard case .preview(let preview, let uri) = step else { return }
        if PairText.isExpired(expiresMs: preview.expiresMs, nowMs: nowMs()) {
            step = .failed("The invitation has expired. Create a new one on the host.")
            return
        }
        run("Pairing…") { core in
            let host = try await core.pair(uri: uri)
            return .paired(host)
        }
    }

    /// "Join" on the sync re-join sheet.
    func confirmSyncJoin() {
        guard case .syncJoin(let uri) = step else { return }
        run("Joining theme sync…") { core in
            .syncJoined(try await core.syncJoin(uri: uri))
        }
    }

    // MARK: Short code

    /// "Check": dials the address unpinned, sends nothing, returns the fingerprint.
    func checkShortCode() {
        guard case .entry = step, PairText.canCheck(address: address, code: code) else { return }
        let endpoint = PairText.normalizedAddress(address)
        let shortCode = PairText.normalizedCode(code)
        run("Contacting the host…") { core in
            let check = try await core.pairCheck(endpoint: endpoint, shortCode: shortCode)
            return .compare(ShortCodeAttempt(endpoint: endpoint, code: shortCode, check: check))
        }
    }

    /// "Same": now, and only now, the proof is sent, to the key just compared.
    func fingerprintsMatch() {
        guard case .compare(let attempt) = step else { return }
        run("Pairing…") { core in
            let host = try await core.pairConfirmed(
                endpoint: attempt.endpoint, shortCode: attempt.code, keyId: attempt.check.keyId)
            return .paired(host)
        }
    }

    /// "Different": stop without sending anything.
    func fingerprintsDiffer() {
        guard case .compare = step else { return }
        clearSecrets()
        step = .mismatch
    }

    // MARK: Leaving a step

    /// Back to scanning or typing (after "not a pairing code", an error, or cancelling a sheet).
    /// The typed address is kept; the code is kept after an error so a typo can be fixed.
    func backToEntry() {
        running?.cancel()
        running = nil
        if case .mismatch = step { clearSecrets() }
        step = .entry
    }

    /// Everything cleared (leaving the flow).
    func reset() {
        running?.cancel()
        running = nil
        clearSecrets()
        address = ""
        step = .entry
    }

    private func clearSecrets() {
        code = ""
        pasted = ""
    }

    /// Runs one core call; its result becomes the next step. A later step (the user went
    /// back) is not overwritten by a late answer.
    private func run(_ label: String, _ work: @escaping (PairingCore) async throws -> PairStep) {
        running?.cancel()
        step = .working(label)
        let core = core
        running = Task { [weak self] in
            let next: PairStep
            do {
                next = try await work(core)
            } catch {
                next = .failed(PairText.message(for: error))
            }
            guard let self, !Task.isCancelled, self.isWorking else { return }
            if case .paired = next { self.clearSecrets() }
            if case .syncJoined = next { self.clearSecrets() }
            self.step = next
            self.running = nil
        }
    }

    /// For tests: waits for the running call.
    func settle() async {
        await running?.value
    }
}
