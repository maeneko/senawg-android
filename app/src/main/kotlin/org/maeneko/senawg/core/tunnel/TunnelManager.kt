package org.maeneko.senawg.core.tunnel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.maeneko.senawg.core.config.detectAwgVersion
import org.maeneko.senawg.core.config.isHandshakeFresh
import org.maeneko.senawg.core.log.LogLevel
import org.maeneko.senawg.core.log.LogSource
import org.maeneko.senawg.core.log.LogStore
import org.maeneko.senawg.core.settings.UiSettings
import org.maeneko.senawg.core.settings.resolveDns

const val POLL_MS = 1000L

/** While the first handshake is awaited the tunnel is asked more often: it usually comes in well under a second, and the screen should not lag behind it. */
const val FAST_POLL_MS = 150L
const val FAST_POLL_WINDOW_MS = 10_000L

/** Consecutive failed probes before the card says the tunnel carries nothing: one timeout is just a bad second. */
const val RECHECK_FAILS = 2

/** No handshake this long after connecting: parameters changed on the server while we were away. */
const val STALE_FIRST_MS = 30_000L

/** After a change of network the tunnel has this long to hear from its server through the new one, or it is brought up again. */

const val NO_TRAFFIC_MESSAGE =
    "Рукопожатие есть, но через туннель ничего не проходит: проверка связи не удалась несколько раз подряд. Переподключитесь"
const val NO_NETWORK_MESSAGE = "Нет сети: туннель восстановится сам, когда она появится"
const val BUSY_MESSAGE = "Дождитесь завершения текущей операции"

/**
 * Connects, switches and watches the tunnel: what the desktop's TunnelManager does, on top of a [TunnelBackend]
 * (the VPN service). Not thread-safe by itself: call it from the one dispatcher [scope] runs on.
 */
