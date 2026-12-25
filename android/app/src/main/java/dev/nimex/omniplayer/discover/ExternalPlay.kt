package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.ui.Messages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * El ▶ de una canción de fuera: la de tu biblioteca si ya la tienes; si no, descargarla (administradores) o su
 * fragmento de 30 s. [play] debe volver al hilo principal antes de tocar el reproductor.
 */
class ExternalPlay(
    private val preview: PreviewPlayer,
    private val downloads: ExternalDownloads,
    private val api: LibraryApi,
    private val play: (List<Track>) -> Unit,
    private val isAdmin: () -> Boolean,
    private val messages: Messages,
    private val scope: CoroutineScope,
) {
    fun play(t: ExternalTrack) {
        val trackId = t.trackId
        when {
            trackId != null -> {
                preview.stop()
                scope.launch {
                    try {
                        play(listOf(api.track(trackId)))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        messages.show(e.message ?: "No se ha podido poner “${t.title}”.")
                    }
                }
            }
            isAdmin() -> {
                preview.stop()
                downloads.start(t)
            }
            else -> preview.toggle(t.deezerId)
        }
    }
}
