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
    /** Carga la sesión guardada (el proceso puede haber arrancado solo para este trabajo) y dice qué cuenta hay. */
    private val account: suspend () -> WorkAccount,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        when (account()) {
            WorkAccount.NONE -> return Result.success()
            // Caducada: nada que hacer hasta volver a entrar (la periódica sigue programada).
            WorkAccount.EXPIRED -> return Result.failure()
            WorkAccount.ACTIVE -> Unit
        }
        return sync()
    }

    private suspend fun sync(): Result = try {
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

/** Cuenta con la que empieza un trabajo en segundo plano, ya cargada la sesión guardada. */
enum class WorkAccount {
    /** Sin sesión (o borrando la de una cuenta). */
    NONE,

    /** Sesión caducada: hay que volver a entrar. */
    EXPIRED,

    /** Sesión iniciada. */
    ACTIVE,
}

/** Crea los trabajos de descarga con las dependencias de `AppGraph`; los demás, con la fábrica por defecto. */
class OmniWorkerFactory(
    private val downloader: () -> Downloader,
    private val downloads: () -> Downloads,
    /** Carga la sesión guardada si aún no se ha cargado (ver `AppGraph.workAccount`). */
    private val account: suspend () -> WorkAccount,
) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        DownloadWorker::class.java.name -> DownloadWorker(appContext, workerParameters, downloader(), account)
        SyncWorker::class.java.name -> SyncWorker(appContext, workerParameters, downloads(), account)
        else -> null
    }
}
