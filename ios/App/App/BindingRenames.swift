// Short factories for the binding errors the shells throw (`PlatformError`, from the foreign
// traits) and the tests build (both). The regenerated bindings name the text field of every
// variant that has one `detail` (it was `message`, which clashed with Kotlin's
// `Throwable.message`); the bindings' error cases keep their Rust spelling (`.Invalid`,
// `.Failed`, ...). Reading needs no factory: every `switch` binds the value by position
// (`case .Invalid(let text)`).
//
// The other rename of that generation, `AgentsChannel.close` -> `closeChannel()`, is the
// generated protocol's own method now and needs nothing here.
extension CoreError {
    static func invalid(_ text: String) -> CoreError { .Invalid(detail: text) }
    static func unreachable(_ text: String) -> CoreError { .Unreachable(detail: text) }
    static func refused(_ text: String) -> CoreError { .Refused(detail: text) }
    static func expired(_ text: String) -> CoreError { .Expired(detail: text) }
    static func exists(_ text: String) -> CoreError { .Exists(detail: text) }
    static func limited(_ text: String) -> CoreError { .Limited(detail: text) }
    static func platform(_ text: String) -> CoreError { .Platform(detail: text) }
    static func storage(_ text: String) -> CoreError { .Storage(detail: text) }
    static func internalFailure(_ text: String) -> CoreError { .Internal(detail: text) }
}

extension PlatformError {
    static func unavailable(_ text: String) -> PlatformError { .Unavailable(detail: text) }
    static func denied(_ text: String) -> PlatformError { .Denied(detail: text) }
    static func failed(_ text: String) -> PlatformError { .Failed(detail: text) }
}
