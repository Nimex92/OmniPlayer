package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.DownloadJob
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.ui.Messages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.math.roundToInt

/**
 * Descargas de canciones de fuera a la biblioteca (solo administradores): el servidor la busca en YouTube y la baja;
 * aquí se pregunta cada [pollMs] cómo va. Es una pieza de toda la app (vive en `AppGraph`): sigue aunque se cambie de
 * pantalla o se gire el móvil. Los mandos y el «poner a sonar» se leen de la actividad abierta ([attached]) en el
 * momento de usarlos. Al acabar, suena si sigue siendo la última pedida y no se ha puesto otra cosa desde entonces;
 * si no (o no hay ninguna actividad abierta), solo se avisa.
 */
class ExternalDownloads(
    private val api: LibraryApi,
    private val attached: () -> AttachedPlayer?,
    private val messages: Messages,
    private val scope: CoroutineScope,
    private val onLibraryChanged: () -> Unit,
    private val pollMs: Long = 700,
) {
    private val _jobs = MutableStateFlow<Map<Long, DownloadJob>>(emptyMap())

    /** Descargas en curso, por id de Deezer. */
    val jobs: StateFlow<Map<Long, DownloadJob>> = _jobs.asStateFlow()

    /** La última pedida (id de Deezer). */
    @Volatile private var latest: Long? = null

    /** Pedidas sin acabar y su corrutina (también antes de que el servidor conteste a la primera petición). */
    private val running = mutableMapOf<Long, Job>()

    private fun currentTrackId(): String? = attached()?.controls?.nowPlaying?.value?.track?.id

    fun start(t: ExternalTrack) {
        val id = t.deezerId
        val before = currentTrackId()
        val work = synchronized(running) {
            // Ya se está bajando: no hace nada (ni pasa a ser la última pedida).
            if (id in running) return
            latest = id
            scope.launch(start = CoroutineStart.LAZY) { download(t, before) }.also { running[id] = it }
        }
        work.start()
    }

    /** Al cerrar sesión: corta las descargas en curso y lo olvida todo. */
    fun reset() {
        synchronized(running) {
            running.values.forEach { it.cancel() }
            running.clear()
            _jobs.value = emptyMap()
            latest = null
        }
    }

    private suspend fun download(t: ExternalTrack, before: String?) {
        val id = t.deezerId
        val me = currentCoroutineContext()[Job]
        // Solo esta corrutina escribe lo de [id], y solo mientras siga siendo la suya (tras `reset`, ya no).
        fun put(job: DownloadJob) = synchronized(running) {
            if (running[id] === me) _jobs.update { it + (id to job) }
        }
        try {
            var job = api.startDownload(id)
            put(job)
            while (!job.finished) {
                delay(pollMs)
                job = poll(job.id)
                put(job)
            }
            val trackId = job.trackId
            if (job.status == "failed" || trackId == null) {
                messages.show("No se ha podido descargar «${t.title}». ${job.error.orEmpty()}".trim())
                return
            }
            // La biblioteca ha cambiado: lo que esté en pantalla se vuelve a pedir.
            onLibraryChanged()
            val here = attached()
            val untouched = here != null && here.controls.nowPlaying.value.track?.id == before
            if (latest == id && untouched) {
                val track = api.track(trackId)
                // Se vuelve a leer: la actividad puede haber cambiado mientras se pedía la canción.
                val now = attached()
                if (now != null) now.play(listOf(track)) else messages.show("«${t.title}» ya está en tu biblioteca")
            } else {
                messages.show("«${t.title}» ya está en tu biblioteca")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Solo el mensaje del servidor (ya en español); el de un fallo de red suele venir en inglés.
            val detail = (e as? ApiException)?.message.orEmpty()
            messages.show("No se ha podido descargar «${t.title}». $detail".trim())
        } finally {
            synchronized(running) {
                if (running[id] === me) {
                    running.remove(id)
                    _jobs.update { it - id }
                }
            }
        }
    }

    /**
     * Pregunta cómo va [jobId]. Un fallo de red suelto no abandona la descarga (el servidor sigue con ella): se
     * reintenta hasta [POLL_ATTEMPTS] veces. Un error del servidor ([ApiException]) sí la deja enseguida.
     */
    private suspend fun poll(jobId: String): DownloadJob {
        var attempt = 1
        while (true) {
            try {
                return api.downloadJob(jobId)
            } catch (e: IOException) {
                if (attempt >= POLL_ATTEMPTS) throw e
                attempt++
                delay(pollMs)
            }
        }
    }

    private companion object {
        const val POLL_ATTEMPTS = 3
    }
}

/** Lo que va diciendo una descarga, para la fila. */
fun describe(job: DownloadJob): String = when (job.status) {
    "queued" -> "En cola…"
    "searching" -> "Buscando en YouTube…"
    "downloading" -> "Descargando… ${(job.progress ?: 0.0).roundToInt()} %"
    "tagging" -> "Guardando en tu biblioteca…"
    else -> ""
}
