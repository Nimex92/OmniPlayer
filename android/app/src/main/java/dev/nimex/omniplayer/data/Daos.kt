package dev.nimex.omniplayer.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Dao
abstract class CollectionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsert(collection: CollectionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun insertTracks(rows: List<CollectionTrackEntity>)

    @Query("DELETE FROM collection_tracks WHERE collectionKey = :key")
    protected abstract suspend fun deleteTracks(key: String)

    @Query("DELETE FROM collections WHERE `key` = :key")
    protected abstract suspend fun deleteCollection(key: String)

    /** Sustituye las canciones de la colección, conservando el orden de `ids`. */
    @Transaction
    open suspend fun replaceTracks(key: String, ids: List<String>) {
        deleteTracks(key)
        insertTracks(ids.distinct().mapIndexed { i, id -> CollectionTrackEntity(key, id, i) })
    }

    /** Borra la colección y sus canciones. */
    @Transaction
    open suspend fun delete(key: String) {
        deleteTracks(key)
        deleteCollection(key)
    }

    @Query("SELECT * FROM collections ORDER BY addedAt")
    abstract fun all(): Flow<List<CollectionEntity>>

    @Query("SELECT * FROM collections ORDER BY addedAt")
    abstract suspend fun list(): List<CollectionEntity>

    @Query("DELETE FROM collection_tracks")
    protected abstract suspend fun deleteAllTracks()

    @Query("DELETE FROM collections")
    protected abstract suspend fun deleteAllCollections()

    /** Borra todas las colecciones y sus canciones. */
    @Transaction
    open suspend fun deleteAll() {
        deleteAllTracks()
        deleteAllCollections()
    }

    @Query("SELECT COUNT(*) > 0 FROM collections WHERE `key` = :key")
    abstract fun isMarked(key: String): Flow<Boolean>

    /** Canciones que pide la colección, en su orden. */
    @Query("SELECT trackId FROM collection_tracks WHERE collectionKey = :key ORDER BY position")
    abstract suspend fun trackIds(key: String): List<String>
}

/** Progreso de las descargas: canciones ya bajadas de las `total` marcadas, lo que ocupan y cuántas fallaron. */
data class DownloadSummary(val done: Int, val total: Int, val bytes: Long, val failed: Int)

@Dao
interface FileDao {
    /** Todas las canciones que alguna colección pide, sin repetir. */
    @Query("SELECT DISTINCT trackId FROM collection_tracks")
    suspend fun neededTrackIds(): List<String>

    /** Archivos descargados que ninguna colección pide ya. */
    @Query(
        "SELECT * FROM files WHERE state = 'done' " +
            "AND trackId NOT IN (SELECT trackId FROM collection_tracks)",
    )
    suspend fun orphans(): List<FileEntity>

    /** Filas de archivos (en cualquier estado: a medias, fallidos o descargados) que ninguna colección pide ya. */
    @Query("SELECT * FROM files WHERE trackId NOT IN (SELECT trackId FROM collection_tracks)")
    suspend fun unneeded(): List<FileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: FileEntity)

    @Query("DELETE FROM files WHERE trackId = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM files")
    suspend fun deleteAll()

    /** Resumen de lo marcado para escuchar sin conexión; se actualiza solo al cambiar las tablas. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM files WHERE state = 'done' " +
            "AND trackId IN (SELECT trackId FROM collection_tracks)) AS done, " +
            "(SELECT COUNT(DISTINCT trackId) FROM collection_tracks) AS total, " +
            "(SELECT COALESCE(SUM(bytes), 0) FROM files WHERE state = 'done') AS bytes, " +
            "(SELECT COUNT(*) FROM files WHERE state = 'failed' " +
            "AND trackId IN (SELECT trackId FROM collection_tracks)) AS failed",
    )
    fun summary(): Flow<DownloadSummary>

    /** Como [summary], pero solo de las canciones de una colección. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM files WHERE state = 'done' " +
            "AND trackId IN (SELECT trackId FROM collection_tracks WHERE collectionKey = :key)) AS done, " +
            "(SELECT COUNT(*) FROM collection_tracks WHERE collectionKey = :key) AS total, " +
            "(SELECT COALESCE(SUM(bytes), 0) FROM files WHERE state = 'done' " +
            "AND trackId IN (SELECT trackId FROM collection_tracks WHERE collectionKey = :key)) AS bytes, " +
            "(SELECT COUNT(*) FROM files WHERE state = 'failed' " +
            "AND trackId IN (SELECT trackId FROM collection_tracks WHERE collectionKey = :key)) AS failed",
    )
    fun collectionSummary(key: String): Flow<DownloadSummary>

    @Query("SELECT * FROM files WHERE trackId = :id")
    suspend fun byTrack(id: String): FileEntity?

    @Query("SELECT trackId FROM files WHERE state = 'done'")
    fun doneIdList(): Flow<List<String>>

    fun doneIds(): Flow<Set<String>> = doneIdList().map { it.toSet() }

    @Query("SELECT COALESCE(SUM(bytes), 0) FROM files WHERE state = 'done'")
    fun totalBytes(): Flow<Long>
}

@Dao
interface PendingPlayDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(play: PendingPlayEntity)

    /** Escuchas aún no confirmadas por el servidor, de la más antigua a la más reciente. */
    @Query("SELECT * FROM pending_plays WHERE serverId IS NULL ORDER BY startedAt")
    suspend fun unsent(): List<PendingPlayEntity>

    @Query("DELETE FROM pending_plays WHERE clientPlayId = :clientPlayId")
    suspend fun delete(clientPlayId: String)

    /** Borra la escucha solo si sigue con los valores que se mandaron. */
    @Query(
        "DELETE FROM pending_plays WHERE clientPlayId = :clientPlayId " +
            "AND msPlayed = :msPlayed AND completed = :completed",
    )
    suspend fun deleteIfUnchanged(clientPlayId: String, msPlayed: Long, completed: Boolean)
}

