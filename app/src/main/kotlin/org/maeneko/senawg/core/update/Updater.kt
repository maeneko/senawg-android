package org.maeneko.senawg.core.update

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the «Обновления» card shows. */
sealed interface UpdateState {
    /** Nothing to do; [checkedAt]: epoch ms of the last check that ended, null before the first. */
    data class Idle(val checkedAt: Long?) : UpdateState
    data object Checking : UpdateState

    /** Found with the automatic download off (or on mobile data): nothing is downloaded until the person asks. */
    data class Available(val version: String, val total: Long) : UpdateState
    data class Downloading(val version: String, val received: Long, val total: Long) : UpdateState

    /** [message]: why it is still waiting, after an install that was called off. */
    data class Ready(val version: String, val message: String? = null) : UpdateState
    data class Installing(val version: String) : UpdateState

    /** [installing]: it broke installing, not checking or downloading. */
    data class Failed(val message: String, val installing: Boolean = false) : UpdateState
}

/** An install that was called off, not one that failed: the person declined the system's question, or has still to allow installing. */
class InstallCancelled(message: String) : Exception(message)

interface UpdateHost {
    /** The newer version (null: none), or fails with [UpdateException]. */
    suspend fun check(): Found?
    suspend fun download(found: Found, report: (received: Long, total: Long) -> Unit): File

    /** Hands the file to the system's installer and waits for its answer; the process does not outlive a successful one. */
    suspend fun install(version: String, file: File)

    /** «Обновлять автоматически» and a network the download costs nothing on. */
    fun downloadsByItself(): Boolean
    fun log(level: String, message: String)
    fun now(): Long = System.currentTimeMillis()
}

/**
 * The state behind the card. One thing at a time: a check while another check, a download or an install is under way — or over
 * an update already found — is ignored rather than starting over.
 */
class Updater(private val host: UpdateHost) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle(null))
    val state: StateFlow<UpdateState> = _state

    private var file: File? = null

    private fun fail(e: Throwable, installing: Boolean = false) {
        val message = e.message ?: e.javaClass.simpleName
        _state.value = UpdateState.Failed(message, installing)
        host.log("warn", "Обновления: $message")
    }

    suspend fun check() {
        val s = _state.value
        if (s !is UpdateState.Idle && s !is UpdateState.Failed) return
        _state.value = UpdateState.Checking
        val found = try {
            host.check()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(e)
        }
        if (found == null) {
            _state.value = UpdateState.Idle(host.now())
            return
        }
        if (host.downloadsByItself()) return download(found)
        _state.value = UpdateState.Available(found.version, found.total)
        host.log("info", "Доступно обновление ${found.version}")
    }

    suspend fun download() {
        val s = _state.value as? UpdateState.Available ?: return
        download(Found(s.version, s.total))
    }

    private suspend fun download(found: Found) {
        _state.value = UpdateState.Downloading(found.version, 0, found.total)
        try {
            file = host.download(found) { received, total -> _state.value = UpdateState.Downloading(found.version, received, total) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(e)
        }
        _state.value = UpdateState.Ready(found.version)
        host.log("info", "Обновление ${found.version} загружено и проверено")
    }

    suspend fun install() {
        val s = _state.value as? UpdateState.Ready ?: return
        val f = file ?: return fail(UpdateException("Загруженный файл потерян, проверьте обновления ещё раз"), installing = true)
        _state.value = UpdateState.Installing(s.version)
        host.log("info", "Установка обновления ${s.version}")
        try {
            host.install(s.version, f)
            // Still here: the system took the file but this process was not replaced (the install was handed over, not finished).
            _state.value = UpdateState.Idle(host.now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: InstallCancelled) {
            host.log("info", "Обновление ${s.version} не установлено: ${e.message}")
            _state.value = UpdateState.Ready(s.version, e.message)
        } catch (e: Exception) {
            host.log("error", "Обновление ${s.version} не установилось: ${e.message}")
            fail(e, installing = true)
        }
    }
}
