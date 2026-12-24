package dev.nimex.omniplayer.playback

import android.util.Log
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.PendingPlayDao
import dev.nimex.omniplayer.data.PendingPlayEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Registra las escuchas en el servidor, como la web: con red abre con `startPlay` y cierra con `updatePlay`.
 * Cada escucha lleva un `clientPlayId` propio y se apunta en `pending_plays` desde que empieza; solo se borra
 * cuando el servidor la ha confirmado. Lo que falla (o pasa sin red) se queda ahí y [flush] lo manda en una
 * sola petición por escucha (`startPlay` con `msPlayed` y `completed`), reutilizando el mismo `clientPlayId`
 * (el servidor no la duplica).
 *
 * Los avisos del reproductor ([started], [progressed], [finished]) no bloquean: se atienden en orden en [scope].
 * `serverId` de la tabla no se usa (siempre null): el id del servidor de la escucha en curso vive en memoria, así
 * que si la app muere a medias la escucha sigue «sin enviar» y [flush] la manda con lo último apuntado.
 */
class PlayReporter(
    private val api: OmniApi,
    private val pendingDao: PendingPlayDao,
    private val connectivity: Connectivity,
    private val clock: () -> Long,
    private val ids: () -> String,
    scope: CoroutineScope,
    /** ¿Hay una cuenta a la que apuntar escuchas? Sin ella (tras cerrar sesión) los avisos se ignoran. */
    private val active: () -> Boolean = { true },
) {
    private class Current(val row: PendingPlayEntity, var serverId: Long?)

    private val events = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val flushLock = Mutex()

    /** Solo se toca desde el bucle de eventos. */
    private var current: Current? = null

    /** `clientPlayId` de la escucha en curso, que [flush] no debe mandar todavía. */
    @Volatile private var currentId: String? = null

    init {
        scope.launch {
            for (event in events) {
                try {
                    event()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Un fallo inesperado (p. ej. de la base de datos) no debe tumbar el servicio.
                    Log.e(TAG, "Fallo al registrar una escucha", e)
                }
            }
        }
    }

    /** Empieza a sonar [trackId]. Si había otra escucha abierta, se cierra sin completar. */
    fun started(trackId: String, client: String) {
        if (!active()) return
        val startedAt = clock()
        val id = ids()
        enqueue {
            close(current?.row?.msPlayed ?: 0, completed = false)
            val row = PendingPlayEntity(id, trackId, startedAt, client, 0, false, null)
            // Antes de apuntarla, para que un flush a la vez no la mande a medias.
            currentId = id
            pendingDao.upsert(row)
            val cur = Current(row, null)
            current = cur
            if (connectivity.online.value) {
                cur.serverId = call { api.startPlay(trackId, startedAt, client, id) }
            }
        }
    }

    /** Tiempo escuchado hasta ahora de la escucha en curso (se apunta por si la app muere). */
    fun progressed(msPlayed: Long) {
        if (!active()) return
        enqueue {
            val cur = current ?: return@enqueue
            cur.row.copy(msPlayed = msPlayed).also {
                current = Current(it, cur.serverId)
                pendingDao.upsert(it)
            }
        }
    }

    /** Termina la escucha en curso: [completed] si llegó al final. */
    fun finished(msPlayed: Long, completed: Boolean) {
        if (!active()) return
        enqueue { close(msPlayed, completed) }
    }

    /** Cierre de sesión: olvida la escucha en curso sin apuntarla (la base de datos se borra después). */
    suspend fun reset() {
        enqueue {
            current = null
            currentId = null
        }
        awaitIdle()
    }

    /** Espera a que se hayan atendido todos los avisos anteriores. */
    suspend fun awaitIdle() {
        val done = CompletableDeferred<Unit>()
        events.send { done.complete(Unit) }
        done.await()
    }

    /**
     * Manda las escuchas pendientes (menos la que sigue sonando), una petición por escucha. Se borran al recibir
     * 200; un error de red, un 401 o un 5xx/429 las dejan para otra vez. Un 4xx distinto (p. ej. la canción ya no
     * existe) no se arreglará reintentando: se descarta.
     */
    suspend fun flush() {
        flushLock.withLock {
            if (!connectivity.online.value) return
            for (p in pendingDao.unsent()) {
                if (p.clientPlayId == currentId) continue
                try {
                    api.startPlay(p.trackId, p.startedAt, p.client, p.clientPlayId, p.msPlayed, p.completed)
                    // Solo si no ha cambiado mientras tanto (p. ej. se cerró con más tiempo): si no, va en el siguiente.
                    pendingDao.deleteIfUnchanged(p.clientPlayId, p.msPlayed, p.completed)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    return
                } catch (e: ApiException) {
                    if (e.status == 401 || e.status == 429 || e.status >= 500) return
                    Log.w(TAG, "Escucha descartada por el servidor (${e.status})")
                    pendingDao.delete(p.clientPlayId)
                }
            }
        }
    }

    private suspend fun close(msPlayed: Long, completed: Boolean) {
        val cur = current ?: return
        current = null
        currentId = null
        val row = cur.row.copy(msPlayed = msPlayed, completed = completed)
        pendingDao.upsert(row)
        val serverId = cur.serverId
        if (!connectivity.online.value) return
        if (serverId != null && call { api.updatePlay(serverId, msPlayed, completed) } != null) {
            pendingDao.delete(row.clientPlayId)
        } else {
            // No se pudo abrir o cerrar en el servidor: se intenta ya de una vez (o en el próximo flush).
            flush()
        }
    }

    private fun enqueue(event: suspend () -> Unit) {
        events.trySend(event)
    }

    /** Llama al servidor; `null` si falla por red o por el servidor (incluido un 401: lo gestiona la sesión). */
    private suspend fun <T> call(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        null
    } catch (e: ApiException) {
        null
    }

    private companion object {
        const val TAG = "PlayReporter"
    }
}
