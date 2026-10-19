package org.maeneko.senawg.core.tunnel

import org.maeneko.senawg.core.config.TunnelStats
import org.maeneko.senawg.core.log.LogLevel

/** Well-known anycast address: reaching it proves packets leave through the tunnel and come back. */
const val PROBE_IP = "1.1.1.1"
const val PROBE_PORT = 443
const val PROBE_HOST = "example.com"

enum class Outcome { OK, TIMEOUT, ERROR }

class ProbeResult(
    val tcp: Outcome,
    val tcpMs: Long = 0,
    val dnsOk: Boolean,
    /** Seconds until the system resolver first answered; it may recover a moment after the tunnel comes up. */
    val dnsAfterSec: Int? = null,
    /** Direct UDP query to the tunnel's DNS server. */
    val udpDns: Outcome? = null,
    val udpDnsServer: String? = null,
    val rxDelta: Long = 0,
    val txDelta: Long = 0,
    /** The TCP probe's address is inside the server's allowed addresses, so it travels through the tunnel. */
    val viaTunnel: Boolean = true,
    /** Same for the DNS server asked over UDP. */
    val dnsViaTunnel: Boolean = true,
) {
    /**
     * Whether the tunnel carries traffic, by the probe that actually goes through it. With split allowed addresses the
     * public probe address bypasses the tunnel, and only the tunnel's own DNS says anything; when neither does, nothing
     * says anything and the tunnel is given the benefit of the doubt.
     */
    val carries: Boolean
        get() = when {
            viaTunnel -> tcp == Outcome.OK
            dnsViaTunnel -> udpDns == Outcome.OK
            else -> true
        }
}

/** Unprivileged end-to-end check of a freshly handshaken tunnel; [stats] reads the counters before and after. */
typealias ProbeFn = suspend (stats: suspend () -> TunnelStats) -> ProbeResult

class ProbeLine(val level: LogLevel, val message: String)

/** Turns a probe into journal lines, naming the most likely cause when something is off. */
fun describeProbe(p: ProbeResult): List<ProbeLine> {
    val out = mutableListOf<ProbeLine>()
    val bytes = "отправлено ${p.txDelta} Б, получено ${p.rxDelta} Б"

    when {
        !p.viaTunnel && p.tcp == Outcome.OK ->
            out += ProbeLine(LogLevel.INFO, "Проверка связи: $PROBE_IP:$PROBE_PORT доступен за ${p.tcpMs} мс, но мимо туннеля: адрес не входит в разрешённые адреса сервера (AllowedIPs)")
        !p.viaTunnel ->
            out += ProbeLine(LogLevel.WARN, "Проверка связи: $PROBE_IP:$PROBE_PORT недоступен напрямую (${p.tcp.name.lowercase()}) — он идёт мимо туннеля, проверьте интернет вне VPN")
        p.tcp == Outcome.OK ->
            out += ProbeLine(LogLevel.INFO, "Проверка связи: $PROBE_IP:$PROBE_PORT доступен через туннель за ${p.tcpMs} мс")
        p.txDelta > 0 && p.rxDelta == 0L ->
            out += ProbeLine(
                LogLevel.ERROR,
                "Проверка связи: пакеты уходят на сервер, но ответа нет ($bytes). Рукопожатие проходит, а трафик сервер " +
                    "не возвращает: этот ключ может быть одновременно подключён на другом устройстве, либо сервер не выпускает " +
                    "трафик клиента в интернет",
            )
        p.txDelta == 0L ->
            out += ProbeLine(LogLevel.ERROR, "Проверка связи: пакеты не уходят в туннель ($bytes) — проблема с маршрутами на устройстве")
        else ->
            out += ProbeLine(LogLevel.ERROR, "Проверка связи: $PROBE_IP:$PROBE_PORT недоступен (${p.tcp.name.lowercase()}, $bytes)")
    }

    if (p.udpDns != null) {
        out += if (p.udpDns == Outcome.OK) {
            ProbeLine(LogLevel.INFO, "Проверка DNS: прямой запрос к ${p.udpDnsServer} по UDP получил ответ")
        } else {
            ProbeLine(LogLevel.ERROR, "Проверка DNS: прямой запрос к ${p.udpDnsServer} по UDP — ${if (p.udpDns == Outcome.TIMEOUT) "нет ответа" else "ошибка отправки"}")
        }
    }

    when {
        p.dnsOk && p.dnsAfterSec != null && p.dnsAfterSec > 0 ->
            out += ProbeLine(LogLevel.WARN, "Проверка DNS: имена разрешаются, но только через ${p.dnsAfterSec} с после подключения")
        p.dnsOk -> out += ProbeLine(LogLevel.INFO, "Проверка DNS: имена разрешаются")
        p.udpDns == Outcome.OK ->
            out += ProbeLine(LogLevel.ERROR, "Проверка DNS: DNS-сервер отвечает через туннель, но системный резолвер имена не разрешает — проблема в настройке DNS на устройстве, а не в сервере")
        p.tcp == Outcome.OK && p.udpDns != null ->
            out += ProbeLine(LogLevel.ERROR, "Проверка DNS: TCP через туннель работает, а DNS по UDP — нет. Сервер или провайдер режет UDP/53 внутри туннеля")
        else -> out += ProbeLine(LogLevel.ERROR, "Проверка DNS: имена не разрешаются — сайты открываться не будут")
    }
    return out
}
