package dev.nimex.omniplayer.ui

import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * «Iniciar radio»: pide al servidor la radio de [track] y la pone a sonar con [play] en [main] (el hilo principal);
 * si no se puede, avisa.
 */
suspend fun startRadio(
    track: Track,
    api: LibraryApi,
    messages: Messages,
    main: CoroutineContext,
    play: (List<Track>) -> Unit,
) {
    val tracks = try {
        api.radio(track.id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        messages.show(e.message ?: RADIO_FAILURE)
        return
    } catch (e: Exception) {
        messages.show(RADIO_FAILURE)
        return
    }
    if (tracks.isEmpty()) {
        messages.show("No hay canciones para esta radio.")
        return
    }
    // El reproductor (MediaController) solo admite llamadas desde el hilo principal, y esto se lanza en appScope (IO).
    withContext(main) { play(tracks) }
}

private const val RADIO_FAILURE = "No se ha podido poner la radio. Comprueba la conexión."
