package org.maeneko.senawg.core.sen

import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.config.VpnLinkError
import org.maeneko.senawg.core.config.lenientBase64
import org.maeneko.senawg.core.config.toHex
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.failureLine
import org.maeneko.senawg.core.log.LogStore
import org.maeneko.senawg.core.tunnel.ConnectRefused

/** How often every master key is asked for its settings, besides at start and before each connect. */
const val SEN_POLL_MS = 15 * 60_000L
private const val FIRST_POLL_MS = 5_000L

/** Keys are not all asked in the same second: a tick may be stretched by this share either way. */
private const val POLL_JITTER = 0.1

/** No key is asked more often than this, whatever asks it (a resume, a returned network). */
private const val POLL_MIN_MS = 60_000L

/** A tick of [intervalMs] stretched by up to ±[POLL_JITTER] ([random] returns 0.0..1.0; 0.5 keeps it as it is). */
fun jittered(intervalMs: Long, random: () -> Double): Long {
    val share = 1.0 - POLL_JITTER + 2 * POLL_JITTER * random().coerceIn(0.0, 1.0)
    return Math.round(intervalMs * share)
}

/** A pasted link is peeked at while the person watches: better no number than a long wait for one. */
private const val PEEK_MS = 4_000

/** Before a connect the answer is worth having, but not worth keeping the person waiting for. */
private const val BEFORE_CONNECT_MS = 5_000L

/** A refresh already under way is waited for before a connect, but the connect is not held up longer than this. */
private const val BEFORE_CONNECT_WAIT_MS = 15_000L

/** How often the timer notices a key that was added, removed or revoked. */
private const val TIMERS_RECONCILE_MS = 60_000L

/** A key that was checked this recently is not asked again before a connect: the settings it has are the server's. */
private const val FRESH_MS = 60_000L

/** A dead tunnel is fixed by fetching the settings, but not by hammering the server. */
private const val STALE_RETRY_MS = 2 * 60_000L

/**
 * Without a word from the key's server its servers go on working this long after its last answer; then not until it answers
 * again. A device unbound in the panel while it could not hear about it does not keep the key for good.
 */
const val OFFLINE_GRACE_MS = 3 * 24 * 60 * 60_000L

/** The key's server has not answered for longer than [OFFLINE_GRACE_MS]: its servers do not work. [Subscription.checkedAt] is its last answer. */
fun outOfGrace(status: SubscriptionStatus, checkedAt: Long, now: Long): Boolean =
    status == SubscriptionStatus.OFFLINE && now - checkedAt >= OFFLINE_GRACE_MS

/** What the manager asks of the tunnel manager. */
interface TunnelControl {
    fun isActive(id: String): Boolean
    suspend fun connect(id: String)
    suspend fun disconnect(id: String)
    suspend fun reconnect()
    fun forget(id: String)
}

/** What the manager needs from the rest of the app; everything else it reaches through the stores. */
class SenHost(
    val request: suspend (SenServer, SenRequest) -> SenResponse,
    val crypto: SenCrypto,
    val subs: SubscriptionStore,
    val tunnels: SenTunnels,
    val secrets: SenSecrets,
    val control: TunnelControl,
    val log: LogStore,
    val version: String,
    val platform: String = "android",
    val now: () -> Long = System::currentTimeMillis,
    /** The id under which this device registers with a key whose signing key is the argument. */
    val deviceId: (signPub: ByteArray) -> String,
    val deviceName: () -> String,
)

/** What the screens read: no secrets, no addresses. */
data class SenState(
    val subscriptions: List<SubscriptionView> = emptyList(),
    /** The MA7 accounts for «Профиль»: the ones kept, and any a key names. */
    val accounts: List<String> = emptyList(),
    /** The keys revoked since the start, newest last. */
    val revoked: List<RevokedKey> = emptyList(),
)

/** `REKEYED`: applied, and the device key was replaced too — a running tunnel of it cannot go on. */
enum class SenOutcome { SAME, PENDING, APPLIED, REKEYED, FAILED }

class ImportedKey(val tunnel: Tunnel, val bindings: KeyBindings?)

private val base64 = Base64.getEncoder()
private val base64Url = Base64.getUrlEncoder().withoutPadding()