@Dao
interface PlaybackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(snapshot: PlaybackSnapshotEntity)

    @Query("SELECT * FROM playback_snapshot WHERE id = 0")
    suspend fun load(): PlaybackSnapshotEntity?
}

@Dao
abstract class TrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertAll(tracks: List<TrackEntity>)

    /** Borra los datos de las canciones que ninguna colección pide ya. */
    @Query("DELETE FROM tracks WHERE id NOT IN (SELECT trackId FROM collection_tracks)")
    abstract suspend fun deleteUnneeded()

    @Query(
        "SELECT * FROM tracks WHERE id IN (SELECT trackId FROM files WHERE state = 'done') " +
            "ORDER BY artist, album, discNo, trackNo, title",
    )
    abstract fun downloadedTracks(): Flow<List<TrackEntity>>

    /** Canciones de las colecciones marcadas que no se han podido descargar. */
    @Query(
        "SELECT * FROM tracks WHERE id IN (SELECT trackId FROM files WHERE state = 'failed') " +
            "AND id IN (SELECT trackId FROM collection_tracks) ORDER BY artist, album, discNo, trackNo, title",
    )
    abstract fun failedTracks(): Flow<List<TrackEntity>>

    /** Canciones ya descargadas de una colección, en el orden de la colección. */
    @Query(
        "SELECT tracks.* FROM collection_tracks JOIN tracks ON tracks.id = collection_tracks.trackId " +
            "WHERE collection_tracks.collectionKey = :key " +
            "AND tracks.id IN (SELECT trackId FROM files WHERE state = 'done') ORDER BY collection_tracks.position",
    )
    abstract suspend fun downloadedIn(key: String): List<TrackEntity>

    @Query(
        "SELECT * FROM tracks WHERE id IN (SELECT trackId FROM files WHERE state = 'done') " +
            "AND searchKey LIKE :pattern ESCAPE '\\' ORDER BY artist, album, discNo, trackNo, title",
    )
    protected abstract suspend fun searchByKey(pattern: String): List<TrackEntity>

    /** Busca en lo descargado por título, artista o álbum, sin distinguir acentos ni mayúsculas. */
    suspend fun search(q: String): List<TrackEntity> {
        val escaped = normalizeSearch(q.trim())
            .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return searchByKey("%$escaped%")
    }
}

@Dao
interface PendingLikeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(like: PendingLikeEntity)

    @Query("SELECT * FROM pending_likes")
    suspend fun all(): List<PendingLikeEntity>

    /** Borra el pendiente solo si sigue siendo el que se mandó (si el usuario lo cambió mientras, se queda). */
    @Query("DELETE FROM pending_likes WHERE trackId = :trackId AND liked = :liked")
    suspend fun deleteIfUnchanged(trackId: String, liked: Boolean)
}
