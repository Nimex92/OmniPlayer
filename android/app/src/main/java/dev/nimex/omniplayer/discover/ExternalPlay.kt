package dev.nimex.omniplayer.discover

import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.ui.Messages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * El ▶ de una canción de fuera: la de tu biblioteca si ya la tienes; si no, descargarla (administradores) o su
 * fragmento de 30 s. Pieza de toda la app: el fragmento y el «poner a sonar» son los de la actividad abierta
 * ([attached]).
 */
class ExternalPlay(
    private val downloads: ExternalDownloads,
    private val api: LibraryApi,
    private val attached: () -> AttachedPlayer?,
    private val isAdmin: () -> Boolean,
    private val messages: Messages,
    private val scope: CoroutineScope,
) {
    fun play(t: ExternalTrack) {
        val trackId = t.trackId
        when {
            trackId != null -> {
                attached()?.preview?.stop()
                scope.launch {
                    try {
                        val track = api.track(trackId)
                        attached()?.play?.invoke(listOf(track))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        messages.show(e.message ?: "No se ha podido poner “${t.title}”.")
                    }
                }
            }
            isAdmin() -> {
                attached()?.preview?.stop()
                downloads.start(t)
            }
            else -> attached()?.preview?.toggle(t.deezerId)
        }
    }
}
