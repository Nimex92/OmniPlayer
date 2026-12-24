package dev.nimex.omniplayer.playback

import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.api.PlaybackState
import dev.nimex.omniplayer.data.PlaybackDao
import dev.nimex.omniplayer.data.PlaybackSnapshotEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException

/** Máximo de canciones que acepta `PUT /me/playback`. */
const val MAX_QUEUE = 1000

/**
 * Si la cola pasa de [MAX_QUEUE], deja una ventana de [MAX_QUEUE] canciones en el orden de reproducción alrededor
 * de la que suena (200 antes como mucho), conservando el orden original entre ellas. Igual que la web.
 */
fun capQueue(s: PlaybackState): PlaybackState {
    val ids = s.trackIds ?: return s
    if (ids.size <= MAX_QUEUE) return s
    val start = minOf(maxOf(0, s.index - 200), s.order.size - MAX_QUEUE)
    val slice = s.order.subList(start, start + MAX_QUEUE)
    val kept = slice.sorted()
    val at = kept.withIndex().associate { (i, orig) -> orig to i }
    return s.copy(
        trackIds = kept.map { ids[it] },
        tracks = s.tracks?.let { t -> kept.map { t[it] } },
        order = slice.map { at.getValue(it) },
        index = s.index - start,
    )
}

/**
 * «Seguir por donde iba»: guarda la cola en local siempre y en el servidor cuando se puede, y decide cuál vale al
 * abrir la app o al darle a play desde el coche o los auriculares.
 *
 * El servidor apunta su propio `updatedAt` en cada `PUT` y no lo devuelve, así que para saber si alguien más ha
 * escrito después se recuerdan dos cosas: el último `updatedAt` leído y lo último que mandó el móvil. Si el
 * servidor tiene cualquiera de las dos, nadie ha escrito después. Tras un tramo sin red (o un `PUT` fallido) solo se
 * sube lo de aquí si es así; si no, gana la web y lo del móvil se queda en local.
 */
