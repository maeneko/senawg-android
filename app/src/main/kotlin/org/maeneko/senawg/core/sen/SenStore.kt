package org.maeneko.senawg.core.sen

import org.maeneko.senawg.core.config.ParsedTunnel
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets

/** The keys the manager keeps: the tunnels' WireGuard keys and the Ed25519 seeds of the master keys (under [authKeyId]). */
interface SenSecrets {
    fun get(id: String): TunnelSecrets?
    fun put(id: String, secrets: TunnelSecrets)
    fun remove(id: String)
}

/** The tunnel list the master keys fill and keep current. */
interface SenTunnels {
    fun list(): List<Tunnel>
    fun add(parsed: ParsedTunnel): Tunnel

    /** Replaces the tunnel's settings; its keys only when [secrets] is given. */
    fun update(tunnel: Tunnel, secrets: TunnelSecrets?)
    fun remove(id: String)
}

/** subscriptions.json and accounts.json, in the desktop's formats. */
interface SubscriptionStore {
    fun list(): List<Subscription>
    fun save(sub: Subscription)
    fun delete(id: String)

    /** The MA7 accounts kept on this device; they outlive the key that brought them, until «Выйти». */
    fun accounts(): List<String>
    fun saveAccounts(logins: List<String>)
}
