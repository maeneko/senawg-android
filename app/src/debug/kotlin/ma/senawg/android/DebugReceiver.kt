package ma.senawg.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.launch
import ma.senawg.android.core.log.formatEntries

/**
 * adb shell am broadcast -n ma.senawg.android/.DebugReceiver -a ma.senawg.android.debug.<IMPORT|CONNECT|DISCONNECT|STATE> [--es link …] [--es id …]
 * Answers in logcat under the tag SenawgDebug.
 */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = (context.applicationContext as SenawgApp).graph
        val result = goAsync()
        graph.scope.launch {
            try {
                when (intent.action?.substringAfterLast('.')) {
                    "IMPORT" -> Log.i(TAG, "import: " + graph.importLink(intent.getStringExtra("link").orEmpty(), intent.getStringExtra("name")))
                    "CONNECT" -> {
                        val id = intent.getStringExtra("id") ?: graph.tunnels.tunnels().firstOrNull()?.id
                        if (id == null) Log.e(TAG, "connect: no tunnels") else graph.connect(id)
                    }
                    "DISCONNECT" -> graph.disconnect()
                    "REMOVE_ALL" -> graph.tunnels.tunnels().forEach { graph.removeTunnel(it.id) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "failed: ${e.message}")
            }
            val s = graph.manager.state.value
            Log.i(TAG, "state: active=${s.activeId} busy=${s.busy} degraded=${s.degraded}")
            s.states.values.forEach { Log.i(TAG, "  ${it.id.take(8)} ${it.status} err=${it.error} stats=${it.stats} since=${it.since}") }
            formatEntries(graph.log.list().takeLast(40)).lines().forEach { Log.i(TAG, "  | $it") }
            result.finish()
        }
    }

    private companion object {
        const val TAG = "SenawgDebug"
    }
}