class PlaybackSync(
    private val api: OmniApi,
    private val playbackDao: PlaybackDao,
    private val connectivity: Connectivity,
    private val clock: () -> Long,
    /** ¿Hay una cuenta a la que guardar la cola? Sin ella (tras cerrar sesión) [save] no escribe nada. */
    private val active: () -> Boolean = { true },
) {
    /** Lo que se guarda en `playback_snapshot.json`. */
    @Serializable
    private data class Stored(
        /** Cola completa, con `tracks` para poder reconstruirla sin red. */
        val state: PlaybackState,
        /** Hay cambios hechos sin red (o que no llegaron) que el servidor aún no tiene. */
        val unsynced: Boolean = false,
        /** Lo último que aceptó el servidor de este móvil (sin `tracks`). */
        val sent: PlaybackState? = null,
    )

    private class Snapshot(val stored: Stored, val savedAt: Long, val serverUpdatedAt: Long?)

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val lock = Mutex()
    private var loaded = false
    private var snap: Snapshot? = null

    @Volatile private var lastRead: Long? = null

    /** `updatedAt` del servidor la última vez que se leyó (null si nunca o aún no se ha cargado). */
    fun lastServerUpdatedAt(): Long? = lastRead

    /**
     * Al abrir la app: si suena algo, `null` (no se toca). Si no, la del servidor si hay red; la local si no hay red,
     * si el servidor no responde o si lo de aquí es más nuevo (nadie ha escrito en el servidor desde entonces).
     */
    suspend fun restoreOnOpen(isPlaying: Boolean): PlaybackState? {
        if (isPlaying) return null
        return lock.withLock {
            load()
            val local = snap
            val remote = fetchOrNull() ?: return@withLock local?.stored?.state
            if (local != null && local.stored.unsynced && unchangedSince(local, remote)) {
                keepLocal(local, remote)
            } else {
                adopt(remote)
                remote
            }
        }
    }

    /** Para el play sin abrir la app: la más reciente entre la local y la del servidor (sin red, la local). */
    suspend fun resumeState(): PlaybackState? = lock.withLock {
        load()
        val local = snap
        val remote = fetchOrNull() ?: return@withLock local?.stored?.state
        when {
            local == null -> remote.also { adopt(it) }
            unchangedSince(local, remote) -> keepLocal(local, remote)
            (remote.updatedAt ?: 0) > local.savedAt -> remote.also { adopt(it) }
            else -> local.stored.state
        }
    }

    /** Guarda [state] en local y, si se puede, en el servidor. */
    suspend fun save(state: PlaybackState) = lock.withLock {
        if (!active()) return@withLock
        load()
        val prev = snap
        val full = capQueue(state.copy(updatedAt = null))
        val stored = Stored(full, unsynced = true, sent = prev?.stored?.sent)
        val wasUnsynced = prev?.stored?.unsynced ?: false
        write(Snapshot(stored, clock(), prev?.serverUpdatedAt))
        push(checkFirst = wasUnsynced)
    }

    /** Al volver la red: sube lo hecho sin red si el servidor no ha cambiado desde la última vez que se leyó. */
    suspend fun syncPending() = lock.withLock {
        load()
        if (snap?.stored?.unsynced == true) push(checkFirst = true)
    }

    /** Cierre de sesión: olvida la cola en memoria (la base de datos se borra después) y empieza vacío. */
    suspend fun reset() = lock.withLock {
        snap = null
        lastRead = null
        loaded = true
    }

    // --- internos (siempre con `lock`) ---

    /**
     * Intenta subir lo guardado. Con [checkFirst] (hubo un tramo sin red) lee antes el servidor: si alguien escribió
     * después, gana él y lo de aquí se queda solo en local.
     */
    private suspend fun push(checkFirst: Boolean) {
        val cur = snap ?: return
        if (!connectivity.online.value) return
        if (checkFirst) {
            val remote = try {
                api.playback()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                return
            } catch (e: ApiException) {
                return
            }
            if (remote != null && !unchangedSince(cur, remote)) {
                // Gana la web: se apunta su updatedAt y lo de aquí deja de estar pendiente de subir.
                lastRead = remote.updatedAt
                write(Snapshot(cur.stored.copy(unsynced = false), cur.savedAt, remote.updatedAt))
                return
            }
        }
        val body = cur.stored.state.copy(tracks = null, updatedAt = null)
        try {
            api.savePlayback(body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return
        } catch (e: ApiException) {
            return
        }
        write(Snapshot(cur.stored.copy(unsynced = false, sent = body), cur.savedAt, cur.serverUpdatedAt))
    }

    /** ¿El servidor tiene justo lo último que se leyó o lo último que mandó este móvil? */
    private fun unchangedSince(local: Snapshot, remote: PlaybackState): Boolean {
        val read = local.serverUpdatedAt
        if (read != null && remote.updatedAt == read) return true
        val sent = local.stored.sent ?: return false
        return sent.trackIds == remote.tracks?.map { it.id } &&
            sent.order == remote.order &&
            sent.index == remote.index &&
            sent.positionMs == remote.positionMs &&
            sent.shuffle == remote.shuffle &&
            sent.repeat == remote.repeat
    }

    /**
     * Lo de aquí es lo más nuevo (nadie ha escrito en el servidor desde entonces): se apunta el `updatedAt` leído y,
     * si había algo sin subir, se sube ya.
     */
    private suspend fun keepLocal(local: Snapshot, remote: PlaybackState): PlaybackState {
        write(Snapshot(local.stored, local.savedAt, remote.updatedAt))
        if (local.stored.unsynced) push(checkFirst = false)
        return local.stored.state
    }

    /** Se queda con lo del servidor (también en local, para cuando no haya red). */
    private suspend fun adopt(remote: PlaybackState) {
        lastRead = remote.updatedAt
        val state = remote.copy(trackIds = remote.tracks?.map { it.id } ?: remote.trackIds, updatedAt = null)
        write(Snapshot(Stored(state, unsynced = false, sent = null), clock(), remote.updatedAt))
    }

    private suspend fun fetchOrNull(): PlaybackState? {
        if (!connectivity.online.value) return null
        return try {
            api.playback()?.also { lastRead = it.updatedAt }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            null
        } catch (e: ApiException) {
            null
        }
    }

    private suspend fun load() {
        if (loaded) return
        snap = playbackDao.load()?.let { e ->
            try {
                Snapshot(json.decodeFromString(Stored.serializer(), e.json), e.savedAt, e.serverUpdatedAt)
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        if (lastRead == null) lastRead = snap?.serverUpdatedAt
        loaded = true
    }

    private suspend fun write(s: Snapshot) {
        playbackDao.save(
            PlaybackSnapshotEntity(
                json = json.encodeToString(Stored.serializer(), s.stored),
                savedAt = s.savedAt,
                serverUpdatedAt = s.serverUpdatedAt,
            ),
        )
        snap = s
    }
}
