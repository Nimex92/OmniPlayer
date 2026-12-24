package dev.nimex.omniplayer.ui

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Avisos cortos para el usuario (se enseñan abajo, encima del minirreproductor). */
class Messages {
    private val channel = Channel<String>(Channel.BUFFERED)
    val flow: Flow<String> = channel.receiveAsFlow()

    fun show(text: String) {
        channel.trySend(text)
    }
}

/** Ejecuta [block] y devuelve null si falla (sin red, error del servidor…). Las cancelaciones se propagan. */
suspend fun <T> attempt(block: suspend () -> T): T? = try {
    block()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    null
}
