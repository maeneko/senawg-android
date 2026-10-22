package org.maeneko.senawg.ui

import org.maeneko.senawg.Graph
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.reported
import org.maeneko.senawg.core.ma7.CachedProfile
import org.maeneko.senawg.core.ma7.Ma7Accounts
import org.maeneko.senawg.core.ma7.Ma7Client
import org.maeneko.senawg.core.ma7.REPORT_MESSAGE_MAX
import org.maeneko.senawg.core.ma7.ReportSource
import org.maeneko.senawg.core.ma7.ReportTunnel
import org.maeneko.senawg.core.ma7.BuiltReport
import org.maeneko.senawg.core.ma7.buildReport
import org.maeneko.senawg.core.sen.KeyDevices
import org.maeneko.senawg.core.sen.SubscriptionStatus
import org.maeneko.senawg.vpn.describeDevice

/** What «Профиль» and «Репорт» need of the app: MA7's client, the account cache, and the devices of a login's key. */
class ProfileApi(private val graph: Graph) {
    val accounts: Ma7Accounts get() = graph.accounts
    val client: Ma7Client get() = graph.ma7

    /** From the key's own server when this phone has it — only that one knows which device is this one; MA7 otherwise. */
    suspend fun accountDevices(login: String): KeyDevices {
        val own = graph.sen.state.value.subscriptions.find { it.login == login && it.status != SubscriptionStatus.REVOKED }
        return if (own != null) graph.sen.devices(own.id) else client.masterDevices(login)
    }

    suspend fun unbindAccountDevice(login: String, id: Int) {
        if (accountDevices(login).devices.any { it.id == id && it.current }) throw AppError(ErrorCode.MA7_12)
        client.unbindDevice(login, id)
        graph.log.info("MA7: отвязано устройство мастер-ключа")
    }

    suspend fun load(login: String): CachedProfile = graph.accounts.load(login)

    fun logout(login: String) = graph.sen.logout(login)

    fun log(message: String) = graph.log.info(message)

    /** A failure as the screen shows it, «КОД: текст»; the journal gets it with its details. */
    fun failed(e: Throwable): String = e.reported(graph.log)

    /** The report as it will go: the person's choices over what this phone knows. */
    suspend fun prepareReport(message: String, tunnelId: String?, withLogs: Boolean, withDevice: Boolean, version: String): BuiltReport {
        val text = message.trim()
        if (text.isEmpty()) throw AppError(ErrorCode.REP_02)
        if (text.length > REPORT_MESSAGE_MAX) throw AppError(ErrorCode.REP_03, mapOf("max" to "$REPORT_MESSAGE_MAX"))
        val tunnel = tunnelId?.let { id -> graph.tunnels.tunnels().find { it.id == id } }?.let { ReportTunnel(it.name, it.endpoint) }
        return buildReport(
            ReportSource(
                message = text, tunnel = tunnel, entries = graph.log.list(), now = System.currentTimeMillis(), appVersion = version,
                systemInfo = if (withDevice) describeDevice(graph.app) else "", withLogs = withLogs, withDevice = withDevice,
            ),
        )
    }
}
