package dev.nimex.omniplayer.likes

import android.util.Log
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.data.PendingLikeDao
import dev.nimex.omniplayer.data.PendingLikeEntity
import dev.nimex.omniplayer.playback.Connectivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Los «me gusta» de la cuenta. El ♥ cambia al momento en pantalla; el cambio se apunta en `pending_likes` y se
 * manda al servidor ya si hay red, o con [flush] al volver (lo lanza la app con `launchSyncWhenOnline`). Una fila
 * por canción: si se marca y se quita sin red, solo se manda lo último.
 */
class Likes(
    private val api: LibraryApi,
    private val dao: PendingLikeDao,
    private val connectivity: Connectivity,
    /** ¿Hay una cuenta a la que apuntar los «me gusta»? Sin ella (tras cerrar sesión) no se escribe nada. */
    private val active: () -> Boolean,
    /** Sin red: los «me gusta» que se conocen (los de la colección «likes» descargada). */
    private val offlineLiked: suspend () -> Set<String> = { emptySet() },
    /** Tras mandar al servidor algún cambio (p. ej. para poner al día la colección «likes» descargada). */
    private val onSent: suspend () -> Unit = {},
) {
    private val _liked = MutableStateFlow<Set<String>>(emptySet())

    /** Canciones con ♥, con lo pendiente de mandar ya aplicado. */
    val liked: StateFlow<Set<String>> = _liked.asStateFlow()

    private val lock = Mutex()

    /** Vuelve a leer los «me gusta» (del servidor si hay red) y les aplica lo pendiente. */
    suspend fun refresh() {
        if (!active()) return
        val base = if (connectivity.online.value) {
            call { api.likedIds() } ?: return
        } else {
            offlineLiked()
        }
        if (!active()) return
        val pending = dao.all()
        _liked.value = base.toMutableSet().apply {
            for (p in pending) if (p.liked) add(p.trackId) else remove(p.trackId)
        }
    }

    /** Marca o quita el ♥ de [trackId]. */
    suspend fun set(trackId: String, liked: Boolean) {
        val written = lock.withLock {
            // Justo antes de escribir: si el cierre de sesión ya empezó, no se apunta nada.
            if (!active()) return@withLock false
            _liked.update { if (liked) it + trackId else it - trackId }
            dao.upsert(PendingLikeEntity(trackId, liked))
            true
        }
        if (written && connectivity.online.value) flush()
    }

    /**
     * Manda lo pendiente. Se borra al recibir respuesta; un error de red, un 401 o un 5xx/429 lo dejan para otra
     * vez. Otro 4xx (p. ej. la canción ya no existe) no se arreglará reintentando: se descarta.
     */
    suspend fun flush() {
        if (send()) onSent()
    }

    /** Manda lo pendiente; devuelve si el servidor recibió algún cambio. */
    private suspend fun send(): Boolean = lock.withLock {
        if (!connectivity.online.value || !active()) return@withLock false
        var sent = false
        for (p in dao.all()) {
            try {
                if (p.liked) api.like(p.trackId) else api.unlike(p.trackId)
                sent = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return@withLock sent
            } catch (e: ApiException) {
                if (e.status == 401 || e.status == 429 || e.status >= 500) return@withLock sent
                Log.w(TAG, "«Me gusta» descartado por el servidor (${e.status})")
            }
            // Solo si no ha cambiado mientras tanto: si no, va en el siguiente.
            dao.deleteIfUnchanged(p.trackId, p.liked)
        }
        sent
    }

    /** Cierre de sesión: olvida los «me gusta» en memoria (la tabla se borra con la base de datos). */
    fun reset() {
        _liked.value = emptySet()
    }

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
        const val TAG = "Likes"
    }
}
