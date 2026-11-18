package io.zerkersec.hermitty.platform.push

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.MobileCore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Scheduled renewal of broker tickets (mobile.md 7.4, Phase 6 owner question 45): a WorkManager
 * periodic job every 12 hours with a network constraint, no foreground service (1.3; the
 * manifest removes WorkManager's). Each run calls `MobileCore.renewTickets()`, which connects
 * only to hosts whose ticket expires within 12 hours, sends `TicketRenew` and disconnects
 * (the core's budget is 20 s per run). This and push handling are the app's only background
 * network work (15.2 P15).
 *
 * The job exists only while some host has a hosted route: [sync] schedules or cancels it.
 * Seam for ANDAPP: call [sync] after a pairing and after forgetting a host (PushController
 * calls it at app start).
 */
object TicketRenewal {
    /** Unique work name. */
    const val WORK_NAME = "ticket-renewal"

    const val PERIOD_HOURS = 12L

    /** Outer guard on one run; the core bounds itself at 20 s. */
    const val RUN_GUARD_MS = 30_000L

    /** Schedules the job when any host has a hosted route, cancels it otherwise. */
    fun sync(context: Context, core: MobileCore) {
        val hosted = try {
            core.hosts().any { it.hosted }
        } catch (_: Exception) {
            false
        }
        if (hosted) schedule(context) else cancel(context)
    }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<TicketRenewalWorker>(PERIOD_HOURS, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // KEEP: an existing schedule keeps its phase; re-enqueuing at every start would push the run back.
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}

/** The worker of [TicketRenewal]. Always succeeds: a failed renewal waits for the next period (no retry loop, 7.4). */
class TicketRenewalWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val host = applicationContext as? PushHost ?: return Result.success()
        val core = try {
            CoreLibrary.ensureLoaded()
            host.pushCore()
        } catch (_: Exception) {
            null
        } catch (_: UnsatisfiedLinkError) {
            null
        } ?: return Result.success()
        try {
            withTimeoutOrNull(TicketRenewal.RUN_GUARD_MS) { core.renewTickets() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // CoreException (unreachable, not implemented, ...): the hosts show their state (7.4).
        }
        return Result.success()
    }
}
