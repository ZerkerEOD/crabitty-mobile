import UserNotifications

/// Skeleton (MSKEL): delivers the placeholder unchanged. IOSPUSH replaces the body with
/// `openPush` from MobilePush (mobile.md 8.3).
final class NotificationService: UNNotificationServiceExtension {
    override func didReceive(
        _ request: UNNotificationRequest,
        withContentHandler contentHandler: @escaping (UNNotificationContent) -> Void
    ) {
        contentHandler(request.content)
    }
}
