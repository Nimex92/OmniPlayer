package dev.nimex.omniplayer.downloads

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.nimex.omniplayer.BuildConfig
import dev.nimex.omniplayer.api.OmniApi
import dev.nimex.omniplayer.data.FileEntity
import dev.nimex.omniplayer.data.OmniDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Baja las canciones que piden las colecciones marcadas. Lo lanza WorkManager con la red que permita el ajuste. */
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
    private val downloader: Downloader,
    /** Carga la sesión guardada (el proceso puede haber arrancado solo para este trabajo) y dice qué cuenta hay. */
    private val account: suspend () -> WorkAccount,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        when (account()) {
            // Sin sesión no hay nada que bajar.
            WorkAccount.NONE -> return Result.success()
            // Caducada: no se toca nada; al volver a entrar se encola de nuevo.
            WorkAccount.EXPIRED -> return Result.failure()
            WorkAccount.ACTIVE -> Unit
        }
        return download()
    }

    private suspend fun download(): Result = when (downloader.run()) {
        Downloader.Outcome.DONE, Downloader.Outcome.STOPPED -> Result.success()
        Downloader.Outcome.RETRY -> Result.retry()
        // Sesión caducada: se para aquí y se conserva lo bajado; el siguiente `enqueue()` (al volver a entrar o en
        // la sincronización periódica) lo retoma.
        Downloader.Outcome.UNAUTHORIZED -> Result.failure()
    }
}

/**
 * Descarga a `<filesDir>/music/<id>.part` (reanudando con `Range` si ya existe) y, al terminar, lo renombra a
 * `<id>.<ext>` y anota el `FileEntity` como `done`. Una canción que falla queda `failed` y se sigue con las demás.
 * Repasa la lista hasta que no falta nada, así recoge también lo que se marque mientras trabaja.
 */
