package dev.nimex.omniplayer.ui.top

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.TopArtist
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TopState(
    /** `30d` (últimos 30 días) o `all` (siempre). */
    val range: String = "30d",
    val loading: Boolean = false,
    val error: String? = null,
    val offline: Boolean = false,
    val artists: List<TopArtist> = emptyList(),
    val tracks: List<Track> = emptyList(),
)

/** Lo que no hay que enseñar cuando no se ha escuchado nada en ese rango. */
fun emptyTitle(range: String) =
    if (range == "all") "Todavía no has escuchado nada entero." else "Este mes todavía no has escuchado nada entero."

const val EMPTY_HINT = "Cuenta lo que escuchas al menos 30 segundos."

/** Lo más escuchado: se pide entero (sin límite) al abrir la pantalla y cada vez que cambias de pastilla. */
class TopViewModel(
    private val api: LibraryApi,
    private val connectivity: Connectivity,
) : ViewModel() {
    private val _state = MutableStateFlow(TopState())
    val state: StateFlow<TopState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            connectivity.online.collect { online ->
                if (online) {
                    _state.update { it.copy(offline = false) }
                    load()
                } else {
                    loadJob?.cancel()
                    _state.update { it.copy(offline = true, loading = false, error = null) }
                }
            }
        }
    }

    fun setRange(range: String) {
        if (range == _state.value.range && !_state.value.offline) return
        // Se vacía a la vez: mientras carga no se ve lo del otro rango.
        _state.update { it.copy(range = range, artists = emptyList(), tracks = emptyList()) }
        load()
    }

    fun load() {
        if (!connectivity.online.value) return
        loadJob?.cancel()
        val range = _state.value.range
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val artists = async { attempt { api.topArtists(range, null) } }
            val tracks = async { attempt { api.topTracks(range, null) } }
            val a = artists.await()
            val t = tracks.await()
            _state.update {
                it.copy(
                    loading = false,
                    error = if (a == null && t == null) "No se han podido cargar tus más escuchados." else null,
                    artists = a ?: emptyList(),
                    tracks = t ?: emptyList(),
                )
            }
        }
    }
}
