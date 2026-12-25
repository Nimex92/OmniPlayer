package dev.nimex.omniplayer.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.ExternalArtist
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExternalArtistState(
    val artist: ExternalArtist? = null,
    val tracks: List<ExternalTrack> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

/** Artista de Deezer que no está en tu biblioteca: su ficha y sus canciones. */
class ExternalArtistViewModel(
    private val deezerId: Long,
    private val api: LibraryApi,
) : ViewModel() {
    private val _state = MutableStateFlow(ExternalArtistState())
    val state: StateFlow<ExternalArtistState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val r = attempt { api.externalArtist(deezerId) }
            _state.value = if (r == null) {
                ExternalArtistState(loading = false, error = "No se ha podido cargar este artista.")
            } else {
                ExternalArtistState(artist = r.first, tracks = r.second, loading = false)
            }
        }
    }
}
