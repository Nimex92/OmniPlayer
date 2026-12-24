package dev.nimex.omniplayer.ui.collection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nimex.omniplayer.api.LibraryApi
import dev.nimex.omniplayer.api.Track
import dev.nimex.omniplayer.data.OfflineLibrary
import dev.nimex.omniplayer.downloads.DownloadControls
import dev.nimex.omniplayer.downloads.Downloads
import dev.nimex.omniplayer.likes.Likes
import dev.nimex.omniplayer.playback.Connectivity
import dev.nimex.omniplayer.ui.Messages
import dev.nimex.omniplayer.ui.attempt
import dev.nimex.omniplayer.ui.components.formatDuration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CollectionKind { ALBUM, PLAYLIST, LIKES }

/** Estado del botón «Descargar» / «Descargado» de una colección. */
data class DownloadUi(
    val marked: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
    val busy: Boolean = false,
) {
    val complete: Boolean get() = marked && total > 0 && done >= total
}

data class CollectionState(
    val label: String = "",
    val title: String = "",
    val subtitle: String = "",
    val coverTrackId: String? = null,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val offline: Boolean = false,
    val download: DownloadUi = DownloadUi(),
)

/** Álbum, lista o «Tus me gusta»: cabecera, canciones, descarga y ♥. Sin red, lo descargado de la colección. */
class CollectionViewModel(
    private val kind: CollectionKind,
    private val id: String?,
    private val api: LibraryApi,
    private val connectivity: Connectivity,
    private val offline: OfflineLibrary,
    private val downloads: DownloadControls,
    private val likes: Likes,
    private val messages: Messages,
    /** Ámbito de la app para el ♥ (null en las pruebas: el del `ViewModel`). */
    private val appScope: CoroutineScope? = null,
) : ViewModel() {
    val key: String = when (kind) {
        CollectionKind.ALBUM -> "album:$id"
        CollectionKind.PLAYLIST -> "playlist:$id"
        CollectionKind.LIKES -> Downloads.LIKES
    }

    private val _state = MutableStateFlow(
        CollectionState(
            label = when (kind) {
                CollectionKind.ALBUM -> "Álbum"
                CollectionKind.PLAYLIST -> "Lista"
                CollectionKind.LIKES -> "Lista"
            },
            title = if (kind == CollectionKind.LIKES) "Tus me gusta" else "",
        ),
    )
    val state: StateFlow<CollectionState> = _state.asStateFlow()

    val liked: StateFlow<Set<String>> = likes.liked

    val downloadedIds: StateFlow<Set<String>> =
        offline.doneIds.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        viewModelScope.launch {
            combine(downloads.isMarked(key), downloads.progressOf(key)) { marked, p -> marked to p }
                .collect { (marked, p) ->
                    _state.update {
                        it.copy(
                            download = it.download.copy(
                                marked = marked, done = p.done, total = p.total, failed = p.failed,
                            ),
                        )
                    }
                }
        }
        load()
    }

    fun load() {
        viewModelScope.launch {
            val online = connectivity.online.value
            _state.update { it.copy(loading = true, error = null, offline = !online) }
            val loaded = if (online) attempt { fetch() } else null
            if (loaded != null) {
                _state.update { loaded.copy(loading = false, download = it.download, label = it.label) }
                return@launch
            }
            // Sin red (o el servidor no responde): lo descargado de esta colección.
            val tracks = attempt { offline.tracksOf(key) }.orEmpty()
            val title = attempt { offline.collections.first().firstOrNull { it.key == key }?.title }
            _state.update {
                it.copy(
                    loading = false,
                    offline = !online,
                    title = title ?: it.title.ifEmpty { tracks.firstOrNull()?.album.orEmpty() },
                    subtitle = countLabel(tracks.size),
                    coverTrackId = it.coverTrackId ?: tracks.firstOrNull { t -> t.hasCover }?.id,
                    tracks = tracks,
                    error = when {
                        tracks.isNotEmpty() -> null
                        online -> "No se ha podido cargar."
                        else -> "Sin conexión: esto no está descargado."
                    },
                )
            }
        }
    }

    private suspend fun fetch(): CollectionState = when (kind) {
        CollectionKind.ALBUM -> {
            val (album, tracks) = api.album(id!!)
            CollectionState(
                title = album.title,
                subtitle = listOfNotNull(album.artist, album.year?.toString(), countLabel(tracks.size))
                    .joinToString(" · "),
                coverTrackId = album.coverTrackId ?: tracks.firstOrNull { it.hasCover }?.id,
                tracks = tracks,
            )
        }
        CollectionKind.PLAYLIST -> {
            val p = api.playlist(id!!)
            val tracks = p.entries.map { it.track }
            CollectionState(
                title = p.name,
                subtitle = "${countLabel(tracks.size)} · ${formatDuration(p.durationMs)}",
                coverTrackId = p.coverTrackIds.firstOrNull() ?: tracks.firstOrNull { it.hasCover }?.id,
                tracks = tracks,
            )
        }
        CollectionKind.LIKES -> {
            val tracks = api.likedTracks()
            CollectionState(
                title = "Tus me gusta",
                subtitle = countLabel(tracks.size),
                coverTrackId = tracks.firstOrNull { it.hasCover }?.id,
                tracks = tracks,
            )
        }
    }

    /** «Descargar» marca la colección; «Descargado» la quita del móvil. */
    fun toggleDownload() {
        val s = _state.value
        if (s.download.busy) return
        viewModelScope.launch {
            _state.update { it.copy(download = it.download.copy(busy = true)) }
            try {
                if (s.download.marked) {
                    downloads.unmark(key)
                } else {
                    downloads.mark(key, s.title, s.coverTrackId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.show("No se ha podido descargar. Comprueba la conexión.")
            } finally {
                _state.update { it.copy(download = it.download.copy(busy = false)) }
            }
        }
    }

    fun downloadTrack(track: Track) {
        viewModelScope.launch { downloadSingleTrack(downloads, messages, track) }
    }

    /** En [likeScope] (el de la app): el ♥ se apunta aunque se salga de la pantalla. */
    fun toggleLike(track: Track) {
        likeScope.launch { likes.set(track.id, track.id !in likes.liked.value) }
    }

    private val likeScope get() = appScope ?: viewModelScope
}

/** «Descargar esta canción»: marca `track:<id>` y avisa de cómo ha ido. */
suspend fun downloadSingleTrack(downloads: DownloadControls, messages: Messages, track: Track) {
    try {
        downloads.mark("track:${track.id}", track.title, track.id.takeIf { track.hasCover })
        messages.show("Descargando «${track.title}»")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        messages.show("No se ha podido descargar. Comprueba la conexión.")
    }
}

fun countLabel(n: Int) = if (n == 1) "1 canción" else "$n canciones"
