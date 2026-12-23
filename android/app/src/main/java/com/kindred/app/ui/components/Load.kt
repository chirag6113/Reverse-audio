package com.kindred.app.ui.components

import com.kindred.app.data.ApiException

/** The state of a screen's main data. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val data: T) : Load<T>
    data class Failed(val message: String, val offline: Boolean, val signedOut: Boolean = false) : Load<Nothing>
}

fun Throwable.toFailed(): Load.Failed = when (this) {
    is ApiException -> Load.Failed(message ?: "Something went wrong.", offline, signedOut = code == 401)
    else -> Load.Failed("Something went wrong. Please try again.", offline = false)
}

/** Runs [block], turning errors into [Load.Failed] (coroutine cancellation still propagates). */
suspend fun <T> load(block: suspend () -> T): Load<T> = try {
    Load.Ready(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    e.toFailed()
}
