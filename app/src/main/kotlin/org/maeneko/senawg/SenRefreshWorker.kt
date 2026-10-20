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

private const val NAME = "sen-refresh"

/**
 * The master keys' settings, fetched while the app is closed (and its process may be gone): the system wakes this about
 * every 15 minutes when there is a network. It also brings the VPN back if it should be up and is not. A tunnel that is up keeps its settings until the next connect, as with the
 * in-process poll; one that is down takes the new ones at once, so the next connect already has them.
 */
class SenRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = (applicationContext as SenawgApp).graph
        // The manager is single-threaded by design: it runs on the app's own scope, not on the worker's.
        graph.scope.async {
            // The system can take the tunnel's service down without the sticky restart coming (some builds never send it):
            // a person who left the VPN on finds it on again by the next run. The battery exemption lets this start a service.
            if (graph.settings.current().wantedUp) graph.connectLast()
            graph.sen.refreshAll()
            // An app nobody opens for days still gets its updates (with «Обновлять автоматически»).
            runCatching { graph.checkUpdatesIfDue() }
        }.await()
        return Result.success()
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
