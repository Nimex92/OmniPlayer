package dev.nimex.omniplayer.data

import dev.nimex.omniplayer.api.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Colección marcada para escuchar sin conexión, tal y como la enseñan las pantallas. */
data class DownloadedCollection(val key: String, val title: String, val coverTrackId: String?, val ownerName: String? = null)

/** Lo que hay en el móvil para escuchar sin conexión. */
interface OfflineLibrary {
    val collections: Flow<List<DownloadedCollection>>
    val downloadedTracks: Flow<List<Track>>
    val doneIds: Flow<Set<String>>
    val failedTracks: Flow<List<Track>>

    /** Busca en lo descargado. Con el texto en blanco no busca: devuelve una lista vacía. */
    suspend fun search(q: String): List<Track>

    /** Canciones ya descargadas de la colección [key], en su orden. */
    suspend fun tracksOf(key: String): List<Track>

    /** Canciones que pide la colección [key] (descargadas o no). */
    suspend fun idsOf(key: String): List<String>
}

class RoomOfflineLibrary(private val db: OmniDatabase) : OfflineLibrary {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    override val collections: Flow<List<DownloadedCollection>> =
        db.collections().all().map { list -> list.map { DownloadedCollection(it.key, it.title, it.coverTrackId, it.ownerName) } }

    override val downloadedTracks: Flow<List<Track>> = db.tracks().downloadedTracks().map { it.map(::toTrack) }

    override val doneIds: Flow<Set<String>> = db.files().doneIds()

    override val failedTracks: Flow<List<Track>> = db.tracks().failedTracks().map { it.map(::toTrack) }

    override suspend fun search(q: String): List<Track> {
        if (q.isBlank()) return emptyList()
        return db.tracks().search(q).map(::toTrack)
    }

    override suspend fun tracksOf(key: String): List<Track> = db.tracks().downloadedIn(key).map(::toTrack)

    override suspend fun idsOf(key: String): List<String> = db.collections().trackIds(key)

    /** La `Track` guardada entera; si no se puede leer, la de las columnas. */
    private fun toTrack(e: TrackEntity): Track = try {
        json.decodeFromString(Track.serializer(), e.json)
    } catch (_: SerializationException) {
        fallback(e)
    } catch (_: IllegalArgumentException) {
        fallback(e)
    }

    private fun fallback(e: TrackEntity) = Track(
        id = e.id, title = e.title, artist = e.artist, album = e.album, albumId = e.albumId, artistId = e.artistId,
        trackNo = e.trackNo, discNo = e.discNo, durationMs = e.durationMs,
    )
}