private fun sha(text: String) = sha256(text.toByteArray(Charsets.UTF_8)).toHex()

/** A lone server is called by its own name; among several, each is marked with the key's name too. */
private fun tunnelName(keyName: String, servers: List<SenServerConfig>, s: SenServerConfig) =
    if (servers.size > 1) "$keyName · ${s.name}" else s.name

/**
 * The master keys (sen://) of this device: registering with them, keeping the tunnels they describe current and
 * letting go of them. A port of the desktop's sen/manager.ts; the exchange itself is [SenHost.request].
 */
class SenManager(
    private val scope: CoroutineScope,
    private val host: SenHost,
    /** Where the tick's jitter comes from; fixed in the tests so the schedule can be checked. */
    private val random: () -> Double = { Random.nextDouble() },
) {
    private val crypto = host.crypto

    /** Master keys whose server has newer settings than a running tunnel uses (applied on the next connect). */
    private val pending = HashSet<String>()

    /** One exchange with a given master key at a time: a refresh must not interleave with a rekey. */
    private val locks = HashMap<String, Mutex>()

    /** The refresh of a key that is under way now: another caller joins it instead of sending a second request. */
    private class Slot(val deferred: CompletableDeferred<SenOutcome>, val owner: Boolean)

    private val inflightLock = Any()
    private val inflight = HashMap<String, CompletableDeferred<SenOutcome>>()

    /** When each key was last asked by a poll, for the per-key minimum between them. */
    private val pollLock = Any()
    private val lastPoll = HashMap<String, Long>()

    private val lastStaleTry = HashMap<String, Long>()
    private val revokedKeys = ArrayList<RevokedKey>()
    private var pollJob: Job? = null

    private val _state = MutableStateFlow(SenState())
    val state: StateFlow<SenState> = _state

    init {
        changed()
    }

    private fun changed() {
        val subs = host.subs.list()
        _state.value = SenState(
            subscriptions = subs.map {
                SubscriptionView(it.id, it.name, it.status, it.id in pending, !it.tls, it.checkedAt, it.login, it.limits)
            },
            accounts = (host.subs.accounts() + subs.mapNotNull { it.login }).distinct(),
            revoked = revokedKeys.toList(),
        )
    }

    // ── For the screens ─────────────────────────────────────────────────────

    /** Reads a link and says what is in it; nothing is sent, so no device slot is spent. */
    fun preview(link: String): MasterKeyPreview {
        val l = decodeSenLink(link)
        return MasterKeyPreview(l.name, addrString(l.addrs[0]), l.tls)
    }

    // ── Adding and removing ─────────────────────────────────────────────────

    /**
     * How many of the key's slots are taken, asked before anything is registered. Null when the server cannot say
     * (an older one) or does not answer soon: the screen then has nothing to show, and the key can still be added.
     */
    suspend fun peek(link: String): KeyBindings? {
        val l = decodeSenLink(link)
        return try {
            val res = host.request(
                SenServer(l.addrs, l.tls, l.tlsPin, l.signPub),
                SenRequest("POST", "/sub/v1/peek", buildJsonObject { put("sub", base64Url.encodeToString(l.secret)) }, version = host.version, timeoutMs = PEEK_MS),
            )
            bindingsOf(res.data)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun bindingsOf(data: JsonObject): KeyBindings? {
        val used = data["devices"].integer()
        val limit = data["device_limit"].integer()
        return if (used != null && limit != null && limit > 0) KeyBindings(used.toInt(), limit.toInt()) else null
    }

    /**
     * Registers this device with the master key: it makes its own WireGuard and auth keys, sends only the public
     * halves, and gets the servers back. Returns the first one.
     */
    suspend fun import(link: String): ImportedKey {
        val l = decodeSenLink(link)
        val linkId = sha256(l.signPub + l.secret).toHex()
        val known = host.subs.list().find { it.linkId == linkId }
        if (known != null) {
            // The same link again, now with the account after «#» (or its access token): nothing to register, only
            // the login to take.
            val first = host.tunnels.list().find { it.source?.subId == known.id }
            val login = l.login?.let { resolveLogin(it) }
            if (login == null || login == known.login || first == null) throw VpnLinkError(ErrorCode.KEY_14)
            host.subs.save(known.copy(login = login))
            adoptAccount(login)
            host.log.info("Мастер-ключ «${known.name}»: привязан аккаунт MA7")
            changed()
            return ImportedKey(first, null)
        }

        val id = java.util.UUID.randomUUID().toString()
        val login = l.login?.let { resolveLogin(it) }
        val wg = crypto.wgKeyPair()
        val seed = crypto.ed25519Seed()
        val authPub = crypto.ed25519Public(seed)
        // Before anything is sent: no place to keep the key means no point in taking a slot.
        host.secrets.put(authKeyId(id), TunnelSecrets(base64.encodeToString(seed)))

        val server = SenServer(l.addrs, l.tls, l.tlsPin, l.signPub)
        var ts = 0L
        var device = -1
        val saved = ArrayList<String>()
        val nextTs: () -> Long = { maxOf(host.now() / 1000, ts + 1).also { ts = it } }
        val sign: suspend (String) -> ByteArray = { crypto.ed25519Sign(seed, it.toByteArray(Charsets.UTF_8)) }
        try {
            val res = host.request(
                server,
                SenRequest(
                    method = "POST",
                    path = "/sub/v1/register",
                    body = buildJsonObject {
                        put("sub", base64Url.encodeToString(l.secret))
                        put("device_id", host.deviceId(l.signPub))
                        put("device_name", host.deviceName())
                        put("platform", host.platform)
                        put("pub_key", wg.publicKey)
                        put("auth_pub", base64Url.encodeToString(authPub))
                        put("version", host.version)
                    },
                    sign = sign,
                    nextTs = nextTs,
                    version = host.version,
                ),
            )
            device = res.data["device"].integer()?.toInt() ?: throw VpnLinkError(ErrorCode.KEY_03, detail = "нет номера устройства")
            val cfg = parseSenConfig(res.data["config"])
            if (cfg.servers.isEmpty()) throw VpnLinkError(ErrorCode.KEY_15)

            val name = l.name.ifEmpty { cfg.servers[0].name }
            val tunnels = LinkedHashMap<Int, TunnelRef>()
            var firstTunnel: Tunnel? = null
            for (s in cfg.servers) {
                val parsed = configToParsed(s, wg.privateKey, tunnelName(name, cfg.servers, s))
                val tunnel = host.tunnels.add(parsed.copy(tunnel = parsed.tunnel.copy(source = org.maeneko.senawg.core.config.TunnelSource("sen", id, s.id))))
                saved += tunnel.id
                if (firstTunnel == null) firstTunnel = tunnel
                tunnels[s.id] = TunnelRef(tunnel.id, sha(s.psk))
            }
            host.subs.save(
                Subscription(
                    id = id,
                    linkId = linkId,
                    name = name,
                    addrs = l.addrs.map { StoredAddr(it.host, it.port) },
                    tls = l.tls,
                    tlsPin = l.tlsPin?.let { base64.encodeToString(it) },
                    signPub = base64.encodeToString(l.signPub),
                    device = device,
                    lastTs = ts,
                    appliedRev = cfg.rev,
                    endpoints = cfg.endpoints,
                    limits = cfg.limits,
                    status = SubscriptionStatus.OK,
                    checkedAt = host.now(),
                    tunnels = tunnels,
                    login = login,
                ),
            )
            if (login != null) adoptAccount(login)
            host.log.info("Добавлен мастер-ключ «$name»: серверов ${cfg.servers.size}, устройство $device")
            changed()
            // The register answer says how many slots are taken, for the screen to show the one just used. A server
            // that does not say (an older one) is not a failure: there is just no bar to show.
            return ImportedKey(firstTunnel!!, bindingsOf(res.data))
        } catch (e: Exception) {
            // Whatever was half done comes back out, and the slot the server may have given goes back too.
            withContext(NonCancellable) {
                for (t in saved) runCatching { host.tunnels.remove(t) }
                runCatching { host.secrets.remove(authKeyId(id)) }
                if (device >= 0) {
                    withTimeoutOrNull(BEFORE_CONNECT_MS) {
                        runCatching {
                            host.request(
                                server,
                                SenRequest("DELETE", "/sub/v1/device", device = device, sign = sign, nextTs = nextTs, version = host.version),
                            )
                        }
                    }
                }
            }
            throw e
        }
    }

    /**
     * «Профиль» → «Выйти»: the account leaves this device, and the keys that name it stop naming it. The keys, their
     * servers and the binding of this device stay; pasting the link with «#login» again brings it back.
     */
    fun logout(login: String) {
        val kept = host.subs.accounts()
        if (login in kept) host.subs.saveAccounts(kept.filter { it != login })
        for (sub in host.subs.list().filter { it.login == login }) {
            host.subs.save(sub.copy(login = null))
            host.log.info("Мастер-ключ «${sub.name}»: аккаунт MA7 отвязан от приложения")
        }
        changed()
    }

    /**
     * «Отвязать»: the server forgets this device (best effort), and the servers and keys leave this device. The
     * account the key named stays in «Профиль».
     */
    suspend fun removeSubscription(id: String) {
        val sub = subscription(id) ?: return
        if (sub.tunnels.values.any { host.control.isActive(it.tunnelId) }) throw AppError(ErrorCode.TUN_03)
        locked(id) {
            if (sub.status != SubscriptionStatus.REVOKED) {
                val released = withTimeoutOrNull(BEFORE_CONNECT_MS) {
                    try {
                        call(sub, "DELETE", "/sub/v1/device")
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                } ?: false
                if (!released) host.log.warn("Сервер не подтвердил отвязку устройства «${sub.name}» — слот можно освободить в панели")
            }
            takeOff(sub)
            host.log.info("Удалён мастер-ключ «${sub.name}»")
        }
        changed()
    }

    /** «Ключ»: who else is bound to this master key. Read-only; a device can only unbind itself. */
    suspend fun devices(id: String): KeyDevices {
        val sub = subscription(id) ?: throw AppError(ErrorCode.KEY_16)
        val data = try {
            locked(id) { call(sub, "GET", "/sub/v1/devices") }.data
        } catch (e: SenError) {
            if (e.server == SenErrorCode.UNAUTHORIZED || e.server == SenErrorCode.REVOKED) failed(sub, e)
            // A server from before the tab has no such route, and says «not found» to it.
            if (e.server == SenErrorCode.NOT_FOUND) throw AppError(ErrorCode.KEY_17)
            throw e
        }
        val list = data["devices"] as? JsonArray ?: throw SenError(SenErrorCode.BAD_RESPONSE, "devices")
        val devices = list.mapNotNull { el ->
            val r = el as? JsonObject ?: return@mapNotNull null
            val dev = r["id"].finite()?.toInt() ?: return@mapNotNull null
            KeyDevice(
                id = dev,
                name = r["name"].string() ?: "",
                platform = r["platform"].string() ?: "",
                version = r["version"].string() ?: "",
                createdAt = r["created_at"].finite()?.toLong() ?: 0,
                lastSeen = r["last_seen"].finite()?.toLong(),
                // The server says who asked; the device number this device holds is the same fact, twice told.
                current = (r["current"] as? JsonPrimitive)?.content == "true" || dev == sub.device,
            )
        }
        changed()
        return KeyDevices(data["device_limit"].finite()?.toInt() ?: devices.size, devices)
    }

    // ── Keeping the settings current ────────────────────────────────────────

    /**
     * Asks the server for the settings and applies what changed. [force]: a connection is about to be made (or
     * remade) anyway, so a running tunnel of this key may be updated too. Never throws: the outcome is the
     * subscription's status.
     *
     * A refresh already under way for the key is joined rather than sent again: a tick, a screen and a connect that
     * meet on one key cost the server one request.
     */
    suspend fun refresh(id: String, force: Boolean = false): SenOutcome {
        var retry = force
        while (true) {
            val slot = synchronized(inflightLock) {
                val running = inflight[id]
                if (running != null) Slot(running, false)
                else Slot(CompletableDeferred<SenOutcome>().also { inflight[id] = it }, true)
            }
            if (!slot.owner) {
                // A poll that met a running tunnel only has the new settings waiting; a connect needs them applied.
                val outcome = slot.deferred.await()
                if (!retry || outcome != SenOutcome.PENDING) return outcome
                retry = false
                continue
            }
            // Off the caller: a wait that times out must not cut a rekey off halfway and lose the device its key.
            val work = scope.async { runRefresh(id, force, slot.deferred) }
            try {
                return work.await()
            } catch (e: CancellationException) {
                // The scope itself is gone, so the job never ran and never cleaned up: no one is left waiting on it.
                if (work.isCancelled) {
                    release(id, slot.deferred)
                    slot.deferred.complete(SenOutcome.FAILED)
                }
                throw e
            }
        }
    }

    private suspend fun runRefresh(id: String, force: Boolean, slot: CompletableDeferred<SenOutcome>): SenOutcome {
        try {
            val result = locked(id) {
                val sub = subscription(id) ?: return@locked SenOutcome.FAILED
                try {
                    val res = call(sub, "GET", "/sub/v1/config")
                    val outcome = apply(id, parseSenConfig(res.data["config"]), force)
                    patch(id) { it.copy(status = SubscriptionStatus.OK, checkedAt = host.now()) }
                    outcome
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed(sub, e)
                    SenOutcome.FAILED
                }
            }
            changed()
            // Outside the lock: reconnecting comes back here for the settings (beforeConnect). A forced refresh is part
            // of a connect that is being made anyway, and leaves that to its caller.
            if (result == SenOutcome.REKEYED && !force) runCatching { host.control.reconnect() }
            release(id, slot)
            slot.complete(result)
            return result
        } catch (e: Throwable) {
            // A caller that was cut off does not leave the ones waiting for it hanging: the answer is «nothing came».
            release(id, slot)
            slot.complete(SenOutcome.FAILED)
            throw e
        }
    }

    private fun release(id: String, slot: CompletableDeferred<SenOutcome>) {
        synchronized(inflightLock) { if (inflight[id] === slot) inflight.remove(id) }
    }

    /** Whether a refresh of the key is under way: a connect waits for it instead of asking for a second one. */
    private fun refreshing(id: String): Boolean = synchronized(inflightLock) { inflight.containsKey(id) }

    private suspend fun failed(sub: Subscription, err: Throwable) {
        val message = err.message ?: err.toString()
        if (err is SenError && err.server == SenErrorCode.REVOKED) {
            // 410 is final (the device ids are never reused): the peer is off the servers, the key cannot come back.
            // Its servers leave this device; the account, if the key named one, stays for «Профиль».
            for (t in sub.tunnels.values) if (host.control.isActive(t.tunnelId)) runCatching { host.control.disconnect(t.tunnelId) }
            // Still up (a connect is under way and the tunnels cannot be touched): not pulled out from under the person.
            // The key shows as revoked, and «Проверить снова» hears the 410 again and finishes this.
            if (sub.tunnels.values.any { host.control.isActive(it.tunnelId) }) {
                patch(sub.id) { it.copy(status = SubscriptionStatus.REVOKED, checkedAt = host.now()) }
                host.log.warn("Мастер-ключ «${sub.name}» отозван: сервер удалил это устройство")
                return
            }
            takeOff(sub)
            revokedKeys += RevokedKey(sub.id, sub.name, host.now())
            host.log.warn("Мастер-ключ «${sub.name}» отозван: сервер удалил это устройство. Его серверы убраны с телефона")
            return
        }
        // Possibly the clock (the signature is out of its window), so the key and its servers stay.
        if (err is SenError && (err.server == SenErrorCode.UNAUTHORIZED || err.server == SenErrorCode.NOT_FOUND)) {
            patch(sub.id) { it.copy(status = SubscriptionStatus.REVOKED, checkedAt = host.now()) }
            host.log.warn("Мастер-ключ «${sub.name}»: сервер не узнаёт это устройство (отозвано в панели, а если нет — проверьте время на телефоне)")
            return
        }
        patch(sub.id) { it.copy(status = SubscriptionStatus.OFFLINE) }
        host.log.warn("Мастер-ключ «${sub.name}»: не удалось получить настройки — $message")
        if (!outOfGrace(SubscriptionStatus.OFFLINE, sub.checkedAt, host.now())) return
        // Past the grace: a running server of the key goes down (a connect under way is refused in beforeConnect instead).
        val running = sub.tunnels.values.filter { host.control.isActive(it.tunnelId) }
        for (t in running) runCatching { host.control.disconnect(t.tunnelId) }
        if (running.isNotEmpty()) host.log.warn(failureLine(offGrace(sub.name)))
    }

    private fun offGrace(name: String) = ConnectRefused(ErrorCode.KEY_21, "Мастер-ключ «$name»")

    /**
     * Brings the tunnels of the key to the config the server just sent. A running tunnel is left alone when the
     * handshake is alive: the person keeps their connection, and the new settings wait for the next one.
     */
    private suspend fun apply(id: String, incoming: SenConfig, force: Boolean): SenOutcome {
        var cfg = incoming
        val sub = subscription(id)!!
        val running = sub.tunnels.values.any { host.control.isActive(it.tunnelId) }

        // Kept before the early return on an unchanged rev: `used_bytes` grows while the rev stays, so a refresh must
        // still update it. An answer without the block clears the stored one — the server stopped limiting the key.
        patch(id) { it.copy(limits = incoming.limits) }

        val known = cfg.servers.map { it.id }.toSet()
        val vanished = sub.tunnels.keys.filter { it !in known }

        if (cfg.rev == sub.appliedRev && !cfg.rekey) {
            sweep(id, vanished)
            patch(id) { it.copy(endpoints = cfg.endpoints) }
            pending -= id
            return SenOutcome.SAME
        }
        // A rekey cannot wait: the server has asked for a new key, and holding on to the old one helps no one.
        if (running && !force && !cfg.rekey) {
            pending += id
            patch(id) { it.copy(endpoints = cfg.endpoints) }
            host.log.info("Мастер-ключ «${sub.name}»: сервер обновил настройки — они применятся при следующем подключении")
            return SenOutcome.PENDING
        }

        val first = sub.tunnels.values.firstOrNull()
        var privateKey = first?.let { host.secrets.get(it.tunnelId)?.privateKey }
        var rekeyed = false
        // Without the device's private key (the secret store was lost) the tunnels cannot be rebuilt as they are, so
        // a new pair is made, as the server's own rekey allows.
        if (cfg.rekey || privateKey == null) {
            val pair = crypto.wgKeyPair()
            val res = call(sub, "POST", "/sub/v1/rekey", buildJsonObject { put("pub_key", pair.publicKey) })
            cfg = parseSenConfig(res.data["config"])
            privateKey = pair.privateKey
            rekeyed = true
        }

        val tunnels = LinkedHashMap<Int, TunnelRef>()
        for (s in cfg.servers) {
            val existing = sub.tunnels[s.id]
            val parsed = configToParsed(s, privateKey!!, tunnelName(sub.name, cfg.servers, s))
            val source = org.maeneko.senawg.core.config.TunnelSource("sen", id, s.id)
            val pskHash = sha(s.psk)
            if (existing != null) {
                val keysChanged = rekeyed || existing.pskHash != pskHash
                host.tunnels.update(parsed.tunnel.copy(id = existing.tunnelId, source = source), if (keysChanged) parsed.secrets else null)
                tunnels[s.id] = TunnelRef(existing.tunnelId, pskHash)
            } else {
                val added = host.tunnels.add(parsed.copy(tunnel = parsed.tunnel.copy(source = source)))
                tunnels[s.id] = TunnelRef(added.id, pskHash)
            }
        }
        for (n in vanished) sub.tunnels[n]?.let { tunnels[n] = it }
        patch(id) { it.copy(appliedRev = cfg.rev, endpoints = cfg.endpoints, tunnels = tunnels, limits = cfg.limits) }
        sweep(id, vanished)
        pending -= id
        host.log.info("Мастер-ключ «${sub.name}»: настройки обновлены${if (rekeyed) ", ключ устройства заменён" else ""}")

        return if (rekeyed && running) SenOutcome.REKEYED else SenOutcome.APPLIED
    }

    /** Servers the key no longer has: their cards go, once they are not the running tunnel. */
    private fun sweep(id: String, vanished: List<Int>) {
        val sub = subscription(id) ?: return
        val tunnels = LinkedHashMap(sub.tunnels)
        for (n in vanished) {
            val t = tunnels[n] ?: continue
            if (host.control.isActive(t.tunnelId)) continue
            runCatching { host.tunnels.remove(t.tunnelId) }
            host.control.forget(t.tunnelId)
            tunnels.remove(n)
        }
        if (tunnels.size != sub.tunnels.size) patch(id) { it.copy(tunnels = tunnels) }
    }

    // ── Hooks of the tunnel manager ─────────────────────────────────────────

    /**
     * Before a connect: the newest settings, if the server answers quickly; otherwise the ones already saved. A
     * refresh that is under way is waited for (it may be the rekey that replaces the device key), but no longer than
     * [BEFORE_CONNECT_WAIT_MS]: the connect must not hang on it.
     */
    suspend fun beforeConnect(tunnelId: String) {
        val sub = subscriptionOf(tunnelId) ?: return
        if (sub.status == SubscriptionStatus.REVOKED) return
        if (refreshing(sub.id)) {
            withTimeoutOrNull(BEFORE_CONNECT_WAIT_MS) { refresh(sub.id, force = true) }
        } else {
            if (sub.status == SubscriptionStatus.OK && host.now() - sub.checkedAt < FRESH_MS) return
            // The refresh goes on in the background past the wait: a rekey cut off halfway would lose the device its key.
            val work = scope.async { refresh(sub.id, force = true) }
            withTimeoutOrNull(BEFORE_CONNECT_MS) { work.await() }
        }
        val now = subscription(sub.id) ?: return
        if (outOfGrace(now.status, now.checkedAt, host.now())) throw offGrace(now.name)
    }

    /**
     * The handshake of a master key's tunnel is gone (or never came). The usual reason is that the server's settings
     * changed under it, so fetch them. The request leaves by the physical network, around the tunnel, so the tunnel
     * need not be taken down for it.
     */
    suspend fun onStale(tunnelId: String) {
        val sub = subscriptionOf(tunnelId) ?: return
        if (sub.status == SubscriptionStatus.REVOKED) return
        val now = host.now()
        if (now - (lastStaleTry[sub.id] ?: 0) < STALE_RETRY_MS) return
        lastStaleTry[sub.id] = now

        val outcome = refresh(sub.id, force = true)
        // Revoked for good, and gone along with its tunnels: nothing left to bring back up.
        if (subscription(sub.id) == null) return
        if (outcome == SenOutcome.APPLIED || outcome == SenOutcome.REKEYED) runCatching { host.control.reconnect() }
    }

    // ── Timers ──────────────────────────────────────────────────────────────

    /**
     * Asks every key that is not revoked for its settings now, at most once a minute per key. Whatever asks (the
     * screen coming back, the network returning), a second call inside the window is a no-op: the answers are the
     * same, and the server should not hear the same question twice. Does not wait for the answers.
     */
    fun pollNow(reason: String) {
        val now = host.now()
        val due = synchronized(pollLock) {
            host.subs.list()
                .filter { it.status != SubscriptionStatus.REVOKED }
                .filter { now - (lastPoll[it.id] ?: (now - POLL_MIN_MS)) >= POLL_MIN_MS }
                .onEach { lastPoll[it.id] = now }
        }
        if (due.isEmpty()) return
        host.log.info("Обновляю ключи: $reason")
        for (s in due) scope.launch { refresh(s.id) }
    }

    fun start() {
        dispose()
        pollJob = scope.launch {
            delay(FIRST_POLL_MS)
            // One tick per key: each draws its own jitter, so the devices do not all ask the server in the same second.
            val timers = HashMap<String, Job>()
            while (isActive) {
                val live = host.subs.list().filter { it.status != SubscriptionStatus.REVOKED }
                for (s in live) if (timers[s.id]?.isActive != true) timers[s.id] = launch { tick(s.id) }
                timers.entries.removeAll { (id, job) ->
                    live.none { it.id == id }.also { if (it) job.cancel() }
                }
                delay(TIMERS_RECONCILE_MS)
            }
        }
    }

    private suspend fun tick(id: String) {
        while (true) {
            val sub = subscription(id) ?: return
            if (sub.status == SubscriptionStatus.REVOKED) return
            synchronized(pollLock) { lastPoll[id] = host.now() }
            refresh(id)
            delay(jittered(SEN_POLL_MS, random))
        }
    }

    /** Asks every key that is not revoked for its settings, one after another: the background job's whole work. */
    suspend fun refreshAll() {
        for (s in host.subs.list()) if (s.status != SubscriptionStatus.REVOKED) refresh(s.id)
    }

    fun dispose() {
        pollJob?.cancel()
        pollJob = null
    }

    // ── Plumbing ────────────────────────────────────────────────────────────

    private fun subscription(id: String) = host.subs.list().find { it.id == id }

    private fun subscriptionOf(tunnelId: String): Subscription? {
        val subId = host.tunnels.list().find { it.id == tunnelId }?.source?.subId ?: return null
        return subscription(subId)
    }

    /** The servers, keys and record of a master key leave this device; the account it named is kept. */
    private fun takeOff(sub: Subscription) {
        for (t in sub.tunnels.values) {
            runCatching { host.tunnels.remove(t.tunnelId) }
            host.control.forget(t.tunnelId)
        }
        runCatching { host.secrets.remove(authKeyId(sub.id)) }
        sub.login?.let { keepAccount(it) }
        host.subs.delete(sub.id)
        pending -= sub.id
    }

    /** Remembers the account, once: a login with an access token takes the place of the same one without. */
    private fun keepAccount(login: String) {
        val kept = host.subs.accounts()
        if (login in kept) return
        val name = accountName(login)
        if (!hasAccessToken(login) && kept.any { accountName(it) == name }) return
        host.subs.saveAccounts(kept.filter { accountName(it) != name } + login)
    }

    /**
     * The login a pasted link brings. An old link without the access token gets the one another key of the same
     * account already has: the token belongs to the account, not to the key.
     */
    private fun resolveLogin(login: String): String {
        if (hasAccessToken(login)) return login
        val known = host.subs.accounts() + host.subs.list().mapNotNull { it.login }
        return known.find { accountName(it) == login && hasAccessToken(it) } ?: login
    }

    /**
     * The account of a pasted link is kept, and other master keys of the same account take its login too — so a
     * newer link (with a token, or a new token) does not leave two «Профиль» sections for one account.
     */
    private fun adoptAccount(login: String) {
        val name = accountName(login)
        for (s in host.subs.list()) {
            if (s.login != null && s.login != login && accountName(s.login) == name) host.subs.save(s.copy(login = login))
        }
        host.subs.saveAccounts(host.subs.accounts().filter { accountName(it) != name } + login)
    }

    private suspend fun <T> locked(id: String, block: suspend () -> T): T {
        val mutex = synchronized(locks) { locks.getOrPut(id) { Mutex() } }
        return mutex.withLock { block() }
    }

    private fun patch(id: String, change: (Subscription) -> Subscription) {
        subscription(id)?.let { host.subs.save(change(it)) }
    }

    /** Signs with the auth key. */
    private fun sign(id: String, message: String): ByteArray {
        val secrets = host.secrets.get(authKeyId(id)) ?: throw SenError(SenErrorCode.UNAUTHORIZED, "ключ устройства не найден", ErrorCode.KEY_18)
        return crypto.ed25519Sign(lenientBase64(secrets.privateKey), message.toByteArray(Charsets.UTF_8))
    }

    private suspend fun call(sub: Subscription, method: String, path: String, body: JsonObject? = null): SenResponse {
        val fromConfig = sub.endpoints.mapNotNull { parseHostPort(it) }
        val addrs = (fromConfig + sub.addrs.map { SenAddr(it.host, it.port) }).distinctBy { addrString(it) }
        return host.request(
            SenServer(addrs, sub.tls, sub.tlsPin?.let { lenientBase64(it) }, lenientBase64(sub.signPub)),
            SenRequest(
                method = method,
                path = path,
                body = body,
                device = sub.device,
                version = host.version,
                sign = { m -> sign(sub.id, m) },
                // Saved before it is sent: a request that died halfway may still have reached the server.
                nextTs = {
                    val cur = subscription(sub.id)!!
                    val ts = maxOf(host.now() / 1000, cur.lastTs + 1)
                    host.subs.save(cur.copy(lastTs = ts))
                    ts
                },
            ),
        )
    }
}
