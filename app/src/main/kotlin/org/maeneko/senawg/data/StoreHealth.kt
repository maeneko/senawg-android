package org.maeneko.senawg.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A file whose document could not be read: what it was («ключи», «серверы»), the file's name, and the copy kept
 * beside it. The screen says so once — a key that vanished silently looked like the app had lost it for no reason.
 */
data class StoreProblem(val what: String, val name: String, val kept: String?)

/** The files that did not read, for the main screen; the journal gets the same lines from the store that hit them. */
object StoreHealth {
    private val _problems = MutableStateFlow<List<StoreProblem>>(emptyList())
    val problems: StateFlow<List<StoreProblem>> = _problems

    fun note(problem: StoreProblem) {
        if (_problems.value.none { it.name == problem.name }) {
            _problems.value = _problems.value + problem
        }
    }

    /** The file reads or writes again: whatever was said about it is no longer true. */
    fun clear(name: String) {
        if (_problems.value.any { it.name == name }) {
            _problems.value = _problems.value.filterNot { it.name == name }
        }
    }
}
