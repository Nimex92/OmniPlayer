package dev.nimex.omniplayer.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.ExternalTrack
import dev.nimex.omniplayer.api.SearchResult
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
    val scope: SearchScope = SearchScope.ALL,
    /** Canciones de fuera de la biblioteca (Deezer); su fallo nunca pone [error]. */
    val external: List<ExternalTrack> = emptyList(),
    val externalSearching: Boolean = false,
    val externalFailed: Boolean = false,
    /** Cuántas de fuera se enseñan en «Fuera de tu biblioteca». */
    val shown: Int = PAGE,
) {
    /** Lo de fuera que se ve: en «Todo» hasta 10 y nada si falló; en «Fuera», de 25 en 25. */
    val visibleExternal: List<ExternalTrack>
        get() = when {
            offline || externalFailed -> emptyList()
            scope == SearchScope.ALL -> external.take(ALL_EXTERNAL)
            scope == SearchScope.OUTSIDE -> external.take(shown)
            else -> emptyList()
        }

    /**
     * El aviso de que la biblioteca no tiene nada para [query] (null si no toca). En «Todo» con red puede haber cosas
     * de fuera, así que habla solo de la biblioteca, como la web; donde solo se ve la biblioteca, el de siempre.
     */
    val libraryEmptyText: String?
        get() {
            val q = query.trim()
            val outside = !offline && scope == SearchScope.OUTSIDE
            if (outside || q.isEmpty() || searching || error != null) return null
            val r = result
            if (r.artists.isNotEmpty() || r.albums.isNotEmpty() || r.tracks.isNotEmpty() || r.people.isNotEmpty() ||
                r.playlists.isNotEmpty()
            ) return null
            val withExternal = !offline && scope == SearchScope.ALL && q.length >= MIN_EXTERNAL_CHARS
            return if (withExternal) "No hay nada con «$q» en la biblioteca." else "No hay resultados para «$q»."
        }
}

const val PAGE = 25
const val ALL_EXTERNAL = 10
private const val MIN_EXTERNAL_CHARS = 2

private data class Params(val q: String, val online: Boolean, val scope: SearchScope, val tick: Int)

/**
 * Busca en la biblioteca del servidor; sin red, en lo descargado. Con el texto en blanco no busca nada. Fuera de la
 * biblioteca (Deezer) se busca aparte, con su propio estado, según el ámbito elegido.
 */
@OptIn(FlowPreview::class)
class SearchViewModel(
    private val api: LibraryApi,
    connectivity: Connectivity,
    private val offline: OfflineLibrary,
    private val settings: SearchSettings,
    libraryChanged: Flow<Unit> = emptyFlow(),
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val scope = MutableStateFlow(SearchScope.ALL)
    private val tick = MutableStateFlow(0)
    private val _state = MutableStateFlow(SearchState(offline = !connectivity.online.value))
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private var scopeChosen = false

    init {
        viewModelScope.launch {
            val saved = settings.scope.first()
            if (!scopeChosen) setScopeState(saved)
        }
        viewModelScope.launch { libraryChanged.collect { tick.update { it + 1 } } }
        val params = combine(
            query.debounce(DEBOUNCE_MS).distinctUntilChanged(), connectivity.online, scope, tick,
        ) { q, online, sc, t -> Params(q.trim(), online, sc, t) }
        viewModelScope.launch {
            params
                .map { Triple(it.q, it.online, it.online && it.scope == SearchScope.OUTSIDE) to it.tick }
                .distinctUntilChanged()
                .collectLatest { (k, _) ->
                    val (q, online, onlyOutside) = k
                    _state.update { it.copy(offline = !online) }
                    if (q.isEmpty()) {
                        _state.update { it.copy(searching = false, error = null, result = SearchResult()) }
                        return@collectLatest
                    }
                    if (onlyOutside) {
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
        viewModelScope.launch {
            // Lo último que se pidió fuera: si vuelve lo mismo es que ha cambiado la biblioteca.
            var last: Pair<String, Boolean>? = null
            params
                .map { Triple(it.q, it.online && it.scope != SearchScope.LIBRARY && it.q.length >= MIN_EXTERNAL_CHARS, it.tick) }
                .distinctUntilChanged()
                .collectLatest { (q, needed, _) ->
                    val refresh = needed && last == (q to true)
                    last = q to needed
                    if (!needed) {
                        _state.update { it.copy(external = emptyList(), externalSearching = false, externalFailed = false) }
                        return@collectLatest
                    }
                    // Al refrescar se deja lo que se ve (y lo desplegado) hasta que llegue lo nuevo.
                    if (!refresh) _state.update { it.copy(externalSearching = true, externalFailed = false, shown = PAGE) }
                    val found = attempt { api.externalSearch(q) }?.distinctBy { it.deezerId }
                    _state.update {
                        it.copy(
                            externalSearching = false,
                            external = found ?: emptyList(),
                            externalFailed = found == null,
                        )
                    }
                }
        }
    }

    fun setQuery(text: String) {
        _state.update { it.copy(query = text) }
        query.value = text
    }

    fun setScope(s: SearchScope) {
        scopeChosen = true
        setScopeState(s)
        viewModelScope.launch { settings.setScope(s) }
    }

    private fun setScopeState(s: SearchScope) {
        scope.value = s
        _state.update { it.copy(scope = s) }
    }

    /** «Mostrar más» en «Fuera de tu biblioteca». */
    fun showMore() = _state.update { it.copy(shown = it.shown + PAGE) }

    private companion object {
        const val DEBOUNCE_MS = 300L
    }
}
