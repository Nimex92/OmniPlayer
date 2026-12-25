package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.DownloadJob
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.PlayerControls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Descargas de canciones de fuera a la biblioteca (solo administradores): el servidor la busca en YouTube y la baja;
 * aquí se pregunta cada [pollMs] cómo va. Es una pieza de toda la app: sigue aunque se cambie de pantalla. Al acabar,
 * suena si sigue siendo la última pedida y no se ha puesto otra cosa desde entonces; si no, solo se avisa.
 * [play] debe volver al hilo principal antes de tocar el reproductor.
 */
class ExternalDownloads(
    private val api: LibraryApi,
    private val player: PlayerControls,
    private val play: (List<Track>) -> Unit,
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

    /** Pedidas que aún no han acabado (también antes de que el servidor conteste a la primera petición). */
    private val running = mutableSetOf<Long>()

    fun start(t: ExternalTrack) {
        val id = t.deezerId
        latest = id
        // Ya se está bajando: sonará al acabar, si sigue siendo lo último pedido.
        if (!synchronized(running) { running.add(id) }) return
        val before = player.nowPlaying.value.track?.id
        scope.launch {
            try {
                var job = api.startDownload(id)
                _jobs.update { it + (id to job) }
                while (!job.finished) {
                    delay(pollMs)
                    job = api.downloadJob(job.id)
                    _jobs.update { it + (id to job) }
                }
                val trackId = job.trackId
                if (job.status == "failed" || trackId == null) {
                    messages.show("No se ha podido descargar “${t.title}”. ${job.error.orEmpty()}".trim())
                    return@launch
                }
                // La biblioteca ha cambiado: lo que esté en pantalla se vuelve a pedir.
                onLibraryChanged()
                val untouched = player.nowPlaying.value.track?.id == before
                if (latest == id && untouched) {
                    play(listOf(api.track(trackId)))
                } else {
                    messages.show("“${t.title}” ya está en tu biblioteca")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show(e.message ?: "No se ha podido descargar “${t.title}”.")
            } finally {
                _jobs.update { it - id }
                synchronized(running) { running.remove(id) }
            }
        }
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
