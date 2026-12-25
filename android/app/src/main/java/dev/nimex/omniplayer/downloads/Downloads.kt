package dev.nimex.omniplayer.downloads

import android.util.Log
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.api.UnauthorizedException
import dev.nimex.omniplayer.data.CollectionEntity
import dev.nimex.omniplayer.data.DownloadSummary
import dev.nimex.omniplayer.data.OmniDatabase
import dev.nimex.omniplayer.data.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Lo que las pantallas usan de las descargas (las pruebas usan uno falso). */
interface DownloadControls {
    fun isMarked(key: String): Flow<Boolean>

    /** Progreso de una colección: cuántas de sus canciones están ya en el móvil. */
    fun progressOf(key: String): Flow<DownloadSummary>

    /** Progreso de todo lo marcado. */
    val progress: Flow<DownloadSummary>
    val useMobileData: Flow<Boolean>
    suspend fun mark(key: String, title: String, coverTrackId: String?, ownerName: String? = null)
    suspend fun unmark(key: String)
    suspend fun removeAll()

    /** Tras cambiar una lista: si [key] está descargada, se pone al día y se encola lo nuevo. */
    suspend fun refreshIfMarked(key: String)
    suspend fun setUseMobileData(value: Boolean)

    /** Vuelve a intentar ya lo que falta y lo que falló. */
    suspend fun retry()
}

/**
 * Colecciones marcadas para escuchar sin conexión («likes», «album:<id>», «playlist:<id>», «track:<id>») y sus
 * archivos en `<filesDir>/music/`. Una canción que está en varias colecciones se guarda una vez y solo se borra
 * cuando ninguna la pide.
 */
