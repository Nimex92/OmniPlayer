package dev.nimex.omniplayer.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Lanza [action] (mandar escuchas pendientes y la cola sin subir) cada vez que se pasa a tener red **y** sesión
 * iniciada: al arrancar con las dos, al volver la red y al volver a iniciar sesión tras caducar. Espera a que la
 * sesión guardada esté cargada ([ready]) para no intentarlo sin servidor ni token.
 */
fun CoroutineScope.launchSyncWhenOnline(
    ready: StateFlow<Boolean>,
    online: Flow<Boolean>,
    loggedIn: Flow<Boolean>,
    action: suspend () -> Unit,
): Job = launch {
    ready.first { it }
    combine(online, loggedIn) { net, session -> net && session }
        .distinctUntilChanged()
        .filter { it }
        .collect { action() }
}
