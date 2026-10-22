package org.maeneko.senawg.core.update

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.supervisorScope
import org.maeneko.senawg.core.errors.AppError
import org.maeneko.senawg.core.errors.ErrorCode
import org.maeneko.senawg.core.errors.asAppError
import org.maeneko.senawg.core.errors.failureLine

/** What the «Обновления» card shows. */
sealed interface UpdateState {
    /** Nothing to do; [checkedAt]: epoch ms of the last check that ended, null before the first. */
    data class Idle(val checkedAt: Long?) : UpdateState
    data object Checking : UpdateState

    /** Found with the automatic download off (or on mobile data): nothing is downloaded until the person asks. */
    data class Available(val version: String, val total: Long) : UpdateState
    data class Downloading(val version: String, val received: Long, val total: Long) : UpdateState

    /** The person stopped the download; what came so far is kept, and it goes on from there. */
    data class Paused(val version: String, val received: Long, val total: Long) : UpdateState

    /** [message]: why it is still waiting, after an install that was called off. */
    data class Ready(val version: String, val message: String? = null) : UpdateState
    data class Installing(val version: String) : UpdateState

    /** [installing]: it broke installing, not checking or downloading. */
    data class Failed(val message: String, val installing: Boolean = false) : UpdateState
}

/** An install that was called off, not one that failed: the person declined the system's question, or has still to allow installing. */
class InstallCancelled(code: ErrorCode) : AppError(code)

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

    /** The download under way, which [pause] stops. */
    private var running: Job? = null

    /** The card says it in the catalog's words — [fallback] when it has none; the journal gets the details. */
    private fun fail(e: Throwable, installing: Boolean = false, fallback: ErrorCode = ErrorCode.UPD_01, level: String = "warn") {
        val err = e.asAppError(fallback)
        _state.value = UpdateState.Failed(err.message, installing)
        host.log(level, failureLine(err))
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
        if (host.downloadsByItself()) return download(found, 0)
        _state.value = UpdateState.Available(found.version, found.total)
        host.log("info", "Доступно обновление ${found.version}")
    }

    /** Fetches what was found, or goes on with a paused download from where it stopped. */
    suspend fun download() {
        when (val s = _state.value) {
            is UpdateState.Available -> download(Found(s.version, s.total), 0)
            is UpdateState.Paused -> download(Found(s.version, s.total), s.received)
            else -> return
        }
    }

    /** Stops the download where it is; [download] goes on from there. */
    fun pause() {
        val s = _state.value as? UpdateState.Downloading ?: return
        _state.value = UpdateState.Paused(s.version, s.received, s.total)
        host.log("info", "Загрузка обновления ${s.version} приостановлена")
        running?.cancel()
    }

    private suspend fun download(found: Found, from: Long = 0) {
        _state.value = UpdateState.Downloading(found.version, from, found.total)
        // A paused download may still be letting go of its connection, and it writes the same file: one at a time.
        running?.join()
        // Its own job, so a pause stops the download and nothing else of whoever called this.
        val got = supervisorScope {
            val run = async {
                host.download(found) { received, total -> if (isActive) _state.value = UpdateState.Downloading(found.version, received, total) }
            }
            running = run
            try {
                run.await()
            } catch (e: CancellationException) {
                // Paused: pause() has said so. A cancel from outside is not ours to swallow.
                if (run.isCancelled && currentCoroutineContext().isActive) null else throw e
            } catch (e: Exception) {
                fail(e)
                null
            } finally {
                if (running === run) running = null
            }
        } ?: return
        file = got
        _state.value = UpdateState.Ready(found.version)
        host.log("info", "Обновление ${found.version} загружено и проверено")
    }

    suspend fun install() {
        val s = _state.value as? UpdateState.Ready ?: return
        val f = file ?: return fail(UpdateException(ErrorCode.UPD_16), installing = true)
        _state.value = UpdateState.Installing(s.version)
        host.log("info", "Установка обновления ${s.version}")
        try {
            host.install(s.version, f)
            // Still here: the system took the file but this process was not replaced (the install was handed over, not finished).
            _state.value = UpdateState.Idle(host.now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: InstallCancelled) {
            host.log("info", failureLine(e))
            _state.value = UpdateState.Ready(s.version, e.message)
        } catch (e: Exception) {
            fail(e, installing = true, ErrorCode.UPD_24, "error")
        }
    }
}
