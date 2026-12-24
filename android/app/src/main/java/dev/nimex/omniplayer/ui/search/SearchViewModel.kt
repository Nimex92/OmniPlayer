package dev.nimex.omniplayer.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.SearchResult
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchState(
    val query: String = "",
    val offline: Boolean = false,
    val searching: Boolean = false,
    val error: String? = null,
    val result: SearchResult = SearchResult(),
)

/** Busca en la biblioteca del servidor; sin red, en lo descargado. Con el texto en blanco no busca nada. */
@OptIn(FlowPreview::class)
class SearchViewModel(
    private val api: LibraryApi,
    connectivity: Connectivity,
    private val offline: OfflineLibrary,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val _state = MutableStateFlow(SearchState(offline = !connectivity.online.value))
    val state: StateFlow<SearchState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(query.debounce(DEBOUNCE_MS).distinctUntilChanged(), connectivity.online) { q, online -> q.trim() to online }
                .distinctUntilChanged()
                .collectLatest { (q, online) ->
                    _state.update { it.copy(offline = !online) }
                    if (q.isEmpty()) {
                        _state.update { it.copy(searching = false, error = null, result = SearchResult()) }
                        return@collectLatest
                    }
                    _state.update { it.copy(searching = true, error = null) }
                    val result = if (online) {
                        attempt { api.search(q) }
                    } else {
                        attempt { SearchResult(tracks = offline.search(q)) }
                    }
                    _state.update {
                        it.copy(
                            searching = false,
                            result = result ?: SearchResult(),
                            error = if (result == null) "No se ha podido buscar." else null,
                        )
                    }
                }
        }
    }

    fun setQuery(text: String) {
        _state.update { it.copy(query = text) }
        query.value = text
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
    }
}
