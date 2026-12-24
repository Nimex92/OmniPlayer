package dev.nimex.omniplayer.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.Normalizer

/** Minúsculas y sin marcas diacríticas: «Canción» -> «cancion». */
fun normalizeSearch(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .lowercase()

/** Colección que el usuario marca para tener sin conexión: "likes", "album:<id>", "playlist:<id>", "track:<id>". */
@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey val key: String,
    val title: String,
    val coverTrackId: String?,
    val addedAt: Long,
    /** Dueño de una lista guardada de otra persona; null en lo propio. */
    val ownerName: String? = null,
)

@Entity(tableName = "collection_tracks", primaryKeys = ["collectionKey", "trackId"])
data class CollectionTrackEntity(
    val collectionKey: String,
    val trackId: String,
    val position: Int,
)

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val artistId: String,
    val trackNo: Int?,
    val discNo: Int?,
    val durationMs: Long?,
    /** `Track` serializado con kotlinx.serialization. */
    val json: String,
    /** Título, artista y álbum normalizados, para buscar sin acentos ni mayúsculas. */
    val searchKey: String = normalizeSearch("$title $artist $album"),
)

/** `state`: "missing", "downloading", "done" o "failed". */
@Entity(tableName = "files")
data class FileEntity(
    @PrimaryKey val trackId: String,
    val state: String,
    val bytes: Long,
    val path: String?,
    val error: String?,
    val updatedAt: Long,
)

@Entity(tableName = "pending_plays")
data class PendingPlayEntity(
    @PrimaryKey val clientPlayId: String,
    val trackId: String,
    val startedAt: Long,
    val client: String,
    val msPlayed: Long,
    val completed: Boolean,
    /** Id que devolvió el servidor al registrar la escucha; null mientras no se haya enviado. */
    val serverId: Long?,
)

/** Última cola de reproducción (una sola fila, id = 0). `json` lo escribe y lee `PlaybackSync` (la cola y su estado de sincronización). */
@Entity(tableName = "playback_snapshot")
data class PlaybackSnapshotEntity(
    @PrimaryKey val id: Int = 0,
    val json: String,
    val savedAt: Long,
    val serverUpdatedAt: Long?,
)

/**
 * «Me gusta» marcado o quitado sin red (o que el servidor no recibió), pendiente de mandar. Una fila por canción:
 * vale el último estado que eligió el usuario.
 */
@Entity(tableName = "pending_likes")
data class PendingLikeEntity(
    @PrimaryKey val trackId: String,
    val liked: Boolean,
)
