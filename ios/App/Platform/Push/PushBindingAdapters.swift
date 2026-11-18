import Foundation

// Adapters from the generated MobilePush types (compiled into the app from
// bindings/swift/MobilePush) to the binding-free types of NotificationService/Shared/, which
// the app compiles too. The extension has its own copy (NotificationService/
// NotificationContent+Fields.swift): Shared/ is also compiled into the tests, which link no Rust library.

extension PushFields {
    init(_ content: NotificationContent) {
        self.init(
            host: content.host,
            hostName: content.hostName,
            kind: content.kind,
            headline: content.headline,
            session: content.session,
            title: content.title,
            eventId: content.eventId,
            collapse: content.collapse
        )
    }
}

extension OpenOutcome {
    init(_ open: PushOpen) {
        switch open {
        case let .notification(content): self = .notification(PushFields(content))
        case .duplicate: self = .duplicate
        case .stale: self = .stale
        case .unreadable: self = .unreadable
        }
    }
}