class Downloads(
    private val db: OmniDatabase,
    private val api: OmniApi,
    private val workManager: WorkManager,
    private val settings: DownloadSettings,
    private val filesDir: File,
    /** False tras cerrar sesión o mientras se borra una cuenta: entonces no se escribe nada. */
    private val canWrite: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
) : DownloadControls {
    /** Una sola operación sobre colecciones a la vez (marcar, quitar, refrescar, borrar todo). */
    private val mutex = Mutex()
    private val musicDir = File(filesDir, MUSIC_DIR)
    private val json = Json { encodeDefaults = true }

    override fun isMarked(key: String): Flow<Boolean> = db.collections().isMarked(key)

    override fun progressOf(key: String): Flow<DownloadSummary> = db.files().collectionSummary(key)

    override val progress: Flow<DownloadSummary> = db.files().summary()

    override val useMobileData: Flow<Boolean> = settings.useMobileData

    /** Cambia el ajuste y vuelve a encolar la descarga con la nueva restricción de red. */
    override suspend fun setUseMobileData(value: Boolean) {
        settings.setUseMobileData(value)
        schedule(ExistingWorkPolicy.REPLACE)
    }

    /**
     * Guarda la colección y sus canciones y encola la descarga. Si no se pueden pedir las canciones (sin red, error
     * del servidor) lanza la excepción y no se guarda nada.
     */
    override suspend fun mark(key: String, title: String, coverTrackId: String?, ownerName: String?) {
        mutex.withLock {
            if (!canWrite()) return
            val tracks = fetch(key)
            if (!canWrite()) return
            db.withTransaction {
                db.collections().upsert(CollectionEntity(key, title, coverTrackId, clock(), ownerName))
                save(key, tracks)
            }
            // Al volver a marcar una colección que ha cambiado, lo que ya no está sobra.
            cleanup()
        }
        enqueue()
    }

    /** Quita la colección y borra los archivos que ya no pide ninguna otra. */
    override suspend fun unmark(key: String) {
        mutex.withLock {
            db.collections().delete(key)
            cleanup()
        }
    }

    /**
     * Vuelve a pedir cada colección: añade lo nuevo, quita lo que ya no está y borra lo que sobra. Una colección que
     * ya no existe en el servidor (404) se quita. Sin red o con la sesión caducada lanza la excepción (lo ya
     * refrescado se queda).
     */
    suspend fun refreshAll() = refresh(only = null)

    /** Como [refreshAll], solo con la colección [only] (si es null, todas). */
    private suspend fun refresh(only: String?) {
        mutex.withLock {
            if (!canWrite()) return
            try {
                for (c in db.collections().list()) {
                    if (only != null && c.key != only) continue
                    val tracks = try {
                        fetch(c.key)
                    } catch (e: UnauthorizedException) {
                        throw e
                    } catch (e: ApiException) {
                        // Una lista solo se quita con el 404 propio de las listas; el «No existe.» genérico de un
                        // servidor antiguo sin la ruta cuenta como fallo pasajero.
                        val gone = e.status == 404 && (!c.key.startsWith("playlist:") || e.message == LIST_GONE)
                        if (gone && canWrite()) db.collections().delete(c.key)
                        continue
                    }
                    if (!canWrite()) return
                    db.withTransaction { save(c.key, tracks) }
                }
            } finally {
                if (canWrite()) cleanup()
            }
        }
    }

    /**
     * Al abrir la app: compara con el servidor lo marcado (si hay algo) y encola lo que falte. Sin red, con la sesión
     * caducada (el 401 ya lo ha visto la sesión) o con un error del servidor, se queda como estaba y se encola igual.
     */
    suspend fun refreshAndEnqueue() {
        if (canWrite() && db.collections().list().isNotEmpty()) bestEffort { refreshAll() }
        enqueue()
    }

    /** Tras mandar un «me gusta»: si [key] está descargada, se pone al día y se encola lo nuevo. */
    override suspend fun refreshIfMarked(key: String) {
        if (!canWrite() || !db.collections().isMarked(key).first()) return
        bestEffort { refresh(only = key) }
        enqueue()
    }

    private suspend fun bestEffort(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "No se han podido poner al día las descargas", e)
        } catch (e: ApiException) {
            Log.w(TAG, "No se han podido poner al día las descargas (${e.status})")
        }
    }

    /** Quita todas las colecciones y borra la carpeta de música entera (también al cerrar sesión). */
    override suspend fun removeAll() {
        workManager.cancelUniqueWork(DOWNLOAD_WORK).await()
        workManager.cancelUniqueWork(SYNC_WORK).await()
        mutex.withLock {
            db.withTransaction {
                db.collections().deleteAll()
                db.files().deleteAll()
                db.tracks().deleteUnneeded()
            }
            withContext(Dispatchers.IO) { musicDir.deleteRecursively() }
        }
    }

    /**
     * Encola la descarga (única, `KEEP`: si ya hay una en marcha no se duplica; esa repasa la lista hasta que no
     * falta nada, así recoge también lo recién marcado) y la sincronización periódica.
     */
    suspend fun enqueue() = schedule(ExistingWorkPolicy.KEEP)

    /** «Reintentar»: lanza ya una descarga nueva (sustituye a la que espera su turno tras un fallo). */
    override suspend fun retry() = schedule(ExistingWorkPolicy.REPLACE)

    private suspend fun schedule(policy: ExistingWorkPolicy) {
        if (!canWrite()) return
        val mobile = settings.useMobileData.first()
        workManager.enqueueUniqueWork(DOWNLOAD_WORK, policy, downloadRequest(mobile)).await()
        workManager.enqueueUniquePeriodicWork(SYNC_WORK, ExistingPeriodicWorkPolicy.KEEP, syncRequest()).await()
    }

    private suspend fun fetch(key: String): List<Track> = when {
        key == LIKES -> api.likedTracks()
        key == MIX -> api.mix().tracks
        key.startsWith("album:") -> api.album(key.removePrefix("album:")).second
        key.startsWith("playlist:") -> api.playlist(key.removePrefix("playlist:")).entries.map { it.track }
        key.startsWith("track:") -> listOf(api.track(key.removePrefix("track:")))
        else -> throw IllegalArgumentException("Colección desconocida: $key")
    }

    /** Dentro de una transacción. */
    private suspend fun save(key: String, tracks: List<Track>) {
        db.tracks().upsertAll(tracks.distinctBy { it.id }.map(::entity))
        db.collections().replaceTracks(key, tracks.map { it.id })
    }

    // Entidad nueva desde `Track` (no `copy()`): así `searchKey` se calcula con los datos de ahora.
    private fun entity(t: Track) = TrackEntity(
        id = t.id,
        title = t.title,
        artist = t.artist,
        album = t.album,
        albumId = t.albumId,
        artistId = t.artistId,
        trackNo = t.trackNo,
        discNo = t.discNo,
        durationMs = t.durationMs,
        json = json.encodeToString(Track.serializer(), t),
    )

    /**
     * Borra los archivos (descargados, a medias o fallidos) y las filas de las canciones que ya no pide ninguna
     * colección, y cualquier archivo suelto de la carpeta de música que no sea de una canción pedida.
     */
    private suspend fun cleanup() = withContext(Dispatchers.IO) {
        val files = db.files()
        for (f in files.unneeded()) {
            f.path?.let { inMusicDir(it)?.delete() }
            files.delete(f.trackId)
        }
        val needed = files.neededTrackIds().toSet()
        musicDir.listFiles()?.forEach { if (it.name.substringBeforeLast('.') !in needed) it.delete() }
        db.tracks().deleteUnneeded()
    }

    /** El archivo de [path] si está dentro de la carpeta de música (nunca se borra nada fuera). */
    private fun inMusicDir(path: String): File? {
        val raw = File(path)
        val file = (if (raw.isAbsolute) raw else File(filesDir, path)).canonicalFile
        return file.takeIf { it.path.startsWith(musicDir.canonicalPath + File.separator) }
    }

    companion object {
        /** Mensaje del 404 de una lista que ya no existe o ya no es visible (el servidor antiguo responde «No existe.»). */
        const val LIST_GONE = "No existe esa lista."
        const val DOWNLOAD_WORK = "descargas"
        const val SYNC_WORK = "descargas-sincronizar"
        const val MUSIC_DIR = "music"
        const val LIKES = "likes"
        const val MIX = "mix"
        private const val TAG = "Downloads"

        /** Descarga con wifi (red no medida) salvo que el ajuste permita datos móviles. */
        fun downloadRequest(useMobileData: Boolean): OneTimeWorkRequest =
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (useMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED)
                        .setRequiresStorageNotLow(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()

        /** Cada 6 h y solo con wifi: vuelve a pedir las colecciones y encola lo que falte. */
        fun syncRequest(): PeriodicWorkRequest =
            PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                .build()
    }
}
