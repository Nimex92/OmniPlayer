package dev.nimex.omniplayer.ui.artist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.Album
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.downloads.DownloadControls
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.collection.downloadSingleTrack
import kotlinx.coroutines.CoroutineScope
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.attempt
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ArtistState(
    val name: String = "",
    val subtitle: String = "",
    val coverTrackId: String? = null,
    val top: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val loading: Boolean = true,
    val offline: Boolean = false,
    val error: String? = null,
)

/** Artista: populares y álbumes. Sin red, sus canciones descargadas. */
class ArtistViewModel(
    private val id: String,
    private val api: LibraryApi,
    private val connectivity: Connectivity,
    private val offline: OfflineLibrary,
    private val likes: Likes,
    private val downloads: DownloadControls,
    private val messages: Messages,
    /** Ámbito de la app para el ♥ (null en las pruebas: el del `ViewModel`). */
    private val appScope: CoroutineScope? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(ArtistState())
    val state: StateFlow<ArtistState> = _state.asStateFlow()
    val liked: StateFlow<Set<String>> = likes.liked
    val downloadedIds: StateFlow<Set<String>> =
        offline.doneIds.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            if (connectivity.online.value) {
                val artist = async { attempt { api.artist(id) } }
                val top = async { attempt { api.artistTop(id) } }
                val a = artist.await()
                if (a != null) {
                    val (info, albums) = a
                    _state.value = ArtistState(
                        name = info.name,
                        subtitle = "${info.albumCount} álbumes · ${info.trackCount} canciones",
                        coverTrackId = info.coverTrackId,
                        top = top.await().orEmpty(),
                        albums = albums,
                        loading = false,
                    )
                    return@launch
                }
            }
            val tracks = attempt { offline.downloadedTracks.first() }.orEmpty().filter { it.artistId == id }
            _state.value = ArtistState(
                name = tracks.firstOrNull()?.artist.orEmpty(),
                subtitle = "Descargado",
                coverTrackId = tracks.firstOrNull { it.hasCover }?.id,
                top = tracks,
                loading = false,
                offline = true,
                error = if (tracks.isEmpty()) "Sin conexión: no hay nada descargado de este artista." else null,
            )
        }
    }

    fun toggleLike(track: Track) {
        (appScope ?: viewModelScope).launch { likes.set(track.id, track.id !in likes.liked.value) }
    }

    fun downloadTrack(track: Track) {
        viewModelScope.launch { downloadSingleTrack(downloads, messages, track) }
    }
}
