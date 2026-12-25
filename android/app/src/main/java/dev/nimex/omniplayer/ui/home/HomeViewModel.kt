package dev.nimex.omniplayer.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.BecauseYouListen
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Recommendations
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.DownloadedCollection
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeState(
    val offline: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val mix: List<Track> = emptyList(),
    val recent: List<Album> = emptyList(),
    val because: List<BecauseYouListen> = emptyList(),
    val rediscover: List<Album> = emptyList(),
    val downloaded: List<DownloadedCollection> = emptyList(),
)

/** Inicio: con red, lo del servidor y lo descargado; sin red, solo lo descargado. */
class HomeViewModel(
    private val api: LibraryApi,
    private val connectivity: Connectivity,
    offline: OfflineLibrary,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            offline.collections.collect { list -> _state.update { it.copy(downloaded = list) } }
        }
        viewModelScope.launch {
            connectivity.online.collect { online ->
                if (online) {
                    _state.update { it.copy(offline = false) }
                    load()
                } else {
                    loadJob?.cancel()
                    _state.update {
                        it.copy(
                            offline = true, loading = false, error = null,
                            mix = emptyList(), recent = emptyList(), because = emptyList(), rediscover = emptyList(),
                        )
                    }
                }
            }
        }
    }

    /** Vuelve a pedir las secciones al servidor (cada una por su cuenta: si una falla, las demás se ven). */
    fun load() {
        if (!connectivity.online.value) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val mix = async { attempt { api.mix().tracks } }
            val recent = async { attempt { api.recentAlbums() } }
            val recs = async { attempt { api.recommendations() } }
            val m = mix.await()
            val r = recent.await()
            val rec: Recommendations? = recs.await()
            _state.update {
                it.copy(
                    loading = false,
                    error = if (m == null && r == null && rec == null) "No se ha podido cargar el inicio." else null,
                    mix = m.orEmpty(),
                    recent = r.orEmpty(),
                    because = rec?.becauseYouListen.orEmpty(),
                    rediscover = rec?.rediscover.orEmpty(),
                )
            }
        }
    }
}
