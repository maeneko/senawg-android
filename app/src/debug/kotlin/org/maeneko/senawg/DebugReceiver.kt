package org.maeneko.senawg

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.log.formatEntries

/**
 * adb shell am broadcast -n org.maeneko.senawg/.DebugReceiver -a org.maeneko.senawg.debug.<IMPORT|CONNECT|DISCONNECT|STATE|NOTIFY_TEST> [--es link …] [--es id …]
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
                    "UPDATE_SERVER" -> graph.updateSource.apply {
                        intent.getStringExtra("url")?.let { origin = it }
                        intent.getStringExtra("key")?.let { keys = keys + it }
                    }
                    "UPDATE_CHECK" -> graph.scope.launch { graph.checkUpdates(); Log.i(TAG, "update: " + graph.updates.state.value) }
                    "MA7_ORIGIN" -> org.maeneko.senawg.vpn.HttpMa7Transport.originOverride = intent.getStringExtra("url")
                    "ACCOUNT" -> {
                        val store = org.maeneko.senawg.data.FileSubscriptionStore(context.filesDir)
                        val login = intent.getStringExtra("login").orEmpty()
                        store.saveAccounts(if (intent.getBooleanExtra("remove", false)) store.accounts() - login else store.accounts() + login)
                        graph.sen.logout("none") // recomputes the state the screens read
                        graph.ma7Notices.refresh()
                    }
                    "JOURNAL" -> graph.log.entries.value.takeLast(intent.getIntExtra("n", 12)).forEach { Log.i(TAG, "journal ${it.ts % 100000} ${it.message.take(110)}") }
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
                    // NOTIFY_TEST: the account channel and one notice, as the background job would post them.
                    "NOTIFY_TEST", "notify-test" -> {
                        org.maeneko.senawg.notify.ensureAccountChannel(context)
                        org.maeneko.senawg.notify.show(
                            context,
                            org.maeneko.senawg.core.notify.NotifyItem("debug-notify", "Ключ не работает", "Срок истёк · Тестовый ключ"),
                        )
                        Log.i(TAG, "notify: shown")
                    }
                    // ROUTING --es json '{"final":"proxy",…}' (the desktop's shape; nothing: the default), then reconnect.
                    "ROUTING" -> {
                        val text = intent.getStringExtra("json")
                        val routing = if (text == null) org.maeneko.senawg.core.routing.ROUTING_DEFAULTS
                        else org.maeneko.senawg.data.appJson.decodeFromString(org.maeneko.senawg.core.routing.RoutingSettings.serializer(), text)
                        graph.settings.update { it.copy(routing = routing) }
                        Log.i(TAG, "routing: " + graph.settings.current().routing)
                    }
                    "SETTLE" -> org.maeneko.senawg.vpn.AwgVpnService.settleMs = intent.getIntExtra("ms", -1)
                    "LEGACY_ROUTES" -> org.maeneko.senawg.vpn.AwgVpnService.forceLegacyRoutes = intent.getBooleanExtra("on", true)
                    "RESOLVE" -> Log.i(TAG, "resolve: " + resolve(intent.getStringExtra("host").orEmpty()))
                    // PERSIST: two requests over one TCP connection to the test server, [wait] ms apart: it must survive a rebuild of the interface between them.
                    "PERSIST" -> Log.i(TAG, "persist: " + persist(intent.getIntExtra("wait", 8000)))
                    "HTTP" -> Log.i(TAG, "http: " + http(intent.getStringExtra("url").orEmpty()))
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

    /** What the system resolver (the VPN's DNS while one is up) says about a name. */
    private suspend fun resolve(host: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val t0 = System.nanoTime()
            val out = java.net.InetAddress.getAllByName(host).joinToString { it.hostAddress.orEmpty() }
            "$out in ${(System.nanoTime() - t0) / 1_000_000} ms"
        } catch (e: Exception) {
            "FAILED ${e.javaClass.simpleName}"
        }
    }

    private suspend fun persist(waitMs: Int): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            java.net.Socket().use { s ->
                s.connect(java.net.InetSocketAddress("10.8.1.1", 80), 5000)
                s.soTimeout = waitMs + 10000
                val out = s.getOutputStream()
                val input = s.getInputStream().bufferedReader()
                fun request(n: Int): String {
                    out.write("GET /$n HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                    out.flush()
                    val status = input.readLine()
                    var length = 0
                    while (true) {
                        val l = input.readLine() ?: break
                        if (l.isEmpty()) break
                        if (l.startsWith("Content-Length:", true)) length = l.substringAfter(':').trim().toInt()
                    }
                    val body = CharArray(length).also { input.read(it) }
                    return "$status ${String(body).trim()}"
                }
                val first = request(1)
                kotlinx.coroutines.delay(waitMs.toLong())
                "$first | after ${waitMs}ms: ${request(2)}"
            }
        } catch (e: Exception) {
            "FAILED ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private suspend fun http(url: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 5000
            c.readTimeout = 5000
            val body = c.inputStream.bufferedReader().readText().trim().take(60)
            "${c.responseCode} $body"
        } catch (e: Exception) {
            "FAILED ${e.javaClass.simpleName}: ${e.message}"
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
