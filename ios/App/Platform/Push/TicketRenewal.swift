import BackgroundTasks
import Foundation

/// Scheduled ticket renewal (mobile.md 7.4): a `BGAppRefreshTask` requested 12 hours ahead
/// after each foreground; when iOS runs it, `MobileCore.renewTickets()` connects only to hosts
/// whose ticket expires within 12 hours (the core's own budget is 20 s). Best effort: iOS
/// decides when, or whether, it runs.
///
/// The identifier is the brand configuration's (`BRAND_RENEW_TASK_ID` in Brand.xcconfig),
/// read from the app's `BGTaskSchedulerPermittedIdentifiers`, so it is spelled nowhere in code.
@MainActor
final class TicketRenewal {
    static let interval: TimeInterval = 12 * 60 * 60
    static let permittedIdentifiersKey = "BGTaskSchedulerPermittedIdentifiers"

    static func taskIdentifier(bundle: Bundle = .main) -> String? {
        taskIdentifier(infoValue: bundle.object(forInfoDictionaryKey: permittedIdentifiersKey))
    }

    static func taskIdentifier(infoValue: Any?) -> String? {
        guard let identifiers = infoValue as? [String] else { return nil }
        return identifiers.lazy.compactMap { PushSharedSettings.resolvedInfoValue($0) }.first
    }

    private let identifier: String?
    private var registered = false

    init(identifier: String? = TicketRenewal.taskIdentifier()) {
        self.identifier = identifier
    }

    /// Registers the launch handler. Must run before the app finishes launching
    /// (`PushAppDelegate`); `core` may build the core in a background launch.
    func register(core: @escaping @MainActor () -> MobileCoreProtocol?) {
        guard let identifier, !registered else { return }
        registered = BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: DispatchQueue.main) { [weak self] task in
            MainActor.assumeIsolated {
                guard let refresh = task as? BGAppRefreshTask, let self else {
                    task.setTaskCompleted(success: false)
                    return
                }
                self.run(refresh, core: core())
            }
        }
    }

    /// Requests the next run 12 hours ahead (replacing a pending request with the same
    /// identifier). Failures are ignored: background refresh may be off, and the simulator
    /// refuses every request.
    func schedule() {
        guard let identifier, registered else { return }
        let request = BGAppRefreshTaskRequest(identifier: identifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: TicketRenewal.interval)
        try? BGTaskScheduler.shared.submit(request)
    }

    private func run(_ task: BGAppRefreshTask, core: MobileCoreProtocol?) {
        schedule()
        guard let core else {
            task.setTaskCompleted(success: false)
            return
        }
        let completion = TaskCompletion(task)
        let work = Task {
            do {
                _ = try await core.renewTickets()
                completion.finish(success: true)
            } catch {
                completion.finish(success: false)
            }
        }
        task.expirationHandler = {
            // Cancelling does not stop work the core started; the core bounds it itself (11.1).
            work.cancel()
            completion.finish(success: false)
        }
    }
}

/// Calls `setTaskCompleted` once, whichever of the result and the expiration comes first.
private final class TaskCompletion: @unchecked Sendable {
    private let lock = NSLock()
    private var task: BGTask?

    init(_ task: BGTask) {
        self.task = task
    }

    func finish(success: Bool) {
        lock.lock()
        let task = self.task
        self.task = nil
        lock.unlock()
        task?.setTaskCompleted(success: success)
    }
}
