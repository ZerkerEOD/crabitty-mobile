// The two interface names the next binding generation renames (they break Kotlin, see the
// ANDAGENTS notes): every use the shells make of them goes through this file, so the change
// is one line each here (plus the test fake's `close()` conformance, marked the same way).

// INTERFACE-RENAME: the error variants' field `message` (CoreError and PlatformError) gets
// another name. Reading it needs no change: every `switch` binds the value by position
// (`case .Invalid(let message)`), which does not name the field. Building a value names it, and
// only these factories do (the shells build `PlatformError`s; the tests build both).
extension CoreError {
    static func invalid(_ text: String) -> CoreError { .Invalid(message: text) }
    static func unreachable(_ text: String) -> CoreError { .Unreachable(message: text) }
    static func refused(_ text: String) -> CoreError { .Refused(message: text) }
    static func expired(_ text: String) -> CoreError { .Expired(message: text) }
    static func exists(_ text: String) -> CoreError { .Exists(message: text) }
    static func limited(_ text: String) -> CoreError { .Limited(message: text) }
    static func platform(_ text: String) -> CoreError { .Platform(message: text) }
    static func storage(_ text: String) -> CoreError { .Storage(message: text) }
    static func internalFailure(_ text: String) -> CoreError { .Internal(message: text) }
}

extension PlatformError {
    static func unavailable(_ text: String) -> PlatformError { .Unavailable(message: text) }
    static func denied(_ text: String) -> PlatformError { .Denied(message: text) }
    static func failed(_ text: String) -> PlatformError { .Failed(message: text) }
}

// INTERFACE-RENAME: `AgentsChannel.close` gets another name (it collides with Kotlin's
// `AutoCloseable.close()`). The shells close a channel only through this method.
extension AgentsChannelProtocol {
    func closeChannel() {
        close()
    }
}