class TunnelManager(
    private val scope: CoroutineScope,
    private val backend: TunnelBackend,
    private val repo: TunnelRepository,
    private val log: LogStore,
    private val probe: ProbeFn,
    private val settings: () -> UiSettings,
    private val hooks: TunnelHooks = TunnelHooks(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var active: ActiveTunnel? = null
    private val states = HashMap<String, TunnelState>()
    private var pollJob: Job? = null
    private var busy = false
    private var switching = false
    private var hadHandshake = false
    private var connectedAt = 0L

    /** When the current handshake streak began (epoch ms); 0 while there is no fresh handshake. */
    private var upSince = 0L

    /** Periodic probe of a live tunnel: when it last started (0 = none yet), whether one runs, failures in a row. */
    private var recheckedAt = 0L
    private var rechecking = false
    private var recheckFails = 0
    private var staleNotified = false

    private val _state = MutableStateFlow(snapshot())
    val state: StateFlow<AppState> = _state

    init {
        // «Нет сети» appears and goes by itself.
        scope.launch { backend.networkAvailable.drop(1).collect { push() } }
    }

    fun snapshot(): AppState {
        val tunnels = repo.tunnels()
        return AppState(
            tunnels = tunnels,
            states = tunnels.associate { it.id to (states[it.id] ?: TunnelState(it.id, TunnelStatus.DOWN)) },
            activeId = active?.id,
            busy = busy,
            switching = switching,
            degraded = when {
                active == null -> null
                !backend.networkAvailable.value -> NO_NETWORK_MESSAGE
                recheckFails >= RECHECK_FAILS -> NO_TRAFFIC_MESSAGE
                else -> null
            },
        )
    }

    /** The list of tunnels changed (an import, a removal): publish it. */
    fun refresh() = push()

    /** Connects, or switches to [id] when another tunnel is running. */
    suspend fun connect(id: String) {
        check(!busy) { BUSY_MESSAGE }
        if (active?.id == id) return
        start(id)
    }

    /** Brings the running tunnel up again from scratch. */
    suspend fun reconnect() {
        check(!busy) { BUSY_MESSAGE }
        val current = checkNotNull(active) { "Туннель не подключён" }
        start(current.id)
    }

    suspend fun disconnect(id: String) {
        check(!busy) { BUSY_MESSAGE }
        val current = active?.takeIf { it.id == id } ?: return
        busy = true
        push()
        log.info("Отключение…")
        try {
            backend.down(current)
            stopPolling()
            active = null
            set(id, TunnelStatus.DOWN)
            log.info("Туннель остановлен")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Failed: the tunnel may still be up, so keep reporting it.
            val message = e.message ?: e.toString()
            log.error("Не удалось отключить: $message")
            states[id] = (states[id] ?: TunnelState(id, TunnelStatus.DOWN)).copy(error = message)
        } finally {
            busy = false
            push()
        }
    }

    fun isActive(id: String): Boolean = active?.id == id

    /**
     * The physical network changed. The handshake stays «fresh» for minutes and says nothing about the new path, so the tunnel is
     * brought up again from scratch on it. Not tied to the caller: a later change of network must not cut the reconnect off halfway.
     */
    fun networkChanged() {
        if (active == null) return
        // A connect under way comes up on the new network by itself.
        if (busy) return
        log.info("Сеть изменилась — переподключаюсь")
        scope.launch {
            try {
                reconnect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Не удалось переподключиться: ${e.message ?: e}")
            }
        }
    }

    /** A tunnel was removed. */
    fun forget(id: String) {
        states.remove(id)
        push()
    }

    /** The service reports that the system took the VPN away (another VPN started, or the user revoked it). */
    fun onRevoked(reason: String) {
        val current = active ?: return
        stopPolling()
        active = null
        set(current.id, TunnelStatus.DOWN)
        log.warn(reason)
        push()
    }

    fun dispose() = stopPolling()

    private suspend fun start(id: String) {
        check(repo.tunnels().any { it.id == id }) { "Туннель не найден" }
        // Only awaited when there is a hook: without one a connect must start on the very call.
        if (hooks.beforeConnect != null) beforeConnect(id)
        // Re-read: the hook may have brought newer settings.
        val stored = checkNotNull(repo.tunnels().find { it.id == id }) {
            "Этого сервера больше нет: мастер-ключ его убрал или был отозван"
        }
        val secrets = checkNotNull(repo.secrets(id)) { "Ключи туннеля не найдены в хранилище — импортируйте ссылку заново" }
        val tunnel = stored.copy(dns = resolveDns(stored.dns, settings()))

        val previous = active
        val label = "«${tunnel.name}» (${tunnel.endpoint}, ${detectAwgVersion(tunnel.awg).label})"
        busy = true
        switching = previous != null
        if (previous != null) {
            stopPolling()
            active = null
            set(previous.id, TunnelStatus.DOWN)
            log.info(if (previous.id == id) "Переподключение к $label…" else "Переключение на $label…")
        } else {
            log.info("Подключение к $label…")
        }
        hadHandshake = false
        staleNotified = false
        upSince = 0
        resetHealth()
        set(id, TunnelStatus.CONNECTING)
        push()
        try {
            connectedAt = now()
            val up = backend.up(tunnel, secrets, replace = previous != null)
            active = up
            log.info("Интерфейс ${up.iface} поднят, жду рукопожатия")
            startPolling()
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserCancelledException) {
            log.info(if (previous != null) "Переключение отменено пользователем" else "Подключение отменено пользователем")
            set(id, TunnelStatus.DOWN)
        } catch (e: Exception) {
            val message = e.message ?: e.toString()
            log.error("Не удалось подключиться: $message")
            set(id, TunnelStatus.ERROR, error = message)
            // A failed switch leaves nothing running: the backend tears the old tunnel down with the new one.
            if (previous != null) log.warn("Прежний туннель остановлен — VPN выключен")
        } finally {
            busy = false
            switching = false
            push()
        }
    }

    private suspend fun beforeConnect(id: String) {
        val hook = hooks.beforeConnect ?: return
        busy = true
        push()
        try {
            hook(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Не удалось обновить настройки перед подключением: ${e.message ?: e}")
        } finally {
            busy = false
        }
    }

    private fun resetHealth() {
        recheckedAt = 0
        recheckFails = 0
    }

    private fun set(id: String, status: TunnelStatus, error: String? = null, stats: org.maeneko.senawg.core.config.TunnelStats? = null, since: Long? = null) {
        states[id] = TunnelState(id, status, error, stats, since)
    }

    private fun push() {
        _state.value = snapshot()
    }

    /** One end-to-end probe per connection; the result only goes to the journal. */
    private suspend fun checkConnectivity(current: ActiveTunnel) {
        try {
            val result = probe { backend.stats(current) }
            if (active?.id != current.id) return // disconnected meanwhile
            for (line in describeProbe(result)) log.add(line.level, LogSource.APP, line.message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Проверка связи не выполнена: ${e.message ?: e}")
        }
    }

    /** While the handshake is fresh, probes again every `recheckSec`; only a change of verdict reaches the journal. */
    private fun recheckConnectivity(current: ActiveTunnel, nowMs: Long) {
        val every = settings().recheckSec * 1000L
        if (every == 0L || rechecking || nowMs - recheckedAt < every) return
        recheckedAt = nowMs
        rechecking = true
        scope.launch {
            try {
                val result = probe { backend.stats(current) }
                if (active?.id != current.id) return@launch
                val wasDown = recheckFails >= RECHECK_FAILS
                recheckFails = if (result.carries) 0 else recheckFails + 1
                if (recheckFails == RECHECK_FAILS) log.warn(NO_TRAFFIC_MESSAGE)
                else if (wasDown && recheckFails == 0) log.info("Через туннель снова всё проходит")
                push()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // a probe that could not run says nothing about the tunnel
            } finally {
                rechecking = false
            }
        }
    }

    /** Once per connection, when the tunnel lost its handshake or has waited too long for the first. */
    private fun notifyStale(id: String, hadHandshake: Boolean) {
        val hook = hooks.onStale ?: return
        if (staleNotified) return
        if (!hadHandshake && now() - connectedAt < STALE_FIRST_MS) return
        staleNotified = true
        scope.launch {
            try {
                hook(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Не удалось обновить настройки: ${e.message ?: e}")
            }
        }
    }

    private fun startPolling() {
        stopPolling()
        pollJob = scope.launch {
            while (isActive) {
                poll()
                delay(if (!hadHandshake && now() - connectedAt < FAST_POLL_WINDOW_MS) FAST_POLL_MS else POLL_MS)
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun poll() {
        val current = active ?: return
        if (busy) return
        try {
            val stats = backend.stats(current)
            val nowMs = now()
            val fresh = isHandshakeFresh(stats, nowMs / 1000)
            if (fresh && !hadHandshake) {
                upSince = nowMs
                log.info("Рукопожатие выполнено, проверяю связь…")
                recheckedAt = nowMs
                scope.launch { checkConnectivity(current) }
            }
            if (!fresh && hadHandshake) log.warn("Рукопожатие устарело — сервер не отвечает")
            if (fresh) staleNotified = false else notifyStale(current.id, hadHandshake)
            if (!fresh) upSince = 0
            hadHandshake = fresh
            set(current.id, if (fresh) TunnelStatus.UP else TunnelStatus.CONNECTING, stats = stats, since = if (fresh && upSince != 0L) upSince else null)
            if (fresh) recheckConnectivity(current, nowMs)
            if (active !== current) return // disconnected or switched meanwhile
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The engine is gone underneath us.
            stopPolling()
            active = null
            log.error("Туннель остановился неожиданно")
            set(current.id, TunnelStatus.ERROR, error = "Туннель остановился неожиданно")
        }
        push()
    }
}
