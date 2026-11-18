import Foundation
import os

/// Why the terminal screen cannot attach and "Reconnect" would not help.
enum TerminalFailure: Equatable {
    /// The host no longer knows this device (`HostRevoked`): pair again or remove the host.
    case revoked
    /// The host's key changed (6.5): forget it and pair again.
    case keyChanged
}

/// Debug builds only: lines for the developer log (unified logging, category `core`), so a
/// device run shows the renderer backend and why an attach or a surface failed instead of only
/// the sentence on screen. Never terminal content; release builds log nothing here.
enum TerminalDiagnostics {
    #if DEBUG
    private static let logger = Logger(subsystem: Bundle.main.bundleIdentifier ?? "app", category: "core")
    #endif

    static func log(_ line: @autoclosure () -> String) {
        #if DEBUG
        let text = line()
        logger.info("\(text, privacy: .public)")
        #endif
    }

    /// The error's case and the core's detail (`Platform(detail: "...")`): the failing step.
    static func describe(_ error: Error) -> String {
        if let core = error as? CoreError { return String(describing: core) }
        if let platform = error as? PlatformError { return String(describing: platform) }
        return String(describing: type(of: error))
    }
}
