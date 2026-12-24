package dev.nimex.omniplayer.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.Artist
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Playlist
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryState(
    val offline: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val playlists: List<Playlist> = emptyList(),
    /** Listas de otras personas guardadas en tu biblioteca. */
    val saved: List<Playlist> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
)

/** Biblioteca: listas, artistas y álbumes del servidor (sin red, solo los accesos a lo descargado). */
class LibraryViewModel(
    private val api: LibraryApi,
    private val connectivity: Connectivity,
) : ViewModel() {
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            connectivity.online.collect { online ->
                _state.update { it.copy(offline = !online) }
                if (online && _state.value.playlists.isEmpty() && _state.value.albums.isEmpty()) load()
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val playlists = async { attempt { api.playlists() } }
            val saved = async { attempt { api.savedPlaylists() } }
            val artists = async { attempt { api.artists() } }
            val albums = async { attempt { api.albums(0, 500, "title") } }
            val p = playlists.await()
            val sv = saved.await()
            val ar = artists.await()
            val al = albums.await()
            _state.update {
                it.copy(
                    loading = false,
                    error = if (p == null && ar == null && al == null) "No se ha podido cargar la biblioteca." else null,
                    playlists = p ?: it.playlists,
                    saved = sv ?: it.saved,
                    artists = ar ?: it.artists,
                    albums = al ?: it.albums,
                )
            }
        }
    }
}
