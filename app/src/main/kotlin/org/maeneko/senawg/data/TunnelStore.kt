package org.maeneko.senawg.data

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import org.maeneko.senawg.core.config.ParsedTunnel
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.core.config.TunnelSecrets
import org.maeneko.senawg.core.sen.SenTunnels
import org.maeneko.senawg.core.tunnel.TunnelRepository

/** tunnels.json in the desktop's format, plus the keys in [SecretStore]. */
class TunnelStore(dir: File, private val secrets: SecretStore) : TunnelRepository, SenTunnels {
    private val file = JsonFile(File(dir, "tunnels.json"), ListSerializer(Tunnel.serializer())) { emptyList() }
    private val _tunnels = MutableStateFlow(file.read())
    val flow: StateFlow<List<Tunnel>> = _tunnels

    override fun tunnels(): List<Tunnel> = _tunnels.value
    override fun secrets(id: String): TunnelSecrets? = secrets.get(id)

    override fun list(): List<Tunnel> = _tunnels.value

    @Synchronized
    override fun add(parsed: ParsedTunnel): Tunnel {
        // Keys first: a tunnel without its keys is worse than keys without a tunnel.
        secrets.put(parsed.tunnel.id, parsed.secrets)
        save(_tunnels.value + parsed.tunnel)
        return parsed.tunnel
    }

    @Synchronized
    fun replace(tunnel: Tunnel) = save(_tunnels.value.map { if (it.id == tunnel.id) tunnel else it })

    @Synchronized
    override fun update(tunnel: Tunnel, secrets: TunnelSecrets?) {
        // Keys first, as in add.
        if (secrets != null) this.secrets.put(tunnel.id, secrets)
        replace(tunnel)
    }

    @Synchronized
    override fun remove(id: String) {
        save(_tunnels.value.filter { it.id != id })
        secrets.remove(id)
    }

    private fun save(list: List<Tunnel>) {
        file.write(list)
        _tunnels.value = list
    }
}
