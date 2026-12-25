package dev.nimex.omniplayer.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.Artist
import dev.nimex.omniplayer.api.BecauseYouListen
import dev.nimex.omniplayer.api.DiscoverArtist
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
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeState(
    val offline: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val mix: List<Track> = emptyList(),
    val quick: List<Album> = emptyList(),
    val top: List<Track> = emptyList(),
    val discover: List<DiscoverArtist> = emptyList(),
    val added: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val because: List<BecauseYouListen> = emptyList(),
    val rediscover: List<Album> = emptyList(),
    val downloaded: List<DownloadedCollection> = emptyList(),
)

/** Los 12 de cada lista que toca hoy: el elemento `i` es `lista[(día * 7 + i) % tamaño]`, como en la web. */
fun <T> rotate(list: List<T>, n: Int, day: Long): List<T> =
    if (list.isEmpty()) emptyList() else List(minOf(n, list.size)) { list[((day * 7 + it) % list.size).toInt()] }

/** Accesos rápidos: lo último escuchado y luego lo último añadido, sin repetir y como mucho 8. */
fun quickAccess(recent: List<Album>, added: List<Album>): List<Album> =
    (recent + added).distinctBy { it.id }.take(8)

private val collab = Regex("""\s*[(\[]?\s*\b(?:feat\.?|ft\.|featuring)\s""", RegexOption.IGNORE_CASE)
private val marks = Regex("\\p{M}")
private val notAlnum = Regex("[^\\p{L}\\p{N}]")

/** «Piter-G, Piter G, David Guetta Feat. Estelle» -> «Piter-G, David Guetta»: sin «feat.» ni grafías repetidas. */
fun mainArtists(tracks: List<Track>, n: Int = 3): String {
    val seen = LinkedHashMap<String, String>()
    for (t in tracks) {
        val name = t.artist.split(collab, 2)[0].trim()
        val key = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
            .replace(marks, "").lowercase().replace(notAlnum, "")
        if (key.isNotEmpty() && key !in seen) seen[key] = name
        if (seen.size >= n) break
    }
    return seen.values.joinToString(", ")
}

/** Inicio: con red, lo del servidor y lo descargado; sin red, solo lo descargado. */
class HomeViewModel(
    private val api: LibraryApi,
    private val connectivity: Connectivity,
    offline: OfflineLibrary,
    libraryChanged: SharedFlow<Unit>,
    private val today: () -> Long = { System.currentTimeMillis() / 86_400_000 },
) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            offline.collections.collect { list -> _state.update { it.copy(downloaded = list) } }
        }
        viewModelScope.launch { libraryChanged.collect { load() } }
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
                            mix = emptyList(), quick = emptyList(), top = emptyList(), discover = emptyList(),
                            added = emptyList(), artists = emptyList(), albums = emptyList(),
                            because = emptyList(), rediscover = emptyList(),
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
            val added = async { attempt { api.albums(0, 12, "recent") } }
            val top = async { attempt { api.topTracks() } }
            val discover = async { attempt { api.discover() } }
            val recs = async { attempt { api.recommendations() } }
            val artists = async { attempt { api.artists() } }
            val albums = async { attempt { api.albums(0, 500, "title") } }
            val m = mix.await()
            val r = recent.await()
            val ad = added.await()
            val tp = top.await()
            val d = discover.await()
            val rec: Recommendations? = recs.await()
            val ar = artists.await()
            val al = albums.await()
            val day = today()
            _state.update {
                it.copy(
                    loading = false,
                    // «Descubre» (Deezer) no cuenta: si falla, su fila simplemente no sale.
                    error = if (listOf(m, r, ad, tp, rec, ar, al).all { x -> x == null }) "No se ha podido cargar el inicio." else null,
                    mix = m.orEmpty(),
                    quick = quickAccess(r.orEmpty(), ad.orEmpty()),
                    top = tp.orEmpty(),
                    discover = d.orEmpty(),
                    added = ad.orEmpty(),
                    artists = rotate(ar.orEmpty(), 12, day),
                    albums = rotate(al.orEmpty(), 12, day),
                    because = rec?.becauseYouListen.orEmpty(),
                    rediscover = rec?.rediscover.orEmpty(),
                )
            }
        }
    }
}
