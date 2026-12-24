package dev.nimex.omniplayer.downloads

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import dev.nimex.omniplayer.api.UnauthorizedException
import java.io.IOException

/** Cada 6 h con wifi: pone al día las colecciones marcadas y encola lo que falte por bajar. */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
    private val downloads: Downloads,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        downloads.refreshAll()
        downloads.enqueue()
        Result.success()
    } catch (e: UnauthorizedException) {
        // Sesión caducada: nada que hacer hasta volver a entrar; la próxima vuelta lo intenta de nuevo.
        Result.success()
    } catch (e: IOException) {
        Result.retry()
    }
}

/** Crea los trabajos de descarga con las dependencias de `AppGraph`; los demás, con la fábrica por defecto. */
class OmniWorkerFactory(
    private val downloader: () -> Downloader,
    private val downloads: () -> Downloads,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        DownloadWorker::class.java.name -> DownloadWorker(appContext, workerParameters, downloader())
        SyncWorker::class.java.name -> SyncWorker(appContext, workerParameters, downloads())
        else -> null
    }
}