class Downloader(
    private val db: OmniDatabase,
    private val api: OmniApi,
    private val http: OkHttpClient,
    private val token: () -> String?,
    private val filesDir: File,
    /** False tras cerrar sesión o mientras se borra una cuenta: entonces no se escribe nada. */
    private val canWrite: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    enum class Outcome { DONE, RETRY, UNAUTHORIZED, STOPPED }

    private enum class Step { OK, FAILED, NETWORK, UNAUTHORIZED, STOPPED }

    /** Se lanza al ver que ya no se puede escribir (cierre de sesión a mitad de una canción). */
    private class Stop : Exception()

    private val files = db.files()
    private val musicDir = File(filesDir, Downloads.MUSIC_DIR)

    suspend fun run(): Outcome = withContext(Dispatchers.IO) {
        val attempted = mutableSetOf<String>()
        var networkErrors = false
        while (true) {
            if (!canWrite()) return@withContext Outcome.STOPPED
            val pending = files.neededTrackIds().filter { it !in attempted && !isDone(it) }
            if (pending.isEmpty()) break
            for (id in pending) {
                attempted += id
                when (download(id)) {
                    Step.OK, Step.FAILED -> Unit
                    Step.NETWORK -> networkErrors = true
                    Step.UNAUTHORIZED -> return@withContext Outcome.UNAUTHORIZED
                    Step.STOPPED -> return@withContext Outcome.STOPPED
                }
            }
        }
        if (networkErrors) Outcome.RETRY else Outcome.DONE
    }

    /** `done` y el archivo sigue en su sitio (si alguien lo borró, se vuelve a bajar). */
    private suspend fun isDone(id: String): Boolean {
        val f = files.byTrack(id) ?: return false
        return f.state == "done" && f.path != null && resolve(f.path).isFile
    }

    private fun resolve(path: String): File = File(path).let { if (it.isAbsolute) it else File(filesDir, path) }

    private suspend fun download(id: String): Step {
        val part = File(musicDir, "$id.part")
        val partPath = "${Downloads.MUSIC_DIR}/$id.part"
        try {
            if (!canWrite()) return Step.STOPPED
            musicDir.mkdirs()
            files.upsert(FileEntity(id, "downloading", part.length(), partPath, null, clock()))
            // Dos intentos: si el servidor no respeta el `Range` se empieza de cero.
            repeat(2) {
                val from = if (part.isFile) part.length() else 0L
                fetch(id, part, from)?.let { return it }
            }
            return markFailed(id, part, "No se ha podido reanudar la descarga")
        } catch (e: Stop) {
            part.delete()
            return Step.STOPPED
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Sin red o se cortó: se conserva el `.part` para seguir donde iba.
            if (!canWrite()) return Step.STOPPED
            files.upsert(FileEntity(id, "missing", part.length(), partPath, e.message ?: "Sin conexión", clock()))
            return Step.NETWORK
        }
    }

    /** Pide la canción desde [from]. Devuelve null si hay que volver a intentarlo desde cero. */
    private suspend fun fetch(id: String, part: File, from: Long): Step? {
        val builder = Request.Builder().url(api.streamUrl(id, "original"))
            .header("User-Agent", "OmniPlayer-Android/${BuildConfig.VERSION_NAME}")
        token()?.let { builder.header("Authorization", "Bearer $it") }
        if (from > 0) builder.header("Range", "bytes=$from-")
        http.newCall(builder.build()).await().use { response ->
            val partPath = "${Downloads.MUSIC_DIR}/$id.part"
            when {
                response.code == 401 -> {
                    if (!canWrite()) return Step.STOPPED
                    files.upsert(FileEntity(id, "missing", part.length(), partPath, "Sesión caducada", clock()))
                    return Step.UNAUTHORIZED
                }
                response.code == 416 && from > 0 -> {
                    part.delete()
                    return null
                }
                !response.isSuccessful -> return markFailed(id, part, "Error del servidor (${response.code})")
            }
            val append = from > 0 && response.code == 206 && rangeStart(response) == from
            if (from > 0 && response.code == 206 && !append) {
                // Un trozo que no es el que se pidió: no se puede pegar al `.part`.
                part.delete()
                return null
            }
            val contentType = response.header("Content-Type")
            if (!isAudio(contentType)) {
                // Una página de error de un proxy, un portal cautivo, un reto anti-bots…: no es la canción.
                return markFailed(id, part, "El servidor no ha devuelto audio")
            }
            val body = response.body ?: return markFailed(id, part, "Respuesta vacía")
            // Tamaño total de la canción si el servidor lo dice (para no dar por buena una descarga cortada).
            val expected = if (append) rangeTotal(response) else body.contentLength().takeIf { it >= 0 }
            (if (append) part.sink(append = true) else part.sink()).buffer().use { out ->
                val source = body.source()
                val buffer = okio.Buffer()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!canWrite()) throw Stop()
                    val read = source.read(buffer, CHUNK)
                    if (read == -1L) break
                    out.write(buffer, read)
                }
            }
            if (expected != null && part.length() != expected) {
                return markFailed(id, part, "La descarga no ha llegado completa")
            }
            return finish(id, part, extensionFor(contentType))
        }
    }

    private suspend fun finish(id: String, part: File, ext: String): Step {
        if (!canWrite()) throw Stop()
        val target = File(musicDir, "$id.$ext")
        // Otra extensión de una descarga anterior (el servidor cambió de formato): fuera.
        musicDir.listFiles()?.forEach {
            if (it != part && it != target && it.name.substringBeforeLast('.') == id) it.delete()
        }
        target.delete()
        if (!part.renameTo(target)) return markFailed(id, part, "No se ha podido guardar el archivo")
        if (id !in files.neededTrackIds()) {
            // Se desmarcó mientras se bajaba.
            target.delete()
            files.delete(id)
            return Step.OK
        }
        files.upsert(FileEntity(id, "done", target.length(), "${Downloads.MUSIC_DIR}/${target.name}", null, clock()))
        return Step.OK
    }

    private suspend fun markFailed(id: String, part: File, error: String): Step {
        if (!canWrite()) return Step.STOPPED
        part.delete()
        files.upsert(FileEntity(id, "failed", 0, null, error, clock()))
        return Step.FAILED
    }

    /** Total de `Content-Range: bytes a-b/total` (null si es `*` o no viene). */
    private fun rangeTotal(response: Response): Long? =
        response.header("Content-Range")?.substringAfterLast('/', "")?.trim()?.toLongOrNull()

    private fun rangeStart(response: Response): Long? =
        response.header("Content-Range")?.let { RANGE.find(it)?.groupValues?.get(1)?.toLongOrNull() }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response) { _, value, _ -> value.close() }
            }
        })
    }

    companion object {
        private const val CHUNK = 64L * 1024
        private val RANGE = Regex("""bytes\s+(\d+)-""")

        /** Solo se guarda lo que el servidor dice que es audio (o binario sin más). */
        fun isAudio(contentType: String?): Boolean {
            val type = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return false
            return type.startsWith("audio/") || type == "application/octet-stream"
        }

        /** Extensión del archivo según el `Content-Type` del servidor. */
        fun extensionFor(contentType: String?): String =
            when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
                "audio/flac", "audio/x-flac" -> "flac"
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac" -> "m4a"
                "audio/ogg", "audio/opus" -> "ogg"
                "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
                else -> "audio"
            }
    }
}
