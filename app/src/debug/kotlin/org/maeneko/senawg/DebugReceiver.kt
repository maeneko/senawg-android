package org.maeneko.senawg

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.log.formatEntries

/**
 * adb shell am broadcast -n org.maeneko.senawg/.DebugReceiver -a org.maeneko.senawg.debug.<IMPORT|CONNECT|DISCONNECT|STATE> [--es link …] [--es id …]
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
                    "CLIP" -> {
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("test", intent.getStringExtra("text").orEmpty()))
                        Log.i(TAG, "clip set")
                    }
                    "UDPTEST" -> Log.i(TAG, "udptest: " + udpTest(intent.getStringExtra("host") ?: "10.0.2.2", intent.getIntExtra("port", 51900), intent.getBooleanExtra("protect", true)))
                    "SEN_REFRESH" -> {
                        val id = graph.sen.state.value.subscriptions.firstOrNull()?.id
                        Log.i(TAG, "sen refresh: " + (id?.let { graph.sen.refresh(it, force = intent.getBooleanExtra("force", false)) } ?: "no keys"))
                    }
                    "QR_IMAGE" -> {
                        // QR pictures in the app's files dir (adb push, then run-as cp): read as «Из фото» does.
                        val files = intent.getStringExtra("files").orEmpty().split(',').map { java.io.File(context.filesDir, it) }
                        val codes = kotlinx.coroutines.suspendCancellableCoroutine<List<String>> { c ->
                            org.maeneko.senawg.ui.components.readQrPictures(context, files.map { android.net.Uri.fromFile(it) }) { c.resume(it) {} }
                        }
                        val assembler = org.maeneko.senawg.core.qr.QrKeyAssembler()
                        Log.i(TAG, "qr: read ${codes.size} codes -> " + codes.map { assembler.add(it) }.lastOrNull()?.toString()?.take(120))
                    }
                    "SEN_WORK" -> {
                        androidx.work.WorkManager.getInstance(context).enqueue(androidx.work.OneTimeWorkRequestBuilder<org.maeneko.senawg.SenRefreshWorker>().build())
                        Log.i(TAG, "work enqueued")
                    }
                    "SEN_UNBIND" -> graph.sen.state.value.subscriptions.firstOrNull()?.let { graph.sen.removeSubscription(it.id) }
                    "REMOVE_ALL" -> graph.tunnels.tunnels().forEach { graph.removeTunnel(it.id) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "failed: ${e.message}")
            }
            val s = graph.manager.state.value
            graph.sen.state.value.let { Log.i(TAG, "sen: keys=${it.subscriptions} accounts=${it.accounts} revoked=${it.revoked}") }
            Log.i(TAG, "state: active=${s.activeId} busy=${s.busy} degraded=${s.degraded}")
            s.states.values.forEach { Log.i(TAG, "  ${it.id.take(8)} ${it.status} err=${it.error} stats=${it.stats} since=${it.since}") }
            formatEntries(graph.log.list().takeLast(40)).lines().forEach { Log.i(TAG, "  | $it") }
            result.finish()
        }
    }

    /** One UDP round trip from this app's own socket, optionally protected from the VPN, as the engine's is. */
    private suspend fun udpTest(host: String, port: Int, protect: Boolean): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            java.net.DatagramSocket().use { socket ->
                val vpn = org.maeneko.senawg.vpn.AwgVpnService.instance.value
                val protected = if (protect && vpn != null) vpn.protect(socket) else false
                socket.soTimeout = 3000
                val out = "hello".toByteArray()
                socket.send(java.net.DatagramPacket(out, out.size, java.net.InetAddress.getByName(host), port))
                val buf = ByteArray(100)
                val p = java.net.DatagramPacket(buf, buf.size)
                socket.receive(p)
                "protected=$protected reply=${String(buf, 0, p.length).trim()} from ${p.address}:${p.port} local=${socket.localAddress}:${socket.localPort}"
            }
        } catch (e: Exception) {
            "protect=$protect FAILED ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private companion object {
        const val TAG = "SenawgDebug"
    }
}
