package dev.nimex.omniplayer.playlists

import dev.nimex.omniplayer.api.ApiException
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.api.PlaylistDetail
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.downloads.DownloadControls
import dev.nimex.omniplayer.ui.Messages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** «Mi lista n.º N», con el primer N libre empezando por `existentes + 1`. */
fun nextPlaylistName(existing: List<Playlist>): String {
    val names = existing.map { it.name }.toSet()
    var n = existing.size + 1
    while ("Mi lista n.º $n" in names) n++
    return "Mi lista n.º $n"
}

/**
 * Las listas propias y lo que se puede hacer con ellas, compartido por todas las pantallas. Cada operación avisa
 * si falla (y devuelve `null` o `false`); las que cambian algo vuelven a leer [mine] después.
 */
class Playlists(
    private val api: LibraryApi,
    private val downloads: DownloadControls,
    private val messages: Messages,
) {
    private val _mine = MutableStateFlow<List<Playlist>>(emptyList())

    /** Mis listas, como las dejó la última lectura. */
    val mine: StateFlow<List<Playlist>> = _mine.asStateFlow()

    private val _changed = MutableSharedFlow<PlaylistDetail>(extraBufferCapacity = 16)

    /** La lista, completa, tras añadirle canciones: una pantalla abierta de esa lista se pone al día. */
    val changed: SharedFlow<PlaylistDetail> = _changed.asSharedFlow()

    /** Vuelve a leer mis listas; sin red se queda con las que había. */
    suspend fun refresh() {
        try {
            _mine.value = api.playlists()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Se queda con lo que había.
        }
    }

    /** Crea una lista; sin [name] usa el siguiente «Mi lista n.º N». */
    suspend fun create(name: String? = null): Playlist? {
        // El nombre sale de las listas que ya hay: se leen antes (así tampoco se repite tras un arranque en frío).
        if (name == null) refresh()
        val created = run { api.createPlaylist(name ?: nextPlaylistName(_mine.value)) } ?: return null
        refresh()
        return created
    }

    suspend fun addTracks(id: String, name: String, tracks: List<Track>): PlaylistDetail? {
        val detail = run { api.addToPlaylist(id, tracks.map { it.id }) } ?: return null
        messages.show(if (tracks.size == 1) "Añadida a «$name»" else "Añadidas ${tracks.size} canciones a «$name»")
        _changed.tryEmit(detail)
        afterEdit(id)
        return detail
    }

    suspend fun removeEntry(id: String, entryId: Long): PlaylistDetail? {
        val detail = run { api.removeFromPlaylist(id, entryId) } ?: return null
        messages.show("Quitada de la lista")
        afterEdit(id)
        return detail
    }

    suspend fun reorder(id: String, entryIds: List<Long>): PlaylistDetail? {
        val detail = run { api.reorderPlaylist(id, entryIds) } ?: return null
        afterEdit(id)
        return detail
    }

    suspend fun rename(id: String, name: String): Boolean {
        run { api.renamePlaylist(id, name) } ?: return false
        refresh()
        return true
    }

    suspend fun delete(id: String): Boolean {
        run { api.deletePlaylist(id) } ?: return false
        try {
            downloads.unmark("playlist:$id")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // La lista ya está borrada: la copia descargada se limpiará en la siguiente sincronización.
        }
        messages.show("Lista borrada")
        refresh()
        return true
    }

    /** Cierre de sesión: olvida mis listas. */
    fun reset() {
        _mine.value = emptyList()
    }

    /** Pone al día mis listas y la copia descargada de [id]; un fallo ahí no estropea lo ya guardado. */
    private suspend fun afterEdit(id: String) {
        try {
            downloads.refreshIfMarked("playlist:$id")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // La copia descargada se pondrá al día en la siguiente sincronización.
        }
        refresh()
    }

    /** Ejecuta [block]; si falla avisa (el texto del servidor, o el de red) y devuelve null. */
    private suspend fun <T : Any> run(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        messages.show(e.message ?: NETWORK_FAILURE)
        null
    } catch (e: Exception) {
        messages.show(NETWORK_FAILURE)
        null
    }

    companion object {
        const val NETWORK_FAILURE = "No se ha podido guardar el cambio. Comprueba la conexión."
    }
}
