package org.maeneko.senawg

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import org.maeneko.senawg.core.ma7.toAppNotices
import org.maeneko.senawg.core.notify.pendingBlocked
import org.maeneko.senawg.core.notify.pendingNotices
import org.maeneko.senawg.core.notify.trimmedShown
import org.maeneko.senawg.notify.canNotify
import org.maeneko.senawg.notify.show

private const val NAME = "sen-refresh"

/**
 * The master keys' settings, fetched while the app is closed (and its process may be gone): the system wakes this about
 * every 15 minutes when there is a network. It also brings the VPN back if it should be up and is not. A tunnel that is up keeps its settings until the next connect, as with the
 * in-process poll; one that is down takes the new ones at once, so the next connect already has them.
 */
class SenRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as SenawgApp).graph
        var notified = false
        // The manager is single-threaded by design: it runs on the app's own scope, not on the worker's.
        graph.scope.async {
            // The system can take the tunnel's service down without the sticky restart coming (some builds never send it):
            // a person who left the VPN on finds it on again by the next run. The battery exemption lets this start a service.
            if (graph.settings.current().wantedUp) graph.connectLast()
            graph.sen.refreshAll()
            // An app nobody opens for days still gets its updates (with «Обновлять автоматически»).
            runCatching { graph.checkUpdatesIfDue() }
            // The keys are fresh now: what the server blocked is worth the tray even if nobody opens the app.
            notified = notifyImportant(graph)
        }.await()
        // The store writes a beat after a change, on its own thread: the worker is about to end, so write the ids now.
        if (notified) graph.settings.flush()
        return Result.success()
    }

    /**
     * The news worth the system's tray while the app is closed: MA7's own important notices and a key the server blocked.
     * Each is shown once: what went to the tray is kept in the settings and never sent a second time.
     */
    private suspend fun notifyImportant(graph: Graph): Boolean {
        if (!graph.settings.current().accountNotifications || !canNotify(applicationContext)) return false
        graph.ma7Notices.refresh()
        val settings = graph.settings.current()
        val shown = settings.notifiedIds.toSet()
        val accounts = graph.sen.state.value.accounts
        val notices = toAppNotices(graph.ma7Notices.notices.value.filterKeys { it in accounts })
        val items = pendingNotices(notices, settings.dismissedNotices.toSet(), shown) +
            pendingBlocked(graph.sen.state.value.subscriptions, shown)
        if (items.isEmpty()) return false
        items.forEach { show(applicationContext, it) }
        graph.settings.update { it.copy(notifiedIds = trimmedShown(it.notifiedIds + items.map { item -> item.id })) }
        return true
    }

    companion object {
        /** Scheduled while there is a key to refresh, withdrawn when the last one goes. */
        fun schedule(context: Context, wanted: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!wanted) {
                work.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SenRefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
